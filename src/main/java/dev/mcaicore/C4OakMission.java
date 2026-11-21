package dev.mcaicore;

import java.util.Objects;
import java.util.UUID;

/** One explicitly requested, session-scoped prototype mission. Called under ControlManager's lock. */
public final class C4OakMission {
    public static final String OAK = "minecraft:oak_log";
    private static final int REQUIRED = 16;
    private static final int MAX_PLANS = 3;
    private static final int PLAN_TIMEOUT = 300;
    private static final int LEG_TIMEOUT = 1800;
    private static final int PICKUP_BREAK_HEADROOM = 8;

    public enum Phase { IDLE, PLANNING, MINING, RETURNING, SUCCEEDED, FAILED, CANCELLED }
    public enum Plan { NEAR, WIDE, ABORT }

    public record Home(int x, int y, int z) {
        public boolean contains(double px, double py, double pz) {
            double dx = px - (x + 0.5), dy = py - y, dz = pz - (z + 0.5);
            return dx * dx + dy * dy + dz * dz <= 9;
        }
    }

    public record State(Phase phase, Home home, int confirmed, int planNumber, String ticket, String reason) { }

    public interface Game {
        Home captureSafeHome();
        int oakCount();
        boolean homeIsSafe(Home home);
        boolean atHome(Home home);
        void miningAccepted();
        void startReturn(Home home);
    }

    private final CoreEngine engine;
    private final Game game;
    private Phase phase = Phase.IDLE;
    private String session;
    private long epoch;
    private long deadline;
    private long renewAt;
    private int initialOak;
    private int confirmed;
    private int planNumber;
    private String ticket;
    private String reason;
    private String leg;
    private Home home;
    private boolean externalPlanner;

    public C4OakMission(CoreEngine engine, Game game) {
        this.engine = Objects.requireNonNull(engine);
        this.game = Objects.requireNonNull(game);
    }

    public State state() {
        return new State(phase, home, confirmed, planNumber, ticket, reason);
    }

    public boolean active() {
        return phase == Phase.PLANNING || phase == Phase.MINING || phase == Phase.RETURNING;
    }

    public int miningBreakLimit(StatusSnapshot task) {
        if (ownsMining(task)) {
            return task.targetCount() + PICKUP_BREAK_HEADROOM;
        }
        return task.targetCount();
    }

    public boolean ownsMining(StatusSnapshot task) {
        return phase == Phase.MINING && leg.equals(task.activeTaskId()) && epoch == task.controlEpoch();
    }

    /** Keep MineProcess collecting while there is bounded headroom and proof is still missing. */
    public CoreEngine.DropObservation miningObservation(StatusSnapshot task, CoreEngine.DropObservation drops) {
        if (drops.brokenTargetBlocks() >= task.targetCount() && drops.brokenTargetBlocks() < miningBreakLimit(task)
                && engine.report().confirmedTargetCount() < task.targetCount()) {
            return new CoreEngine.DropObservation(task.targetCount() - 1, drops.targetInventoryCount(),
                    drops.relevantDropsNearby());
        }
        return drops;
    }

    public boolean start(String requestedSession, long requestedEpoch, boolean externalPlanner) {
        if (active()) return false;
        var snapshot = engine.statusSnapshot();
        if (!Objects.equals(requestedSession, snapshot.sessionId()) || requestedEpoch != snapshot.controlEpoch()
                || !ready(snapshot) || snapshot.owner() != ControlOwner.NONE
                || (snapshot.status() != CoreEngine.Status.IDLE
                    && snapshot.status() != CoreEngine.Status.AWAITING_EXPLICIT_COMMAND)) return false;
        Home candidate = game.captureSafeHome();
        if (candidate == null) return false;
        home = candidate;
        initialOak = game.oakCount();
        confirmed = 0;
        planNumber = 0;
        session = requestedSession;
        epoch = requestedEpoch;
        this.externalPlanner = externalPlanner;
        requestPlan(snapshot.activeWorldTick(), "INITIAL");
        return true;
    }

    private void requestPlan(long now, String reason) {
        phase = Phase.PLANNING;
        this.reason = reason;
        leg = null;
        planNumber++;
        ticket = UUID.randomUUID().toString();
        deadline = now + PLAN_TIMEOUT;
    }

    public void cancel(String reason) {
        if (active()) finish(Phase.CANCELLED, reason);
    }

