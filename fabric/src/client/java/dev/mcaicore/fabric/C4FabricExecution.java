package dev.mcaicore.fabric;

import baritone.api.IBaritone;
import baritone.api.utils.input.Input;
import dev.mcaicore.C4OakMission;
import dev.mcaicore.C4HomeArrival;
import dev.mcaicore.C4OakMission.Home;
import dev.mcaicore.C4OakMission.Phase;
import dev.mcaicore.C4OakMission.Step;
import dev.mcaicore.C4SegmentedRoute;
import dev.mcaicore.C4SegmentedRoute.Point;
import dev.mcaicore.C4TreeSearch;
import dev.mcaicore.C4TreeSearch.Tree;
import dev.mcaicore.C4WalkSearch;
import dev.mcaicore.CoreEngine;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/** C4-only actuator on the client tick. All callers hold the existing ControlManager lock. */
final class C4FabricExecution implements C4OakMission.Game {
    private static final C4SegmentedRoute.Policy SEGMENTS = new C4SegmentedRoute.Policy(
            C4SegmentedRoute.MAX_LENGTH, C4SegmentedRoute.MAX_COUNT, C4SegmentedRoute.MAX_REPLANS);
    private static final int PICKUP_WAIT_TICKS = 20;
    private static final double STEP_CENTER_TOLERANCE = .28;

    private final Minecraft client;
    private final IBaritone baritone;
    private final FabricWorldPort world;
    private final Runnable accepted;
    private final Logger log;
    private final LongSupplier clientTick;
    private long scanFirstClientTick;
    private final Map<Point, Long> excluded = new HashMap<>();
    private int rejectedExcluded, rejectedNoLiveOak, discardedAfterSelection;
    private final Set<Point> remaining = new HashSet<>();

    private Home home;
    private Point homeBlock;
    private int radius, initialInventory, candidateIndex, replans, pickupProof, breakProof;
    private long selectionStarted, pickupUntil, lastBreakProgress;
    private int breakStage;
    private boolean moving, breaking, sawTree, returnStanding;
    private C4TreeSearch search;
    private List<Tree> candidates;
    private Tree fixed;
    private Point attacked, pickup;
    private Route route;
    private C4HomeArrival arrival;

    C4FabricExecution(Minecraft client, IBaritone baritone, FabricWorldPort world, Runnable accepted,
                      Logger log, LongSupplier clientTick) {
        this.client = client;
        this.baritone = baritone;
        this.world = world;
        this.accepted = accepted;
        this.log = log;
        this.clientTick = clientTick;
    }

    @Override public Home safeHome() {
        return checkHome().home();
    }

    @Override public C4OakMission.HomeCheck checkHome() {
        var player = client.player;
        var failure = world.checkSafeAnchor(player == null ? null : player.blockPosition());
        return new C4OakMission.HomeCheck(failure == null ? position() : null, failure);
    }

    @Override public void begin(Home home, int radius, long tick) {
        this.home = home;
        homeBlock = current();
        this.radius = radius;
        initialInventory = world.inventoryCount(C4OakMission.OAK);
        candidateIndex = replans = settleWait = 0;
        rejectedExcluded = rejectedNoLiveOak = discardedAfterSelection = 0;
        arrival = new C4HomeArrival();
        search = null;
        candidates = null;
        fixed = null;
        route = null;
        remaining.clear();
        pickup = attacked = null;
        sawTree = returnStanding = false;
        excluded.values().removeIf(until -> until <= tick);
        log.info("MCAICORE C4 start home={} radius={} inventory={}", home, radius, initialInventory);
    }

    @Override public void miningAccepted() { accepted.run(); }

    @Override public Step tick(Phase phase, long tick, int confirmed) {
        if (!home.dimension().equals(position().dimension())) return failure("HOME_RETURN_FAILED");
        return switch (phase) {
            case SELECTING_TARGET -> select(tick);
            case ROUTE -> routeToTree(tick);
            case MINING -> mine(tick, confirmed);
            case RETURNING_HOME -> returnHome(tick, confirmed);
            default -> throw new IllegalStateException("No game step for " + phase);
        };
    }

