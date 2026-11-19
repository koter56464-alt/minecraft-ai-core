package dev.mcaicore;

import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** Stage A/B regression attacks. Uses only the fake WorldPort, never Minecraft. */
class Round2AttackTest {
    private static final String DIAMOND = "minecraft:diamond";
    private static final String IRON = "minecraft:raw_iron";
    private static final String COAL = "minecraft:coal";

    @Test
    void chestTransferIsNotCountedAsMining() {
        FakeWorld w = new FakeWorld();
        CoreEngine c = new CoreEngine(w);
        c.startMining(DIAMOND, 2, 50);
        w.gain(DIAMOND, 9);                     // chest transfer, not mining
        c.onVerifiedNonMiningInventoryChange(DIAMOND);
        c.onVerifiedMiningPickup(DIAMOND);       // no new verified mined units
        assertEquals(0, c.confirmedMined(DIAMOND));
        assertEquals(CoreEngine.Status.RUNNING, c.status());
        assertEquals(9, w.inventoryCount(DIAMOND));
    }

    @Test
    void doubleStartIsBusyNotAnExceptionAndDoesNotReplaceRunningReport() {
        FakeWorld w = new FakeWorld();
        CoreEngine c = new CoreEngine(w);
        CoreEngine.StartResult first = c.tryStartMining(DIAMOND, 6, 50);
        assertEquals(CoreEngine.StartOutcome.ACCEPTED, first.outcome());
        w.gain(DIAMOND, 2);
        c.onVerifiedMiningPickup(DIAMOND);
        c.tick();
        CoreEngine.TaskReport before = c.report();

        CoreEngine.StartResult second = assertDoesNotThrow(() -> c.tryStartMining(IRON, 99, 2));
        assertEquals(CoreEngine.StartOutcome.BUSY, second.outcome());
        assertNull(second.token(), "Busy must not leak a fresh control token");
        assertEquals(before, c.report(), "First task ID, counters and report must survive");
        assertEquals(CoreEngine.StopResult.ACCEPTED, c.stopTask(first.token()));
        assertEquals(2, c.confirmedMined(DIAMOND));
    }

    @Test
    void physicalUserEmergencyStopOverridesGuardAndStopsAllBaritone() {
        FakeWorld w = new FakeWorld();
        CoreEngine c = new CoreEngine(w);
        CoreEngine.Token old = c.startMining(DIAMOND, 6, 50);
        c.hardHandoffToGuard();
        c.tick();
        assertEquals(1, w.guardSteps);

        c.onLocalUserEmergencyStop();
        assertEquals(1, w.fullStops, "Must stop ALL Baritone movement, not task-only");
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, c.status());
        assertFalse(c.guardOwnsControl());
        c.tick();
        assertEquals(1, w.guardSteps, "Emergency stop terminates guard automation");
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, c.stopTask(old));
        assertEquals(CoreEngine.StartOutcome.BUSY, c.tryStartMining(IRON, 1, 10).outcome(),
                "AI must not restart after emergency stop without local user reset");
    }

    @Test
    void firstVerifiedIncidentalCoalPickupIsCountedIncludingInitialCoalSnapshot() {
        FakeWorld w = new FakeWorld();
        w.gain(COAL, 4); // inventory BEFORE task starts
        CoreEngine c = new CoreEngine(w);
        c.startMining(IRON, 10, 50);
        w.gain(COAL, 1);
        c.onVerifiedMiningPickup(COAL);
        assertEquals(1, c.confirmedMined(COAL), "First incidental mining pickup must not vanish");
        assertEquals(0, c.confirmedMined(IRON));
        assertEquals(CoreEngine.Status.RUNNING, c.status());
    }

    @Test
    void guardRestoresControlOnlyAfterSafeAndValidatedAndInvalidatesOldToken() {
        FakeWorld w = new FakeWorld();
        CoreEngine c = new CoreEngine(w);
        CoreEngine.Token old = c.startMining(DIAMOND, 10, 50);
        c.hardHandoffToGuard();
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, c.stopTask(old));
        c.tick();
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, c.status());
        assertEquals(0, w.replans, "Unsafe environment must not resume work");

        w.safe = true;
        c.tick();
        assertEquals(CoreEngine.Status.RUNNING, c.status());
        assertFalse(c.guardOwnsControl());
        assertEquals(1, w.replans, "After revalidation, task movement must be replanned");
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, c.stopTask(old));
        CoreEngine.Token fresh = c.currentToken();
        assertNotNull(fresh);
        assertNotEquals(old, fresh);
        assertEquals(CoreEngine.StopResult.ACCEPTED, c.stopTask(fresh));
    }

    @Test
    void guardReleaseWithBrokenPickaxeMustBlockInsteadOfResuming() {
        FakeWorld w = new FakeWorld();
        CoreEngine c = new CoreEngine(w);
        c.startMining(DIAMOND, 10, 50);
        c.hardHandoffToGuard();
        w.safe = true;
        w.pickaxe = false;
        c.tick();
        assertEquals(CoreEngine.Status.BLOCKED, c.status());
        assertEquals("PICKAXE_BROKEN", c.blockReason());
        assertEquals(0, w.replans);
    }

    @Test
    void softPauseMustInvokePhysicalPauseAndRejectOldTokenUntilSafetyReturns() {
        FakeWorld w = new FakeWorld();
        CoreEngine c = new CoreEngine(w);
        CoreEngine.Token old = c.startMining(IRON, 10, 50);
        c.softPauseForGuard();
        assertEquals(CoreEngine.Status.GUARD_PAUSED, c.status());
        assertEquals(1, w.pauses, "Soft pause must reach the navigation adapter");
        assertEquals(0, w.taskMovementStops, "A soft pause is not a hard cancellation");
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, c.stopTask(old));
        c.tick();
        assertEquals(0, w.replans);
        w.safe = true;
        c.tick();
        assertEquals(CoreEngine.Status.RUNNING, c.status());
        assertEquals(1, w.replans);
    }

    private static final class FakeWorld implements WorldPort {
        private final Map<String, Integer> inventory = new HashMap<>();
        private boolean pickaxe = true;
        private boolean safe;
        private int taskMovementStops;
        private int fullStops;
        private int pauses;
        private int replans;
        private int guardSteps;

        void gain(String item, int n) { inventory.merge(item, n, Integer::sum); }
        @Override public Map<String, Integer> inventorySnapshot() { return Map.copyOf(inventory); }
        @Override public int inventoryCount(String item) { return inventory.getOrDefault(item, 0); }
        @Override public boolean hasUsablePickaxe() { return pickaxe; }
        @Override public boolean isGuardSafetyRestored() { return safe; }
        @Override public void stopTaskMovement() { taskMovementStops++; }
        @Override public void stopAllMovement() { fullStops++; }
        @Override public void pauseTaskMovement() { pauses++; }
        @Override public void resumeOrReplanTaskMovement() { replans++; }
        @Override public void performGuardStep() { guardSteps++; }
    }
}
