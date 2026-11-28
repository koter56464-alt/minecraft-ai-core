package dev.mcaicore;

import java.util.Map;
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
        assertEquals(8, f.engine.statusSnapshot().maxRadius().intValue());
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
    void homeUsesExactPositionDimensionAndBothBounds() {
        var home = new C4OakMission.Home("a", 10.25, 64, 20.75);
        assertTrue(home.contains(new C4OakMission.Home("a", 12.25, 64, 20.75)));
        assertFalse(home.contains(new C4OakMission.Home("a", 12.25, 64.01, 20.75)));
        assertFalse(home.contains(new C4OakMission.Home("a", 10.25, 65.01, 20.75)));
        assertFalse(home.contains(new C4OakMission.Home("b", 10.25, 64, 20.75)));
    }

    @Test
    void readinessLossClosesActiveMissionOnceAndFencesStaleWork() {
        var f = new Fixture();
        f.start(false);
        f.next = MINING;
        f.tick();
        var token = f.engine.currentToken();
        var active = f.engine.statusSnapshot();
        int beforePickups = f.inventory;

        for (int i = 0; i < 3; i++) f.credit(1);
        f.replayDuringDrain = () -> assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                f.attribution.onVerifiedMiningPickup(C4OakMission.OAK, beforePickups + 2, 1));

        f.observe(false, false, false);
        f.mission.tick(null, null);

        var terminal = f.engine.statusSnapshot();
        assertEquals(CANCELLED, f.mission.state().phase());
        assertEquals("CONTROL_UNAVAILABLE", terminal.lastTaskReason());
        assertEquals(TaskOutcome.CANCELLED_BY_STOP, terminal.lastTaskOutcome());
        assertEquals(active.controlEpoch() + 1, terminal.controlEpoch());
        assertEquals(active.activeTaskId(), terminal.lastTaskId());
        assertEquals(3, terminal.lastTaskConfirmedDelta());
        assertEquals(0, terminal.lastTaskMined());
        assertEquals(3, f.mission.state().confirmed());
        assertEquals(1, f.actuatorTicks);
        assertEquals(1, f.stops);
        assertEquals(1, f.drains);
        assertFalse(f.engine.acceptsExternalPickup(token));
        assertFalse(f.engine.finishExternalTask(active.activeTaskId(), token.controlEpoch(),
                TaskOutcome.COMPLETED_CONFIRMED, "late"));
        assertEquals(CoreEngine.Rejection.REJECTED_STALE_EPOCH,
                f.engine.renewExternalTask("world", token.controlEpoch(), "late-renew", active.activeTaskId()).rejection());

        f.tick();
        assertEquals(terminal.controlEpoch(), f.engine.statusSnapshot().controlEpoch());
        assertEquals(terminal.lastTaskOutcome(), f.engine.statusSnapshot().lastTaskOutcome());
        assertEquals(CANCELLED, f.mission.state().phase());
        assertEquals(1, f.actuatorTicks);
        assertEquals(1, f.drains);
    }

    @Test
    void priorHumanOrGuardRevocationWinsOverReadinessLoss() {
        var stop = new Fixture();
        stop.start(false);
        stop.observe(false, false, true);
        assertEquals(ControlManager.TransitionKind.HUMAN_STOP, stop.control.humanStop("F8").kind());
        stop.observe(false, false, false);
        stop.mission.tick(null, null);
        assertEquals(ControlManager.HumanHold.EMERGENCY_STOP, stop.engine.statusSnapshot().hold());
        assertRevokedBeforeActuator(stop);

        var human = new Fixture();
        human.start(false);
        human.observe(false, false, true);
        assertEquals(ControlManager.TransitionKind.HUMAN_OVERRIDE, human.control.onHumanInput(true, true).kind());
        human.mission.tick(null, null);
        assertEquals(TaskOutcome.CANCELLED_BY_HUMAN, human.engine.statusSnapshot().lastTaskOutcome());
        assertRevokedBeforeActuator(human);

        var guard = new Fixture();
        guard.start(false);
        guard.observe(false, false, false);
        guard.control.acquireSurvivalGuard("test");
        guard.mission.tick(null, null);
        assertEquals(TaskOutcome.CANCELLED_BY_GUARD, guard.engine.statusSnapshot().lastTaskOutcome());
        assertRevokedBeforeActuator(guard);
    }

    @Test
    void reportsUnsafeHomeWithoutAcquiringALeaseThenAcceptsOneExplicitStart() {
        var f = new Fixture();
        f.safe = false;
        var before = f.engine.statusSnapshot();
        var rejected = f.mission.tryLocalStart("world", before.controlEpoch(), false, 8);
        assertEquals("UNSAFE_HOME", rejected.reason());
        assertEquals(before, rejected.checked());
        assertNotNull(rejected.attemptedTaskId());
        assertNull(f.engine.currentToken());
        assertEquals(before.controlEpoch(), f.engine.statusSnapshot().controlEpoch());
        assertEquals(1, f.homeProbes);

        f.safe = true;
        f.tick();
        assertNull(f.engine.currentToken());
        assertNull(f.mission.tryLocalStart("world", before.controlEpoch(), false, 8));
        var token = f.engine.currentToken();
        assertNotNull(token);
        assertEquals(before.controlEpoch() + 1, token.controlEpoch());
        assertEquals("MISSION_ACTIVE", f.mission.tryLocalStart("world", token.controlEpoch(), false, 8).reason());
        assertEquals(token, f.engine.currentToken());
        assertEquals(2, f.homeProbes);
    }

    @Test
    void reportsTheEngineOwnerRejectionWithoutRevokingGuardOrAcquiringALease() {
        var f = new Fixture();
        f.control.acquireSurvivalGuard("test");
        var before = f.engine.statusSnapshot();
        var rejected = f.mission.tryLocalStart("world", before.controlEpoch(), false, 8);
        assertEquals(CoreEngine.Rejection.REJECTED_WRONG_OWNER, rejected.engineRejection());
        assertEquals(ControlOwner.GUARD, rejected.checked().owner());
        assertEquals(before.controlEpoch(), f.engine.statusSnapshot().controlEpoch());
        assertNull(f.engine.statusSnapshot().activeTaskId());
    }

    @Test
    void keepsMissionPrecheckOrderAndDoesNotProbeHomeOnWorldOrInputRejection() {
        var f = new Fixture();
        long epoch = f.engine.statusSnapshot().controlEpoch();
        f.observe(false, false, true);
        assertEquals("INPUT_NOT_READY", f.mission.tryLocalStart("different", epoch + 1, false, 8).reason());
        f.observe(false, true, true);
        assertEquals("HUMAN_INPUT_ACTIVE", f.mission.tryLocalStart("different", epoch + 1, false, 8).reason());
        f.observe(false);
        assertEquals("STALE_EPOCH", f.mission.tryLocalStart("different", epoch + 1, false, 8).reason());
        assertEquals("SESSION_MISMATCH", f.mission.tryLocalStart("different", epoch, false, 8).reason());
        assertEquals(0, f.homeProbes);
        assertNull(f.engine.currentToken());
    }

    private static void assertRevokedBeforeActuator(Fixture fixture) {
        assertEquals(CANCELLED, fixture.mission.state().phase());
        assertEquals("CONTROL_REVOKED", fixture.mission.state().reason());
        assertEquals(0, fixture.actuatorTicks);
    }

    private static final class Fixture implements WorldPort, BaritonePort, C4OakMission.Game {
        int globalMineStarts, actuatorTicks, stops, drains, homeProbes;
        boolean safe = true;
        Runnable replayDuringDrain = () -> { };
        int inventory = 3;
        C4OakMission.Phase next = SELECTING_TARGET;
        final CoreEngine engine = new CoreEngine(this, this, id -> new BlockValidationPort.Block(false, 2),
                CoreEngine.PLANNING_TIMEOUT, new C3TaskReceipts() {
                    @Override public void drain(CoreEngine.Token token, long tick, boolean leaseValid) {
                        drains++;
                        replayDuringDrain.run();
                    }
                });
        final InventoryProvenanceGate attribution = new InventoryProvenanceGate(engine, this);
        final ControlManager control = new ControlManager(engine, this);
        final C4OakMission mission = new C4OakMission(engine, this);

        Fixture() { for (int i = 0; i <= CoreEngine.BOOTSTRAP_MIN_TICKS; i++) observe(false); }
        void start(boolean llm) { assertTrue(mission.start("world", engine.statusSnapshot().controlEpoch(), llm, 8)); }
        void observe(boolean paused) { observe(paused, true, false); }
        void observe(boolean paused, boolean inputReady, boolean manualMovement) {
            engine.observeWorldTick("world", new CoreEngine.WorldTick(true, paused, inputReady, true, true, true,
                    false, manualMovement, StatusSnapshot.BaritoneStatus.INACTIVE));
        }
        void tick() { observe(false); mission.tick(null, null); }
        void credit(int count) {
            int before = inventory;
            inventory += count;
            assertEquals(InventoryProvenanceGate.Attribution.CREDITED,
                    attribution.onVerifiedMiningPickup(C4OakMission.OAK, before, count));
        }

        @Override public C4OakMission.Home safeHome() {
            homeProbes++;
            return safe ? new C4OakMission.Home("a", .25, 64, .75) : null;
        }
        @Override public void begin(C4OakMission.Home home, int radius, long tick) { }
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
