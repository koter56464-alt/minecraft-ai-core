package dev.mcaicore;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Isolated domain prototype. No Fabric/Baritone runtime is linked in Stage A/B. */
public final class CoreEngine {
    public enum Status {
        IDLE, RUNNING, GUARD_PAUSED, GUARD_HANDOFF,
        COMPLETED, TIMEOUT_STOPPED, BLOCKED, EMERGENCY_STOPPED,
        GUARD_ACTIVE, AWAITING_EXPLICIT_COMMAND, PLANNING, FINALIZING_DROPS
    }
    public enum StopResult {
        ACCEPTED, STALE_COMMAND, GUARD_OWNS_CONTROL, NO_ACTIVE_TASK
    }
    public enum StartOutcome { ACCEPTED, BUSY }
    public enum GuardMode { NONE, SOFT_PAUSE, HARD_HANDOFF, ACTIVE, OVERRIDDEN }
    public record Token(UUID taskId, long controlEpoch) { }
    public record StartResult(StartOutcome outcome, Token token, Status status) { }
    public record TaskReport(UUID taskId, Status status, String targetItem,
                             int targetCount, int confirmedTargetCount, int elapsedTicks,
                             String blockReason, long controlEpoch, GuardMode guardMode) { }

    public static final int BOOTSTRAP_MIN_TICKS = 20;
    public static final int PLANNING_TIMEOUT = 120;
    public static final int STUCK_TIMEOUT = 60;
    public static final int LEASE_TICKS = 600;
    public static final int SETTLE_TICKS = 20;
    public static final int MAX_SETTLE_TICKS = 100;
    private static final int FINALIZING_DROPS_REPLICATION_GRACE_TICKS = 4;
    public static final int FINALIZING_DROPS_TIMEOUT = 15;
    public static final int TASK_ID_HISTORY_SIZE = 64;

    public enum Rejection {
        REJECTED_SESSION_MISMATCH, REJECTED_STALE_EPOCH, REJECTED_DUPLICATE_COMMAND,
        REJECTED_WRONG_OWNER, REJECTED_BLOCKED_AWAITING_RESET, REJECTED_PAUSED,
        REJECTED_NOT_READY, REJECTED_HUMAN_INPUT_ACTIVE, REJECTED_PREVIOUS_TASK_SETTLING,
        REJECTED_BARITONE_BUSY_EXTERNAL,
        REJECTED_DUPLICATE_TASK_ID, REJECTED_TASK_MISMATCH, REJECTED_LEASE_EXPIRED,
        REJECTED_INVALID_TARGET, REJECTED_INVALID_PARAMS
    }

    public record CommandResult(Rejection rejection, boolean retryable) {
        private static final CommandResult ACCEPTED = new CommandResult(null, false);
        public boolean accepted() { return rejection == null; }
        public String requires() {
            return rejection == Rejection.REJECTED_BLOCKED_AWAITING_RESET ? "LOCAL_EXPLICIT_RESET" : null;
        }
    }

    public record StartState(WorldTick readiness, boolean sequenceLease, boolean settling, Long settleAge,
                             String readinessFailure) { }

    public record StartDetail(String predicate, Object observed) { }

    public record SettleEvidence(boolean strict, Boolean breakClear, Long age, Integer pendingReceipts) { }

    static final class StartTrace {
        StartState state;
        StartDetail detail;
        SettleEvidence settle;
    }

    public StartState startState() {
        var state = externalState();
        return new StartState(state.world, sequenceLease, state.settling != null,
                state.settling == null ? null : state.activeWorldTick - state.settling.terminalTick(),
                state.inputReadinessFailure());
    }

    private static CommandResult startRejected(StartTrace trace, Rejection reason, boolean retryable,
                                               String predicate, Object observed) {
        if (trace != null) trace.detail = new StartDetail(predicate, observed);
        return new CommandResult(reason, retryable);
    }

    /** The adapter supplies focus/GUI readiness and the current local game state once per tick. */
    public record WorldTick(boolean inWorld, boolean paused, boolean localInputReady,
                            boolean playerReady, boolean worldReady, boolean baritoneReady,
                            boolean threatPresent, boolean manualMovementActive,
                            StatusSnapshot.BaritoneStatus baritone) {
        public static final WorldTick NOT_IN_WORLD = new WorldTick(false, false, false, false, false,
                false, false, false, StatusSnapshot.BaritoneStatus.INACTIVE);

        public WorldTick { Objects.requireNonNull(baritone, "baritone"); }
    }

    /** Inventory count is the raw observation for the task's target drop, not a proof count. */
    public record ProgressSample(boolean executing, double x, double y, double z,
                                 double miningProgress, String targetBlockKey,
                                 int targetInventoryCount, boolean pathStepUpdated) {
        public ProgressSample {
            if (targetInventoryCount < 0) throw new IllegalArgumentException("Negative inventory count");
        }
    }

    public record DropObservation(int brokenTargetBlocks, int targetInventoryCount, boolean relevantDropsNearby) {
        public DropObservation {
            if (brokenTargetBlocks < 0 || targetInventoryCount < 0) {
                throw new IllegalArgumentException("Negative drop observation");
            }
        }
    }

    private enum Command { START, RENEW, STOP }

