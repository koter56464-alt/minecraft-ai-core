package dev.mcaicore;

public record StatusSnapshot(
        String sessionId, long controlEpoch, ControlOwner owner, ControlManager.HumanHold hold,
        CoreEngine.Status status, boolean inWorld, boolean paused, boolean inputReady,
        long activeWorldTick, boolean guardActive, boolean threatPresent, boolean manualMovementActive,
        BaritoneStatus baritone, String activeTaskId, String targetBlockId, Integer targetCount,
        Integer maxRadius, Integer minedCount, Long leaseExpiresInTicks, String lastTaskId,
        TaskOutcome lastTaskOutcome, String lastTaskReason, Integer lastTaskMined,
        Integer lastTaskConfirmedDelta) {
    public record BaritoneStatus(boolean goalActive, boolean pathing, boolean issued) {
        public static final BaritoneStatus INACTIVE = new BaritoneStatus(false, false, false);
    }
}