    private Step select(long tick) {
        if (search == null) {
            search = new C4TreeSearch(home.x(), home.y(), home.z(), radius, this::scanBlock);
            selectionStarted = tick;
            scanFirstClientTick = clientTick.getAsLong();
        }
        if (candidates == null) {
            if (tick - selectionStarted >= C4TreeSearch.TIMEOUT) {
                logScan(false);
                return failure("TARGET_SELECTION_TIMEOUT");
            }
            if (!search.tick()) return phase(Phase.SELECTING_TARGET);
            candidates = search.trees();
            logScan(true);
            if (candidates.isEmpty()) {
                logEmptyScan();
                return failure(search.skipped() > 0 || search.loaded() == 0 ? "NO_LOADED_TARGET" : "NO_TARGET_IN_RADIUS");
            }
        }
        while (candidateIndex < candidates.size()) {
            Tree tree = candidates.get(candidateIndex++);
            sawTree = true;
            if (excluded.getOrDefault(tree.anchor(), 0L) > tick) {
                rejectedExcluded++;
                continue;
            }
            if (!tree.logs().stream().anyMatch(this::oak)) {
                rejectedNoLiveOak++;
                continue;
            }
            fixed = tree;
            remaining.clear();
            remaining.addAll(tree.logs());
            attacked = pickup = null;
            route = new Route("TREE_APPROACH", this::approach);
            log.info("MCAICORE C4 target anchor={} logs={}", fixed.anchor(), fixed.logs());
            logSelection("SELECTED");
            return phase(Phase.ROUTE);
        }
        logSelection("EXHAUSTED");
        return failure(sawTree ? "TARGET_UNREACHABLE" : "NO_TARGET_IN_RADIUS");
    }

    private void logScan(boolean complete) {
        var counts = search.scanCounts();
        log.info("MCAICORE C4 scan radius={} loaded={} skippedUnloaded={} candidates={} complete={} home={} "
                        + "oakLogs={} logComponents={} rejectedTooSmall={} rejectedTooLarge={} rejectedNoLeaves={}",
                radius, search.loaded(), search.skipped(), counts.acceptedTrees(), complete, home,
                counts.oakLogs(), counts.logComponents(), counts.rejectedTooSmall(), counts.rejectedTooLarge(),
                counts.rejectedNoLeaves());
    }

    private void logEmptyScan() {
        var counts = search.scanCounts();
        var details = search.scanDetails();
        String reason = counts.oakLogs() == 0
                ? (search.skipped() > 0 ? "NO_OAK_LOGS_IN_LOADED_SAMPLE" : "NO_OAK_LOGS")
                : "FILTER_REJECTED_ALL";
        log.info("MCAICORE C4 scan_empty candidates=0 reason={} firstClientTick={} clientTick={} home={} radius={} "
                        + "shape=SPHERE probeMin={} probeMax={} loaded={} skippedUnloaded={} oakLogs={} leafBlocks={} "
                        + "logComponents={} rejectedTooSmall={} rejectedTooLarge={} rejectedNoLeaves={} "
                        + "oakSamples={} leafSamples={} componentSamples={} truncated={}",
                reason, scanFirstClientTick, clientTick.getAsLong(), home, radius, details.min(), details.max(),
                search.loaded(), search.skipped(), counts.oakLogs(), details.leafBlocks(), counts.logComponents(),
                counts.rejectedTooSmall(), counts.rejectedTooLarge(), counts.rejectedNoLeaves(),
                details.oakSamples(), details.leafSamples(), details.componentSamples(), details.truncated());
    }

    private void logSelection(String result) {
        log.info("MCAICORE C4 selection result={} rejectedExcluded={} rejectedNoLiveOak={} discardedAfterSelection={}",
                result, rejectedExcluded, rejectedNoLiveOak, discardedAfterSelection);
    }

    private Step routeToTree(long tick) {
        return switch (route.tick(tick)) {
            case MOVING -> phase(Phase.ROUTE);
            case REACHED -> {
                route = null;
                yield phase(Phase.MINING);
            }
            case FAILED -> nextTree(tick);
        };
    }

