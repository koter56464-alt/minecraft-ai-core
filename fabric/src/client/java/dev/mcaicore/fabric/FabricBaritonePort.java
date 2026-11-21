package dev.mcaicore.fabric;

import baritone.api.IBaritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.path.IPathExecutor;
import dev.mcaicore.BaritonePort;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.TaskOutcome;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-thread adapter. The domain owns task lifetime and all terminal decisions. */
final class FabricBaritonePort implements BaritonePort {
    private static final Logger LOG = LoggerFactory.getLogger("MinecraftAICore");
    record Failure(TaskOutcome outcome, String reason) { }
    record Sample(CoreEngine.ProgressSample progress, CoreEngine.DropObservation drops, Failure failure) { }
    private record RadiusExit(String source, BlockPos position, BlockPos pathEnd) { }

    private final Minecraft client;
    private final IBaritone baritone;
    private Block target;
    private BlockPos origin;
    private BlockPos attackedBlock;
    private int radius;
    private int brokenTargetBlocks;
    private boolean issued;
    private BlockPos rejectedAttack;
    private Goal retiredGoal;
    private IPathExecutor checkedPath;
    private IPathExecutor checkedNext;

    FabricBaritonePort(Minecraft client, IBaritone baritone) {
        this.client = client;
        this.baritone = baritone;
    }

    void startReturn(BlockPos home) {
        retiredGoal = null;
        issued = true;
        baritone.getCustomGoalProcess().setGoalAndPath(new GoalBlock(home));
    }

    CoreEngine.ProgressSample returnProgress() {
        var player = client.player;
        return new CoreEngine.ProgressSample(baritone.getPathingBehavior().isPathing(),
                player.getX(), player.getY(), player.getZ(), 0, null, 0, false);
    }

    @Override public void startMine(String targetBlockId, int maxRadius) {
        retiredGoal = null;
        target = FabricBlockValidationPort.findBlock(targetBlockId);
        origin = client.player.blockPosition().immutable();
        radius = maxRadius;
        brokenTargetBlocks = 0;
        attackedBlock = null;
        rejectedAttack = null;
        checkedPath = null;
        checkedNext = null;
        issued = true;
        // Baritone's quantity overload counts inventory items, not broken blocks.
        // C3 stops the unbounded quantity run using its block-break observations.
        baritone.getMineProcess().mine(0, target);
    }

    @Override public void cancelBaritoneRoute() {
        var pathing = baritone.getPathingBehavior();
        var ownedGoal = issued ? pathing.getGoal() : null;
        issued = false;
        try {
            baritone.getMineProcess().cancel();
            baritone.getCustomGoalProcess().onLostControl();
            if (!pathing.cancelEverything()) pathing.forceCancel();
            if (ownedGoal != null && ownedGoal == pathing.getGoal()) retiredGoal = ownedGoal;
        } finally {
            baritone.getInputOverrideHandler().clearAllKeys();
        }
        LOG.info("MCAICORE route_cancelled reason=c3_task_route baritone={} mining={}",
                status(false), baritone.getMineProcess().isActive());
    }

    @Override public boolean isExternalBusy() {
        var pathing = baritone.getPathingBehavior();
        var goal = pathing.getGoal();
        // A completed cancellation can leave the old goal object visible.
        // Never suppress a live path, pending calculation, or active process.
        if (goal != retiredGoal) retiredGoal = null;
        return baritone.getMineProcess().isActive() || baritone.getCustomGoalProcess().isActive()
                || pathing.isPathing() || pathing.getInProgress().isPresent()
                || (goal != null && goal != retiredGoal);
    }

    void afterBlockBreak(ClientLevel level, LocalPlayer player, BlockPos pos, BlockState oldState) {
        if (issued && level == client.level && player == client.player
                && baritone.getMineProcess().isActive() && insideRadius(pos) && oldState.is(target)) {
            brokenTargetBlocks++;
        }
    }

    boolean blocksAttack(BlockPos pos, StatusSnapshot task, int breakLimit) {
        if (!issued || task.activeTaskId() == null || task.targetBlockId() == null) return false;
        if (!insideRadius(pos)) {
            if (rejectedAttack == null) rejectedAttack = pos.immutable();
            return true;
        }
        if (brokenTargetBlocks >= breakLimit) return true;
        if (client.level.getBlockState(pos).is(target)) attackedBlock = pos.immutable();
        return false;
    }

    StatusSnapshot.BaritoneStatus status(boolean guardIssued) {
        var pathing = baritone.getPathingBehavior();
        return new StatusSnapshot.BaritoneStatus(baritone.getMineProcess().isActive()
                || baritone.getCustomGoalProcess().isActive()
                || (pathing.getGoal() != null && (pathing.isPathing() || pathing.getInProgress().isPresent())),
                pathing.isPathing(), issued || guardIssued);
    }