    private final WorldPort world;
    private final ExternalTaskState external;
    private final Map<String, Integer> observedInventory = new HashMap<>();
    private final Map<String, Integer> confirmedMined = new HashMap<>();
    private Status status = Status.IDLE;
    private Status preGuardStatus = Status.IDLE;
    private GuardMode guardMode = GuardMode.NONE;
    private String blockReason;
    private UUID taskId;
    private long epoch;
    // An authority epoch spans task-token rotation. Any epoch change revokes the sequence.
    private boolean sequenceLease;
    private boolean sequenceTask;
    private boolean strictSettle;
    private BooleanSupplier sequenceQuota = () -> false;
    private BooleanSupplier breakClear = () -> false;
    private int elapsedTicks;
    private int maxTicks;
    private String targetItem;
    private int goal;
    private ControlManager.HumanHold humanHold = ControlManager.HumanHold.NONE;

    public CoreEngine(WorldPort world) {
        this.world = Objects.requireNonNull(world);
        external = null;
    }

    public CoreEngine(WorldPort world, BaritonePort baritone, BlockValidationPort blocks) {
        this(world, baritone, blocks, PLANNING_TIMEOUT);
    }

    public CoreEngine(WorldPort world, BaritonePort baritone, BlockValidationPort blocks, int planningTimeout) {
        this(world, baritone, blocks, planningTimeout, C3TaskReceipts.NONE);
    }

    public CoreEngine(WorldPort world, BaritonePort baritone, BlockValidationPort blocks, int planningTimeout,
                      C3TaskReceipts receipts) {
        if (planningTimeout <= 0) throw new IllegalArgumentException("Non-positive planning timeout");
        this.world = Objects.requireNonNull(world);
        external = new ExternalTaskState(Objects.requireNonNull(baritone), Objects.requireNonNull(blocks),
                planningTimeout, Objects.requireNonNull(receipts));
    }

    /** Preferred API for the AI bridge: BUSY is a typed outcome, never an exception. */
    public StartResult tryStartMining(String itemId, int goalCount, int tickBudget) {
        if (sequenceLease || activeTaskStatus() || guardMode != GuardMode.NONE
                || status == Status.EMERGENCY_STOPPED) {
            return new StartResult(StartOutcome.BUSY, null, status);
        }
        if (itemId == null || itemId.isBlank() || goalCount <= 0 || tickBudget <= 0) {
            throw new IllegalArgumentException("Invalid task");
        }
        beginTask(itemId, goalCount, tickBudget, Status.RUNNING, true);
        return new StartResult(StartOutcome.ACCEPTED, new Token(taskId, epoch), status);
    }

    private Map<String, Integer> beginTask(String itemId, int goalCount, int tickBudget, Status initialStatus, boolean acquireAuthority) {
        // Snapshot first: an invalid adapter must not destroy the previous report.
        Map<String, Integer> initial = Map.copyOf(
                Objects.requireNonNull(world.inventorySnapshot(), "inventorySnapshot"));
        taskId = UUID.randomUUID();
        if (acquireAuthority) advanceEpoch();
        elapsedTicks = 0;
        maxTicks = tickBudget;
        targetItem = itemId;
        goal = goalCount;
        blockReason = null;
        observedInventory.clear();
        confirmedMined.clear();
        observedInventory.putAll(initial);
        status = initialStatus;
        return initial;
    }

    /** When shared with ControlManager, invoke the C3 entry points under its existing lock. */
    public CommandResult startExternalTask(String sessionId, long controlEpoch, String commandId,
                                           String taskId, String targetBlockId, int targetCount, int maxRadius) {
        return startExternalTask(sessionId, controlEpoch, commandId, taskId, targetBlockId, targetCount, maxRadius, false, false, null);
    }

    /** C4 drives selection, routing and fixed-block mining under the ordinary external lease. */
    public CommandResult startPrototypeOakTask(String sessionId, long controlEpoch, String taskId,
                                               int targetCount, int searchRadius) {
        return startPrototypeOakTask(sessionId, controlEpoch, taskId, targetCount, searchRadius, null);
    }

    CommandResult startPrototypeOakTask(String sessionId, long controlEpoch, String taskId,
                                       int targetCount, int searchRadius, StartTrace trace) {
        return startExternalTask(sessionId, controlEpoch, taskId, taskId, C4OakMission.OAK,
                targetCount, searchRadius, true, false, trace);
    }

    void sequenceBreakSensor(BooleanSupplier sensor) {
        breakClear = Objects.requireNonNull(sensor);
    }

    boolean hasSequenceLease() { return sequenceLease; }

    boolean sequenceControlReady() {
        var reading = externalState().world;
        return reading.inWorld() && reading.playerReady() && reading.worldReady() && reading.baritoneReady();
    }

    CommandResult openOakSequence(String session, long expectedEpoch, String command) {
        var error = validateExternal(Command.START, session, expectedEpoch, command, false);
        if (error != null) return error;
        var state = externalState();
        if (state.world.threatPresent()) return new CommandResult(Rejection.REJECTED_NOT_READY, true);
        if (state.baritone.isExternalBusy()) return new CommandResult(Rejection.REJECTED_BARITONE_BUSY_EXTERNAL, true);
        advanceEpoch();
        sequenceLease = true;
        return CommandResult.ACCEPTED;
    }

    boolean sequenceSettled() { return previousTaskSettled(externalState(), true); }

    boolean sequenceBaritoneBusy() { return externalState().baritone.isExternalBusy(); }

    boolean closeOakSequence(long expectedEpoch, String reason) {
        if (!sequenceLease || epoch != expectedEpoch) return false;
        if (sequenceTask && hasExternalTask()) {
            return finishExternalTask(external.active.id, epoch, TaskOutcome.CANCELLED_BY_STOP, reason);
        }
        advanceEpoch();
        return true;
    }

