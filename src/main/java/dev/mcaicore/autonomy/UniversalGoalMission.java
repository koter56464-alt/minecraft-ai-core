package dev.mcaicore.autonomy;

import dev.mcaicore.C4OakMission;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.TaskOutcome;
import dev.mcaicore.autonomy.ResourceDependencyPlanner.PlanResult;
import dev.mcaicore.autonomy.ResourceDependencyPlanner.PlanStep;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Event-driven, multi-step autonomous goal coordinator executing under the existing
 * {@link CoreEngine} external task lease and {@link dev.mcaicore.ControlManager} lock.
 *
 * <p>Supports recursive dependency planning, step-level progress tracking, bounded replanning
 * when world state changes, and strict fail-closed cancellation on human override, F8, Guard
 * preemption, or lease loss. Pure Java 21 domain logic.
 */
public final class UniversalGoalMission {
    public static final int MAX_REPLANS = 3;
    public static final int DEFAULT_SEARCH_RADIUS = 24;
    public static final int MAX_SEARCH_RADIUS = 48;

    public enum Phase { IDLE, PLANNING, EXECUTING, SUCCEEDED, FAILED, CANCELLED }

    public enum StepOutcome { RUNNING, STEP_COMPLETED, REPLAN_NEEDED, FAILED }

    public record StepTickResult(StepOutcome outcome, String detail) {
        public static final StepTickResult RUNNING = new StepTickResult(StepOutcome.RUNNING, null);
        public static final StepTickResult COMPLETED = new StepTickResult(StepOutcome.STEP_COMPLETED, null);
        public static StepTickResult replan(String why) { return new StepTickResult(StepOutcome.REPLAN_NEEDED, why); }
        public static StepTickResult failed(String why) { return new StepTickResult(StepOutcome.FAILED, why); }
    }

    public record State(
            Phase phase,
            String targetItem,
            int targetCount,
            int currentCount,
            int stepIndex,
            int totalSteps,
            String currentStepSummary,
            String reason) {
        public static final State IDLE = new State(Phase.IDLE, null, 0, 0, 0, 0, null, null);
    }

    /** Client-side step actuator implemented by the Fabric adapter. */
    public interface Actuator {
        Map<String, Integer> inventorySnapshot();
        boolean hasNearbyCraftingTable();
        void beginStep(PlanStep step, int searchRadius, long tick);
        StepTickResult tickStep(PlanStep step, long tick);
        void pause();
        void stop();
    }

    private final CoreEngine engine;
    private final Actuator actuator;
    private final ResourceDependencyPlanner planner;
    private final Consumer<String> feedback;

    private Phase phase = Phase.IDLE;
    private String session;
    private String taskId;
    private long epoch;
    private long renewAt;
    private String targetItem;
    private int targetCount;
    private int searchRadius = DEFAULT_SEARCH_RADIUS;
    private List<PlanStep> steps = List.of();
    private int stepIndex;
    private int replans;
    private String reason;
    private boolean stepStarted;

    public UniversalGoalMission(CoreEngine engine, Actuator actuator, Consumer<String> feedback) {
        this(engine, actuator, new ResourceDependencyPlanner(), feedback);
    }