    Sample sample(StatusSnapshot task, String targetItem, int count, boolean pendingReceipt, int breakLimit,
                  boolean c4Mining) {
        var player = client.player;
        var pathing = baritone.getPathingBehavior();
        var cursor = client.hitResult instanceof BlockHitResult hit ? hit.getBlockPos() : null;
        var mining = client.gameMode != null && client.gameMode.isDestroying();
        var path = pathing.getCurrent();
        var next = pathing.getNext();
        int stage = mining ? client.gameMode.getDestroyStage() : 0;
        var progress = new CoreEngine.ProgressSample(pathing.isPathing() || mining, player.getX(), player.getY(),
                player.getZ(), stage, attackedBlock == null ? null : attackedBlock.toShortString(), count, false);
        var id = Identifier.tryParse(targetItem);
        var item = id == null ? Items.AIR : BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
        var drops = new CoreEngine.DropObservation(brokenTargetBlocks, count,
                pendingReceipt || item == Items.AIR || !loaded(player.blockPosition())
                        || !client.level.getEntitiesOfClass(ItemEntity.class,
                                player.getBoundingBox().inflate(1, 0.5, 1),
                                entity -> entity.isAlive() && entity.getItem().is(item)).isEmpty());
        Failure failure = null;
        if (task.status() != CoreEngine.Status.FINALIZING_DROPS && brokenTargetBlocks < breakLimit) {
            RadiusExit exit;
            if (!loaded(player.blockPosition()) || (mining && cursor != null && !loaded(cursor))
                    || nextStepUnloaded(path)) {
                failure = new Failure(TaskOutcome.CHUNK_UNLOADED, "PLAYER_OR_TARGET_CHUNK_UNLOADED");
            } else if ((exit = radiusExit(player.blockPosition(), mining ? cursor : null, path, next)) != null) {
                failure = new Failure(TaskOutcome.PATH_FAILED, "MAX_RADIUS_EXCEEDED");
                if (c4Mining) {
                    LOG.info("MCAICORE C4 mining_envelope task={} epoch={} source={} origin={} player={} "
                                    + "radius={} firstOutside={} pathEnd={} distanceSquared={} broken={}",
                            task.activeTaskId(), task.controlEpoch(), exit.source(), origin.toShortString(),
                            player.blockPosition().toShortString(), radius, exit.position().toShortString(),
                            exit.pathEnd() == null ? "-" : exit.pathEnd().toShortString(),
                            origin.distSqr(exit.position()), brokenTargetBlocks);
                }
            } else if (item != Items.AIR && player.getInventory().getFreeSlot() < 0
                    && player.getInventory().getSlotWithRemainingSpace(new ItemStack(item)) < 0) {
                failure = new Failure(TaskOutcome.INVENTORY_FULL, "NO_SPACE_FOR_TARGET_ITEM");
            } else if (issued && !baritone.getMineProcess().isActive()) {
                failure = new Failure(TaskOutcome.PATH_FAILED, "MINE_PROCESS_ENDED_BEFORE_TARGET");
            }
        }
        checkedPath = path;
        checkedNext = next;
        return new Sample(progress, drops, failure);
    }

    private RadiusExit radiusExit(BlockPos player, BlockPos cursor, IPathExecutor path, IPathExecutor next) {
        if (rejectedAttack != null) return new RadiusExit("ATTACK", rejectedAttack, null);
        if (!insideRadius(player)) return new RadiusExit("PLAYER", player, null);
        if (cursor != null && !insideRadius(cursor)) return new RadiusExit("CURSOR", cursor, null);
        RadiusExit current = pathRadiusExit("CURRENT_PATH", path, checkedPath);
        return current == null ? pathRadiusExit("NEXT_PATH", next, checkedNext) : current;
    }

    private RadiusExit pathRadiusExit(String source, IPathExecutor candidate, IPathExecutor checked) {
        if (candidate == null || candidate == checked) return null;
        var path = candidate.getPath();
        return path.positions().stream().filter(pos -> !insideRadius(pos)).findFirst()
                .map(pos -> new RadiusExit(source, pos, path.getDest())).orElse(null);
    }

    private boolean nextStepUnloaded(IPathExecutor path) {
        if (path == null) return false;
        var positions = path.getPath().positions();
        int next = path.getPosition() + 1;
        return next >= 0 && next < positions.size() && !loaded(positions.get(next));
    }

    private boolean insideRadius(BlockPos pos) {
        return origin != null && origin.distSqr(pos) <= (double) radius * radius;
    }

    private boolean loaded(BlockPos pos) {
        return client.level.hasChunk(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ()));
    }
}