    CommandResult startSequencedOakTask(String session, long expectedEpoch, String command, String task, int radius,
                                       BooleanSupplier quota, StartTrace trace) {
        var result = startExternalTask(session, expectedEpoch, command, task, C4OakMission.OAK, C4OakMission.REQUIRED,
                radius, true, true, trace);
        if (result.accepted()) sequenceQuota = quota;
        return result;
    }

    private CommandResult startExternalTask(String sessionId, long controlEpoch, String commandId, String taskId,
                                            String targetBlockId, int targetCount, int maxRadius, boolean prototype,
                                            boolean sequenced, StartTrace trace) {
        ExternalTaskState state = externalState();
        if (trace != null) trace.state = startState();
        CommandResult error = validateExternal(Command.START, sessionId, controlEpoch, commandId, sequenced, trace);
        if (error != null) return error;
        if (state.world.threatPresent()) {
            return startRejected(trace, Rejection.REJECTED_NOT_READY, true, "THREAT_PRESENT", true);
        }
        if (!previousTaskSettled(state, sequenced, trace)) {
            return startRejected(trace, Rejection.REJECTED_PREVIOUS_TASK_SETTLING, true,
                    trace == null ? null : trace.detail.predicate(), trace == null ? null : trace.settle);
        }
        var busy = state.baritone.externalBusyReason();
        if (busy != null) {
            return startRejected(trace, Rejection.REJECTED_BARITONE_BUSY_EXTERNAL, true, busy.name(), true);
        }
        if (blank(taskId)) return startRejected(trace, Rejection.REJECTED_INVALID_PARAMS, false, "EMPTY_TASK_ID", null);
        if (state.hasTaskId(taskId)) {
            return startRejected(trace, Rejection.REJECTED_DUPLICATE_TASK_ID, false, "TASK_ID_ALREADY_SEEN", taskId);
        }
        if (targetCount < 1 || targetCount > 64) {
            return startRejected(trace, Rejection.REJECTED_INVALID_PARAMS, false, "TARGET_COUNT_RANGE", targetCount);
        }
        if (maxRadius < 1 || maxRadius > 64) {
            return startRejected(trace, Rejection.REJECTED_INVALID_PARAMS, false, "RADIUS_RANGE", maxRadius);
        }
        if (blank(targetBlockId) || targetBlockId.equals("minecraft:air")
                || targetBlockId.equals("minecraft:cave_air") || targetBlockId.equals("minecraft:void_air")) {
            return startRejected(trace, Rejection.REJECTED_INVALID_TARGET, false, "TARGET_ID_EMPTY_OR_AIR", targetBlockId);
        }
        BlockValidationPort.Block block = state.blocks.lookup(targetBlockId);
        if (block == null) {
            return startRejected(trace, Rejection.REJECTED_INVALID_TARGET, false, "TARGET_MISSING", targetBlockId);
        }
        if (block.isAir()) {
            return startRejected(trace, Rejection.REJECTED_INVALID_TARGET, false, "TARGET_IS_AIR", targetBlockId);
        }
        float speed = block.destroySpeed();
        if (!Float.isFinite(speed) || speed < 0) {
            return startRejected(trace, Rejection.REJECTED_INVALID_TARGET, false, "TARGET_INVALID_DESTROY_SPEED", speed);
        }
        String targetItemId = blank(block.targetItemId()) ? targetBlockId : block.targetItemId();
        Map<String, Integer> initial = beginTask(targetItemId, targetCount, 0, prototype ? Status.RUNNING : Status.PLANNING,
                !sequenced);
        sequenceTask = sequenced;
        state.rememberTaskId(taskId);
        state.active = new ExternalTaskState.Task(taskId, targetBlockId, targetCount, maxRadius,
                state.activeWorldTick, initial.getOrDefault(targetItemId, 0), report().confirmedTargetCount());
        try {
            if (!prototype) state.baritone.startMine(targetBlockId, maxRadius);
        } catch (RuntimeException failure) {
            finishExternalTask(taskId, epoch, TaskOutcome.PATH_FAILED, "START_MINE_FAILED");
        }
        return CommandResult.ACCEPTED;
    }

    public CommandResult renewExternalTask(String sessionId, long controlEpoch, String commandId, String taskId) {
        return renewExternalTask(sessionId, controlEpoch, commandId, taskId, false);
    }

    CommandResult renewSequenceTask(String session, long expectedEpoch, String command, String task) {
        return renewExternalTask(session, expectedEpoch, command, task, true);
    }

    private CommandResult renewExternalTask(String sessionId, long controlEpoch, String commandId,
                                            String taskId, boolean sequenced) {
        ExternalTaskState state = externalState();
        CommandResult error = validateExternal(Command.RENEW, sessionId, controlEpoch, commandId, sequenced);
        if (error != null) return error;
        if (!matchesActiveTask(state, taskId)) return rejected(Rejection.REJECTED_TASK_MISMATCH);
        if (leaseExpired(state)) {
            finishExternalTask(taskId, epoch, TaskOutcome.TASK_LEASE_EXPIRED, "TASK_LEASE_EXPIRED");
            return rejected(Rejection.REJECTED_LEASE_EXPIRED);
        }
        state.commandIds.add(commandId);
        state.active.leaseDeadline = state.activeWorldTick + LEASE_TICKS;
        return CommandResult.ACCEPTED;
    }

    public CommandResult stopExternalTask(String sessionId, long controlEpoch, String commandId,
                                          String taskId, String reason) {
        ExternalTaskState state = externalState();
        CommandResult error = validateExternal(Command.STOP, sessionId, controlEpoch, commandId, false);
        if (error != null) return error;
        if (!matchesActiveTask(state, taskId)) return rejected(Rejection.REJECTED_TASK_MISMATCH);
        finishExternalTask(taskId, epoch, TaskOutcome.CANCELLED_BY_STOP, reason);
        return CommandResult.ACCEPTED;
    }

