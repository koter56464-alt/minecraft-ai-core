package dev.mcaicore;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StageAExamTest {
    private static final String DIAMOND = "minecraft:diamond";

    @Test
    void staleStopDuringRescueIsRejectedAndDoesNotCancelGuard() {
        FakeWorld world = new FakeWorld(0, true);
        CoreEngine core = new CoreEngine(world);
        CoreEngine.Token oldToken = core.startMining(DIAMOND, 5, 100);

        core.hardHandoffToGuard();
        int stopsAfterHandoff = world.taskMovementStops;
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, core.stopTask(oldToken));
        core.tick();
        core.tick();

        assertEquals(CoreEngine.Status.GUARD_HANDOFF, core.status());
        assertTrue(core.guardOwnsControl());
        assertEquals(2, world.guardSteps, "Guard must still run after obsolete stop/finally");
        assertEquals(stopsAfterHandoff, world.taskMovementStops,
                "Obsolete stop must not issue another Baritone cancellation");
    }

    @Test
    void brokenPickaxeIsBlockedNeverCompleted() {
        FakeWorld world = new FakeWorld(0, true);
        CoreEngine core = new CoreEngine(world);
        core.startMining(DIAMOND, 3, 100);

        world.usablePickaxe = false;
        core.tick();

        assertEquals(CoreEngine.Status.BLOCKED, core.status());
        assertEquals("PICKAXE_BROKEN", core.blockReason());
        assertEquals(0, core.confirmedMined(DIAMOND));
        assertEquals(1, world.taskMovementStops);
    }

    @Test
    void timeoutStopsTaskButPreservesVerifiedProgress() {
        FakeWorld world = new FakeWorld(0, true);
        CoreEngine core = new CoreEngine(world);
        core.startMining(DIAMOND, 10, 3);

        world.mine(DIAMOND, 2);
        core.onVerifiedMiningPickup(DIAMOND);
        core.tick();
        core.tick();
        core.tick();
        world.mine(DIAMOND, 9); // no task event after timeout => not credited
        core.onVerifiedMiningPickup(DIAMOND);

        assertEquals(CoreEngine.Status.TIMEOUT_STOPPED, core.status());
        assertEquals(2, core.confirmedMined(DIAMOND));
        assertEquals(3, core.elapsedTicks());
        assertEquals(1, world.taskMovementStops);
    }

    @Test
    void initialInventoryIsNotMinedAndCraftingSpendDoesNotEraseMined() {
        FakeWorld world = new FakeWorld(12, true);
        CoreEngine core = new CoreEngine(world);
        core.startMining(DIAMOND, 5, 100);
        core.onVerifiedMiningPickup(DIAMOND); // no observed increment
        assertEquals(0, core.confirmedMined(DIAMOND));

        world.mine(DIAMOND, 3);
        core.onVerifiedMiningPickup(DIAMOND);
        world.spend(DIAMOND, 2);
        core.onVerifiedNonMiningInventoryChange(DIAMOND);
        core.onVerifiedMiningPickup(DIAMOND); // repeated event must be idempotent

        assertEquals(13, world.inventoryCount(DIAMOND));
        assertEquals(3, core.confirmedMined(DIAMOND));
        assertEquals(CoreEngine.Status.RUNNING, core.status());
    }

    private static final class FakeWorld implements WorldPort {
        private final Map<String, Integer> inventory = new HashMap<>();
        private boolean usablePickaxe;
        private int taskMovementStops;
        private int guardSteps;
        private boolean safe;

        FakeWorld(int initialDiamonds, boolean usablePickaxe) {
            inventory.put(DIAMOND, initialDiamonds);
            this.usablePickaxe = usablePickaxe;
        }

        void mine(String itemId, int count) {
            if (count < 0) throw new IllegalArgumentException();
            inventory.merge(itemId, count, Integer::sum);
        }

        void spend(String itemId, int count) {
            if (count < 0 || inventoryCount(itemId) < count) throw new IllegalArgumentException();
            inventory.merge(itemId, -count, Integer::sum);
        }

        @Override public Map<String, Integer> inventorySnapshot() { return Map.copyOf(inventory); }
        @Override public boolean isGuardSafetyRestored() { return safe; }
        @Override public void pauseTaskMovement() { }
        @Override public void resumeOrReplanTaskMovement() { }
        @Override public void stopAllMovement() { }
        @Override public int inventoryCount(String itemId) { return inventory.getOrDefault(itemId, 0); }
        @Override public boolean hasUsablePickaxe() { return usablePickaxe; }
        @Override public void stopTaskMovement() { taskMovementStops++; }
        @Override public void performGuardStep() { guardSteps++; }
    }
}