    private Step nextTree(long tick) {
        stop();
        excluded.put(fixed.anchor(), tick + C4TreeSearch.EXCLUSION_TICKS);
        discardedAfterSelection++;
        logSelection("DISCARDED");
        log.info("MCAICORE C4 target_excluded anchor={} until={} reason=TARGET_UNREACHABLE",
                fixed.anchor(), tick + C4TreeSearch.EXCLUSION_TICKS);
        fixed = null;
        route = null;
        attacked = pickup = null;
        if (!reserveReplan()) return failure("TARGET_UNREACHABLE");
        return phase(Phase.SELECTING_TARGET);
    }

    private Step mine(long tick, int confirmed) {
        if (confirmed >= C4OakMission.REQUIRED && inventoryReady()) {
            stop();
            route = null;
            log.info("MCAICORE C4 mining_quota confirmed={} inventory={}", confirmed, world.inventoryCount(C4OakMission.OAK));
            return phase(Phase.RETURNING_HOME);
        }
        if (route != null) {
            switch (route.tick(tick)) {
                case MOVING -> { return phase(Phase.MINING); }
                case FAILED -> { return nextTree(tick); }
                case REACHED -> {
                    route = null;
                    if (pickup != null) pickupUntil = tick + PICKUP_WAIT_TICKS;
                    return phase(Phase.MINING);
                }
            }
        }
        if (pickup != null) {
            if (tick < pickupUntil && confirmed <= pickupProof) return phase(Phase.MINING);
            pickup = null;
        }
        if (attacked != null && !loaded(attacked)) return nextTree(tick);
        if (attacked != null && !oak(attacked)) {
            Point removed = attacked;
            stopBreaking();
            remaining.remove(removed);
            attacked = null;
            pickupProof = breakProof;
            pickupUntil = tick + PICKUP_WAIT_TICKS;
            for (int dy = 0; dy >= -3; dy--) {
                Point feet = removed.offset(0, dy, 0);
                if (standable(feet)) {
                    pickup = feet;
                    if (confirmed <= pickupProof && !current().equals(feet)) {
                        route = new Route("PICKUP", feet::equals);
                    }
                    break;
                }
            }
            if (pickup == null) pickup = current();
            return phase(Phase.MINING);
        }
        if (attacked == null) {
            for (Point p : fixed.logs()) {
                if (remaining.contains(p) && oak(p) && hit(p, client.player.getEyePosition()) != null) {
                    attacked = p;
                    breakProof = confirmed;
                    lastBreakProgress = tick;
                    breakStage = -1;
                    break;
                }
            }
            if (attacked == null) {
                remaining.removeIf(p -> loaded(p) && !oak(p));
                if (remaining.isEmpty()) return nextTree(tick);
                route = new Route("FIXED_TREE_APPROACH", this::approach);
                return phase(Phase.MINING);
            }
        }
        var hit = hit(attacked, client.player.getEyePosition());
        if (hit == null) {
            log.info("MCAICORE C4 fixed_break_reposition anchor={} block={} position={}",
                    fixed.anchor(), attacked, position());
            stopBreaking();
            attacked = null;
            return reserveReplan() ? phase(Phase.MINING) : nextTree(tick);
        }
        if (tick - lastBreakProgress >= CoreEngine.STUCK_TIMEOUT) return nextTree(tick);
        selectAxe();
        if (!breaking) {
            log.info("MCAICORE C4 fixed_break anchor={} block={}", fixed.anchor(), attacked);
            breaking = true;
            client.gameMode.startDestroyBlock(pos(attacked), hit.getDirection());
        } else {
            client.gameMode.continueDestroyBlock(pos(attacked), hit.getDirection());
        }
        int progress = client.gameMode.getDestroyStage();
        if (progress > breakStage) {
            breakStage = progress;
            lastBreakProgress = tick;
        }
        return phase(Phase.MINING);
    }

