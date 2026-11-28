package dev.mcaicore.fabric;

import dev.mcaicore.BaritonePort;
import dev.mcaicore.BlockValidationPort;
import dev.mcaicore.C4OakMission;
import dev.mcaicore.C4Sequence;
import dev.mcaicore.C4SessionCredit;
import dev.mcaicore.ControlManager;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.GuardPlan;
import dev.mcaicore.GuardPort;
import dev.mcaicore.SafetyReading;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.SurvivalGuard;
import dev.mcaicore.WorldPort;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

final class BridgeEmergencyStopTest {
    private static final String SESSION = "world-session-1";

    private static final class Harness {
        final AtomicInteger stopAllMovementCalls = new AtomicInteger();
        final AtomicInteger gameStopCalls = new AtomicInteger();
        final AtomicBoolean baritoneDriving = new AtomicBoolean();
        final AtomicBoolean inputReady = new AtomicBoolean(true);
        final AtomicBoolean paused = new AtomicBoolean(false);
        final AtomicBoolean threatPresent = new AtomicBoolean(false);
        final List<ControlManager.Transition> transitions = new ArrayList<>();
        final AtomicLong clock = new AtomicLong();

        final WorldPort world = (WorldPort) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{WorldPort.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "stopAllMovement" -> {
                            stopAllMovementCalls.incrementAndGet();
                            baritoneDriving.set(false);
                            return null;
                        }
                        case "isBaritoneDriving" -> { return baritoneDriving.get(); }
                        case "hasUsablePickaxe", "isGuardSafetyRestored" -> { return true; }
                        case "inventorySnapshot" -> { return java.util.Map.of(); }
                        case "cancelTaskMovement", "pauseTaskMovement", "resumeOrReplanTaskMovement",
                                "performGuardStep", "releaseMovementAndMining", "onGuardRelease" -> { return null; }
                        case "readSafety" -> {
                            return new SafetyReading(true, threatPresent.get(), false, 300, 300, 20, true, true,
                                    false, false, false, true);
                        }
                        default -> {
                            Class<?> rt = method.getReturnType();
                            if (rt == boolean.class) return false;
                            if (rt == int.class) return 0;
                            if (rt == long.class) return 0L;
                            return null;
                        }
                    }
                });

        final BaritonePort baritone = (BaritonePort) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{BaritonePort.class}, (proxy, method, args) -> {
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return false;
                    if (rt == int.class) return 0;
                    if (rt == long.class) return 0L;
                    return StatusSnapshot.BaritoneStatus.INACTIVE;
                });

        final C4OakMission.Game game = (C4OakMission.Game) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{C4OakMission.Game.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "safeHome" -> { return new C4OakMission.Home("minecraft:overworld", 0.5, 64.0, 0.5); }
                        case "stop", "pause" -> {
                            gameStopCalls.incrementAndGet();
                            return null;
                        }
                        case "tick" -> { return new C4OakMission.Step(C4OakMission.Phase.MINING, null); }
                        default -> { return null; }
                    }
                });

        final GuardPort guardPort = (GuardPort) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{GuardPort.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "readSafety" -> {
                            return new SafetyReading(true, threatPresent.get(), false, 300, 300, 20, true, true,
                                    false, false, false, true);
                        }
                        case "stopAllMovement" -> {
                            stopAllMovementCalls.incrementAndGet();
                            baritoneDriving.set(false);
                            return null;
                        }
                        default -> {
                            Class<?> rt = method.getReturnType();
                            if (rt == boolean.class) return false;
                            if (rt == int.class) return 0;
                            if (rt == long.class) return 0L;
                            return null;
                        }
                    }
                });

        final CoreEngine engine = new CoreEngine(world, baritone, id -> new BlockValidationPort.Block(false, 1));
        final ControlManager control = new ControlManager(engine, world);
        final SurvivalGuard guard = new SurvivalGuard(control, guardPort, () -> new SurvivalGuard.Reading(
                guardPort.readSafety(), threatPresent.get(), false, 20f, false));
        final List<String> missionRejections = new ArrayList<>();
        final C4OakMission mission = new C4OakMission(engine, game, missionRejections::add);
        final C4SessionCredit credit = new C4SessionCredit();
        final C4Sequence sequence = new C4Sequence(engine, mission, credit, () -> true, () -> true, () -> false);
        final C4Commands commands = new C4Commands(() -> engine.statusSnapshot(), NOPLogger.NOP_LOGGER, clock::get);

        Harness() {
            commands.attach(sequence);
            bootstrap();
        }

        void bootstrap() {
            for (int i = 0; i < CoreEngine.BOOTSTRAP_MIN_TICKS; i++) {
                tickWorld();
            }
            commands.syncSequence();
        }

        void tickWorld() {
            control.runLocked(() -> {
                engine.observeWorldTick(SESSION, new CoreEngine.WorldTick(
                        true, paused.get(), inputReady.get(), true, true, true,
                        threatPresent.get(), false, StatusSnapshot.BaritoneStatus.INACTIVE));
                guard.tick(engine::tick, false);
                commands.observeSequence();
                commands.tick(mission, engine.statusSnapshot(), true, null);
            });
        }

        boolean applyBridgeEstop() {
            return control.tick(() -> commands.applyEmergencyStops(
                    control, mission, baritoneDriving::get, world::stopAllMovement, t -> {
                        if (t != null && t.kind() != ControlManager.TransitionKind.NOOP) {
                            transitions.add(t);
                            commands.invalidate(mission, t.kind().name());
                            commands.observeSequence();
                        }
                    }));
        }

        void openAndRunSequence(String seqId, String taskId) {
            long epoch = engine.statusSnapshot().controlEpoch();
            assertEquals("QUEUED_FOR_VALIDATION",
                    commands.offerSequence("open " + SESSION + " " + epoch + " cmd-open-" + seqId + " " + seqId));
            tickWorld();
            epoch = engine.statusSnapshot().controlEpoch();
            assertEquals("QUEUED_FOR_VALIDATION",
                    commands.offerSequence("enqueue " + SESSION + " " + epoch + " cmd-enq-" + taskId + " " + taskId + " 8"));
            assertEquals("QUEUED_FOR_VALIDATION",
                    commands.offerSequence("run " + SESSION + " " + epoch + " cmd-run-" + seqId + " " + seqId));
            tickWorld();
            assertTrue(commands.sequenceReserved(), () -> "status=" + engine.statusSnapshot()
                    + " seqState=" + sequence.state() + " mission=" + mission.state()
                    + " rejections=" + missionRejections);
        }
    }

    @Test
    void bridgeEmergencyStopMatchesF8LatchAndRevokesActiveExecution() {
        var h = new Harness();
        h.openAndRunSequence("seq1", "task1");
        h.baritoneDriving.set(true);
        long epochBefore = h.engine.statusSnapshot().controlEpoch();

        String queued = h.commands.offerEmergencyStop(SESSION + " estop-1");
        assertEquals("QUEUED_FOR_EMERGENCY_STOP", queued);
        // Queued request must not mutate control state or report physical shutdown before client tick.
        assertEquals(epochBefore, h.engine.statusSnapshot().controlEpoch());
        assertNotEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());
        assertTrue(h.commands.lastEmergencyStopReply().startsWith("QUEUED:"));

        assertTrue(h.applyBridgeEstop());
        var snap = h.engine.statusSnapshot();
        assertEquals(ControlManager.HumanHold.EMERGENCY_STOP, h.control.hold());
        assertEquals(ControlManager.Authority.HUMAN, h.control.owner());
        assertEquals(ControlOwner.HUMAN, snap.owner());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, snap.status());
        assertTrue(snap.controlEpoch() > epochBefore);
        assertFalse(h.commands.sequenceReserved());
        assertFalse(h.mission.active());
        assertTrue(h.stopAllMovementCalls.get() >= 1);
        assertTrue(h.gameStopCalls.get() >= 1);
        assertEquals("BRIDGE_ESTOP", h.transitions.getLast().reason());
        assertTrue(h.commands.lastEmergencyStopReply().startsWith("APPLIED:"));
    }

    @Test
    void emergencyStopWorksWithoutFocusInputReadySequenceOrAgentOwnershipAndWithStaleEpoch() {
        var h = new Harness();
        long staleEpoch = h.engine.statusSnapshot().controlEpoch();
        // Advance epoch so staleEpoch is genuinely stale, and drop focus/inputReady/pause.
        h.control.humanCancel("bump-epoch");
        h.control.humanRelease("clear-cancel");
        assertTrue(h.engine.statusSnapshot().controlEpoch() > staleEpoch);
        h.inputReady.set(false);
        h.paused.set(true);
        h.tickWorld();

        assertEquals(ControlOwner.NONE, h.engine.statusSnapshot().owner());
        assertFalse(h.commands.sequenceReserved());

        String res = h.commands.offerEmergencyStop(SESSION + " " + staleEpoch + " estop-unfocused");
        assertEquals("QUEUED_FOR_EMERGENCY_STOP", res);
        assertTrue(h.applyBridgeEstop());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());
        assertEquals(ControlManager.HumanHold.EMERGENCY_STOP, h.control.hold());
    }

    @Test
    void pendingAndStaleOrdinaryCommandsCannotBypassEmergencyStopAndOpenRemainsRejected() {
        var h = new Harness();
        long epoch = h.engine.statusSnapshot().controlEpoch();
        assertEquals("QUEUED_FOR_VALIDATION",
                h.commands.offerSequence("open " + SESSION + " " + epoch + " cmd-open seq-race"));
        assertEquals("QUEUED_FOR_EMERGENCY_STOP",
                h.commands.offerEmergencyStop(SESSION + " " + epoch + " estop-race"));

        assertTrue(h.applyBridgeEstop());
        h.tickWorld();
        assertFalse(h.commands.sequenceReserved());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());

        // Subsequent OPEN with the new post-stop epoch must still be rejected while EMERGENCY_STOPPED.
        long postStopEpoch = h.engine.statusSnapshot().controlEpoch();
        assertEquals("QUEUED_FOR_VALIDATION",
                h.commands.offerSequence("open " + SESSION + " " + postStopEpoch + " cmd-open-after seq-after"));
        h.tickWorld();
        assertFalse(h.commands.sequenceReserved());
        assertEquals(ControlOwner.HUMAN, h.engine.statusSnapshot().owner());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());
    }

    @Test
    void repeatedStopRequestsAreSafeAndReplayOrForeignSessionRejected() {
        var h = new Harness();
        assertEquals("REJECTED_SESSION_MISMATCH", h.commands.offerEmergencyStop("wrong-session estop-1"));
        assertEquals("REJECTED_SCHEMA", h.commands.offerEmergencyStop(""));
        assertEquals("REJECTED_SCHEMA", h.commands.offerEmergencyStop(SESSION + " -1 estop-bad-epoch"));

        assertEquals("QUEUED_FOR_EMERGENCY_STOP", h.commands.offerEmergencyStop(SESSION + " estop-1"));
        assertEquals("REJECTED_DUPLICATE_COMMAND", h.commands.offerEmergencyStop(SESSION + " estop-1"));
        assertTrue(h.applyBridgeEstop());
        long latchedEpoch = h.engine.statusSnapshot().controlEpoch();

        // Repeated stop with a new commandId is safe, idempotent on epoch, and stops stray Baritone driving.
        h.baritoneDriving.set(true);
        int stopsBefore = h.stopAllMovementCalls.get();
        assertEquals("QUEUED_FOR_EMERGENCY_STOP", h.commands.offerEmergencyStop(SESSION + " estop-2"));
        assertTrue(h.applyBridgeEstop());
        assertEquals(latchedEpoch, h.engine.statusSnapshot().controlEpoch());
        assertTrue(h.stopAllMovementCalls.get() > stopsBefore);
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());
    }

    @Test
    void ordinarySequenceStopPreservesExistingSemanticsAndF9ReleasesEmergencyStop() {
        var h = new Harness();
        h.openAndRunSequence("seq1", "task1");
        long epoch = h.engine.statusSnapshot().controlEpoch();
        assertEquals("QUEUED_FOR_VALIDATION",
                h.commands.offerSequence("stop " + SESSION + " " + epoch + " cmd-stop seq1"));
        h.tickWorld();
        assertFalse(h.commands.sequenceReserved());
        assertNotEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());
        assertEquals(ControlManager.HumanHold.NONE, h.control.hold());

        // Now trigger bridge emergency stop, verify Guard cannot override HUMAN, and F9 releases.
        assertEquals("QUEUED_FOR_EMERGENCY_STOP", h.commands.offerEmergencyStop(SESSION + " estop-f9"));
        assertTrue(h.applyBridgeEstop());
        h.threatPresent.set(true);
        h.tickWorld();
        assertEquals(ControlManager.Authority.HUMAN, h.control.owner());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());

        var release = h.control.humanRelease("LOCAL_F9");
        assertEquals(ControlManager.TransitionKind.HUMAN_RELEASE, release.kind());
        assertEquals(CoreEngine.Status.IDLE, h.engine.statusSnapshot().status());
        assertEquals(ControlManager.HumanHold.NONE, h.control.hold());
    }

    @Test
    void authorizationBoundaryRejectsDedicatedServerAndEntitySources() {
        assertTrue(C4Commands.bridgeSourceAllowed(false, false));
        assertFalse(C4Commands.bridgeSourceAllowed(true, false));
        assertFalse(C4Commands.bridgeSourceAllowed(false, true));
        assertFalse(C4Commands.bridgeSourceAllowed(true, true));
    }

    @Test
    void bridgeEstopDominatesSameTickF9AndClearsInterveningMailboxEntries() {
        var h = new Harness();
        long preStopEpoch = h.engine.statusSnapshot().controlEpoch();

        assertEquals("QUEUED_FOR_EMERGENCY_STOP",
                h.commands.offerEmergencyStop(SESSION + " " + preStopEpoch + " estop-f9-race"));
        // Ordinary command arriving between E-STOP enqueue and application.
        assertEquals("QUEUED_FOR_VALIDATION",
                h.commands.offerSequence("open " + SESSION + " " + preStopEpoch + " cmd-between seq-between"));

        boolean bridgeStopApplied = h.applyBridgeEstop();
        assertTrue(bridgeStopApplied);
        // Same-tick F9 must not clear the newly latched E-STOP.
        assertFalse(C4Commands.shouldReleaseLocalF9(false, bridgeStopApplied, true));
        assertEquals(ControlManager.HumanHold.EMERGENCY_STOP, h.control.hold());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());

        h.tickWorld();
        assertFalse(h.commands.sequenceReserved());
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, h.engine.statusSnapshot().status());

        // Subsequent deliberate F9 on a later tick without E-STOP must release the latch.
        assertTrue(C4Commands.shouldReleaseLocalF9(false, false, true));
        var release = h.control.humanRelease("LOCAL_F9");
        assertEquals(ControlManager.TransitionKind.HUMAN_RELEASE, release.kind());
        assertEquals(ControlManager.HumanHold.NONE, h.control.hold());
        assertEquals(CoreEngine.Status.IDLE, h.engine.statusSnapshot().status());
    }
}