    private CommandResult validateExternal(Command command, String sessionId, long controlEpoch, String commandId,
                                           boolean sequenced) {
        return validateExternal(command, sessionId, controlEpoch, commandId, sequenced, null);
    }

    private CommandResult validateExternal(Command command, String sessionId, long controlEpoch, String commandId,
                                           boolean sequenced, StartTrace trace) {
        ExternalTaskState state = externalState();
        // Step 3 precedes every command cache check.
        if (sessionId == null || !sessionId.equals(state.sessionId)) {
            return startRejected(trace, Rejection.REJECTED_SESSION_MISMATCH, false, "SESSION_MISMATCH", state.sessionId);
        }
        if (controlEpoch != epoch) {
            return startRejected(trace, Rejection.REJECTED_STALE_EPOCH, false, "STALE_EPOCH", epoch);
        }
        // Step 4: only renew participates in the same-epoch replay cache.
        if (blank(commandId)) return startRejected(trace, Rejection.REJECTED_INVALID_PARAMS, false, "EMPTY_COMMAND_ID", null);
        if (command == Command.RENEW && state.commandIds.contains(commandId)) {
            return rejected(Rejection.REJECTED_DUPLICATE_COMMAND);
        }
        // Steps 5 and 6.
        boolean starting = command == Command.START;
        if (sequenceLease != sequenced) {
            return startRejected(trace, Rejection.REJECTED_WRONG_OWNER, false, "SEQUENCE_LEASE_MISMATCH", sequenceLease);
        }
        var owner = controlOwner();
        if (owner != (starting && !sequenced ? ControlOwner.NONE : ControlOwner.AGENT)) {
            return startRejected(trace, Rejection.REJECTED_WRONG_OWNER, false, "WRONG_OWNER", owner);
        }
        if (starting && status == Status.BLOCKED) {
            return startRejected(trace, Rejection.REJECTED_BLOCKED_AWAITING_RESET, false, "LOCAL_EXPLICIT_RESET", status);
        }
        boolean allowedStatus = starting ? status == Status.IDLE || status == Status.AWAITING_EXPLICIT_COMMAND
                : activeTaskStatus();
        if (!allowedStatus) {
            return startRejected(trace, Rejection.REJECTED_NOT_READY, command != Command.STOP, "STATUS_NOT_STARTABLE", status);
        }
        // Steps 7 and 8: stop remains available during pause and manual input.
        if (command != Command.STOP) {
            if (state.world.paused()) {
                return startRejected(trace, starting ? Rejection.REJECTED_PAUSED : Rejection.REJECTED_NOT_READY,
                        true, "PAUSED", true);
            }
            String unavailable = state.inputReadinessFailure();
            if (unavailable != null) return startRejected(trace, Rejection.REJECTED_NOT_READY, true, unavailable, false);
            if (state.world.manualMovementActive()) {
                return startRejected(trace, Rejection.REJECTED_HUMAN_INPUT_ACTIVE, starting, "HUMAN_INPUT_ACTIVE", true);
            }
        }
        return null;
    }

    private static CommandResult rejected(Rejection code) { return new CommandResult(code, false); }
    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private static boolean matchesActiveTask(ExternalTaskState state, String taskId) {
        return state.active != null && state.active.id.equals(taskId);
    }

    private static boolean leaseExpired(ExternalTaskState state) {
        return state.activeWorldTick >= state.active.leaseDeadline;
    }

    public boolean acceptsExternalPickup(Token token) {
        return hasExternalTask() && token != null && token.equals(currentToken()) && !leaseExpired(external);
    }

    private boolean previousTaskSettled(ExternalTaskState state, boolean sequenced) {
        return previousTaskSettled(state, sequenced, null);
    }

    private boolean previousTaskSettled(ExternalTaskState state, boolean sequenced, StartTrace trace) {
        var settling = state.settling;
        boolean strict = strictSettle || sequenced;
        Boolean breakState = null;
        if (strict) {
            if (state.world.paused()) {
                if (trace != null) {
                    trace.detail = new StartDetail("SETTLE_PAUSED", true);
                    trace.settle = new SettleEvidence(true, null, trace.state.settleAge(), null);
                }
                return false;
            }
            boolean clear = breakClear.getAsBoolean();
            breakState = clear;
            if (!clear) {
                if (trace != null) {
                    trace.detail = new StartDetail("BREAK_NOT_CLEAR", false);
                    trace.settle = new SettleEvidence(true, false, trace.state.settleAge(), null);
                }
                return false;
            }
        }
        if (settling == null) {
            if (trace != null && strict) trace.settle = new SettleEvidence(true, breakState, null, null);
            return true;
        }
        long elapsed = state.activeWorldTick - settling.terminalTick();
        int remaining = state.receipts.pending(settling.token());
        if (trace != null) trace.settle = new SettleEvidence(strict, breakState, elapsed, remaining);
        String reason;
        if (!strict && elapsed >= MAX_SETTLE_TICKS && remaining > 0) {
            state.receipts.discard(settling.token());
            reason = "TIMEOUT_DISCARDED";
        } else if (elapsed < SETTLE_TICKS) {
            reason = "MIN_INTERVAL";
        } else {
            reason = remaining == 0 ? "SETTLED" : "PENDING_RECEIPTS";
        }
        state.receipts.settleDecision(settling.token(), state.activeWorldTick, remaining, reason);
        if (reason.equals("SETTLED") || reason.equals("TIMEOUT_DISCARDED")) {
            state.settling = null;
            strictSettle = false;
        }
        if (state.settling != null && trace != null) trace.detail = new StartDetail(reason, trace.settle);
        return state.settling == null;
    }

