package dev.mcaicore.fabric;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.RotationUtils;
import dev.mcaicore.C4SegmentedRoute;
import dev.mcaicore.C4SegmentedRoute.Point;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.autonomy.ItemRecipe;
import dev.mcaicore.autonomy.RecipeCatalog;
import dev.mcaicore.autonomy.ResourceDependencyPlanner.PlanStep;
import dev.mcaicore.autonomy.ResourceDependencyPlanner.StepKind;
import dev.mcaicore.autonomy.UniversalGoalMission;
import dev.mcaicore.autonomy.UniversalGoalMission.StepTickResult;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Client-side Paper-compatible actuator for {@link UniversalGoalMission}.
 *
 * <p>Reuses {@link NativeBaritoneNavigator} as primary navigation engine, {@link ClientWorldProtection}
 * for village/structure protection, {@link ClientCraftingExecutor} for 2x2/3x3 vanilla crafting,
 * and {@link WorldKnowledgeStore} for persistent workstation awareness.
 */
final class UniversalGoalExecution implements UniversalGoalMission.Actuator {
    private static final int PICKUP_WAIT_TICKS = 35;
    private static final int TABLE_SCAN_RADIUS = 16;

    private final Minecraft client;
    private final IBaritone baritone;
    private final FabricWorldPort world;
    private final ClientWorldProtection protection;
    private final WorldKnowledgeStore knowledge;
    private final ClientCraftingExecutor crafting;
    private final ClientSmeltingExecutor smelting;
    private final Supplier<CoreEngine.Token> tokenSupplier;
    private final Supplier<AiCoreConfig> configSupplier;
    private final NativeBaritoneNavigator nativeNav;
    private final Logger log;

    private int searchRadius = UniversalGoalMission.DEFAULT_SEARCH_RADIUS;
    private long stepStarted;
    private BlockPos originAnchor;
    private int stepInitialItemCount;
    private BlockPos targetBlock;
    private BlockPos dropOrigin;
    private String gatherItem;
    private ItemRecipe.GatherSource gatherSource;
    private final Set<UUID> observedGatherDrops = new HashSet<>();
    private int pickedUp;
    private BlockPos tablePos;
    private BlockPos furnacePos;
    private CoreEngine.Token stationOwner;
    private BlockPos pendingPlacement;
    private long placementSentTick;
    private final ArrayDeque<ChunkPos> oreChunks = new ArrayDeque<>();
    private final ArrayList<BlockPos> oreCandidates = new ArrayList<>();
    private BlockOptionalMetaLookup oreFilter;
    private List<BlockPos> oreApproaches = List.of();
    private int approachSettleRetries;
    private boolean singleTargetRoutes;
    private final Set<BlockPos> excludedBlocks = new HashSet<>();
    private boolean breaking;
    private long lastBreakProgressTick;
    private int lastBreakStage = -1;
    private long pickupWaitUntil;
    private boolean craftBegun;
    private int placeAttempts;

    UniversalGoalExecution(Minecraft client, IBaritone baritone, FabricBaritonePort baritonePort,
                           FabricWorldPort world, ClientWorldProtection protection,
                           WorldKnowledgeStore knowledge, Supplier<CoreEngine.Token> tokenSupplier,
                           Supplier<AiCoreConfig> configSupplier, Logger log) {
        this.client = Objects.requireNonNull(client, "client");
        this.baritone = Objects.requireNonNull(baritone, "baritone");
        this.world = Objects.requireNonNull(world, "world");
        this.protection = Objects.requireNonNull(protection, "protection");
        this.knowledge = knowledge;
        this.crafting = new ClientCraftingExecutor(client, log);
        this.smelting = new ClientSmeltingExecutor(client, crafting, log);
        this.tokenSupplier = tokenSupplier;
        this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
        this.log = Objects.requireNonNull(log, "log");
        this.nativeNav = new NativeBaritoneNavigator(
                baritonePort,
                new GoalNavWorldAccess(),
                tokenSupplier,
                this::stopBreaking,
                log);
        baritonePort.onNativePathEvent(event -> {
            if (nativeNav.isActive()) nativeNav.onPathEvent(event);
        });
    }

    boolean keepingBreak() {
        return breaking;
    }

    boolean ownsWorkstationScreen() { return smelting.ownsScreen() || crafting.ownsScreen(); }

    void releaseWorkstationScreenToPlayer() {
        smelting.releaseMenuToPlayer();
        crafting.releaseMenuToPlayer();
    }

    void observeGatherDrop(ItemEntity entity) {
        // Spawn location is a pickup candidate. The server must also report this entity
        // taken by our player and the expected count must appear in inventory.
        if (dropOrigin != null && entity.blockPosition().equals(dropOrigin)) {
            observedGatherDrops.add(entity.getUUID());
        }
    }

