package dev.mcaicore;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static dev.mcaicore.C4OakMission.OAK;
import static dev.mcaicore.C4OakMission.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4OakMissionTest {
    @Test
    void requiresSixteenNewReceiptsAndInventoryThenReturnsUnderANewLease() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        assertEquals(MINING, f.state().phase());
        assertEquals(16, f.snapshot().targetCount().intValue());
        assertEquals(OAK, f.snapshot().targetBlockId());
        var miningToken = f.engine.currentToken();
        f.credit(16);
        f.engine.tickExternalTask(null, new CoreEngine.DropObservation(16, f.inventory, false));
        f.mission.tick(null, null);
        assertEquals(RETURNING, f.state().phase());
        assertEquals(16, f.state().confirmed());
        assertEquals(1, f.returnStarts);
        assertEquals(ControlOwner.AGENT, f.snapshot().owner());
        assertFalse(f.engine.acceptsExternalPickup(f.engine.currentToken()));
        assertFalse(f.engine.completePrototypeReturn(f.snapshot().activeTaskId(), miningToken.controlEpoch()));
        assertEquals(CoreEngine.LEASE_TICKS, f.snapshot().leaseExpiresInTicks().intValue());
        f.atHome = true;
        assertTrue(f.engine.completePrototypeReturn(f.snapshot().activeTaskId(), f.snapshot().controlEpoch()));
        f.mission.tick(null, null);
        assertEquals(SUCCEEDED, f.state().phase());
        assertEquals(ControlOwner.NONE, f.snapshot().owner());
    }

    @Test
    void rawInventoryIncreaseDoesNotCompleteAndRetriesUseOnlyCreditedProgress() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        f.credit(5);
        f.inventory += 11;
        f.terminate(TaskOutcome.COMPLETED_UNCONFIRMED);
        assertEquals(PLANNING, f.state().phase());
        assertEquals(5, f.state().confirmed());
        f.mission.tick(null, null);
        assertEquals(11, f.snapshot().targetCount().intValue());
        assertEquals(64, f.snapshot().maxRadius().intValue());
        assertEquals(0, f.returnStarts);
    }

    @Test
    void cuttingSixteenBlocksDoesNotStopCollectionBeforeProofButTheBreakBudgetIsBounded() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        f.credit(14);
        var task = f.snapshot();
        assertEquals(24, f.mission.miningBreakLimit(task));
        var drops = new CoreEngine.DropObservation(16, f.inventory, true);
        var sample = new CoreEngine.ProgressSample(true, 1, 64, 0, 0, null, f.inventory, false);
        f.engine.tickExternalTask(sample, f.mission.miningObservation(task, drops));
        assertEquals(CoreEngine.Status.RUNNING, f.snapshot().status());
        f.credit(2);
        f.engine.tickExternalTask(sample, f.mission.miningObservation(task, drops));
        f.mission.tick(null, null);
        assertEquals(RETURNING, f.state().phase());

        var capped = new Fixture();
        capped.start(false);
        capped.mission.tick(null, null);
        var cappedTask = capped.snapshot();
        capped.engine.tickExternalTask(sample, capped.mission.miningObservation(cappedTask,
                new CoreEngine.DropObservation(24, capped.inventory, true)));
        assertEquals(CoreEngine.Status.FINALIZING_DROPS, capped.snapshot().status());
    }

    @Test
    void plannerRepliesAreSingleUseAndThirdFailureEndsWithoutAFourthPlan() {
        var f = new Fixture();
        f.start(true);
        String firstTicket = f.state().ticket();
        for (int attempt = 1; attempt <= 3; attempt++) {
            assertEquals(attempt, f.state().planNumber());
            String ticket = f.state().ticket();
            if (attempt > 1) {
                f.mission.tick(firstTicket, C4OakMission.Plan.NEAR);
                assertEquals(PLANNING, f.state().phase());
            }
            f.mission.tick(ticket, C4OakMission.Plan.WIDE);
            assertEquals(MINING, f.state().phase());
            f.terminate(TaskOutcome.PATH_FAILED);
        }
        assertEquals(FAILED, f.state().phase());
        assertNull(f.state().ticket());
    }

    @Test
    void latePlanCannotStartAfterF8AndRelease() {
        var f = new Fixture();
        f.start(true);
        String ticket = f.state().ticket();
        f.control.humanStop("F8");
        f.control.humanRelease("F9");
        f.mission.tick(ticket, C4OakMission.Plan.NEAR);
        assertEquals(CANCELLED, f.state().phase());
        assertEquals(0, f.mineStarts);
    }

    @Test
    void manualTakeoverCancelsReturnAndCannotReplan() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        f.credit(16);
        f.terminate(TaskOutcome.COMPLETED_CONFIRMED);
        assertEquals(RETURNING, f.state().phase());
        var transition = f.control.onHumanInput(true, true);
        assertTrue(transition.taskStopped());
        f.mission.tick(null, null);
        assertEquals(CANCELLED, f.state().phase());
        assertEquals(TaskOutcome.CANCELLED_BY_HUMAN, f.snapshot().lastTaskOutcome());
        assertEquals(2, f.cancels);
    }

    @Test
    void returnRecoversLocallyWithoutAnotherModelTicketAndKeepsTheExistingBudget() {
        var f = new Fixture();
        f.start(true);
        String initialTicket = f.state().ticket();
        f.mission.tick(initialTicket, C4OakMission.Plan.NEAR);
        f.credit(16);
        f.terminate(TaskOutcome.COMPLETED_CONFIRMED);
        for (int attempt = 2; attempt <= 3; attempt++) {
            var oldTask = f.snapshot();
            f.terminate(TaskOutcome.STUCK_TIMEOUT);
            assertEquals(RETURNING, f.state().phase());
            assertEquals(attempt, f.state().planNumber());
            assertNull(f.state().ticket());
            assertNull(f.snapshot().activeTaskId());
            f.mission.tick(initialTicket, C4OakMission.Plan.ABORT);
            assertEquals(attempt, f.returnStarts);
            assertFalse(f.engine.completePrototypeReturn(oldTask.activeTaskId(), oldTask.controlEpoch()));
        }
        f.terminate(TaskOutcome.PATH_FAILED);
        assertEquals(FAILED, f.state().phase());
        assertEquals(3, f.returnStarts);
    }

    @Test
    void f8BetweenReturnAttemptsFencesThePendingRecovery() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        f.credit(16);
        f.terminate(TaskOutcome.COMPLETED_CONFIRMED);
        f.terminate(TaskOutcome.STUCK_TIMEOUT);
        f.control.humanStop("F8");
        f.control.humanRelease("F9");
        f.mission.tick(null, null);
        assertEquals(CANCELLED, f.state().phase());
        assertEquals(1, f.returnStarts);
    }

    @Test
    void guardRevokesRouteWithoutPermittingPlannerToResume() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        f.credit(16);
        f.terminate(TaskOutcome.COMPLETED_CONFIRMED);
        f.unsafe = true;
        var guard = new SurvivalGuard(f.control, f,
                () -> new SurvivalGuard.Reading(f.readSafety(), f.unsafe, false, 20, false));
        guard.tick(f.engine::tick, false);
        f.mission.tick(null, null);
        assertEquals(CANCELLED, f.state().phase());
        assertEquals(ControlOwner.GUARD, f.snapshot().owner());
        assertEquals(TaskOutcome.CANCELLED_BY_GUARD, f.snapshot().lastTaskOutcome());
        assertNull(f.state().ticket());
    }

    @Test
    void leaseExpiryStopsReturnEvenWithoutMissionRenewal() {
        var f = new Fixture();
        f.start(false);
        f.mission.tick(null, null);
        f.credit(16);
        f.terminate(TaskOutcome.COMPLETED_CONFIRMED);
        for (int i = 0; i < CoreEngine.LEASE_TICKS; i++) f.observe();
        f.engine.tickExternalTask(null);
        f.mission.tick(null, null);
        assertEquals(CANCELLED, f.state().phase());
        assertEquals(TaskOutcome.TASK_LEASE_EXPIRED, f.snapshot().lastTaskOutcome());
    }

    @Test
    void homeRadiusIncludesVerticalDistanceAndBoundary() {
        var home = new C4OakMission.Home(10, 64, -5);
        assertTrue(home.contains(10.5, 67, -4.5));
        assertFalse(home.contains(10.5, 67.001, -4.5));
        assertFalse(home.contains(13.5, 65, -4.5));
    }

    private static final class Fixture implements GuardPort, BaritonePort, C4OakMission.Game {
        int inventory = 20;
        int mineStarts;
        int returnStarts;
        int cancels;
        boolean atHome;
        boolean unsafe;
        final CoreEngine engine = new CoreEngine(this, this, id -> new BlockValidationPort.Block(false, 2));
        final ControlManager control = new ControlManager(engine, this);
        final InventoryProvenanceGate attribution = new InventoryProvenanceGate(engine, this);
        final C4OakMission mission = new C4OakMission(engine, this);

        Fixture() {
            observe();
            for (int i = 0; i < CoreEngine.BOOTSTRAP_MIN_TICKS; i++) observe();
        }

        void observe() {
            engine.observeWorldTick("world", new CoreEngine.WorldTick(true, false, true, true, true, true,
                    false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
        }

        void start(boolean llm) { assertTrue(mission.start("world", snapshot().controlEpoch(), llm)); }
        StatusSnapshot snapshot() { return engine.statusSnapshot(); }
        C4OakMission.State state() { return mission.state(); }

        void credit(int count) {
            int before = inventory;
            inventory += count;
            assertEquals(InventoryProvenanceGate.Attribution.CREDITED, attribution.onVerifiedMiningPickup(OAK, before, count));
        }

        void terminate(TaskOutcome outcome) {
            assertTrue(engine.finishExternalTask(snapshot().activeTaskId(), snapshot().controlEpoch(), outcome, "test"));
            mission.tick(null, null);
        }

        @Override public C4OakMission.Home captureSafeHome() { return new C4OakMission.Home(0, 64, 0); }
        @Override public int oakCount() { return inventory; }
        @Override public boolean homeIsSafe(C4OakMission.Home home) { return true; }
        @Override public boolean atHome(C4OakMission.Home home) { return atHome; }
        @Override public void miningAccepted() { attribution.onTaskAccepted(); }
        @Override public void startReturn(C4OakMission.Home home) { returnStarts++; }
        @Override public void startMine(String id, int radius) { mineStarts++; }
        @Override public void cancelBaritoneRoute() { cancels++; }
        @Override public Map<String, Integer> inventorySnapshot() { return Map.of(OAK, inventory); }
        @Override public int inventoryCount(String id) { return inventorySnapshot().getOrDefault(id, 0); }
        @Override public boolean hasUsablePickaxe() { return true; }
        @Override public boolean isGuardSafetyRestored() { return false; }
        @Override public void stopTaskMovement() { }
        @Override public void pauseTaskMovement() { }
        @Override public void resumeOrReplanTaskMovement() { }
        @Override public void stopAllMovement() { }
        @Override public void performGuardStep() { }
        @Override public void setSafetyRestored(boolean restored) { }
        @Override public void setGuardPlan(GuardPlan plan) { }
        @Override public SafetyReading readSafety() {
            return new SafetyReading(true, false, unsafe, unsafe ? 0 : 300, 300, 20, false, true,
                    false, false, false, false);
        }
    }
}