    private ExternalTaskState externalState() {
        if (external == null) throw new IllegalStateException("C3 ports are not configured");
        return external;
    }

    /** Samples the clock before commands and terminal observations are processed for this tick. */
    public void observeWorldTick(String sessionId, WorldTick reading) {
        if (blank(sessionId)) throw new IllegalArgumentException("Missing session ID");
        Objects.requireNonNull(reading, "reading");
        ExternalTaskState state = externalState();
        if (!sessionId.equals(state.sessionId)) {
            try {
                disconnectExternalTask(state);
                if (state.sessionId != null) resetExternalSessionControl();
            } finally {
                state.resetSession(sessionId);
                strictSettle = false;
                state.world = reading;
            }
            return;
        }
        state.world = reading;
        if (!reading.inWorld()) disconnectExternalTask(state);
        else if (!reading.paused()) state.activeWorldTick++;
    }

    private void disconnectExternalTask(ExternalTaskState state) {
        if (state.active != null) {
            finishExternalTask(state.active.id, epoch, TaskOutcome.CANCELLED_BY_DISCONNECT, "WORLD_DISCONNECTED");
        }
    }

    /** Called by the local adapter when it observes a different player life or dimension. */
    public boolean revokeExternalForRespawn() {
        var state = externalState();
        if (state.active != null) {
            return finishExternalTask(state.active.id, epoch, TaskOutcome.CANCELLED_BY_RESPAWN, "PLAYER_LIFE_CHANGED");
        }
        if (sequenceLease) return closeOakSequence(epoch, "PLAYER_LIFE_CHANGED");
        var owner = controlOwner();
        if (owner == ControlOwner.HUMAN) {
            guardMode = GuardMode.NONE;
            preGuardStatus = Status.IDLE;
        }
        if (owner != ControlOwner.GUARD) return false;
        advanceEpoch();
        guardMode = GuardMode.NONE;
        status = Status.AWAITING_EXPLICIT_COMMAND;
        blockReason = null;
        return true;
    }

    /** A dimension replacement rotates the session but keeps the last terminal and its settle window. */
    public void rotateExternalDimension(String nextSession) {
        var state = externalState();
        if (blank(nextSession) || state.active != null) throw new IllegalStateException("Dimension still owns a task");
        var terminal = state.last;
        var settling = state.settling;
        long previousTick = state.activeWorldTick;
        state.resetSession(nextSession);
        state.world = WorldTick.NOT_IN_WORLD;
        state.last = terminal;
        if (settling != null) {
            state.settling = new ExternalTaskState.Settling(settling.token(), settling.terminalTick() - previousTick);
        }
    }

    /** Refreshes threat/route signals after Guard without spending another world tick. */
    public void refreshWorldReading(WorldTick reading) {
        externalState().world = Objects.requireNonNull(reading);
    }

    private void resetExternalSessionControl() {
        boolean hadOwner = controlOwner() != ControlOwner.NONE;
        if (hadOwner) advanceEpoch();
        humanHold = ControlManager.HumanHold.NONE;
        guardMode = GuardMode.NONE;
        preGuardStatus = Status.IDLE;
        status = Status.IDLE;
        taskId = null;
        blockReason = null;
        if (hadOwner) world.stopAllMovement();
    }

    public void tickExternalTask(ProgressSample progress) {
        tickExternalTask(progress, null);
    }

    public void tickExternalTask(ProgressSample progress, DropObservation drops) {
        ExternalTaskState state = externalState();
        var task = state.active;
        if (task == null || !state.world.inWorld() || state.world.paused()) return;
        if (state.world.manualMovementActive()) {
            finishExternalTask(task.id, epoch, TaskOutcome.CANCELLED_BY_HUMAN, "HUMAN_MANUAL_INPUT");
            return;
        }
        if (leaseExpired(state)) {
            finishExternalTask(task.id, epoch, TaskOutcome.TASK_LEASE_EXPIRED, "TASK_LEASE_EXPIRED");
            return;
        }
        long now = state.activeWorldTick;
        if (status == Status.FINALIZING_DROPS) {
            task.observe(progress, now);
            finishDrops(state, task, drops);
            return;
        }
        if (drops != null && drops.brokenTargetBlocks() >= task.count) {
            task.observe(progress, now);
            task.finalizingTick = now;
            task.entryInventoryTargetCount = drops.targetInventoryCount();
            task.pickupObservedDuringFinalization = task.mined > confirmedDelta(task);
            status = Status.FINALIZING_DROPS;
            state.baritone.cancelBaritoneRoute();
            finishDrops(state, task, null);
            return;
        }
        if (status == Status.PLANNING) {
            if (progress != null && progress.executing()) {
                status = Status.RUNNING;
                task.lastProgressTick = now;
            } else if (now - task.startTick >= state.planningTimeout) {
                finishExternalTask(task.id, epoch, TaskOutcome.PLANNING_TIMEOUT, "PLANNING_TIMEOUT");
                return;
            }
        }
        task.observe(progress, now);
        if (status == Status.RUNNING && now - task.lastProgressTick >= STUCK_TIMEOUT) {
            finishExternalTask(task.id, epoch, TaskOutcome.STUCK_TIMEOUT, "STUCK_TIMEOUT");
        }
    }

