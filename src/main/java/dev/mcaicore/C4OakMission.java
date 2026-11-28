package dev.mcaicore;

import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/** C4 owns one renewable external task from accepted START through the HOME terminal. */
public final class C4OakMission {
    public static final String OAK = "minecraft:oak_log";
    public static final int REQUIRED = 16;
    public static final int RENEW_INTERVAL = 200;

    public enum Phase { IDLE, PLANNING, SELECTING_TARGET, ROUTE, MINING, RETURNING_HOME, SUCCEEDED, FAILED, CANCELLED }
    public enum Plan { NEAR, WIDE, ABORT }

    public record Home(String dimension, double x, double y, double z) {
        public boolean contains(Home position) {
            double dx = x - position.x, dy = y - position.y, dz = z - position.z;
            return dimension.equals(position.dimension) && Math.abs(dy) <= 1.0 && dx * dx + dy * dy + dz * dz <= 4.0;
        }
    }

    public record State(Phase phase, Home home, int confirmed, int planNumber, String ticket, String reason) { }
    public record Step(Phase phase, String reason) { }

    public record HomeCheck(Home home, SafeAnchorPolicy.Failure failure) { }

    public interface Game {
        Home safeHome();
        default HomeCheck checkHome() {
            Home home = safeHome();
            return new HomeCheck(home, home == null
                    ? SafeAnchorPolicy.Failure.withoutPosition(SafeAnchorPolicy.Rejection.HOME_UNAVAILABLE) : null);
        }
        void begin(Home home, int radius, long tick);
        void miningAccepted();
        Step tick(Phase phase, long tick, int confirmed);
        void stop();
    }

    private final CoreEngine engine;
    private final Game game;
    private Phase phase = Phase.IDLE;
    private Home home;
    private String session;
    private String task;
    private long epoch;
    private long renewAt;
    private long planDeadline;
    private String ticket;
    private String reason;
    private int confirmed;
    private int planNumber;
    private LongSupplier sessionCredit;

    public C4OakMission(CoreEngine engine, Game game) {
        this.engine = Objects.requireNonNull(engine);
        this.game = Objects.requireNonNull(game);
    }

    public State state() { return new State(phase, home, confirmed, planNumber, ticket, reason); }

    public boolean active() {
        return switch (phase) {
            case PLANNING, SELECTING_TARGET, ROUTE, MINING, RETURNING_HOME -> true;
            default -> false;
        };
    }

    public boolean owns(StatusSnapshot snapshot) {
        return active() && task != null && task.equals(snapshot.activeTaskId())
                && session.equals(snapshot.sessionId()) && epoch == snapshot.controlEpoch();
    }

    public boolean mining() { return phase == Phase.MINING; }

    public record StartRejection(String reason, StatusSnapshot checked, String attemptedTaskId,
                                 CoreEngine.Rejection engineRejection, CoreEngine.StartState admissionState,
                                 CoreEngine.StartDetail detail, CoreEngine.SettleEvidence settle,
                                 SafeAnchorPolicy.Failure homeFailure) { }

    public boolean start(String requestedSession, long requestedEpoch, boolean externalPlanner, int radius) {
        return tryLocalStart(requestedSession, requestedEpoch, externalPlanner, radius) == null;
    }

    /** Returns the actual failed check, or null after starting the mission. */
    public StartRejection tryLocalStart(String requestedSession, long requestedEpoch, boolean externalPlanner, int radius) {
        return start(requestedSession, requestedEpoch, UUID.randomUUID().toString(), null, externalPlanner, radius, null);
    }

    StartRejection startSequenced(String session, long epoch, String command, String task, int radius,
                           LongSupplier creditSinceArm) {
        return start(session, epoch, task, command, false, radius, creditSinceArm);
    }

    private StartRejection start(String requestedSession, long requestedEpoch, String nextTask, String command,
                                 boolean externalPlanner, int radius, LongSupplier creditSinceArm) {
        if (active()) return new StartRejection("MISSION_ACTIVE", engine.statusSnapshot(), nextTask, null, engine.startState(),
                new CoreEngine.StartDetail("ACTIVE_PHASE", phase), null, null);
        var snapshot = engine.statusSnapshot();
        var admissionState = engine.startState();
        String reason = null;
        if (!snapshot.inputReady()) reason = "INPUT_NOT_READY";
        else if (snapshot.paused()) reason = "PAUSED";
        else if (snapshot.threatPresent()) reason = "THREAT_PRESENT";
        else if (snapshot.manualMovementActive()) reason = "HUMAN_INPUT_ACTIVE";
        else if (requestedEpoch != snapshot.controlEpoch()) reason = "STALE_EPOCH";
        else if (!Objects.equals(requestedSession, snapshot.sessionId())) reason = "SESSION_MISMATCH";
        if (reason != null) {
            var detail = "INPUT_NOT_READY".equals(reason)
                    ? new CoreEngine.StartDetail(admissionState.readinessFailure(), false) : null;
            return new StartRejection(reason, snapshot, nextTask, null, admissionState, detail, null, null);
        }
        HomeCheck homeCheck = game.checkHome();
        if (homeCheck.home() == null) {
            return new StartRejection("UNSAFE_HOME", snapshot, nextTask, null, admissionState, null, null, homeCheck.failure());
        }
        var trace = new CoreEngine.StartTrace();
        var result = creditSinceArm == null
                ? engine.startPrototypeOakTask(requestedSession, requestedEpoch, nextTask, REQUIRED, radius, trace)
                : engine.startSequencedOakTask(requestedSession, requestedEpoch, command, nextTask, radius,
                        () -> creditSinceArm.getAsLong() >= REQUIRED, trace);
        if (!result.accepted()) {
            return new StartRejection(result.rejection().name(), snapshot, nextTask, result.rejection(),
                    trace.state, trace.detail, trace.settle, null);
        }
        sessionCredit = creditSinceArm;
        home = homeCheck.home();
        session = requestedSession;
        task = nextTask;
        epoch = engine.statusSnapshot().controlEpoch();
        renewAt = snapshot.activeWorldTick() + RENEW_INTERVAL;
        planDeadline = snapshot.activeWorldTick() + 300;
        confirmed = 0;
        reason = externalPlanner ? "INITIAL" : null;
        planNumber = 1;
        phase = externalPlanner ? Phase.PLANNING : Phase.SELECTING_TARGET;
        ticket = externalPlanner ? UUID.randomUUID().toString() : null;
        game.begin(home, radius, snapshot.activeWorldTick());
        game.miningAccepted();
        return null;
    }