    private Step returnHome(long tick, int confirmed) {
        if (!inventoryReady() || confirmed < C4OakMission.REQUIRED) return homeFailure("INVENTORY");
        if (returnStanding || home.contains(position())) {
            returnStanding = true;
            stopMovement();
            var paths = baritone.getPathingBehavior();
            boolean quiet = !paths.isPathing() && paths.getInProgress().isEmpty()
                    && !baritone.getCustomGoalProcess().isActive() && !baritone.getMineProcess().isActive()
                    && !breaking && !client.gameMode.isDestroying();
            boolean within = home.contains(position());
            if (!within || !world.isSafeAnchor(pos(homeBlock))) return homeFailure(within ? "UNSAFE_HOME" : "OUTSIDE_TOLERANCE");
            if (!quiet && ++settleWait >= C4SegmentedRoute.PLANNING_TIMEOUT) return homeFailure("NOT_QUIET");
            if (arrival.observe(true, !quiet)) {
                log.info("MCAICORE C4 home_arrival exactHome={} position={} stableTicks={} quiet={} confirmed={}",
                        home, position(), arrival.stableTicks(), quiet, confirmed);
                return phase(Phase.SUCCEEDED, "CONFIRMED_AND_HOME");
            }
            return phase(Phase.RETURNING_HOME);
        }
        if (route == null) route = new Route("HOME", homeBlock::equals);
        var result = route.tick(tick);
        if (result == RouteResult.FAILED) return homeFailure("ROUTE_UNREACHABLE");
        if (result == RouteResult.REACHED) returnStanding = true;
        return phase(Phase.RETURNING_HOME);
    }

    private int settleWait;
    private Step homeFailure(String cause) {
        var observed = position();
        log.info("MCAICORE C4 home_failed cause={} exactHome={} position={} withinTolerance={} stableTicks={}",
                cause, home, observed, home.contains(observed), arrival.stableTicks());
        return failure("HOME_RETURN_FAILED");
    }
    private boolean inventoryReady() {
        return world.inventoryCount(C4OakMission.OAK) - initialInventory >= C4OakMission.REQUIRED;
    }

    private boolean reserveReplan() {
        if (replans >= C4SegmentedRoute.TASK_MAX_REPLANS) return false;
        replans++;
        return true;
    }

    private boolean approach(Point feet) {
        if (!standable(feet)) return false;
        var eye = new Vec3(feet.x() + .5, feet.y() + client.player.getEyeHeight(), feet.z() + .5);
        return fixed.logs().stream().anyMatch(p -> remaining.contains(p) && oak(p) && hit(p, eye) != null);
    }