    private void finishDrops(ExternalTaskState state, ExternalTaskState.Task task, DropObservation drops) {
        if (drops != null && drops.targetInventoryCount() > task.entryInventoryTargetCount) {
            task.pickupObservedDuringFinalization = true;
        }
        boolean confirmed = confirmedDelta(task) >= task.count;
        long finalizingTicks = state.activeWorldTick - task.finalizingTick;
        boolean timedOut = finalizingTicks >= FINALIZING_DROPS_TIMEOUT;
        boolean noPendingDrop = drops != null && finalizingTicks > FINALIZING_DROPS_REPLICATION_GRACE_TICKS
                && !drops.relevantDropsNearby() && !task.pickupObservedDuringFinalization;
        if (confirmed || timedOut || noPendingDrop) {
            TaskOutcome outcome = confirmed ? TaskOutcome.COMPLETED_CONFIRMED : TaskOutcome.COMPLETED_UNCONFIRMED;
            String reason = confirmed ? "CONFIRMED_DROPS" : timedOut ? "FINALIZING_DROPS_TIMEOUT" : "NO_PENDING_DROPS";
            finishExternalTask(task.id, epoch, outcome, reason);
        }
    }

    private int confirmedDelta(ExternalTaskState.Task task) {
        return report().confirmedTargetCount() - task.confirmedBaseline;
    }

    /** Trusted local lifecycle notification. The task ID and epoch fence delayed terminal events. */
    public boolean finishExternalTask(String taskId, long taskEpoch, TaskOutcome outcome, String reason) {
        ExternalTaskState state = externalState();
        if (taskEpoch != epoch || !matchesActiveTask(state, taskId)) return false;
        Objects.requireNonNull(outcome, "outcome");
        if (outcome == TaskOutcome.CANCELLED_BY_GUARD) {
            acquireSurvivalGuard(reason);
            return true;
        }
        boolean keepSequence = sequenceTask && outcome == TaskOutcome.COMPLETED_CONFIRMED;
        closeExternalTask(outcome, reason, () -> {
            switch (outcome) {
                case CANCELLED_BY_HUMAN -> {
                    humanHold = ControlManager.HumanHold.CANCELLED;
                    status = Status.BLOCKED;
                }
                case TASK_LEASE_EXPIRED, CANCELLED_BY_RESPAWN -> status = Status.AWAITING_EXPLICIT_COMMAND;
                default -> status = Status.IDLE;
            }
            blockReason = status == Status.BLOCKED ? reason : null;
            this.taskId = null;
            if (!keepSequence) advanceEpoch();
        });
        return true;
    }

    private void closeExternalTask(TaskOutcome outcome, String reason, Runnable transition) {
        if (!hasExternalTask()) {
            transition.run();
            return;
        }
        var task = external.active;
        var token = new Token(taskId, epoch);
        boolean sequenced = sequenceTask;
        try {
            external.receipts.withTerminalFence(() -> {
                try {
                    external.receipts.drain(token, external.activeWorldTick, !leaseExpired(external));
                } finally {
                    int delta = confirmedDelta(task);
                    var terminal = outcome;
                    String terminalReason = reason;
                    if (sequenced && outcome == TaskOutcome.COMPLETED_CONFIRMED && !sequenceQuota.getAsBoolean()) {
                        terminal = TaskOutcome.COMPLETED_UNCONFIRMED;
                        terminalReason = "SESSION_PROOF_UNAVAILABLE";
                    }
                    if (!sequenced && (outcome == TaskOutcome.COMPLETED_CONFIRMED
                            || outcome == TaskOutcome.COMPLETED_UNCONFIRMED)) {
                        if (delta >= task.count) {
                            terminal = TaskOutcome.COMPLETED_CONFIRMED;
                            terminalReason = "CONFIRMED_DROPS";
                        } else {
                            terminal = TaskOutcome.COMPLETED_UNCONFIRMED;
                            if (outcome == TaskOutcome.COMPLETED_CONFIRMED) terminalReason = "UNCONFIRMED_DROPS";
                        }
                    }
                    external.last = new ExternalTaskState.Finished(task.id, terminal,
                            blank(terminalReason) ? terminal.name() : terminalReason, task.mined, delta);
                    external.active = null;
                    if (sequenced) strictSettle = true;
                    if (sequenced || switch (terminal) {
                        case CANCELLED_BY_HUMAN, CANCELLED_BY_GUARD, CANCELLED_BY_STOP,
                                CANCELLED_BY_RESPAWN, CANCELLED_BY_DEATH -> true;
                        default -> false;
                    }) external.settling = new ExternalTaskState.Settling(token, external.activeWorldTick);
                    try {
                        transition.run();
                    } finally {
                        sequenceTask = false;
                        sequenceQuota = () -> false;
                        external.receipts.release(token);
                    }
                }
            });
        } finally {
            external.baritone.cancelBaritoneRoute();
        }
    }

    public StatusSnapshot statusSnapshot() {
        return statusSnapshot(externalState().world.baritone());
    }

    public StatusSnapshot statusSnapshot(StatusSnapshot.BaritoneStatus baritone) {
        ExternalTaskState state = externalState();
        var active = state.active;
        var last = state.last;
        var reading = state.world;
        ControlOwner owner = controlOwner();
        return new StatusSnapshot(state.sessionId, epoch, owner, humanHold, status,
                reading.inWorld(), reading.paused(), state.inputReady(), state.activeWorldTick,
                owner == ControlOwner.GUARD, reading.threatPresent(), reading.manualMovementActive(),
                Objects.requireNonNull(baritone), active == null ? null : active.id, active == null ? null : active.block,
                active == null ? null : active.count, active == null ? null : active.radius,
                active == null ? null : active.mined,
                active == null ? null : Math.max(0L, active.leaseDeadline - state.activeWorldTick),
                last == null ? null : last.id(), last == null ? null : last.outcome(),
                last == null ? null : last.reason(), last == null ? null : last.mined(),
                last == null ? null : last.confirmedDelta());
    }

