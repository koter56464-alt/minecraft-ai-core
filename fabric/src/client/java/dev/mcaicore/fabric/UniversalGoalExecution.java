package dev.mcaicore.fabric;

import baritone.api.IBaritone;
import dev.mcaicore.C4SegmentedRoute;
import dev.mcaicore.C4SegmentedRoute.Point;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.autonomy.ItemRecipe;
import dev.mcaicore.autonomy.RecipeCatalog;
import dev.mcaicore.autonomy.ResourceDependencyPlanner.PlanStep;
import dev.mcaicore.autonomy.ResourceDependencyPlanner.StepKind;
import dev.mcaicore.autonomy.UniversalGoalMission;
import dev.mcaicore.autonomy.UniversalGoalMission.StepTickResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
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
    private final Supplier<AiCoreConfig> configSupplier;
    private final NativeBaritoneNavigator nativeNav;
    private final Logger log;

    private int searchRadius = UniversalGoalMission.DEFAULT_SEARCH_RADIUS;
    private BlockPos originAnchor;
    private int stepInitialItemCount;
    private BlockPos targetBlock;
    private BlockPos tablePos;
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

    @Override
    public void beginStep(PlanStep step, int radius, long tick) {
        stop();
        this.searchRadius = radius;
        this.originAnchor = client.player != null ? client.player.blockPosition().immutable() : null;
        this.stepInitialItemCount = step.outputItem() == null ? 0 : world.inventoryCount(step.outputItem());
        this.excludedBlocks.clear();
        this.targetBlock = null;
        this.tablePos = null;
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
            case ENSURE_CRAFTING_TABLE -> tickEnsureCraftingTable(tick);
            case CRAFT_3X3 -> tickCraft3x3(step, tick);
        };
    }

    @Override
    public void pause() {
        try {
            if (nativeNav.isActive()) nativeNav.cancelHard("GOAL_PAUSED");
        } finally {
            stopBreaking();
        }
    }

    @Override
    public void stop() {
        try {
            pause();
        } finally {
            crafting.stop();
            targetBlock = null;
            craftBegun = false;
            pickupWaitUntil = 0;
        }
    }

    // ------------------------------------------------------------------ gather

    private StepTickResult tickGather(PlanStep step, long tick) {
        int gained = world.inventoryCount(step.outputItem()) - stepInitialItemCount;
        if (gained >= step.targetAmount()) {
            return StepTickResult.COMPLETED;
        }

        // 1. If a matching drop is nearby and we aren't actively breaking, collect it first.
        if (!breaking) {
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
                if (tick < pickupWaitUntil) return StepTickResult.RUNNING;
            }
        }

        // 2. Continue active navigation leg toward target block.
        if (nativeNav.isActive()) {
            return switch (nativeNav.tick(tick)) {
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
        if (targetBlock != null && (!isLoaded(targetBlock) || !matchesGatherBlock(targetBlock, step.gatherSource()))) {
            stopBreaking();
            targetBlock = null;
            pickupWaitUntil = tick + PICKUP_WAIT_TICKS;
            return StepTickResult.RUNNING;
        }
        if (targetBlock == null) {
            targetBlock = findNearestGatherBlock(step.gatherSource());
            if (targetBlock == null) {
                return StepTickResult.failed("NO_UNPROTECTED_BLOCK:" + step.outputItem());
            }
            lastBreakProgressTick = tick;
            lastBreakStage = -1;
        }

        // 4. Verify line-of-sight reach; if out of reach, delegate approach leg to Baritone.
        BlockHitResult hit = raycastBlock(targetBlock, client.player.getEyePosition(), 0.0);
        if (hit == null) {
            List<Point> goals = approachCellsFor(targetBlock);
            if (goals.isEmpty()) {
                excludedBlocks.add(targetBlock);
                targetBlock = null;
                return StepTickResult.RUNNING;
            }
            boolean started = nativeNav.startLeg("GOAL_APPROACH", goals,
                    cell -> raycastBlock(targetBlock, eyeAt(cell), 0.25) != null,
                    tick, C4SegmentedRoute.PLANNING_TIMEOUT);
            if (!started) {
                excludedBlocks.add(targetBlock);
                targetBlock = null;
            }
            return StepTickResult.RUNNING;
        }

        // 5. Select appropriate tool (respecting required pickaxe tier), face block, and mine.
        selectToolFor(step.gatherSource());
        lookAt(hit.getLocation());
        if (tick - lastBreakProgressTick >= CoreEngine.STUCK_TIMEOUT) {
            stopBreaking();
            excludedBlocks.add(targetBlock);
            targetBlock = null;
            return StepTickResult.RUNNING;
        }
        if (!breaking) {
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

    private StepTickResult tickEnsureCraftingTable(long tick) {
        BlockPos existing = findNearbyCraftingTable();
        if (existing != null) {
            tablePos = existing;
            if (knowledge != null) {
                knowledge.rememberCraftingTable(client.level.dimension().identifier().toString(), existing);
                knowledge.saveIfDirty();
            }
            return StepTickResult.COMPLETED;
        }
        if (world.inventoryCount(RecipeCatalog.CRAFTING_TABLE) < 1) {
            return StepTickResult.replan("NO_CRAFTING_TABLE_ITEM");
        }
        BlockPos placePos = findSafePlacementCell();
        if (placePos == null) {
            return StepTickResult.failed("NO_SAFE_TABLE_PLACEMENT_CELL");
        }
        if (crafting.placeCraftingTableAt(placePos)) {
            tablePos = placePos;
            if (knowledge != null) {
                knowledge.rememberCraftingTable(client.level.dimension().identifier().toString(), placePos);
                knowledge.saveIfDirty();
            }
            log.info("MCAICORE autonomy_placed_crafting_table pos={}", placePos.toShortString());
            return StepTickResult.COMPLETED;
        }
        if (++placeAttempts >= 20) {
            return StepTickResult.failed("CRAFTING_TABLE_PLACE_FAILED");
        }
        return StepTickResult.RUNNING;
    }

    private StepTickResult tickCraft3x3(PlanStep step, long tick) {
        if (tablePos == null || !isLoaded(tablePos) || !client.level.getBlockState(tablePos).is(Blocks.CRAFTING_TABLE)) {
            tablePos = findNearbyCraftingTable();
            if (tablePos == null) return StepTickResult.replan("CRAFTING_TABLE_NOT_FOUND");
        }
        double distSq = client.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(tablePos));
        double reach = Math.max(1.5, client.player.blockInteractionRange() - 0.5);
        if (!craftBegun && distSq > reach * reach) {
            if (nativeNav.isActive()) {
                var res = nativeNav.tick(tick);
                if (res == NativeBaritoneNavigator.Result.FAILED) {
                    if (knowledge != null) {
                        knowledge.forgetCraftingTable(client.level.dimension().identifier().toString(), tablePos);
                    }
                    tablePos = null;
                    return StepTickResult.replan("CRAFTING_TABLE_UNREACHABLE");
                }
                return StepTickResult.RUNNING;
            }
            List<Point> goals = standableNeighborsAround(toPoint(tablePos), 2).stream()
                    .filter(c -> eyeAt(c).distanceToSqr(Vec3.atCenterOf(tablePos)) <= reach * reach)
                    .toList();
            if (goals.isEmpty()) return StepTickResult.replan("NO_TABLE_APPROACH_CELL");
            if (!nativeNav.startLeg("GOAL_CRAFTING_TABLE", goals,
                    c -> eyeAt(c).distanceToSqr(Vec3.atCenterOf(tablePos)) <= reach * reach,
                    tick, C4SegmentedRoute.PLANNING_TIMEOUT)) {
                return StepTickResult.replan("TABLE_NAV_REJECTED");
            }
            return StepTickResult.RUNNING;
        }
        if (nativeNav.isActive()) nativeNav.cancelSafe("REACHED_TABLE");
        if (!craftBegun) {
            crafting.beginCraft(step.recipe(), step.targetAmount(), tablePos, tick);
            craftBegun = true;
        }
        return crafting.tickCraft(tick);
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
                        if (!isLoaded(cell) || !isLoaded(cell.below())) continue;
                        if (!client.level.getBlockState(cell).canBeReplaced()) continue;
                        BlockState floor = client.level.getBlockState(cell.below());
                        if (!floor.isFaceSturdy(client.level, cell.below(), Direction.UP)) continue;
                        if (protection.inspectHarvestTarget(cell, protect).protectedCell()) continue;
                        if (client.player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(cell))) continue;
                        return cell.immutable();
                    }
                }
            }
        }
        return null;
    }

    private BlockPos findNearestGatherBlock(ItemRecipe.GatherSource source) {
        if (client.player == null || client.level == null || source == null) return null;
        BlockPos origin = client.player.blockPosition();
        boolean protect = configSupplier.get().protectStructures();
        int r = Math.min(searchRadius, 32);
        BlockPos best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -6; dy <= 8; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (excludedBlocks.contains(p) || !isLoaded(p)) continue;
                    if (!matchesGatherBlock(p, source)) continue;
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
                        e -> e.isAlive() && !e.isRemoved() && itemId.equals(ClientCraftingExecutor.itemIdOf(e.getItem())))
                .stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(client.player)))
                .orElse(null);
    }

    private void selectToolFor(ItemRecipe.GatherSource source) {
        if (client.player == null || source == null) return;
        var inv = client.player.getInventory();
        String kind = source.preferredToolKind();
        if ("PICKAXE".equals(kind)) {
            int bestHotbar = -1;
            int bestRank = -1;
            var catalog = RecipeCatalog.standard();
            for (int s = 0; s < 9; s++) {
                ItemStack st = inv.getItem(s);
                if (!st.isEmpty() && st.is(ItemTags.PICKAXES)) {
                    int rank = catalog.pickaxeTierOf(ClientCraftingExecutor.itemIdOf(st)).rank();
                    if (rank > bestRank) {
                        bestRank = rank;
                        bestHotbar = s;
                    }
                }
            }
            if (bestHotbar >= 0 && bestRank >= source.requiredPickaxeTier().rank()) {
                inv.setSelectedSlot(bestHotbar);
                return;
            }
            // Swap best qualifying pickaxe from main inventory to hotbar.
            for (int s = 9; s < inv.getContainerSize(); s++) {
                ItemStack st = inv.getItem(s);
                if (!st.isEmpty() && st.is(ItemTags.PICKAXES)) {
                    String id = ClientCraftingExecutor.itemIdOf(st);
                    if (catalog.pickaxeTierOf(id).satisfies(source.requiredPickaxeTier())) {
                        crafting.selectOrSwapToHotbar(id, 0);
                        return;
                    }
                }
            }
        } else if ("AXE".equals(kind)) {
            for (int s = 0; s < 9; s++) {
                if (inv.getItem(s).is(ItemTags.AXES)) { inv.setSelectedSlot(s); return; }
            }
        } else if ("SHOVEL".equals(kind)) {
            for (int s = 0; s < 9; s++) {
                if (inv.getItem(s).is(ItemTags.SHOVELS)) { inv.setSelectedSlot(s); return; }
            }
        }
    }

    private List<Point> approachCellsFor(BlockPos target) {
        List<Point> cells = new ArrayList<>();
        Point origin = toPoint(client.player.blockPosition());
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Point cell = new Point(target.getX() + dx, target.getY() + dy, target.getZ() + dz);
                    if (!standable(cell)) continue;
                    if (raycastBlock(target, eyeAt(cell), 0.25) != null) {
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
            int bound = searchRadius + 8;
            return originAnchor.distSqr(pos) <= (double) bound * bound;
        }

        @Override
        public boolean isProtected(BlockPos pos) {
            return protection.isProtectedForTravel(pos);
        }
    }
}