    public void tick(String replyTicket, Plan reply) {
        if (!active()) return;
        var snapshot = engine.statusSnapshot();
        if (!Objects.equals(session, snapshot.sessionId()) || !snapshot.inWorld()
                || snapshot.owner() == ControlOwner.HUMAN || snapshot.owner() == ControlOwner.GUARD
                || snapshot.threatPresent() || snapshot.manualMovementActive()) {
            if (leg != null && leg.equals(snapshot.activeTaskId()) && epoch == snapshot.controlEpoch()
                    && Objects.equals(session, snapshot.sessionId())) {
                engine.stopExternalTask(session, epoch, commandId(), leg, "C4_CONTROL_REVOKED");
            }
            cancel("CONTROL_REVOKED");
            return;
        }
        if (phase == Phase.PLANNING) {
            if (epoch != snapshot.controlEpoch() || snapshot.owner() != ControlOwner.NONE) {
                cancel("EPOCH_CHANGED");
            } else if (snapshot.activeWorldTick() >= deadline) {
                finish(Phase.FAILED, "PLAN_TIMEOUT");
            } else if (ready(snapshot) && !externalPlanner) {
                applyPlan(planNumber == 1 ? Plan.NEAR : Plan.WIDE);
            } else if (ready(snapshot) && ticket.equals(replyTicket) && reply != null) {
                applyPlan(reply);
            }
            return;
        }

        if (phase == Phase.RETURNING && leg == null) {
            if (epoch != snapshot.controlEpoch() || snapshot.owner() != ControlOwner.NONE) {
                cancel("EPOCH_CHANGED");
            } else if (snapshot.activeWorldTick() >= deadline) {
                finish(Phase.FAILED, "RETURN_RETRY_NOT_READY");
            } else if (ready(snapshot)) {
                returnHome();
            }
            return;
        }

        if (!leg.equals(snapshot.activeTaskId())) {
            if (snapshot.controlEpoch() == epoch + 1 && leg.equals(snapshot.lastTaskId())) {
                acceptTerminal(snapshot);
            } else {
                cancel("LEG_REVOKED");
            }
            return;
        }
        if (epoch != snapshot.controlEpoch()) {
            cancel("EPOCH_CHANGED");
        } else if (snapshot.activeWorldTick() >= deadline) {
            engine.finishExternalTask(leg, epoch, TaskOutcome.STUCK_TIMEOUT, "C4_LEG_DEADLINE");
        } else if (!snapshot.paused() && !snapshot.inputReady()) {
            engine.stopExternalTask(session, epoch, commandId(), leg, "C4_INPUT_UNAVAILABLE");
            cancel("INPUT_UNAVAILABLE");
        } else if (ready(snapshot) && snapshot.activeWorldTick() >= renewAt) {
            var result = engine.renewExternalTask(session, epoch, commandId(), leg);
            if (result.accepted()) renewAt = snapshot.activeWorldTick() + 200;
        }
    }

    private void applyPlan(Plan plan) {
        if (plan == Plan.ABORT) {
            finish(Phase.FAILED, "PLANNER_ABORT");
        } else if (confirmed >= REQUIRED) {
            returnHome();
        } else {
            int remaining = Math.max(REQUIRED - confirmed, initialOak + REQUIRED - game.oakCount());
            leg = commandId();
            var result = engine.startExternalTask(session, epoch, commandId(), leg, OAK,
                    remaining, plan == Plan.NEAR ? 32 : 64);
            if (beginLeg(result, Phase.MINING) && engine.currentToken() != null) game.miningAccepted();
        }
    }

    private boolean beginLeg(CoreEngine.CommandResult result, Phase next) {
        if (!result.accepted()) {
            finish(Phase.FAILED, result.rejection().name());
            return false;
        }
        phase = next;
        ticket = null;
        reason = null;
        epoch++;
        long now = engine.statusSnapshot().activeWorldTick();
        renewAt = now + 200;
        deadline = now + LEG_TIMEOUT;
        return true;
    }

    private void acceptTerminal(StatusSnapshot snapshot) {
        var outcome = snapshot.lastTaskOutcome();
        epoch = snapshot.controlEpoch();
        if (phase == Phase.RETURNING && outcome == TaskOutcome.COMPLETED_CONFIRMED
                && "WITHIN_HOME_RADIUS".equals(snapshot.lastTaskReason())) {
            boolean verified = game.atHome(home) && game.homeIsSafe(home) && hasRequiredInventory();
            finish(verified ? Phase.SUCCEEDED : Phase.FAILED, verified ? "CONFIRMED_AND_HOME" : "ARRIVAL_UNVERIFIED");
            return;
        }
        if (switch (outcome) {
            case PATH_FAILED, STUCK_TIMEOUT, PLANNING_TIMEOUT, CHUNK_UNLOADED,
                    COMPLETED_CONFIRMED, COMPLETED_UNCONFIRMED -> true;
            default -> false;
        }) {
            if (phase == Phase.MINING) {
                confirmed += snapshot.lastTaskConfirmedDelta();
                if (confirmed >= REQUIRED && hasRequiredInventory() && ready(snapshot)) {
                    returnHome();
                    return;
                }
            }
            if (planNumber < MAX_PLANS) {
                if (phase == Phase.RETURNING) {
                    // Use the existing mission attempt budget. A mining-plan reply cannot change a HOME route.
                    planNumber++;
                    leg = null;
                    reason = snapshot.lastTaskReason();
                    deadline = snapshot.activeWorldTick() + PLAN_TIMEOUT;
                } else {
                    requestPlan(snapshot.activeWorldTick(), snapshot.lastTaskReason());
                }
                return;
            }
            finish(Phase.FAILED, snapshot.lastTaskReason());
        } else {
            finish(outcome == TaskOutcome.INVENTORY_FULL ? Phase.FAILED : Phase.CANCELLED,
                    snapshot.lastTaskReason());
        }
    }

    private void returnHome() {
        if (!hasRequiredInventory() || !game.homeIsSafe(home)) {
            finish(Phase.FAILED, "INVENTORY_OR_HOME_UNVERIFIED");
        } else if (game.atHome(home)) {
            finish(Phase.SUCCEEDED, "CONFIRMED_AND_HOME");
        } else {
            leg = commandId();
            beginLeg(engine.startPrototypeReturn(session, epoch, leg, () -> game.startReturn(home)), Phase.RETURNING);
        }
    }

    private boolean hasRequiredInventory() {
        return game.oakCount() - initialOak >= REQUIRED;
    }

    private void finish(Phase phase, String reason) {
        this.phase = phase;
        this.reason = reason;
        ticket = null;
        leg = null;
    }

    private static boolean ready(StatusSnapshot s) {
        return s.inputReady() && !s.paused() && !s.threatPresent() && !s.manualMovementActive();
    }

    private static String commandId() {
        return UUID.randomUUID().toString();
    }
}
