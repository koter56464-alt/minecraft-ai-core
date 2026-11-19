package dev.mcaicore;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Isolated domain prototype. No Fabric/Baritone runtime is linked in Stage A/B. */
public final class CoreEngine {
    public enum Status {
        IDLE, RUNNING, GUARD_PAUSED, GUARD_HANDOFF,
        COMPLETED, TIMEOUT_STOPPED, BLOCKED, EMERGENCY_STOPPED,
        GUARD_ACTIVE, AWAITING_EXPLICIT_COMMAND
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

    private final WorldPort world;
    private final Map<String, Integer> observedInventory = new HashMap<>();
    private final Map<String, Integer> confirmedMined = new HashMap<>();
    private Status status = Status.IDLE;
    private Status preGuardStatus = Status.IDLE;
    private GuardMode guardMode = GuardMode.NONE;
    private String blockReason;
    private UUID taskId;
    private long epoch;
    private int elapsedTicks;
    private int maxTicks;
    private String targetItem;
    private int goal;

    public CoreEngine(WorldPort world) { this.world = Objects.requireNonNull(world); }

    /** Preferred API for the AI bridge: BUSY is a typed outcome, never an exception. */
    public StartResult tryStartMining(String itemId, int goalCount, int tickBudget) {
        if (status == Status.RUNNING || guardMode != GuardMode.NONE
                || status == Status.EMERGENCY_STOPPED) {
            return new StartResult(StartOutcome.BUSY, null, status);
        }
        if (itemId == null || itemId.isBlank() || goalCount <= 0 || tickBudget <= 0) {
            throw new IllegalArgumentException("Invalid task");
        }
        // Read snapshot BEFORE modifying the previous task's state. Invalid world
        // adapters must not destroy a previous report due to an incomplete snapshot.
        Map<String, Integer> initial = Map.copyOf(
                Objects.requireNonNull(world.inventorySnapshot(), "inventorySnapshot"));
        taskId = UUID.randomUUID();
        epoch++;
        elapsedTicks = 0;
        maxTicks = tickBudget;
        targetItem = itemId;
        goal = goalCount;
        blockReason = null;
        observedInventory.clear();
        confirmedMined.clear();
        observedInventory.putAll(initial);
        status = Status.RUNNING;
        return new StartResult(StartOutcome.ACCEPTED, new Token(taskId, epoch), status);
    }

    /** Compatibility for Stage A callers. Use tryStartMining for typed rejection. */
    public Token startMining(String itemId, int goalCount, int tickBudget) {
        return tryStartMining(itemId, goalCount, tickBudget).token();
    }

    /**
     * Must be called ONLY for an independently verified mined-item pickup.
     * Chest transfers/crafting must use onVerifiedNonMiningInventoryChange.
     */
    public void onVerifiedMiningPickup(String itemId) {
        if (status != Status.RUNNING || guardMode != GuardMode.NONE) return;
        Objects.requireNonNull(itemId, "itemId");
        int previous = observedInventory.getOrDefault(itemId, 0);
        int now = world.inventoryCount(itemId);
        if (now > previous) confirmedMined.merge(itemId, now - previous, Integer::sum);
        observedInventory.put(itemId, now);
        if (confirmedMined(targetItem) >= goal) {
            status = Status.COMPLETED;
            world.stopTaskMovement();
        }
    }

    /** Update observed inventory after verified non-mining changes: chest/craft/drop. */
    public void onVerifiedNonMiningInventoryChange(String itemId) {
        if (status == Status.RUNNING || guardMode != GuardMode.NONE) {
            observedInventory.put(Objects.requireNonNull(itemId), world.inventoryCount(itemId));
        }
    }

    public void tick() {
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
        preGuardStatus = status;
        guardMode = GuardMode.SOFT_PAUSE;
        epoch++;
        status = Status.GUARD_PAUSED;
        world.pauseTaskMovement();
    }

    /** HARD_HANDOFF completely gives navigation control to safety Guard. */
    public void hardHandoffToGuard() {
        if (status == Status.EMERGENCY_STOPPED || guardMode == GuardMode.HARD_HANDOFF) return;
        if (guardMode == GuardMode.NONE) preGuardStatus = status;
        guardMode = GuardMode.HARD_HANDOFF;
        epoch++;
        status = Status.GUARD_HANDOFF;
        world.stopTaskMovement();
    }

    private void releaseGuardAfterRevalidation() {
        // Called only from the Guard's own tick after the safety predicate is true.
        guardMode = GuardMode.NONE;
        epoch++; // Never revive a pre-handoff command token.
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
        epoch++;
        guardMode = guardMode == GuardMode.ACTIVE || guardMode == GuardMode.OVERRIDDEN
                ? GuardMode.OVERRIDDEN : GuardMode.NONE;
        status = Status.EMERGENCY_STOPPED;
        blockReason = "USER_EMERGENCY_STOP";
        world.stopAllMovement();
    }

    /** Local-user-only reset. An AI command cannot restart emergency-stopped work. */
    public void onLocalUserClearEmergencyStop() {
        if (status != Status.EMERGENCY_STOPPED) return;
        epoch++;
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
        Objects.requireNonNull(reason, "reason");
        epoch++;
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
        return guardMode == GuardMode.NONE ? status == Status.RUNNING : preGuardStatus == Status.RUNNING;
    }

    void acquireSurvivalGuard(String reason) {
        epoch++;
        taskId = null;
        preGuardStatus = Status.IDLE;
        guardMode = GuardMode.ACTIVE;
        status = Status.GUARD_ACTIVE;
        blockReason = reason;
        world.stopAllMovement();
    }

    void releaseSurvivalGuard(boolean humanOverride, String reason) {
        epoch++;
        guardMode = humanOverride ? GuardMode.OVERRIDDEN : GuardMode.NONE;
        status = humanOverride ? Status.BLOCKED : Status.AWAITING_EXPLICIT_COMMAND;
        blockReason = humanOverride ? reason : null;
        world.stopAllMovement();
    }

    void clearSurvivalOverride() {
        epoch++;
        guardMode = GuardMode.NONE;
        status = Status.AWAITING_EXPLICIT_COMMAND;
        blockReason = null;
    }

    public StopResult stopTask(Token token) {
        if (taskId == null) return StopResult.NO_ACTIVE_TASK;
        if (token == null || !taskId.equals(token.taskId()) || epoch != token.controlEpoch()) {
            return StopResult.STALE_COMMAND;
        }
        if (guardMode != GuardMode.NONE) return StopResult.GUARD_OWNS_CONTROL;
        if (status != Status.RUNNING) return StopResult.NO_ACTIVE_TASK;
        status = Status.BLOCKED;
        blockReason = "STOP_REQUESTED";
        world.stopTaskMovement();
        return StopResult.ACCEPTED;
    }

    /** Issued only for a running task, after current control epoch is validated. */
    public Token currentToken() {
        if (status != Status.RUNNING || guardMode != GuardMode.NONE || taskId == null) return null;
        return new Token(taskId, epoch);
    }

    public TaskReport report() {
        return new TaskReport(taskId, status, targetItem, goal, confirmedMined(targetItem),
                elapsedTicks, blockReason, epoch, guardMode);
    }
    public Status status() { return status; }
    public String blockReason() { return blockReason; }
    public int confirmedMined(String itemId) { return confirmedMined.getOrDefault(itemId, 0); }
    public int elapsedTicks() { return elapsedTicks; }
    public boolean guardOwnsControl() {
        return guardMode == GuardMode.HARD_HANDOFF || guardMode == GuardMode.ACTIVE;
    }
    public GuardMode guardMode() { return guardMode; }
}
