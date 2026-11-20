package dev.mcaicore;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class StageC3FinalizingDropsTest {
    private static final String DROP = "minecraft:cobblestone";

    @Test
    void pickupBeforeReceiptAndMissingEntityKeepsTokenThroughTickFour() {
        var f = new Fixture();
        f.enterFinalizing();
        var token = f.engine.currentToken();
        f.count = 1;
        for (int i = 1; i <= 3; i++) {
            f.tick(false);
            assertEquals(CoreEngine.Status.FINALIZING_DROPS, f.engine.statusSnapshot().status());
            assertEquals(token, f.engine.currentToken());
            assertEquals(0, f.engine.report().confirmedTargetCount());
            assertEquals(1, f.cancels);
        }
        f.observe(false);
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED, f.receipt());
        f.process(false);
        f.checkEnded(TaskOutcome.COMPLETED_CONFIRMED, 1);
    }

    @Test
    void delayedEntityAndReceiptSurviveFourEmptyReplicationTicks() {
        var f = new Fixture();
        f.enterFinalizing();
        var token = f.engine.currentToken();
        for (int i = 1; i <= 4; i++) {
            f.tick(false);
            assertEquals(CoreEngine.Status.FINALIZING_DROPS, f.engine.statusSnapshot().status());
            assertEquals(token, f.engine.currentToken());
        }

        f.tick(true);
        assertEquals(token, f.engine.currentToken());
        f.observe(false);
        f.count = 1;
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED, f.receipt());
        f.process(false);
        f.checkEnded(TaskOutcome.COMPLETED_CONFIRMED, 1);
    }

    @Test
    void confirmationAlreadyPresentAtEntryCompletesImmediately() {
        var f = new Fixture();
        f.count = 1;
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED, f.receipt());
        f.enterFinalizing();
        f.checkEnded(TaskOutcome.COMPLETED_CONFIRMED, 1);
    }

    @Test
    void absentDropAndNoInventoryGainCanFinishEarly() {
        var f = new Fixture();
        f.enterFinalizing();
        for (int i = 1; i <= 4; i++) {
            f.tick(false);
            assertNotNull(f.engine.currentToken());
        }
        f.tick(false);
        f.checkEnded(TaskOutcome.COMPLETED_UNCONFIRMED, 0);
        assertEquals("NO_PENDING_DROPS", f.engine.statusSnapshot().lastTaskReason());
    }

    @Test
    void observedPickupWithNoReceiptWaitsFifteenUnpausedTicksEvenIfInventoryFalls() {
        var f = new Fixture();
        f.enterFinalizing();
        f.count = 1;
        f.tick(false);
        f.count = 0;
        long tick = f.engine.statusSnapshot().activeWorldTick();
        for (int i = 0; i < 20; i++) {
            f.observe(true);
            f.process(false);
        }
        assertEquals(tick, f.engine.statusSnapshot().activeWorldTick());
        for (int i = 2; i < CoreEngine.FINALIZING_DROPS_TIMEOUT; i++) {
            f.tick(false);
            assertNotNull(f.engine.currentToken());
        }
        f.tick(false);
        f.checkEnded(TaskOutcome.COMPLETED_UNCONFIRMED, 0);
        assertEquals("FINALIZING_DROPS_TIMEOUT", f.engine.statusSnapshot().lastTaskReason());
    }

    @Test
    void f8ManualMoveAndGuardRevokeImmediatelyDuringFinalization() {
        for (int source = 0; source < 3; source++) {
            var f = new Fixture();
            f.enterFinalizing();
            switch (source) {
                case 0 -> f.control.humanStop("F8");
                case 1 -> f.control.onHumanInput(true, false);
                case 2 -> f.control.acquireSurvivalGuard("PROTECT_TOOL");
                default -> throw new AssertionError();
            }
            var snapshot = f.engine.statusSnapshot();
            assertEquals(source == 2 ? TaskOutcome.CANCELLED_BY_GUARD : TaskOutcome.CANCELLED_BY_HUMAN,
                    snapshot.lastTaskOutcome());
            assertEquals(source == 2 ? ControlOwner.GUARD : ControlOwner.HUMAN, snapshot.owner());
            assertEquals(f.epoch + 1, snapshot.controlEpoch());
            assertEquals(2, f.cancels);
            assertNull(f.engine.currentToken());
            assertEquals(InventoryProvenanceGate.Attribution.NO_ACTIVE_TASK, f.receipt());
        }
    }

    @Test
    void finalizationAllowsHumanOverrideWithBaritoneInactive() {
        var f = new Fixture();
        f.enterFinalizing();
        assertEquals(StatusSnapshot.BaritoneStatus.INACTIVE, f.engine.statusSnapshot().baritone());
        assertTrue(f.control.isHumanOverrideAvailable(false));

        var transition = f.control.onHumanInput(true, false);

        assertEquals(ControlManager.TransitionKind.HUMAN_OVERRIDE, transition.kind());
        assertTrue(transition.taskStopped());
        assertEquals(TaskOutcome.CANCELLED_BY_HUMAN, f.engine.statusSnapshot().lastTaskOutcome());
        assertEquals(f.epoch + 1, f.engine.statusSnapshot().controlEpoch());
        assertNull(f.engine.currentToken());
        assertFalse(f.control.isHumanOverrideAvailable(false));
    }

    @Test
    void finalizationRemainsEligibleForRenewAndStop() {
        var f = new Fixture();
        f.enterFinalizing();
        assertTrue(f.engine.renewExternalTask("world", f.epoch, "renew", "task").accepted());
        assertEquals(f.epoch, f.engine.statusSnapshot().controlEpoch());
        assertTrue(f.engine.stopExternalTask("world", f.epoch, "stop", "task", "stop").accepted());
        f.checkEnded(TaskOutcome.CANCELLED_BY_STOP, 0);
    }

    private static final class Fixture implements WorldPort, BaritonePort {
        final CoreEngine engine = new CoreEngine(this, this,
                id -> new BlockValidationPort.Block(false, 1.5f, DROP));
        final ControlManager control = new ControlManager(engine, this);
        final InventoryProvenanceGate attribution = new InventoryProvenanceGate(engine, this);
        final long epoch;
        int count, cancels, broken;

        Fixture() {
            for (int i = 0; i <= CoreEngine.BOOTSTRAP_MIN_TICKS; i++) observe(false);
            assertTrue(engine.startExternalTask("world", engine.statusSnapshot().controlEpoch(),
                    "start", "task", "minecraft:stone", 1, 8).accepted());
            attribution.onTaskAccepted();
            epoch = engine.statusSnapshot().controlEpoch();
        }

        void enterFinalizing() {
            broken = 1;
            tick(true);
        }

        InventoryProvenanceGate.Attribution receipt() {
            return attribution.onVerifiedMiningPickup(DROP, 0, 1);
        }

        void observe(boolean paused) {
            engine.observeWorldTick("world", new CoreEngine.WorldTick(true, paused, true, true, true, true,
                    false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
        }

        void process(boolean nearby) {
            engine.tickExternalTask(new CoreEngine.ProgressSample(true, 0, 0, 0, 0, null, count, false),
                    new CoreEngine.DropObservation(broken, count, nearby));
        }

        void tick(boolean nearby) { observe(false); process(nearby); }

        void checkEnded(TaskOutcome outcome, int confirmed) {
            var snapshot = engine.statusSnapshot();
            assertEquals(outcome, snapshot.lastTaskOutcome());
            assertEquals(Integer.valueOf(confirmed), snapshot.lastTaskConfirmedDelta());
            assertEquals(ControlOwner.NONE, snapshot.owner());
            assertEquals(CoreEngine.Status.IDLE, snapshot.status());
            assertEquals(epoch + 1, snapshot.controlEpoch());
            assertEquals(2, cancels);
            assertNull(engine.currentToken());
        }

        @Override public Map<String, Integer> inventorySnapshot() { return Map.of(DROP, count); }
        @Override public int inventoryCount(String item) { return DROP.equals(item) ? count : 0; }
        @Override public boolean hasUsablePickaxe() { return true; }
        @Override public boolean isGuardSafetyRestored() { return true; }
        @Override public void stopTaskMovement() { }
        @Override public void pauseTaskMovement() { }
        @Override public void resumeOrReplanTaskMovement() { }
        @Override public void stopAllMovement() { }
        @Override public void performGuardStep() { }
        @Override public void startMine(String id, int radius) { }
        @Override public void cancelBaritoneRoute() { cancels++; }
    }
}