    private void advanceEpoch() {
        boolean idleSequence = sequenceLease && !sequenceTask;
        sequenceLease = false;
        epoch++;
        if (external != null) external.commandIds.clear();
        if (idleSequence && !hasExternalTask() && !external.baritone.isExternalBusy()) {
            external.baritone.cancelBaritoneRoute();
        }
    }

    ControlOwner controlOwner() {
        if (humanHold != ControlManager.HumanHold.NONE) return ControlOwner.HUMAN;
        if (guardMode != GuardMode.NONE) return ControlOwner.GUARD;
        return sequenceLease || currentToken() != null ? ControlOwner.AGENT : ControlOwner.NONE;
    }

    private boolean activeTaskStatus() {
        return status == Status.PLANNING || status == Status.RUNNING || status == Status.FINALIZING_DROPS;
    }

    ControlManager.HumanHold humanHold() { return humanHold; }
    void setHumanHold(ControlManager.HumanHold hold) { humanHold = hold; }

    /** Compatibility for Stage A callers. Use tryStartMining for typed rejection. */
    public Token startMining(String itemId, int goalCount, int tickBudget) {
        return tryStartMining(itemId, goalCount, tickBudget).token();
    }

    /**
     * Must be called ONLY for an independently verified mined-item pickup.
     * Chest transfers/crafting must use onVerifiedNonMiningInventoryChange.
     */
    public void onVerifiedMiningPickup(String itemId) {
        if (!canAcceptVerifiedPickups() || guardMode != GuardMode.NONE) return;
        Objects.requireNonNull(itemId, "itemId");
        int previous = observedInventory.getOrDefault(itemId, 0);
        int now = world.inventoryCount(itemId);
        if (now > previous) confirmedMined.merge(itemId, now - previous, Integer::sum);
        observedInventory.put(itemId, now);
        if (!hasExternalTask() && confirmedMined(targetItem) >= goal) {
            status = Status.COMPLETED;
            world.stopTaskMovement();
        }
    }

    /** Update observed inventory after verified non-mining changes: chest/craft/drop. */
    public void onVerifiedNonMiningInventoryChange(String itemId) {
        if (canAcceptVerifiedPickups() || guardMode != GuardMode.NONE) {
            observedInventory.put(Objects.requireNonNull(itemId), world.inventoryCount(itemId));
        }
    }

    public void tick() {
        if (hasExternalTask()) return;
        if (guardMode == GuardMode.ACTIVE || guardMode == GuardMode.OVERRIDDEN) return;
        if (guardMode != GuardMode.NONE) {
            world.performGuardStep();
            if (world.isGuardSafetyRestored()) releaseGuardAfterRevalidation();
            return;
        }
        if (status != Status.RUNNING) return;
        if (!world.hasUsablePickaxe()) {
            blockReason = "PICKAXE_BROKEN";
            status = Status.BLOCKED;
            world.stopTaskMovement();
            return;
        }
        elapsedTicks++;
        if (elapsedTicks >= maxTicks) {
            status = Status.TIMEOUT_STOPPED;
            world.stopTaskMovement();
        }
    }

    /** SOFT_PAUSE requires the WorldPort to send the actual navigation pause. */
    public void softPauseForGuard() {
        if (guardMode != GuardMode.NONE || status == Status.EMERGENCY_STOPPED) return;
        if (hasExternalTask()) {
            acquireSurvivalGuard("GUARD_SOFT_PAUSE");
            return;
        }
        preGuardStatus = status;
        guardMode = GuardMode.SOFT_PAUSE;
        advanceEpoch();
        status = Status.GUARD_PAUSED;
        world.pauseTaskMovement();
    }

    /** HARD_HANDOFF completely gives navigation control to safety Guard. */
    public void hardHandoffToGuard() {
        if (status == Status.EMERGENCY_STOPPED || guardMode == GuardMode.HARD_HANDOFF) return;
        if (hasExternalTask()) {
            acquireSurvivalGuard("GUARD_HARD_HANDOFF");
            return;
        }
        if (guardMode == GuardMode.NONE) preGuardStatus = status;
        guardMode = GuardMode.HARD_HANDOFF;
        advanceEpoch();
        status = Status.GUARD_HANDOFF;
        world.stopTaskMovement();
    }

    private void releaseGuardAfterRevalidation() {
        // Called only from the Guard's own tick after the safety predicate is true.
        guardMode = GuardMode.NONE;
        advanceEpoch(); // Never revive a pre-handoff command token.
        if (preGuardStatus != Status.RUNNING) {
            status = preGuardStatus; // Don't resurrect finished, blocked or timed-out work.
            return;
        }
        if (!world.hasUsablePickaxe()) {
            status = Status.BLOCKED;
            blockReason = "PICKAXE_BROKEN";
            world.stopTaskMovement();
            return;
        }
        status = Status.RUNNING;
        world.resumeOrReplanTaskMovement();
    }

    /**
     * ONLY the physical/local user control adapter may call this method.
     * Never map it to an AI/MCP tool or untrusted network command.
     */
    public void onLocalUserEmergencyStop() {
        if (status == Status.EMERGENCY_STOPPED) return;
        String reason = "USER_EMERGENCY_STOP";
        try {
            boolean clearTask = hasExternalTask();
            closeExternalTask(TaskOutcome.CANCELLED_BY_HUMAN, reason, () -> {
                advanceEpoch();
                humanHold = ControlManager.HumanHold.EMERGENCY_STOP;
                guardMode = guardMode == GuardMode.ACTIVE || guardMode == GuardMode.OVERRIDDEN
                        ? GuardMode.OVERRIDDEN : GuardMode.NONE;
                status = Status.EMERGENCY_STOPPED;
                blockReason = reason;
                if (clearTask) taskId = null;
            });
        } finally {
            world.stopAllMovement();
        }
    }