    private BlockHitResult hit(Point p, Vec3 eye) {
        if (!loaded(p)) return null;
        Vec3 center = Vec3.atCenterOf(pos(p));
        double reach = client.player.blockInteractionRange();
        if (eye.distanceToSqr(center) > reach * reach) return null;
        var hit = client.level.clip(new ClipContext(eye, center, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos(p)) ? hit : null;
    }

    private void selectAxe() {
        var inventory = client.player.getInventory();
        if (client.player.getMainHandItem().is(ItemTags.AXES)) return;
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).is(ItemTags.AXES)) {
                inventory.setSelectedSlot(slot);
                return;
            }
        }
    }

    boolean keepingBreak() { return breaking; }

    @Override public void stop() {
        stopMovement();
        stopBreaking();
    }

    private void stopBreaking() {
        if (!breaking) return;
        breaking = false;
        if (client.gameMode != null) client.gameMode.stopDestroyBlock();
    }

    private void stopMovement() {
        if (!moving) return;
        moving = false;
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, false);
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, false);
    }

    private C4TreeSearch.Block scanBlock(Point point, BiConsumer<Point, String> leafIdentity) {
        if (!loaded(point)) return C4TreeSearch.Block.UNLOADED;
        var b = client.level.getBlockState(pos(point));
        if (b.is(Blocks.OAK_LOG)) return C4TreeSearch.Block.LOG;
        if (!b.is(BlockTags.LEAVES)) return C4TreeSearch.Block.OTHER;
        if (leafIdentity != null) {
            leafIdentity.accept(point, BuiltInRegistries.BLOCK.getKey(b.getBlock()).toString());
        }
        return C4TreeSearch.Block.LEAF;
    }

    private boolean oak(Point p) { return loaded(p) && client.level.getBlockState(pos(p)).is(Blocks.OAK_LOG); }

    private boolean loaded(Point p) {
        // ClientLevel.hasChunk is unconditional in 26.3. The cache tests actual residency without loading.
        return client.level.getChunkSource().hasChunk(
                SectionPos.blockToSectionCoord(p.x()), SectionPos.blockToSectionCoord(p.z()));
    }

    private boolean clear(Point p) {
        if (!loaded(p)) return false;
        var block = pos(p);
        var state = client.level.getBlockState(block);
        return state.getFluidState().isEmpty() && state.getCollisionShape(client.level, block).isEmpty()
                && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE) && !state.is(Blocks.POWDER_SNOW)
                && !state.is(Blocks.SWEET_BERRY_BUSH) && !state.is(Blocks.WITHER_ROSE);
    }

    private boolean standable(Point p) {
        if (!clear(p) || !clear(p.offset(0, 1, 0))) return false;
        var floor = pos(p).below();
        var block = client.level.getBlockState(floor);
        return block.isFaceSturdy(client.level, floor, Direction.UP)
                && block.getFluidState().isEmpty() && !block.is(Blocks.MAGMA_BLOCK);
    }

    private boolean edge(Point from, Point to) {
        int dy = to.y() - from.y();
        return Math.abs(to.x() - from.x()) + Math.abs(to.z() - from.z()) == 1 && Math.abs(dy) <= 1
                && standable(from) && standable(to)
                && (dy <= 0 || clear(from.offset(0, 2, 0)))
                && (dy >= 0 || clear(to.offset(0, 2, 0)));
    }

    private Point current() {
        var p = client.player.blockPosition();
        return new Point(p.getX(), p.getY(), p.getZ());
    }

    private Home position() {
        return new Home(client.level.dimension().identifier().toString(),
                client.player.getX(), client.player.getY(), client.player.getZ());
    }

    private static BlockPos pos(Point p) { return new BlockPos(p.x(), p.y(), p.z()); }
    private static Step phase(Phase phase) { return phase(phase, null); }
    private static Step phase(Phase phase, String reason) { return new Step(phase, reason); }
    private static Step failure(String reason) { return phase(Phase.FAILED, reason); }

    private enum RouteResult { MOVING, REACHED, FAILED }

    private final class Route {
        private final String purpose;
        private final Predicate<Point> target;
        private C4WalkSearch finder;
        private C4SegmentedRoute coordinator;
        private C4SegmentedRoute.Leg leg;
        private Point destination;
        private Point searchOrigin;
        private List<Point> steps;
        private int next, index, stuckRecoveries;
        private double best;
        private long plannedAt = -1;
        private long progressAt;

        Route(String purpose, Predicate<Point> target) {
            this.purpose = purpose;
            this.target = target;
        }

        RouteResult tick(long tick) {
            if (leg == null) return plan(tick);
            Point from = steps.get(next - 1);
            Point goal = steps.get(next);
            if (!edge(from, goal)) return recover(tick,
                    loaded(from) && loaded(goal) ? C4SegmentedRoute.Outcome.PATH_FAILED
                            : C4SegmentedRoute.Outcome.CHUNK_UNAVAILABLE);
            var player = client.player;
            double dx = goal.x() + .5 - player.getX(), dz = goal.z() + .5 - player.getZ();
            double dy = goal.y() - player.getY();
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (Math.hypot(dx, dz) <= STEP_CENTER_TOLERANCE && Math.abs(dy) <= .18 && player.onGround()) {
                if (++next < steps.size()) {
                    stopMovement();
                    best = Double.POSITIVE_INFINITY;
                    progressAt = tick;
                    return RouteResult.MOVING;
                }
                stopMovement();
                if (distance > C4SegmentedRoute.ENDPOINT_TOLERANCE || Math.abs(dy) > C4SegmentedRoute.MAX_DY
                        || !coordinator.terminal(leg, C4SegmentedRoute.Outcome.REACHED, current())) {
                    return recover(tick, C4SegmentedRoute.Outcome.PATH_FAILED);
                }
                log.info("MCAICORE C4 segment_reached purpose={} index={} waypoint={} distance={} dy={}",
                        purpose, index, leg.waypoint(), distance, dy);
                leg = null;
                stuckRecoveries = 0;
                plannedAt = -1;
                return switch (coordinator.status()) {
                    case ROUTE_COMPLETE -> RouteResult.REACHED;
                    case NEED_PATH -> RouteResult.MOVING;
                    default -> RouteResult.FAILED;
                };
            }
            if (distance + .04 < best) {
                best = distance;
                progressAt = tick;
            }
            if (tick - progressAt >= CoreEngine.STUCK_TIMEOUT) return recover(tick, C4SegmentedRoute.Outcome.STALLED);
            if (Math.hypot(dx, dz) > .12) player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            var input = baritone.getInputOverrideHandler();
            moving = true;
            input.setInputForceState(Input.MOVE_FORWARD, Math.hypot(dx, dz) > .15);
            input.setInputForceState(Input.JUMP, goal.y() > from.y() && dy > .2 && player.onGround());
            return RouteResult.MOVING;
        }

        private RouteResult plan(long tick) {
            stopMovement();
            if (plannedAt < 0) plannedAt = tick;
            if (tick - plannedAt >= C4SegmentedRoute.PLANNING_TIMEOUT) return RouteResult.FAILED;
            if (!client.player.onGround()) return RouteResult.MOVING;
            if (finder == null || !searchOrigin.equals(current())) {
                searchOrigin = current();
                finder = new C4WalkSearch(searchOrigin);
            }
            if (!finder.tick(destination == null ? target : destination::equals, C4FabricExecution.this::edge)) {
                return RouteResult.MOVING;
            }
            var path = finder.path();
            finder = null;
            if (path.isEmpty() || !path.getFirst().equals(current())) {
                log.info("MCAICORE C4 route_unreachable purpose={} from={}", purpose, current());
                return RouteResult.FAILED;
            }
            if (path.size() == 1) return RouteResult.REACHED;
            if (coordinator == null) {
                destination = path.getLast();
                coordinator = new C4SegmentedRoute(path.getFirst(), destination, SEGMENTS);
            }
            leg = coordinator.next(path, C4FabricExecution.this::standable);
            if (leg == null) return RouteResult.FAILED;
            steps = path.subList(0, path.indexOf(leg.waypoint()) + 1);
            for (int i = 1; i < steps.size(); i++) {
                if (!edge(steps.get(i - 1), steps.get(i))) return recover(tick, C4SegmentedRoute.Outcome.PATH_FAILED);
            }
            next = 1;
            best = Double.POSITIVE_INFINITY;
            progressAt = tick;
            index++;
            log.info("MCAICORE C4 segment_validated purpose={} index={} origin={} waypoint={} edges={}",
                    purpose, index, leg.from(), leg.waypoint(), steps.size() - 1);
            return RouteResult.MOVING;
        }

        private RouteResult recover(long tick, C4SegmentedRoute.Outcome why) {
            stopMovement();
            if (why == C4SegmentedRoute.Outcome.STALLED
                    && stuckRecoveries++ >= C4SegmentedRoute.STUCK_MAX_RECOVERY_ATTEMPTS) return RouteResult.FAILED;
            if (!reserveReplan() || !coordinator.terminal(leg, why, current())
                    || coordinator.status() != C4SegmentedRoute.Status.NEED_PATH) return RouteResult.FAILED;
            log.info("MCAICORE C4 segment_recovery purpose={} reason={} origin={} tick={} taskReplans={}",
                    purpose, why, current(), tick, replans);
            leg = null;
            plannedAt = -1;
            return RouteResult.MOVING;
        }
    }
}