    public void cancel(String why) {
        if (!active()) return;
        game.stop();
        phase = Phase.CANCELLED;
        reason = why;
        ticket = null;
    }

    public void tick(String replyTicket, Plan reply) {
        if (!active()) return;
        var snapshot = engine.statusSnapshot();
        if (!owns(snapshot) || snapshot.owner() != ControlOwner.AGENT) {
            cancel("CONTROL_REVOKED");
            return;
        }
        long now = snapshot.activeWorldTick();
        if (snapshot.paused()) {
            game.stop();
            return;
        }
        if (snapshot.leaseExpiresInTicks() <= 0) {
            end(Phase.CANCELLED, "TASK_LEASE_EXPIRED", TaskOutcome.TASK_LEASE_EXPIRED);
            return;
        }
        if (!snapshot.inputReady() || snapshot.threatPresent() || snapshot.manualMovementActive()) {
            end(Phase.CANCELLED, "CONTROL_UNAVAILABLE", TaskOutcome.CANCELLED_BY_STOP);
            return;
        }
        if (now >= renewAt) {
            String command = UUID.randomUUID().toString();
            var renewed = sessionCredit == null ? engine.renewExternalTask(session, epoch, command, task)
                    : engine.renewSequenceTask(session, epoch, command, task);
            if (!renewed.accepted()) {
                if (owns(engine.statusSnapshot())) end(Phase.CANCELLED, "LEASE_RENEWAL_REJECTED", TaskOutcome.CANCELLED_BY_STOP);
                else cancel("LEASE_RENEWAL_REJECTED");
                return;
            }
            renewAt = now + RENEW_INTERVAL;
        }
        if (phase == Phase.PLANNING) {
            if (now >= planDeadline) end(Phase.FAILED, "PLAN_TIMEOUT", TaskOutcome.PLANNING_TIMEOUT);
            else if (ticket.equals(replyTicket) && reply != null) {
                ticket = null;
                if (reply == Plan.ABORT) end(Phase.FAILED, "PLANNER_ABORT", TaskOutcome.CANCELLED_BY_STOP);
                else phase = Phase.SELECTING_TARGET;
            }
            return;
        }
        long credit = sessionCredit == null ? engine.report().confirmedTargetCount() : sessionCredit.getAsLong();
        if (credit < 0) {
            end(Phase.FAILED, "SESSION_PROOF_UNAVAILABLE", TaskOutcome.COMPLETED_UNCONFIRMED);
            return;
        }
        confirmed = engine.report().confirmedTargetCount();
        Step next = game.tick(phase, now, (int) Math.min(Integer.MAX_VALUE, credit));
        switch (next.phase()) {
            case SUCCEEDED -> {
                if (credit >= REQUIRED) end(next.phase(), next.reason(), TaskOutcome.COMPLETED_CONFIRMED);
                else end(Phase.FAILED, "PROOF_QUOTA_MISSING", TaskOutcome.COMPLETED_UNCONFIRMED);
            }
            case FAILED -> end(next.phase(), next.reason(), TaskOutcome.PATH_FAILED);
            default -> {
                phase = next.phase();
                reason = next.reason();
            }
        }
    }

    private void end(Phase terminal, String why, TaskOutcome outcome) {
        game.stop();
        engine.finishExternalTask(task, epoch, outcome, why);
        var settled = engine.statusSnapshot();
        if (task.equals(settled.lastTaskId())) confirmed = settled.lastTaskConfirmedDelta();
        boolean downgraded = terminal == Phase.SUCCEEDED && settled.lastTaskOutcome() != TaskOutcome.COMPLETED_CONFIRMED;
        phase = downgraded ? Phase.FAILED : terminal;
        reason = downgraded ? settled.lastTaskReason() : why;
        ticket = null;
    }
}