    void observeGatherPickup(ItemEntity entity, int amount) {
        if (amount > 0 && dropOrigin != null && isLoaded(dropOrigin)
                && !matchesGatherBlock(dropOrigin, gatherSource)
                && gatherItem.equals(ClientCraftingExecutor.itemIdOf(entity.getItem()))
                && observedGatherDrops.remove(entity.getUUID())) {
            int received = Math.min(amount, entity.getItem().getCount());
            pickedUp += received;
            log.info("MCAICORE autonomy_pickup_observed item={} amount={} total={}", gatherItem, received, pickedUp);
        }
    }

    boolean isNativeNavActive() {
        return nativeNav.isActive();
    }

    void preemptNativeNavigation(String reason) {
        if (nativeNav.isActive()) nativeNav.cancelHard(reason);
    }

    @Override
    public Map<String, Integer> inventorySnapshot() {
        return world.inventorySnapshot();
    }

    @Override
    public boolean hasNearbyCraftingTable() {
        return findNearbyCraftingTable() != null;
    }

    @Override public Predicate<ItemRecipe.GatherSource> availableSources(int radius) {
        if (client.level == null || client.player == null) return source -> true;
        var pos = client.player.blockPosition();
        Set<String> visibleLogs = new HashSet<>();
        for (int x = SectionPos.blockToSectionCoord(pos.getX() - radius);
             x <= SectionPos.blockToSectionCoord(pos.getX() + radius); x++) {
            for (int z = SectionPos.blockToSectionCoord(pos.getZ() - radius);
                 z <= SectionPos.blockToSectionCoord(pos.getZ() + radius); z++) {
                var chunk = client.level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                chunk.findBlocks(state -> state.is(BlockTags.LOGS), (block, state) -> {
                    if (Math.hypot((double) block.getX() - pos.getX(), (double) block.getZ() - pos.getZ()) <= radius) {
                        visibleLogs.add(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
                    }
                });
            }
        }
        return source -> !source.isTreeLog() || source.blockIds().stream().anyMatch(visibleLogs::contains);
    }

    @Override
    public void beginStep(PlanStep step, int radius, long tick) {
        stop();
        this.searchRadius = radius;
        this.stepStarted = tick;
        this.originAnchor = client.player != null ? client.player.blockPosition().immutable() : null;
        this.stepInitialItemCount = step.outputItem() == null ? 0 : world.inventoryCount(step.outputItem());
        var token = tokenSupplier.get();
        if (!Objects.equals(stationOwner, token)) {
            stationOwner = token;
            tablePos = furnacePos = null;
        }
        this.excludedBlocks.clear();
        this.targetBlock = null;
        this.pendingPlacement = null;
        this.gatherSource = step.gatherSource();
        this.gatherItem = gatherSource == null ? null : step.outputItem();
        this.pickedUp = 0;
        this.oreFilter = null;
        this.oreChunks.clear();
        this.oreCandidates.clear();
        this.oreApproaches = List.of();
        this.approachSettleRetries = 0;
        this.singleTargetRoutes = false;
        this.craftBegun = false;
        this.placeAttempts = 0;
        this.pickupWaitUntil = 0;
        log.info("MCAICORE autonomy_step_begin step={} initialCount={} radius={}",
                step.summary(), stepInitialItemCount, radius);
    }

    @Override
    public StepTickResult tickStep(PlanStep step, long tick) {
        if (client.player == null || client.level == null || client.gameMode == null) {
            return StepTickResult.failed("CLIENT_NOT_READY");
        }
        return switch (step.kind()) {
            case GATHER_BLOCK -> tickGather(step, tick);
            case CRAFT_2X2 -> tickCraft2x2(step, tick);
            case ENSURE_CRAFTING_TABLE -> tickEnsureWorkstation(Blocks.CRAFTING_TABLE, RecipeCatalog.CRAFTING_TABLE, tick);
            case CRAFT_3X3 -> tickCraft3x3(step, tick);
            case ENSURE_FURNACE -> tickEnsureWorkstation(Blocks.FURNACE, RecipeCatalog.FURNACE, tick);
            case SMELT -> tickSmelt(step, tick);
        };
    }

    @Override
    public void pause() {
        try {
            if (nativeNav.isActive()) nativeNav.cancelHard("GOAL_PAUSED");
        } finally {
            oreCandidates.addAll(oreApproaches);
            oreApproaches = List.of();
            stopBreaking();
        }
    }

    @Override
    public void stop() {
        try {
            pause();
        } finally {
            crafting.stop();
            smelting.stop();
            targetBlock = null;
            dropOrigin = null;
            observedGatherDrops.clear();
            craftBegun = false;
            pickupWaitUntil = 0;
        }
    }

    // ------------------------------------------------------------------ gather

    private StepTickResult tickGather(PlanStep step, long tick) {
        int gained = world.inventoryCount(step.outputItem()) - stepInitialItemCount;
        if (gained >= step.targetAmount() && pickedUp >= step.targetAmount()) {
            return StepTickResult.COMPLETED;
        }

        // 1. If a matching drop is nearby and we aren't actively breaking, collect it first.
        if (!breaking && dropOrigin != null) {
            ItemEntity drop = findNearestMatchingDrop(step.outputItem());
            if (drop != null) {
                if (nativeNav.isActive()) {
                    var res = nativeNav.tick(tick);
                    if (res == NativeBaritoneNavigator.Result.MOVING) return StepTickResult.RUNNING;
                } else {
                    Point dropCell = toPoint(drop.blockPosition());
                    if (client.player.position().distanceToSqr(drop.position()) > 1.44) {
                        List<Point> goals = standable(dropCell)
                                ? List.of(dropCell)
                                : standableNeighborsAround(dropCell, 1);
                        if (!goals.isEmpty()) {
                            Point playerCell = toPoint(client.player.blockPosition());
                            boolean alreadyAtGoal = goals.contains(playerCell);
                            if (!alreadyAtGoal) {
                                nativeNav.startLeg("GOAL_PICKUP", goals,
                                        p -> goals.contains(p), tick, 40);
                                return StepTickResult.RUNNING;
                            }
                        }
                    }
                }
            }
            if (tick < pickupWaitUntil) return StepTickResult.RUNNING;
            dropOrigin = null;
            observedGatherDrops.clear();
        }

        // 2. Continue active navigation leg toward target block.
        if (nativeNav.isActive()) {
            var result = nativeNav.tick(tick);
            if (!oreApproaches.isEmpty() && result != NativeBaritoneNavigator.Result.MOVING) {
                if (result == NativeBaritoneNavigator.Result.REACHED) {
                    targetBlock = oreApproaches.stream().filter(pos ->
                            liveHit(pos, 0.25) != null).findFirst().orElse(null);
                    for (BlockPos pos : oreApproaches) {
                        if (!pos.equals(targetBlock)) oreCandidates.add(pos);
                    }
                    lastBreakProgressTick = tick;
                    lastBreakStage = -1;
                    approachSettleRetries = 0;
                } else if (("DRIFTED_DURING_SETTLE".equals(nativeNav.lastFailure())
                        || "STOPPED_WITHOUT_VERIFIED_ARRIVAL".equals(nativeNav.lastFailure()))
                        && approachSettleRetries++ < 2) {
                    // Replan once the player has settled at their actual position.
                    oreCandidates.addAll(oreApproaches);
                } else if (!singleTargetRoutes && oreApproaches.size() > 1
                        && ("PATH_OUTSIDE_TRAVEL_BOUNDS".equals(nativeNav.lastFailure())
                            || "PATH_CHUNK_UNLOADED".equals(nativeNav.lastFailure())
                            || "PATH_IN_PROTECTED_AREA".equals(nativeNav.lastFailure()))) {
                    // This route was vetoed. Other targets in its composite may have legal paths.
                    singleTargetRoutes = true;
                    oreCandidates.addAll(oreApproaches);
                }
                oreApproaches = List.of();
                return StepTickResult.RUNNING;
            }
            return switch (result) {
                case MOVING -> StepTickResult.RUNNING;
                case REACHED -> StepTickResult.RUNNING;
                case FAILED -> {
                    if (targetBlock != null) excludedBlocks.add(targetBlock);
                    targetBlock = null;
                    yield StepTickResult.RUNNING;
                }
            };
        }

        // 3. Validate current target block or discover nearest unprotected matching block.
        if (targetBlock != null && (!isLoaded(targetBlock) || !matchesGatherBlock(targetBlock, step.gatherSource())
                || protection.inspectHarvestTarget(targetBlock, configSupplier.get().protectStructures()).protectedCell())) {
            if (breaking && isLoaded(targetBlock) && client.level.getBlockState(targetBlock).isAir()
                    && isOre(step.gatherSource())) {
                for (Direction side : Direction.values()) {
                    BlockPos neighbor = targetBlock.relative(side);
                    if (isLoaded(neighbor) && withinHorizontalRadius(neighbor, searchRadius)
                            && matchesGatherBlock(neighbor, step.gatherSource()) && hasDryExposure(neighbor)
                            && !oreCandidates.contains(neighbor)) {
                        oreCandidates.add(neighbor);
                    }
                }
            }
            stopBreaking();
            targetBlock = null;
            pickupWaitUntil = tick + PICKUP_WAIT_TICKS;
            return StepTickResult.RUNNING;
        }
        if (targetBlock == null) {
            if (step.gatherSource().isTreeLog() || isOre(step.gatherSource())) {
                if (!scanOreChunks(step.gatherSource(), tick)) return StepTickResult.RUNNING;
                if (!selectOrApproachOre(step.gatherSource(), tick)) {
                    return StepTickResult.failed("NO_REACHABLE_EXPOSED_BLOCK:" + step.outputItem());
                }
                if (targetBlock == null) return StepTickResult.RUNNING;
            } else {
                targetBlock = findNearestGatherBlock(step.gatherSource());
            }
            if (targetBlock == null) {
                return StepTickResult.failed("NO_UNPROTECTED_BLOCK:" + step.outputItem());
            }
            lastBreakProgressTick = tick;
            lastBreakStage = -1;
        }

        // 4. Verify line-of-sight reach; if out of reach, delegate approach leg to Baritone.
        BlockHitResult hit = liveHit(targetBlock, 0);
        if (hit == null) {
            List<Point> goals = approachCellsFor(targetBlock);
            if (goals.isEmpty()) {
                excludedBlocks.add(targetBlock);
                targetBlock = null;
                return StepTickResult.RUNNING;
            }
            boolean started = nativeNav.startLeg("GOAL_APPROACH", goals,
                    cell -> goals.contains(cell) && liveHit(targetBlock, 0.25) != null,
                    tick, C4SegmentedRoute.PLANNING_TIMEOUT);
            if (!started) {
                excludedBlocks.add(targetBlock);
                targetBlock = null;
            }
            return StepTickResult.RUNNING;
        }

        // 5. Select appropriate tool (respecting required pickaxe tier), face block, and mine.
        if (!selectToolFor(step.gatherSource(), client.level.getBlockState(targetBlock))) {
            return StepTickResult.replan("NO_VALID_HARVEST_TOOL:" + step.outputItem());
        }
        lookAt(hit.getLocation());
        if (tick - lastBreakProgressTick >= CoreEngine.STUCK_TIMEOUT) {
            stopBreaking();
            excludedBlocks.add(targetBlock);
            targetBlock = null;
            return StepTickResult.RUNNING;
        }
        if (!breaking) {
            dropOrigin = targetBlock;
            observedGatherDrops.clear();
            breaking = true;
            baritone.getPlayerContext().playerController().clickBlock(targetBlock, hit.getDirection());
        } else {
            baritone.getPlayerContext().playerController().onPlayerDamageBlock(targetBlock, hit.getDirection());
        }
        int stage = client.gameMode.getDestroyStage();
        if (stage > lastBreakStage) {
            lastBreakStage = stage;
            lastBreakProgressTick = tick;
        }
        return StepTickResult.RUNNING;
    }

    // ------------------------------------------------------------------ craft

    private StepTickResult tickCraft2x2(PlanStep step, long tick) {
        if (!craftBegun) {
            crafting.beginCraft(step.recipe(), step.targetAmount(), null, tick);
            craftBegun = true;
        }
        return crafting.tickCraft(tick);
    }

    private StepTickResult tickEnsureWorkstation(Block block, String itemId, long tick) {
        BlockPos existing = block == Blocks.CRAFTING_TABLE ? findNearbyCraftingTable() : furnacePos;
        if (pendingPlacement != null) {
            if (tick - placementSentTick < 4) return StepTickResult.RUNNING;
            if (isWorkstation(pendingPlacement, block)) existing = pendingPlacement;
            else excludedBlocks.add(pendingPlacement);
            pendingPlacement = null;
        }
        if (isWorkstation(existing, block)) {
            if (block == Blocks.CRAFTING_TABLE) tablePos = existing;
            else furnacePos = existing;
            if (knowledge != null) {
                String dimension = client.level.dimension().identifier().toString();
                if (block == Blocks.CRAFTING_TABLE) knowledge.rememberCraftingTable(dimension, existing);
                else knowledge.rememberFurnace(dimension, existing);
                knowledge.saveIfDirty();
            }
            return StepTickResult.COMPLETED;
        }
        if (world.inventoryCount(itemId) < 1) {
            return StepTickResult.replan("MISSING_WORKSTATION_ITEM:" + itemId);
        }
        if (client.player.containerMenu != client.player.inventoryMenu) return StepTickResult.RUNNING;
        BlockPos placePos = findSafePlacementCell();
        if (placePos == null) {
            return StepTickResult.failed("NO_SAFE_PLACEMENT_CELL:" + itemId);
        }
        if (++placeAttempts > 6) {
            return StepTickResult.failed("WORKSTATION_PLACE_FAILED:" + itemId);
        }
        crafting.placeWorkstation(block, placementHit(placePos));
        pendingPlacement = placePos;
        placementSentTick = tick;
        return StepTickResult.RUNNING;
    }

    private StepTickResult tickCraft3x3(PlanStep step, long tick) {
        if (!isWorkstation(tablePos, Blocks.CRAFTING_TABLE)) {
            tablePos = findNearbyCraftingTable();
            if (tablePos == null) return StepTickResult.replan("CRAFTING_TABLE_NOT_FOUND");
        }
        if (!craftBegun) {
            var hit = liveHit(tablePos, 0.25);
            if (nativeNav.isActive() || hit == null) {
                return approachWorkstation(tablePos, tick);
            }
            if (client.gui.screen() != null || client.player.containerMenu != client.player.inventoryMenu) {
                return StepTickResult.RUNNING;
            }
            crafting.beginCraft(step.recipe(), step.targetAmount(), hit, tick);
            craftBegun = true;
        }
        return crafting.tickCraft(tick);
    }

    private StepTickResult tickSmelt(PlanStep step, long tick) {
        if (!isWorkstation(furnacePos, Blocks.FURNACE)) return StepTickResult.replan("OWN_FURNACE_MISSING");
        if (!craftBegun) {
            var hit = liveHit(furnacePos, 0.25);
            if (nativeNav.isActive() || hit == null) return approachWorkstation(furnacePos, tick);
            if (!smelting.begin(step.recipe(), step.targetAmount(), hit, tick)) {
                return StepTickResult.RUNNING;
            }
            craftBegun = true;
        }
        return smelting.tick(tick);
    }

    private StepTickResult approachWorkstation(BlockPos pos, long tick) {
        if (nativeNav.isActive()) {
            if (nativeNav.tick(tick) != NativeBaritoneNavigator.Result.FAILED) return StepTickResult.RUNNING;
            return StepTickResult.failed("WORKSTATION_UNREACHABLE:" + nativeNav.lastFailure());
        }
        var goals = approachCellsFor(pos);
        if (nativeNav.startLeg("GOAL_WORKSTATION", goals,
                cell -> goals.contains(cell) && liveHit(pos, 0.25) != null,
                tick, C4SegmentedRoute.PLANNING_TIMEOUT)) return StepTickResult.RUNNING;
        return StepTickResult.failed("WORKSTATION_UNREACHABLE:" + nativeNav.lastFailure());
    }

    private boolean isWorkstation(BlockPos pos, Block block) {
        return pos != null && isLoaded(pos) && client.level.getBlockState(pos).is(block);
    }

    // ------------------------------------------------------------------ world helpers

    private BlockPos findNearbyCraftingTable() {
        if (client.player == null || client.level == null) return null;
        BlockPos origin = client.player.blockPosition();
        String dim = client.level.dimension().identifier().toString();
        if (knowledge != null) {
            BlockPos known = knowledge.findNearestValidCraftingTable(dim, origin, TABLE_SCAN_RADIUS,
                    this::isLoaded, pos -> client.level.getBlockState(pos).is(Blocks.CRAFTING_TABLE));
            if (known != null) return known;
        }
        BlockPos best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int dx = -TABLE_SCAN_RADIUS; dx <= TABLE_SCAN_RADIUS; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -TABLE_SCAN_RADIUS; dz <= TABLE_SCAN_RADIUS; dz++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (!isLoaded(p)) continue;
                    if (client.level.getBlockState(p).is(Blocks.CRAFTING_TABLE)) {
                        double d = p.distSqr(origin);
                        if (d < bestDist) {
                            bestDist = d;
                            best = p.immutable();
                        }
                    }
                }
            }
        }
        if (best != null && knowledge != null) {
            knowledge.rememberCraftingTable(dim, best);
        }
        return best;
    }

    private BlockPos findSafePlacementCell() {
        BlockPos origin = client.player.blockPosition();
        boolean protect = configSupplier.get().protectStructures();
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    for (int dy = 0; dy >= -1; dy--) {
                        BlockPos cell = origin.offset(dx, dy, dz);
                        if (excludedBlocks.contains(cell) || !isLoaded(cell) || !isLoaded(cell.below())) continue;
                        if (!client.level.getBlockState(cell).canBeReplaced()) continue;
                        BlockState floor = client.level.getBlockState(cell.below());
                        if (!floor.isFaceSturdy(client.level, cell.below(), Direction.UP)) continue;
                        if (floor.hasBlockEntity() || floor.is(Blocks.CRAFTING_TABLE)
                                || floor.getMenuProvider(client.level, cell.below()) != null) continue;
                        if (protection.inspectHarvestTarget(cell, protect).protectedCell()) continue;
                        if (client.player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(cell))) continue;
                        if (placementHit(cell) == null) continue;
                        return cell.immutable();
                    }
                }
            }
        }
        return null;
    }

    private BlockHitResult placementHit(BlockPos cell) {
        BlockPos floor = cell.below();
        Vec3 eye = client.player.getEyePosition();
        Vec3 top = Vec3.atBottomCenterOf(cell).add(0, -0.01, 0);
        double reach = client.player.blockInteractionRange() - 0.25;
        if (eye.distanceToSqr(top) > reach * reach) return null;
        var hit = client.level.clip(new ClipContext(eye, top, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, client.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(floor)
                && hit.getDirection() == Direction.UP ? hit : null;
    }

    private static boolean isOre(ItemRecipe.GatherSource source) {
        return source.blockIds().stream().allMatch(id -> id.endsWith("_ore"));
    }

    private boolean scanOreChunks(ItemRecipe.GatherSource source, long tick) {
        if (oreFilter == null) {
            if (tick - stepStarted < 20 && !isLoaded(originAnchor)) return false;
            oreFilter = new BlockOptionalMetaLookup(source.blockIds().stream()
                    .map(FabricBlockValidationPort::findBlock).filter(Objects::nonNull).toList());
            for (int x = SectionPos.blockToSectionCoord(originAnchor.getX() - searchRadius);
                 x <= SectionPos.blockToSectionCoord(originAnchor.getX() + searchRadius); x++) {
                for (int z = SectionPos.blockToSectionCoord(originAnchor.getZ() - searchRadius);
                     z <= SectionPos.blockToSectionCoord(originAnchor.getZ() + searchRadius); z++) {
                    if (client.level.getChunkSource().hasChunk(x, z)) oreChunks.add(new ChunkPos(x, z));
                }
            }
            log.info("MCAICORE autonomy_scan_loaded item={} anchor={} chunks={}",
                    source.itemId(), originAnchor.toShortString(), oreChunks.size());
        }
        if (oreChunks.isEmpty()) return true;
        var positions = BaritoneAPI.getProvider().getWorldScanner()
                .scanChunk(baritone.getPlayerContext(), oreFilter, oreChunks.removeFirst(), -1, -1);
        for (BlockPos pos : positions) {
            if (withinHorizontalRadius(pos, searchRadius) && hasDryExposure(pos)) oreCandidates.add(pos.immutable());
        }
        if (oreChunks.isEmpty()) {
            log.info("MCAICORE autonomy_scan_exposed item={} candidates={}", source.itemId(), oreCandidates.size());
        }
        return oreChunks.isEmpty();
    }

    private boolean selectOrApproachOre(ItemRecipe.GatherSource source, long tick) {
        var player = client.player.blockPosition();
        boolean protect = configSupplier.get().protectStructures();
        oreCandidates.removeIf(pos -> excludedBlocks.contains(pos) || !isLoaded(pos)
                || !matchesGatherBlock(pos, source) || !hasDryExposure(pos));
        oreCandidates.sort(Comparator.comparingDouble(player::distSqr));
        var goals = new java.util.LinkedHashSet<Point>();
        var ores = new ArrayList<BlockPos>();
        int examined = 0;
        int batchSize = singleTargetRoutes ? 1 : 6;
        while (!oreCandidates.isEmpty() && examined++ < 12 && ores.size() < batchSize) {
            BlockPos pos = oreCandidates.removeFirst();
            if (protection.inspectHarvestTarget(pos, protect).protectedCell()) continue;
            if (liveHit(pos, 0.25) != null) {
                targetBlock = pos;
                oreCandidates.addAll(ores);
                return true;
            }
            List<Point> approaches = approachCellsFor(pos);
            if (approaches.isEmpty()) continue;
            goals.addAll(approaches);
            ores.add(pos);
        }
        if (!goals.isEmpty() && nativeNav.startLeg("GOAL_ORE_APPROACH", List.copyOf(goals),
                cell -> goals.contains(cell) && ores.stream().anyMatch(pos -> matchesGatherBlock(pos, source)
                        && liveHit(pos, 0.25) != null),
                tick, C4SegmentedRoute.PLANNING_TIMEOUT)) {
            oreApproaches = List.copyOf(ores);
            return true;
        }
        return !oreCandidates.isEmpty();
    }

    private boolean hasDryExposure(BlockPos pos) {
        boolean exposed = false;
        for (Direction side : Direction.values()) {
            BlockPos neighbor = pos.relative(side);
            if (!isLoaded(neighbor)) continue;
            BlockState state = client.level.getBlockState(neighbor);
            if (!state.getFluidState().isEmpty()) return false;
            exposed |= state.getCollisionShape(client.level, neighbor).isEmpty();
        }
        return exposed;
    }

    private boolean withinHorizontalRadius(BlockPos pos, int radius) {
        long dx = (long) pos.getX() - originAnchor.getX();
        long dz = (long) pos.getZ() - originAnchor.getZ();
        return dx * dx + dz * dz <= (long) radius * radius;
    }

    private BlockPos findNearestGatherBlock(ItemRecipe.GatherSource source) {
        if (client.player == null || client.level == null || source == null) return null;
        BlockPos origin = client.player.blockPosition();
        boolean protect = configSupplier.get().protectStructures();
        int r = searchRadius;
        BlockPos best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -6; dy <= 8; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (excludedBlocks.contains(p) || !isLoaded(p)) continue;
                    if (!matchesGatherBlock(p, source)) continue;
                    if (source.requiredPickaxeTier() != ItemRecipe.ToolTier.NONE && !hasDryExposure(p)) continue;
                    double d = p.distSqr(origin);
                    if (d >= bestDist) continue;
                    if (protection.inspectHarvestTarget(p, protect).protectedCell()) {
                        excludedBlocks.add(p.immutable());
                        continue;
                    }
                    bestDist = d;
                    best = p.immutable();
                }
            }
        }
        return best;
    }

    private boolean matchesGatherBlock(BlockPos pos, ItemRecipe.GatherSource source) {
        BlockState state = client.level.getBlockState(pos);
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        return source.blockIds().contains(id);
    }

    private ItemEntity findNearestMatchingDrop(String itemId) {
        if (client.player == null || client.level == null || itemId == null) return null;
        var area = client.player.getBoundingBox().inflate(8, 3, 8);
        return client.level.getEntitiesOfClass(ItemEntity.class, area,
                        e -> e.isAlive() && !e.isRemoved() && observedGatherDrops.contains(e.getUUID())
                                && itemId.equals(ClientCraftingExecutor.itemIdOf(e.getItem())))
                .stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(client.player)))
                .orElse(null);
    }

    private boolean selectToolFor(ItemRecipe.GatherSource source, BlockState block) {
        var inv = client.player.getInventory();
        String kind = source.preferredToolKind();
        if ("PICKAXE".equals(kind)) {
            int bestHotbar = -1;
            int bestRank = -1;
            var catalog = RecipeCatalog.standard();
            for (int s = 0; s < 9; s++) {
                ItemStack st = inv.getItem(s);
                if (st.is(ItemTags.PICKAXES) && st.isCorrectToolForDrops(block)) {
                    int rank = catalog.pickaxeTierOf(ClientCraftingExecutor.itemIdOf(st)).rank();
                    if (rank > bestRank) {
                        bestRank = rank;
                        bestHotbar = s;
                    }
                }
            }
            if (bestHotbar >= 0 && bestRank >= source.requiredPickaxeTier().rank()) {
                inv.setSelectedSlot(bestHotbar);
                return true;
            }
            // Swap best qualifying pickaxe from main inventory to hotbar.
            for (int s = 9; s < 36; s++) {
                ItemStack st = inv.getItem(s);
                if (st.is(ItemTags.PICKAXES) && st.isCorrectToolForDrops(block)) {
                    String id = ClientCraftingExecutor.itemIdOf(st);
                    if (catalog.pickaxeTierOf(id).satisfies(source.requiredPickaxeTier())) {
                        return crafting.selectOrSwapToHotbar(id, 0) >= 0
                                && client.player.getMainHandItem().isCorrectToolForDrops(block);
                    }
                }
            }
            return false;
        } else if ("AXE".equals(kind)) {
            for (int s = 0; s < 9; s++) {
                if (inv.getItem(s).is(ItemTags.AXES)) { inv.setSelectedSlot(s); return true; }
            }
        } else if ("SHOVEL".equals(kind)) {
            for (int s = 0; s < 9; s++) {
                if (inv.getItem(s).is(ItemTags.SHOVELS)) { inv.setSelectedSlot(s); return true; }
            }
        }
        return true;
    }

    private List<Point> approachCellsFor(BlockPos target) {
        List<Point> cells = new ArrayList<>();
        Point origin = toPoint(client.player.blockPosition());
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Point cell = new Point(target.getX() + dx, target.getY() + dy, target.getZ() + dz);
                    if (!standable(cell)) continue;
                    if ((cell.equals(origin) ? liveHit(target, 0.25) : raycastBlock(target, eyeAt(cell), 0.25)) != null) {
                        cells.add(cell);
                    }
                }
            }
        }
        cells.sort(Comparator.comparingDouble(c -> new BlockPos(c.x(), c.y(), c.z()).distSqr(
                new BlockPos(origin.x(), origin.y(), origin.z()))));
        return cells.size() > 16 ? List.copyOf(cells.subList(0, 16)) : cells;
    }

    private List<Point> standableNeighborsAround(Point center, int radius) {
        List<Point> cells = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Point c = new Point(center.x() + dx, center.y() + dy, center.z() + dz);
                    if (standable(c)) cells.add(c);
                }
            }
        }
        return cells;
    }

    private BlockHitResult raycastBlock(BlockPos pos, Vec3 eye, double reachMargin) {
        if (!isLoaded(pos)) return null;
        Vec3 center = Vec3.atCenterOf(pos);
        double reach = Math.max(0.5, client.player.blockInteractionRange() - reachMargin);
        if (eye.distanceToSqr(center) > reach * reach) return null;
        var hit = client.level.clip(new ClipContext(eye, center, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) ? hit : null;
    }

    private BlockHitResult liveHit(BlockPos pos, double margin) {
        Vec3 eye = client.player.getEyePosition();
        var hit = raycastBlock(pos, eye, margin);
        if (hit != null) return hit;
        double reach = client.player.blockInteractionRange() - margin;
        double candidateReach = reach + 1.0;
        if (!isLoaded(pos) || eye.distanceToSqr(Vec3.atCenterOf(pos)) > candidateReach * candidateReach) return null;
        var rotation = RotationUtils.reachable(baritone.getPlayerContext(), pos, reach);
        if (rotation.isEmpty()) return null;
        var fallback = RayTraceUtils.rayTraceTowards(client.player, rotation.get(), reach);
        return fallback instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                && block.getBlockPos().equals(pos) ? block : null;
    }

    private void lookAt(Vec3 target) {
        if (client.player == null || target == null) return;
        Vec3 eye = client.player.getEyePosition();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horiz)));
        client.player.setYRot(yaw);
        client.player.setXRot(Math.clamp(pitch, -90.0f, 90.0f));
    }

    private Vec3 eyeAt(Point feet) {
        return new Vec3(feet.x() + 0.5, feet.y() + client.player.getEyeHeight(), feet.z() + 0.5);
    }

    private void stopBreaking() {
        if (!breaking) return;
        breaking = false;
        if (client.gameMode != null) baritone.getPlayerContext().playerController().resetBlockRemoving();
    }

    private boolean isLoaded(BlockPos pos) {
        return client.level != null && client.level.getChunkSource().hasChunk(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    private boolean clear(Point p) {
        BlockPos bp = new BlockPos(p.x(), p.y(), p.z());
        if (!isLoaded(bp)) return false;
        BlockState state = client.level.getBlockState(bp);
        return state.getFluidState().isEmpty() && state.getCollisionShape(client.level, bp).isEmpty()
                && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE) && !state.is(Blocks.POWDER_SNOW)
                && !state.is(Blocks.SWEET_BERRY_BUSH) && !state.is(Blocks.WITHER_ROSE);
    }

    private boolean standable(Point p) {
        if (!clear(p) || !clear(p.offset(0, 1, 0))) return false;
        BlockPos floor = new BlockPos(p.x(), p.y() - 1, p.z());
        BlockState state = client.level.getBlockState(floor);
        return state.isFaceSturdy(client.level, floor, Direction.UP)
                && state.getFluidState().isEmpty() && !state.is(Blocks.MAGMA_BLOCK);
    }

    private static Point toPoint(BlockPos p) {
        return new Point(p.getX(), p.getY(), p.getZ());
    }

    private final class GoalNavWorldAccess implements NativeBaritoneNavigator.WorldAccess {
        @Override
        public NativeBaritoneNavigator.PlayerState player() {
            if (client.player == null) return null;
            var p = client.player;
            var v = p.getDeltaMovement();
            return new NativeBaritoneNavigator.PlayerState(toPoint(p.blockPosition()),
                    p.getX(), p.getY(), p.getZ(), v.x, v.y, v.z, p.onGround());
        }

        @Override
        public boolean isChunkLoaded(BlockPos pos) {
            return isLoaded(pos);
        }

        @Override
        public boolean isStandable(Point pos) {
            return standable(pos);
        }

        @Override
        public boolean isWithinTravelBounds(BlockPos pos) {
            if (originAnchor == null) return true;
            return withinHorizontalRadius(pos, searchRadius + 8);
        }

        @Override
        public boolean isProtected(BlockPos pos) {
            return protection.isProtectedForTravel(pos);
        }
    }
}
