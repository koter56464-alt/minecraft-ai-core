package dev.mcaicore;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/** Session-scoped C3 state. CoreEngine owns the status, token and epoch. */
final class ExternalTaskState {
    final BaritonePort baritone;
    final BlockValidationPort blocks;
    final C3TaskReceipts receipts;
    final int planningTimeout;
    final Set<String> commandIds = new HashSet<>();
    private final LinkedHashSet<String> taskIds = new LinkedHashSet<>();
    String sessionId;
    long activeWorldTick;
    CoreEngine.WorldTick world = CoreEngine.WorldTick.NOT_IN_WORLD;
    Task active;
    Finished last;
    Settling settling;

    ExternalTaskState(BaritonePort baritone, BlockValidationPort blocks, int planningTimeout, C3TaskReceipts receipts) {
        this.baritone = baritone;
        this.blocks = blocks;
        this.planningTimeout = planningTimeout;
        this.receipts = receipts;
    }

    void resetSession(String newSessionId) {
        sessionId = newSessionId;
        activeWorldTick = 0;
        last = null;
        settling = null;
        commandIds.clear();
        taskIds.clear();
    }

    boolean hasTaskId(String id) { return taskIds.contains(id); }

    void rememberTaskId(String id) {
        if (taskIds.size() == CoreEngine.TASK_ID_HISTORY_SIZE) taskIds.removeFirst();
        taskIds.add(id);
    }

    boolean inputReady() {
        return inputReadinessFailure() == null;
    }

    String inputReadinessFailure() {
        if (!world.inWorld()) return "NOT_IN_WORLD";
        if (!world.playerReady()) return "PLAYER_NOT_READY";
        if (!world.worldReady()) return "WORLD_NOT_READY";
        if (!world.baritoneReady()) return "BARITONE_NOT_READY";
        if (!world.localInputReady()) return "LOCAL_INPUT_NOT_READY";
        return activeWorldTick < CoreEngine.BOOTSTRAP_MIN_TICKS ? "BOOTSTRAP_INCOMPLETE" : null;
    }

    record Finished(String id, TaskOutcome outcome, String reason, int mined, int confirmedDelta) { }
    record Settling(CoreEngine.Token token, long terminalTick) { }

    static final class Task {
        final String id;
        final String block;
        final int count;
        final int radius;
        final long startTick;
        final int confirmedBaseline;
        long leaseDeadline;
        long lastProgressTick;
        long finalizingTick;
        int entryInventoryTargetCount;
        boolean pickupObservedDuringFinalization;
        int mined;
        private int inventoryCount;
        private CoreEngine.ProgressSample previous;
        private CoreEngine.ProgressSample positionAnchor;

        Task(String id, String block, int count, int radius, long tick, int inventoryCount, int confirmedBaseline) {
            this.id = id;
            this.block = block;
            this.count = count;
            this.radius = radius;
            this.startTick = tick;
            this.inventoryCount = inventoryCount;
            this.confirmedBaseline = confirmedBaseline;
            leaseDeadline = tick + CoreEngine.LEASE_TICKS;
        }

        void observe(CoreEngine.ProgressSample sample, long tick) {
            if (sample == null) return;
            int gain = Math.max(0, sample.targetInventoryCount() - inventoryCount);
            inventoryCount = sample.targetInventoryCount();
            mined = (int) Math.min(Integer.MAX_VALUE, (long) mined + gain);
            boolean moved = positionAnchor != null && distanceSquared(sample, positionAnchor) >= 0.0625;
            if (positionAnchor == null || moved) positionAnchor = sample;
            boolean mining = previous != null && sample.miningProgress() > previous.miningProgress();
            boolean targetChanged = previous != null
                    && !java.util.Objects.equals(sample.targetBlockKey(), previous.targetBlockKey());
            if (moved || mining || targetChanged || gain > 0) lastProgressTick = tick;
            previous = sample;
        }

        private static double distanceSquared(CoreEngine.ProgressSample a, CoreEngine.ProgressSample b) {
            double dx = a.x() - b.x();
            double dy = a.y() - b.y();
            double dz = a.z() - b.z();
            return dx * dx + dy * dy + dz * dz;
        }
    }
}