    public UniversalGoalMission(CoreEngine engine, Actuator actuator,
                                ResourceDependencyPlanner planner, Consumer<String> feedback) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.actuator = Objects.requireNonNull(actuator, "actuator");
        this.planner = Objects.requireNonNull(planner, "planner");
        this.feedback = feedback != null ? feedback : ignored -> { };
    }

    public boolean active() {
        return phase == Phase.PLANNING || phase == Phase.EXECUTING;
    }

    public boolean owns(StatusSnapshot snapshot) {
        return active() && taskId != null && snapshot != null
                && taskId.equals(snapshot.activeTaskId())
                && Objects.equals(session, snapshot.sessionId())
                && epoch == snapshot.controlEpoch();
    }

    public State state() {
        int currentCount = 0;
        if (targetItem != null) {
            var inv = actuator.inventorySnapshot();
            if (inv != null) currentCount = inv.getOrDefault(targetItem, 0);
        }
        String stepSummary = (active() && stepIndex >= 0 && stepIndex < steps.size())
                ? steps.get(stepIndex).summary() : null;
        return new State(phase, targetItem, targetCount, currentCount,
                Math.min(stepIndex + (active() ? 1 : 0), steps.size()), steps.size(), stepSummary, reason);
    }

    public boolean start(String requestedSession, long requestedEpoch,
                         String rawTargetItem, int desiredTotalCount, int radius) {
        if (active()) {
            feedback.accept("GOAL_ALREADY_ACTIVE");
            return false;
        }
        String normalized = RecipeCatalog.normalizeItemId(rawTargetItem);
        if (normalized == null) {
            feedback.accept("INVALID_ITEM_ID");
            return false;
        }
        int clampedRadius = Math.clamp(radius, 4, MAX_SEARCH_RADIUS);
        var snapshot = engine.statusSnapshot();
        if (!snapshot.inputReady()) { feedback.accept("INPUT_NOT_READY"); return false; }
        if (snapshot.paused()) { feedback.accept("PAUSED"); return false; }
        if (snapshot.threatPresent()) { feedback.accept("THREAT_PRESENT"); return false; }
        if (snapshot.manualMovementActive()) { feedback.accept("HUMAN_INPUT_ACTIVE"); return false; }
        if (requestedEpoch != snapshot.controlEpoch()) { feedback.accept("STALE_EPOCH"); return false; }
        if (!Objects.equals(requestedSession, snapshot.sessionId())) { feedback.accept("SESSION_MISMATCH"); return false; }

        PlanResult plan = planner.plan(normalized, desiredTotalCount,
                actuator.inventorySnapshot(), actuator.hasNearbyCraftingTable());
        if (!plan.ok()) {
            feedback.accept(plan.failureReason());
            return false;
        }
        if (plan.steps().isEmpty()) {
            targetItem = plan.targetItem();
            targetCount = plan.targetCount();
            steps = List.of();
            stepIndex = 0;
            phase = Phase.SUCCEEDED;
            reason = "ALREADY_SATISFIED";
            return true;
        }

        String nextTask = "goal-" + UUID.randomUUID();
        var result = engine.startPrototypeOakTask(requestedSession, requestedEpoch, nextTask,
                Math.clamp(desiredTotalCount, 1, 64), clampedRadius);
        if (!result.accepted()) {
            feedback.accept("ENGINE_" + result.rejection());
            return false;
        }

        session = requestedSession;
        taskId = nextTask;
        epoch = engine.statusSnapshot().controlEpoch();
        renewAt = snapshot.activeWorldTick() + C4OakMission.RENEW_INTERVAL;
        targetItem = plan.targetItem();
        targetCount = plan.targetCount();
        searchRadius = clampedRadius;
        steps = plan.steps();
        stepIndex = 0;
        replans = 0;
        stepStarted = false;
        reason = null;
        phase = Phase.EXECUTING;
        return true;
    }

    public void cancel(String why) {
        if (!active()) return;
        try {
            actuator.stop();
        } finally {
            phase = Phase.CANCELLED;
            reason = why;
            stepStarted = false;
        }
    }

    public void tick() {
        if (!active()) return;
        var snapshot = engine.statusSnapshot();
        if (!owns(snapshot) || snapshot.owner() != ControlOwner.AGENT) {
            cancel("CONTROL_REVOKED");
            return;
        }
        long now = snapshot.activeWorldTick();
        if (snapshot.paused()) {
            actuator.pause();
            return;
        }
        if (snapshot.leaseExpiresInTicks() <= 0) {
            finish(Phase.CANCELLED, "TASK_LEASE_EXPIRED", TaskOutcome.TASK_LEASE_EXPIRED);
            return;
        }
        if (!snapshot.inputReady() || snapshot.threatPresent() || snapshot.manualMovementActive()) {
            finish(Phase.CANCELLED, "CONTROL_UNAVAILABLE", TaskOutcome.CANCELLED_BY_STOP);
            return;
        }
        if (now >= renewAt) {
            var renewed = engine.renewExternalTask(session, epoch, UUID.randomUUID().toString(), taskId);
            if (!renewed.accepted()) {
                if (owns(engine.statusSnapshot())) {
                    finish(Phase.CANCELLED, "LEASE_RENEWAL_REJECTED", TaskOutcome.CANCELLED_BY_STOP);
                } else {
                    cancel("LEASE_RENEWAL_REJECTED");
                }
                return;
            }
            renewAt = now + C4OakMission.RENEW_INTERVAL;
        }

        // Check if overall target is already satisfied in live inventory.
        int haveTarget = actuator.inventorySnapshot().getOrDefault(targetItem, 0);
        if (haveTarget >= targetCount) {
            finish(Phase.SUCCEEDED, "GOAL_REACHED", TaskOutcome.COMPLETED_CONFIRMED);
            return;
        }

        if (stepIndex >= steps.size()) {
            // Re-evaluate remaining deficit cleanly once all steps completed.
            if (!replan("POST_PLAN_DEFICIT", now)) {
                finish(Phase.FAILED, "GOAL_INCOMPLETE_AFTER_PLAN", TaskOutcome.PATH_FAILED);
            }
            return;
        }

        PlanStep current = steps.get(stepIndex);
        if (!stepStarted) {
            actuator.beginStep(current, searchRadius, now);
            stepStarted = true;
        }

        StepTickResult res = actuator.tickStep(current, now);
        switch (res.outcome()) {
            case RUNNING -> { }
            case STEP_COMPLETED -> {
                actuator.stop();
                stepIndex++;
                stepStarted = false;
                int afterHave = actuator.inventorySnapshot().getOrDefault(targetItem, 0);
                if (afterHave >= targetCount) {
                    finish(Phase.SUCCEEDED, "GOAL_REACHED", TaskOutcome.COMPLETED_CONFIRMED);
                }
            }
            case REPLAN_NEEDED -> {
                actuator.stop();
                if (!replan(res.detail() != null ? res.detail() : "STEP_REPLAN", now)) {
                    finish(Phase.FAILED, res.detail() != null ? res.detail() : "REPLAN_EXHAUSTED",
                            TaskOutcome.PATH_FAILED);
                }
            }
            case FAILED -> finish(Phase.FAILED,
                    res.detail() != null ? res.detail() : "STEP_FAILED", TaskOutcome.PATH_FAILED);
        }
    }

    private boolean replan(String why, long now) {
        if (replans >= MAX_REPLANS) return false;
        replans++;
        PlanResult next = planner.plan(targetItem, targetCount,
                actuator.inventorySnapshot(), actuator.hasNearbyCraftingTable());
        if (!next.ok()) {
            reason = next.failureReason();
            return false;
        }
        steps = next.steps();
        stepIndex = 0;
        stepStarted = false;
        reason = "REPLAN:" + why;
        return true;
    }

    private void finish(Phase terminal, String why, TaskOutcome outcome) {
        try {
            actuator.stop();
        } finally {
            engine.finishExternalTask(taskId, epoch, outcome, why);
            phase = terminal;
            reason = why;
            stepStarted = false;
        }
    }
}
