package dev.mcaicore;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** New Stage B isolated adapter contracts; NOT a running Minecraft integration test. */
class StageBContractTest {
    private static final String DIAMOND = "minecraft:diamond";

    @Test void chestTransferWithNonMiningEventThenOneMinedCountsExactlyOne() {
        SimWorld w = new SimWorld();
        CoreEngine core = new CoreEngine(w);
        core.tryStartMining(DIAMOND, 3, 100);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(core, w);
        gate.onTaskAccepted();
        w.gain(DIAMOND, 5);
        assertEquals(InventoryProvenanceGate.Attribution.NON_MINING,
                gate.onNonMiningChange(DIAMOND));
        w.gain(DIAMOND, 1);
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED,
                gate.onVerifiedMiningPickup(DIAMOND, 5, 1));
        assertEquals(1, core.confirmedMined(DIAMOND));
        assertEquals(CoreEngine.Status.RUNNING, core.status());
    }

    @Test void missingChestEventPlusConfirmedMinedOneNeverFalselyCompletes() {
        SimWorld w = new SimWorld();
        CoreEngine core = new CoreEngine(w);
        core.tryStartMining(DIAMOND, 3, 100);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(core, w);
        gate.onTaskAccepted();
        w.gain(DIAMOND, 5); // lost adapter event; never credit these 5
        w.gain(DIAMOND, 1); // known pickup event includes actual pre=5, post=6
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedMiningPickup(DIAMOND, 5, 1));
        assertEquals(0, core.confirmedMined(DIAMOND));
        assertEquals(CoreEngine.Status.RUNNING, core.status());
        // Recovery is safe but conservative: subsequent clean pickups count.
        w.gain(DIAMOND, 1);
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED,
                gate.onVerifiedMiningPickup(DIAMOND, 6, 1));
        assertEquals(1, core.confirmedMined(DIAMOND));
    }

    @Test void unknownTickDeltaCanNeverBecomeMinedIncome() {
        SimWorld w = new SimWorld();
        CoreEngine core = new CoreEngine(w);
        core.tryStartMining(DIAMOND, 2, 100);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(core, w);
        gate.onTaskAccepted();
        w.gain(DIAMOND, 9);
        assertEquals(1, gate.reconcileUnattributedChanges());
        assertEquals(0, core.confirmedMined(DIAMOND));
        assertEquals(CoreEngine.Status.RUNNING, core.status());
    }

    @Test void fakeBeforePickupCountCannotSmuggleSixAsOne() {
        SimWorld w = new SimWorld();
        CoreEngine core = new CoreEngine(w);
        core.tryStartMining(DIAMOND, 2, 100);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(core, w);
        gate.onTaskAccepted();
        w.gain(DIAMOND, 6);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedMiningPickup(DIAMOND, 0, 1));
        assertEquals(0, core.confirmedMined(DIAMOND));
    }

    @Test void lavaTriggersHardHandoffAndRetreatInsteadOfWaterAssumption() {
        SimWorld w = new SimWorld();
        w.inLava = true;
        CoreEngine core = running(w);
        GuardV1 guard = new GuardV1(core, w);
        GuardPlan plan = guard.tick();
        assertEquals(CoreEngine.GuardMode.HARD_HANDOFF, plan.mode());
        assertEquals(GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, plan.action());
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, core.status());
        assertEquals(1, w.taskStops);
        assertEquals(1, w.guardSteps);
    }

    @Test void underwaterLowAirTriggersHardSeekAir() {
        SimWorld w = new SimWorld();
        w.air = 50;
        CoreEngine core = running(w);
        GuardPlan p = new GuardV1(core, w).tick();
        assertEquals(GuardPlan.Action.SEEK_AIR, p.action());
        assertEquals(CoreEngine.GuardMode.HARD_HANDOFF, core.guardMode());
    }

    @Test void nearbyLavaSoftPausesNavigationNotJustTheScheduler() {
        SimWorld w = new SimWorld();
        w.lavaNearby = true;
        CoreEngine core = running(w);
        new GuardV1(core, w).tick();
        assertEquals(CoreEngine.Status.GUARD_PAUSED, core.status());
        assertEquals(1, w.pauses);
        assertEquals(0, w.taskStops);
        assertEquals(0, core.elapsedTicks());
    }

    @Test void foodWarningPausesToEatAndDoesNotTickTaskBudget() {
        SimWorld w = new SimWorld();
        w.food = 10;
        CoreEngine core = running(w);
        GuardPlan plan = new GuardV1(core, w).tick();
        assertEquals(GuardPlan.Action.EAT_FOOD, plan.action());
        assertEquals(CoreEngine.Status.GUARD_PAUSED, core.status());
        assertEquals(0, core.elapsedTicks());
    }

    @Test void starvingWithNoFoodChoosesHomeOrAlerts() {
        SimWorld w = new SimWorld();
        w.food = 3;
        w.hasFood = false;
        assertEquals(GuardPlan.Action.RETURN_HOME, GuardV1.evaluate(w.readSafety()).action());
        w.homeKnown = false;
        assertEquals(GuardPlan.Action.HALT_AND_ALERT, GuardV1.evaluate(w.readSafety()).action());
    }

    @Test void brokenPickaxeBecomesBlockedWithoutResuming() {
        SimWorld w = new SimWorld();
        w.pickaxe = false;
        CoreEngine core = running(w);
        new GuardV1(core, w).tick();
        assertEquals(CoreEngine.Status.BLOCKED, core.status());
        assertEquals("PICKAXE_BROKEN", core.blockReason());
    }

    @Test void returnHomeRequiresKnownHomeAndThenRechecksBeforeResuming() {
        SimWorld w = new SimWorld();
        w.returnRequested = true;
        CoreEngine core = running(w);
        GuardV1 guard = new GuardV1(core, w);
        guard.tick();
        assertEquals(GuardPlan.Action.RETURN_HOME, w.plan.action());
        w.atHome = true;
        guard.tick();
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, core.status());
        guard.tick();
        assertEquals(CoreEngine.Status.RUNNING, core.status());
        assertEquals(1, w.replans);
    }

    @Test void guardReleaseRequiresTwoSafeSensorChecksAndInvalidatesToken() {
        SimWorld w = new SimWorld();
        w.lavaNearby = true;
        CoreEngine core = running(w);
        CoreEngine.Token old = core.currentToken();
        GuardV1 guard = new GuardV1(core, w);
        guard.tick();
        w.lavaNearby = false;
        guard.tick();
        assertEquals(CoreEngine.Status.GUARD_PAUSED, core.status());
        guard.tick();
        assertEquals(CoreEngine.Status.RUNNING, core.status());
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, core.stopTask(old));
    }

    @Test void alwaysOnGuardProtectsIdlePlayerAndRestoresIdle() {
        SimWorld w = new SimWorld();
        w.inLava = true;
        CoreEngine core = new CoreEngine(w);
        GuardV1 guard = new GuardV1(core, w);
        guard.tick();
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, core.status());
        w.inLava = false;
        guard.tick();
        guard.tick();
        assertEquals(CoreEngine.Status.IDLE, core.status());
    }

    @Test void guardCannotReviveCompletedTaskOnRelease() {
        SimWorld w = new SimWorld();
        CoreEngine core = new CoreEngine(w);
        core.tryStartMining(DIAMOND, 1, 100);
        w.gain(DIAMOND, 1);
        core.onVerifiedMiningPickup(DIAMOND);
        assertEquals(CoreEngine.Status.COMPLETED, core.status());
        w.inLava = true;
        GuardV1 guard = new GuardV1(core, w);
        guard.tick();
        w.inLava = false;
        guard.tick();
        guard.tick();
        assertEquals(CoreEngine.Status.COMPLETED, core.status());
    }

    @Test void localEmergencyAlwaysStopsGuardWithoutAIResurrection() {
        SimWorld w = new SimWorld();
        w.inLava = true;
        CoreEngine core = running(w);
        GuardV1 guard = new GuardV1(core, w);
        guard.tick();
        core.onLocalUserEmergencyStop();
        int steps = w.guardSteps;
        guard.tick();
        assertEquals(steps, w.guardSteps);
        assertEquals(1, w.allStops);
        assertEquals(CoreEngine.StartOutcome.BUSY, core.tryStartMining(DIAMOND, 1, 5).outcome());
    }

    private static CoreEngine running(SimWorld w) {
        CoreEngine core = new CoreEngine(w);
        core.tryStartMining(DIAMOND, 10, 100);
        return core;
    }

    private static final class SimWorld implements GuardPort {
        Map<String,Integer> items = new HashMap<>();
        boolean inLava, lavaNearby, returnRequested, atHome, pickaxe = true;
        boolean connected = true, hasFood = true, homeKnown = true, anchorKnown = true;
        int air = 300, food = 20, pauses, taskStops, allStops, guardSteps, replans;
        boolean restored;
        GuardPlan plan = GuardPlan.SAFE;
        void gain(String item, int n) { items.merge(item, n, Integer::sum); }
        @Override public SafetyReading readSafety() {
            return new SafetyReading(connected, inLava, lavaNearby, air, 300,
                    food, hasFood, pickaxe, returnRequested, homeKnown, atHome, anchorKnown);
        }
        @Override public void setSafetyRestored(boolean safe) { restored = safe; }
        @Override public void setGuardPlan(GuardPlan newPlan) { plan = newPlan; }
        @Override public Map<String,Integer> inventorySnapshot() { return Map.copyOf(items); }
        @Override public int inventoryCount(String item) { return items.getOrDefault(item, 0); }
        @Override public boolean hasUsablePickaxe() { return pickaxe; }
        @Override public boolean isGuardSafetyRestored() { return restored; }
        @Override public void stopTaskMovement() { taskStops++; }
        @Override public void pauseTaskMovement() { pauses++; }
        @Override public void resumeOrReplanTaskMovement() { replans++; }
        @Override public void stopAllMovement() { allStops++; }
        @Override public void performGuardStep() { guardSteps++; }
    }
}
