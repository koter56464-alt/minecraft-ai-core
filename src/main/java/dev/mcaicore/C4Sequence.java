package dev.mcaicore;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Runs under the existing ControlManager monitor, after human input and Guard. */
public final class C4Sequence {
    private static final int MAX_QUEUED = 16;
    private static final int MAX_TASKS_PER_SESSION = 1024;
    private static final int MAX_COMMANDS_PER_EPOCH = 64;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,80}");

    public enum Action { OPEN, ENQUEUE, RUN, STOP }

    public record Request(Action action, String session, long epoch, String commandId, String taskId, int radius) {
        public boolean valid() {
            return action != null && id(session) && epoch >= 0 && id(commandId) && id(taskId)
                    && (action == Action.ENQUEUE ? radius >= 1 && radius <= C4OakDiscovery.MAX_RADIUS : radius == 0);
        }
    }

    public record Terminal(String taskId, long controlEpoch, TaskOutcome outcome, String reason,
                           Integer confirmedDelta, String attribution, long sessionConfirmedTotal) { }

    public record State(String session, long controlEpoch, String sequence, String activeTask, int queued,
                        boolean running, long sessionConfirmedTotal, boolean accountingAvailable,
                        Terminal lastTerminal, int terminalCount) { }

    private final CoreEngine engine;
    private final C4OakMission mission;
    private final C4SessionCredit credit;
    private final ProofSource proofSourceReady;
    private final BooleanSupplier physicalInput;
    private final ArrayDeque<Request> pending = new ArrayDeque<>();
    private final List<Terminal> history = new ArrayList<>();
    private final Set<String> commandIds = new HashSet<>();
    private final Set<String> taskIds = new HashSet<>();
    private String session;
    private String sequence;
    private long epoch;
    private long stagingDeadline;
    private boolean running;
    private Request active;

    @FunctionalInterface
    public interface ProofSource {
        boolean ready(Consumer<String> evidence);

        static ProofSource integrated(BooleanSupplier serverPresent, BooleanSupplier trustedCapability) {
            return evidence -> {
                boolean integrated = serverPresent.getAsBoolean();
                Boolean trusted = null;
                boolean ready = integrated && (trusted = trustedCapability.getAsBoolean());
                if (evidence != null) {
                    evidence.accept("integratedServer=" + value(integrated) + " trustedCapability=" + value(trusted));
                }
                return ready;
            };
        }
    }

    public C4Sequence(CoreEngine engine, C4OakMission mission, C4SessionCredit credit,
                      BooleanSupplier breakClear, BooleanSupplier proofSourceReady, BooleanSupplier physicalInput) {
        this(engine, mission, credit, breakClear, evidence -> proofSourceReady.getAsBoolean(), physicalInput);
        Objects.requireNonNull(proofSourceReady);
    }

    public C4Sequence(CoreEngine engine, C4OakMission mission, C4SessionCredit credit,
                      BooleanSupplier breakClear, ProofSource proofSourceReady, BooleanSupplier physicalInput) {
        this.engine = Objects.requireNonNull(engine);
        this.mission = Objects.requireNonNull(mission);
        this.credit = Objects.requireNonNull(credit);
        this.proofSourceReady = Objects.requireNonNull(proofSourceReady);
        this.physicalInput = Objects.requireNonNull(physicalInput);
        engine.sequenceBreakSensor(breakClear);
    }

    private static boolean id(String id) { return id != null && ID.matcher(id).matches(); }

    public record OpenRejection(String branch, String predicate, String commandId, long controlEpoch, String result,
                                String readiness) {
        public OpenRejection(String branch, String predicate, String commandId, long controlEpoch, String result) {
            this(branch, predicate, commandId, controlEpoch, result, "UNKNOWN");
        }
    }

    public String submit(Request request) {
        return submit(request, ignored -> { });
    }

    public String submit(Request request, Consumer<OpenRejection> trace) {
        if (request == null || !request.valid()) return openRejected(trace, request, "submit", "request.valid", "REJECTED_SCHEMA");
        var snapshot = engine.statusSnapshot();
        if (!request.session().equals(snapshot.sessionId())) {
            return openRejected(trace, request, "submit", "session matches", "REJECTED_SESSION_MISMATCH");
        }
        if (request.epoch() != snapshot.controlEpoch()) {
            return openRejected(trace, request, "submit", "epoch matches", "REJECTED_STALE_EPOCH");
        }

        boolean opening = request.action() == Action.OPEN;
        boolean stopping = request.action() == Action.STOP;
        if (!opening && commandIds.contains(request.commandId())) return "REJECTED_DUPLICATE_COMMAND";
        if (opening ? snapshot.owner() != ControlOwner.NONE
                : snapshot.owner() != ControlOwner.AGENT || !ownsLease(snapshot)) {
            return openRejected(trace, request, "submit", "owner=NONE (actual=" + snapshot.owner()
                    + ", hold=" + snapshot.hold() + ")", "REJECTED_WRONG_OWNER");
        }

        if (opening) {
            if (snapshot.status() != CoreEngine.Status.IDLE
                    && snapshot.status() != CoreEngine.Status.AWAITING_EXPLICIT_COMMAND) {
                return openRejected(trace, request, "submit", "startable status (actual=" + snapshot.status() + ")",
                        "REJECTED_STATUS");
            }
        } else if (request.action() == Action.ENQUEUE
                ? running || pending.size() >= MAX_QUEUED
                : !request.taskId().equals(sequence) || (!stopping && (running || pending.isEmpty()))) {
            return "REJECTED_STATUS";
        }

        // STOP can always make a valid, current lease safer.
        if (!stopping) {
            if (opening) {
                String outcome = checkOpenReadiness(request, snapshot, trace);
                if (outcome != null) return outcome;
            } else if (!ready(snapshot) || snapshot.paused()) {
                return openRejected(trace, request, "submit", "ready(snapshot) && !paused", "REJECTED_NOT_READY");
            }
            if (snapshot.manualMovementActive() || physicalInput.getAsBoolean()) {
                return openRejected(trace, request, "submit", "!manualMovementActive && !physicalInput",
                        "REJECTED_HUMAN_INPUT_ACTIVE");
            }
            if (!credit.available() || snapshot.threatPresent()) {
                return openRejected(trace, request, "submit", "credit.available && !threatPresent", "REJECTED_NOT_READY");
            }
        }
        if (!opening && !stopping && commandIds.size() >= MAX_COMMANDS_PER_EPOCH) return "REJECTED_COMMAND_LIMIT";

        switch (request.action()) {
            case OPEN -> {
                var result = engine.openOakSequence(request.session(), request.epoch(), request.commandId(), trace);
                if (!result.accepted()) return result.rejection().name();
                epoch = engine.statusSnapshot().controlEpoch();
                sequence = request.taskId();
                stagingDeadline = snapshot.activeWorldTick() + CoreEngine.LEASE_TICKS;
                commandIds.add(request.commandId());
            }
            case ENQUEUE -> {
                if (taskIds.size() >= MAX_TASKS_PER_SESSION) return "REJECTED_SESSION_TASK_LIMIT";
                if (!taskIds.add(request.taskId())) return "REJECTED_DUPLICATE_TASK_ID";
                commandIds.add(request.commandId());
                pending.addLast(request);
            }
            case RUN -> {
                commandIds.add(request.commandId());
                running = true;
            }
            case STOP -> revoke("SEQUENCE_STOP");
        }
        return "ACCEPTED";
    }

    private static String openRejected(Consumer<OpenRejection> trace, Request request,
                                       String branch, String predicate, String result) {
        if (request != null && request.action() == Action.OPEN) {
            trace.accept(new OpenRejection("C4Sequence." + branch, predicate, request.commandId(), request.epoch(), result));
        }
        return result;
    }

    public void observe() {
        var snapshot = engine.statusSnapshot();
        if (!Objects.equals(session, snapshot.sessionId())) {
            clear("SESSION_CHANGED");
            session = snapshot.sessionId();
            history.clear();
            taskIds.clear();
        }
        credit.observeSession(session);
        if (sequence == null) return;
        if (!ownsLease(snapshot)) {
            clear("CONTROL_REVOKED");
            return;
        }
        if (!ready(snapshot) || !credit.available() || snapshot.owner() != ControlOwner.AGENT || snapshot.threatPresent()
                || snapshot.manualMovementActive() || physicalInput.getAsBoolean()) {
            revoke("CONTROL_UNAVAILABLE");
        } else if (!running && snapshot.activeWorldTick() >= stagingDeadline) {
            revoke("SEQUENCE_STAGING_LEASE_EXPIRED");
        }
    }

    public void tick() {
        if (sequence == null || !running) return;
        var snapshot = engine.statusSnapshot();
        if (snapshot.paused()) {
            if (active != null) mission.tick(null, null);
            return;
        }
        if (active != null) {
            mission.tick(null, null);
            if (mission.active()) return;
            var after = engine.statusSnapshot();
            recordTerminal(after, "TASK_TERMINAL_UNAVAILABLE");
            if (mission.state().phase() != C4OakMission.Phase.SUCCEEDED || !ownsLease(after)) {
                revoke("SEQUENCE_TASK_FAILED");
            } else if (pending.isEmpty()) {
                revoke("SEQUENCE_COMPLETE");
            }
            return;
        }
        if (pending.isEmpty() || !engine.sequenceSettled()) return;
        if (engine.sequenceBaritoneBusy()) {
            revoke("EXTERNAL_BARITONE_BUSY");
            return;
        }
        var next = pending.removeFirst();
        active = next;
        long baseline = credit.total();
        if (!mission.startSequenced(next.session(), next.epoch(), next.commandId(), next.taskId(), next.radius(),
                () -> credit.available() ? credit.total() - baseline : -1)) {
            revoke("SEQUENCE_ARM_REJECTED");
        }
    }

    public boolean reserved() { return sequence != null; }

    public boolean isActiveTask(String taskId) {
        return active != null && active.taskId().equals(taskId);
    }

    private String checkOpenReadiness(Request request, StatusSnapshot snapshot, Consumer<OpenRejection> trace) {
        var reading = engine.sequenceWorldReading();
        Boolean controlReady = null;
        Boolean proofReady = null;
        Boolean pausedCheck = null;
        var proofEvidence = new StringBuilder();
        boolean inputReady = snapshot.inputReady();
        boolean ready = inputReady
                && (controlReady = engine.sequenceControlReady())
                && (proofReady = proofSourceReady.ready(proofEvidence::append));
        if (ready && !(pausedCheck = snapshot.paused())) return null;

        String proofDetails = proofEvidence.isEmpty()
                ? (proofReady == null ? "NOT_EVALUATED" : "UNKNOWN") : proofEvidence.toString();
        // These immutable fields were sampled for the admission snapshot even if a later gate was skipped.
        String readiness = "ready=" + value(ready) + " inputReady=" + value(inputReady)
                + " controlReady=" + value(controlReady) + " proofReady=" + value(proofReady)
                + " pausedCheck=" + value(pausedCheck) + " pausedSample=" + value(snapshot.paused())
                + " inWorld=" + value(reading.inWorld()) + " playerReady=" + value(reading.playerReady())
                + " worldReady=" + value(reading.worldReady()) + " baritoneReady=" + value(reading.baritoneReady())
                + " localInputReady=" + value(reading.localInputReady())
                + " bootstrapReady=" + value(snapshot.activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS)
                + " activeWorldTick=" + snapshot.activeWorldTick() + " proofOperands=" + proofDetails;
        String outcome = "REJECTED_NOT_READY";
        trace.accept(new OpenRejection("C4Sequence.submit", "ready(snapshot) && !paused", request.commandId(),
                request.epoch(), outcome, readiness));
        return outcome;
    }

    public static String value(Boolean observed) {
        return observed == null ? "NOT_EVALUATED" : observed ? "TRUE" : "FALSE";
    }

    private boolean ready(StatusSnapshot snapshot) {
        return snapshot.inputReady() && engine.sequenceControlReady() && proofSourceReady.ready(null);
    }

    private boolean ownsLease(StatusSnapshot snapshot) {
        return sequence != null && engine.hasSequenceLease() && Objects.equals(session, snapshot.sessionId())
                && epoch == snapshot.controlEpoch();
    }

    private void recordTerminal(StatusSnapshot snapshot, String fallback) {
        if (active == null) return;
        boolean recorded = active.taskId().equals(snapshot.lastTaskId());
        history.add(new Terminal(active.taskId(), active.epoch(),
                recorded ? snapshot.lastTaskOutcome() : null,
                recorded ? snapshot.lastTaskReason() : fallback,
                recorded ? snapshot.lastTaskConfirmedDelta() : null,
                "ATTRIBUTION_UNVERIFIED", credit.total()));
        active = null;
    }

    public void failClosed(String reason) { revoke(reason); }

    private void revoke(String reason) {
        try {
            if (sequence != null) engine.closeOakSequence(epoch, reason);
        } finally {
            clear(reason);
        }
    }

    private void clear(String reason) {
        if (active != null) {
            recordTerminal(engine.statusSnapshot(), reason);
            mission.cancel(reason);
        }
        pending.clear();
        commandIds.clear();
        sequence = null;
        running = false;
    }

    public State state() {
        var snapshot = engine.statusSnapshot();
        return new State(snapshot.sessionId(), snapshot.controlEpoch(), sequence,
                active == null ? null : active.taskId(), pending.size(), running,
                credit.total(), credit.available(), history.isEmpty() ? null : history.getLast(), history.size());
    }

    public List<Terminal> history() { return List.copyOf(history); }
}