    /** Local-user-only reset. An AI command cannot restart emergency-stopped work. */
    public void onLocalUserClearEmergencyStop() {
        if (status != Status.EMERGENCY_STOPPED) return;
        resetLocalControl();
    }

    void resetLocalControl() {
        advanceEpoch();
        humanHold = ControlManager.HumanHold.NONE;
        guardMode = GuardMode.NONE;
        status = Status.IDLE;
        blockReason = null;
        taskId = null;
    }

    /**
     * Stage C1 additive entry point, called ONLY by {@link ControlManager} under
     * its monitor. Advances controlEpoch (the single epoch source) so that every
     * previously issued Token becomes stale. A RUNNING task is stopped as BLOCKED
     * with {@code reason}; a task parked behind the Guard is re-marked BLOCKED so
     * that Guard release can never resume it. The Guard's own movement and an
     * EMERGENCY_STOPPED latch are preserved.
     *
     * @return true if a running or Guard-parked task was revoked
     */
    public boolean revokeTaskControl(String reason) {
        return revokeTaskControl(reason, TaskOutcome.CANCELLED_BY_STOP);
    }

    boolean revokeTaskControl(String reason, TaskOutcome outcome) {
        Objects.requireNonNull(reason, "reason");
        if (hasExternalTask()) {
            return finishExternalTask(external.active.id, epoch, outcome, reason);
        }
        advanceEpoch();
        if (guardMode == GuardMode.NONE) {
            if (status != Status.RUNNING) return false;
            status = Status.BLOCKED;
            blockReason = reason;
            world.stopTaskMovement();
            return true;
        }
        if (preGuardStatus != Status.RUNNING) return false;
        preGuardStatus = Status.BLOCKED;
        blockReason = reason;
        // SOFT_PAUSE only paused the task route: cancel it, or unpausing on Guard
        // release would let the old task navigation continue. HARD_HANDOFF has
        // already cancelled task movement and now runs the Guard's own route.
        if (guardMode == GuardMode.SOFT_PAUSE) world.stopTaskMovement();
        return true;
    }

    boolean hasRunningOrParkedTask() {
        return guardMode == GuardMode.NONE ? sequenceLease || activeTaskStatus() : preGuardStatus == Status.RUNNING;
    }

    boolean hasExternalTask() { return external != null && external.active != null; }

    void acquireSurvivalGuard(String reason) {
        try {
            closeExternalTask(TaskOutcome.CANCELLED_BY_GUARD, reason, () -> {
                advanceEpoch();
                taskId = null;
                preGuardStatus = Status.IDLE;
                guardMode = GuardMode.ACTIVE;
                status = Status.GUARD_ACTIVE;
                blockReason = reason;
            });
        } finally {
            world.stopAllMovement();
        }
    }

    void releaseSurvivalGuard(boolean humanOverride, String reason) {
        advanceEpoch();
        guardMode = humanOverride ? GuardMode.OVERRIDDEN : GuardMode.NONE;
        status = humanOverride ? Status.BLOCKED : Status.AWAITING_EXPLICIT_COMMAND;
        blockReason = humanOverride ? reason : null;
        world.stopAllMovement();
    }

    boolean clearAwaitingExplicitCommand() {
        if (status != Status.AWAITING_EXPLICIT_COMMAND || controlOwner() != ControlOwner.NONE) return false;
        advanceEpoch();
        status = Status.IDLE;
        return true;
    }

    public StopResult stopTask(Token token) {
        if (taskId == null) return StopResult.NO_ACTIVE_TASK;
        if (token == null || !taskId.equals(token.taskId()) || epoch != token.controlEpoch()) {
            return StopResult.STALE_COMMAND;
        }
        if (guardMode != GuardMode.NONE) return StopResult.GUARD_OWNS_CONTROL;
        if (hasExternalTask()) {
            finishExternalTask(external.active.id, epoch, TaskOutcome.CANCELLED_BY_STOP, "STOP_REQUESTED");
            return StopResult.ACCEPTED;
        }
        if (status != Status.RUNNING) return StopResult.NO_ACTIVE_TASK;
        status = Status.BLOCKED;
        blockReason = "STOP_REQUESTED";
        world.stopTaskMovement();
        return StopResult.ACCEPTED;
    }

    /** Issued only for a running task or a C3 task in planning. */
    public Token currentToken() {
        if (!activeTaskStatus() || guardMode != GuardMode.NONE || taskId == null) return null;
        return new Token(taskId, epoch);
    }

    public TaskReport report() {
        return new TaskReport(taskId, status, targetItem, goal, confirmedMined(targetItem),
                elapsedTicks, blockReason, epoch, guardMode);
    }
    /** Legacy Stage B attribution sees a live C3 task as RUNNING. */
    public Status status() { return canAcceptVerifiedPickups() ? Status.RUNNING : status; }
    private boolean canAcceptVerifiedPickups() { return activeTaskStatus(); }
    public String blockReason() { return blockReason; }
    public int confirmedMined(String itemId) { return confirmedMined.getOrDefault(itemId, 0); }
    public int elapsedTicks() { return elapsedTicks; }
    public boolean guardOwnsControl() {
        return guardMode == GuardMode.HARD_HANDOFF || guardMode == GuardMode.ACTIVE;
    }
    public GuardMode guardMode() { return guardMode; }
}
