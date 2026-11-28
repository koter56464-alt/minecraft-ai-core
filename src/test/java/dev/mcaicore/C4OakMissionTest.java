package dev.mcaicore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

import static dev.mcaicore.C4OakMission.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4OakMissionTest {
    @Test
    void acquiresOneLeaseAndNeverStartsGlobalMineProcess() {
        var f = new Fixture();
        f.start(false);
        assertEquals(SELECTING_TARGET, f.mission.state().phase());
        assertEquals(0, f.globalMineStarts);
        assertEquals(16, f.engine.statusSnapshot().maxRadius().intValue());
        assertEquals(8, f.initialRadius);
        assertEquals(16, f.discoveryLimit);
        assertTrue(f.engine.acceptsExternalPickup(f.engine.currentToken()));

        var token = f.engine.currentToken();
        for (var phase : new C4OakMission.Phase[] {ROUTE, MINING, RETURNING_HOME}) {
            f.next = phase;
            f.tick();
            assertEquals(phase, f.mission.state().phase());
            assertEquals(token, f.engine.currentToken());
        }
        f.credit(16);
        f.next = SUCCEEDED;
        f.tick();
        assertEquals(SUCCEEDED, f.mission.state().phase());
        assertEquals(16, f.engine.statusSnapshot().lastTaskConfirmedDelta().intValue());
        assertEquals(TaskOutcome.COMPLETED_CONFIRMED, f.engine.statusSnapshot().lastTaskOutcome());
        assertNull(f.engine.currentToken());
    }

    @Test
    void rejectsRadiusAboveSixteenAndKeepsPlannerRadiusFixed() {
        var f = new Fixture();
        long epoch = f.engine.statusSnapshot().controlEpoch();
        assertFalse(f.mission.start("world", epoch, false, 17));
        assertNull(f.engine.currentToken());
        f.start(true);
        assertEquals(8, f.initialRadius);
        assertEquals(8, f.discoveryLimit);
        assertEquals(8, f.engine.statusSnapshot().maxRadius().intValue());
    }

    @Test
    void actorCannotDeclareSuccessWithoutStageBProof() {
        var f = new Fixture();
        f.start(false);
        f.inventory += 16;
        f.next = SUCCEEDED;
        f.tick();
        assertEquals(FAILED, f.mission.state().phase());
        assertEquals("PROOF_QUOTA_MISSING", f.mission.state().reason());
    }

    @Test
    void lateVerifiedPickupAfterContinuingMiningCanCompleteQuotaAndHomeOnlyOnce() {
        var f = new Fixture();
        f.start(false);
        f.next = MINING;
        f.tick();
        f.credit(15);
        var token = f.engine.currentToken();
        var ledger = new DropProvenanceLedger();
        var block = UUID.randomUUID();
        var drop = UUID.randomUUID();
        var oak = C4OakMission.OAK;
        ledger.noteBreak(new DropProvenanceLedger.BreakRecord(block, "world", oak, "axe", 1),
                ignored -> Map.of(oak, new DropProvenanceLedger.Range(1, 1)));
        assertTrue(ledger.linkDropFromAuthoritativeEvent(drop, block, oak, 1));

        // Simulate continued mining after target navigation gave up, with the same lease.
        for (int i = 0; i < 121; i++) f.tick();
        assertEquals(MINING, f.mission.state().phase());
        assertEquals(15, f.mission.state().confirmed());
        assertEquals(token, f.engine.currentToken());
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, ledger.confirmPickup(drop, oak, 1, true));
        f.credit(1);
        assertEquals(DropProvenanceLedger.Receipt.DUPLICATE, ledger.confirmPickup(drop, oak, 1, true));

        f.next = RETURNING_HOME;
        f.tick();
        f.next = SUCCEEDED;
        f.tick();
        assertEquals(SUCCEEDED, f.mission.state().phase());
        assertEquals(16, f.engine.statusSnapshot().lastTaskConfirmedDelta().intValue());
        assertEquals(TaskOutcome.COMPLETED_CONFIRMED, f.engine.statusSnapshot().lastTaskOutcome());
        assertNull(f.engine.currentToken());
    }

    @Test
    void f8AndGuardInvalidatePendingModelAndPreventMovement() {
        var f = new Fixture();
        f.start(true);
        String ticket = f.mission.state().ticket();
        f.control.humanStop("F8");
        f.control.humanRelease("F9");
        f.mission.tick(ticket, C4OakMission.Plan.NEAR);
        assertEquals(CANCELLED, f.mission.state().phase());
        assertEquals(0, f.actuatorTicks);

        var g = new Fixture();
        g.start(false);
        g.control.acquireSurvivalGuard("test");
        g.tick();
        assertEquals(CANCELLED, g.mission.state().phase());
        assertEquals(0, g.actuatorTicks);
    }

    @Test
    void losingLocalInputDuringMiningCancelsBeforeAnotherActuatorStep() {
        var f = new Fixture();
        f.start(false);
        f.next = MINING;
        f.tick();
        f.credit(8);
        int actuatorTicks = f.actuatorTicks;

        f.engine.observeWorldTick("world", new CoreEngine.WorldTick(true, false, false,
                true, true, true, false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
        f.mission.tick(null, null);

        assertEquals(actuatorTicks, f.actuatorTicks);
        assertEquals(CANCELLED, f.mission.state().phase());
        assertEquals("CONTROL_UNAVAILABLE", f.mission.state().reason());
        assertEquals(TaskOutcome.CANCELLED_BY_STOP, f.engine.statusSnapshot().lastTaskOutcome());
        assertEquals(8, f.engine.statusSnapshot().lastTaskConfirmedDelta().intValue());
    }

    @Test
    void guardAndF8StopTheMiningActuatorAndRevokeItsLeaseBeforeAnotherTick() {
        for (boolean guard : List.of(false, true)) {
            var f = new Fixture();
            f.start(false);
            f.next = MINING;
            f.tick();
            var token = f.engine.currentToken();
            int actuatorTicks = f.actuatorTicks;
            if (guard) f.control.acquireSurvivalGuard("test");
            else f.control.humanStop("F8");
            f.tick();
            assertEquals(CANCELLED, f.mission.state().phase());
            assertEquals(actuatorTicks, f.actuatorTicks);
            assertEquals(1, f.stops);
            assertFalse(f.engine.acceptsExternalPickup(token));
            assertNull(f.engine.currentToken());
        }
    }

    @Test
    void pausesDoNotSpendActiveTicksAndLeaseIsRenewedOnSchedule() {
        var f = new Fixture();
        f.start(false);
        for (int i = 0; i < 700; i++) {
            f.observe(true);
            f.mission.tick(null, null);
        }
        assertEquals(0, f.actuatorTicks);
        assertEquals(600, f.engine.statusSnapshot().leaseExpiresInTicks().intValue());
        for (int i = 0; i < 200; i++) f.tick();
        assertEquals(600, f.engine.statusSnapshot().leaseExpiresInTicks().intValue());
    }

    @Test
    void startReportsOnlyTheFirstFailedCheckAndKeepsTheEngineReason() {
        var f = new Fixture();
        long epoch = f.engine.statusSnapshot().controlEpoch();
        f.engine.refreshWorldReading(new CoreEngine.WorldTick(true, true, false, true, true, true,
                true, true, StatusSnapshot.BaritoneStatus.INACTIVE));
        assertFalse(f.mission.start("wrong-world", epoch + 1, false, 8));
        assertEquals(1, f.rejections.size());
        assertTrue(f.rejections.removeFirst().startsWith("check=MISSION reason=INPUT_NOT_READY inputReady=false"));

        f.observe(false);
        assertFalse(f.mission.start("world", epoch, false, 0));
        assertEquals(List.of("check=ENGINE reason=REJECTED_INVALID_PARAMS retryable=false"), f.rejections);
        f.rejections.clear();

        f.start(false);
        assertFalse(f.mission.start("wrong-world", epoch, false, 0));
        assertEquals(List.of("check=MISSION reason=MISSION_ACTIVE phase=SELECTING_TARGET"), f.rejections);
    }

    @Test
    void homeUsesExactPositionDimensionAndBothBounds() {
        var home = new C4OakMission.Home("a", 10.25, 64, 20.75);
        assertTrue(home.contains(new C4OakMission.Home("a", 12.25, 64, 20.75)));
        assertFalse(home.contains(new C4OakMission.Home("a", 12.25, 64.01, 20.75)));
        assertFalse(home.contains(new C4OakMission.Home("a", 10.25, 65.01, 20.75)));
        assertFalse(home.contains(new C4OakMission.Home("b", 10.25, 64, 20.75)));
    }

    private static final class Fixture implements WorldPort, BaritonePort, C4OakMission.Game {
        int globalMineStarts, actuatorTicks, stops;
        int inventory = 3;
        C4OakMission.Phase next = SELECTING_TARGET;
        final CoreEngine engine = new CoreEngine(this, this, id -> new BlockValidationPort.Block(false, 2));
        final InventoryProvenanceGate attribution = new InventoryProvenanceGate(engine, this);
        final ControlManager control = new ControlManager(engine, this);
        final List<String> rejections = new ArrayList<>();
        final C4OakMission mission = new C4OakMission(engine, this, rejections::add);

        Fixture() { for (int i = 0; i <= CoreEngine.BOOTSTRAP_MIN_TICKS; i++) observe(false); }
        void start(boolean llm) { assertTrue(mission.start("world", engine.statusSnapshot().controlEpoch(), llm, 8)); }
        void observe(boolean paused) {
            engine.observeWorldTick("world", new CoreEngine.WorldTick(true, paused, true, true, true, true,
                    false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
        }
        void tick() { observe(false); mission.tick(null, null); }
        void credit(int count) {
            int before = inventory;
            inventory += count;
            assertEquals(InventoryProvenanceGate.Attribution.CREDITED,
                    attribution.onVerifiedMiningPickup(C4OakMission.OAK, before, count));
        }

        @Override public C4OakMission.Home safeHome(Consumer<String> rejection) { return new C4OakMission.Home("a", .25, 64, .75); }
        private int initialRadius, discoveryLimit;
        @Override public void begin(C4OakMission.Home home, int radius, int discoveryLimit, long tick) {
            initialRadius = radius;
            this.discoveryLimit = discoveryLimit;
        }
        @Override public void miningAccepted() { attribution.onTaskAccepted(); }
        @Override public C4OakMission.Step tick(C4OakMission.Phase phase, long tick, int confirmed) {
            actuatorTicks++;
            return new C4OakMission.Step(next, next.name());
        }
        @Override public void stop() { stops++; }
        @Override public void startMine(String id, int radius) { globalMineStarts++; }
        @Override public void cancelBaritoneRoute() { }
        @Override public Map<String, Integer> inventorySnapshot() { return Map.of(C4OakMission.OAK, inventory); }
        @Override public int inventoryCount(String id) { return inventorySnapshot().getOrDefault(id, 0); }
        @Override public boolean hasUsablePickaxe() { return true; }
        @Override public boolean isGuardSafetyRestored() { return false; }
        @Override public void stopTaskMovement() { }
        @Override public void pauseTaskMovement() { }
        @Override public void resumeOrReplanTaskMovement() { }
        @Override public void stopAllMovement() { }
        @Override public void performGuardStep() { }
    }
}
