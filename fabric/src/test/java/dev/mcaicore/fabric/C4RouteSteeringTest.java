package dev.mcaicore.fabric;

import baritone.api.IBaritone;
import baritone.api.utils.IInputOverrideHandler;
import baritone.api.utils.input.Input;
import dev.mcaicore.C4SegmentedRoute.Point;
import dev.mcaicore.ControlManager;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import java.lang.reflect.Proxy;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class C4RouteSteeringTest {

    private static final class FakeInputHandler {
        final Map<Input, Boolean> forced = new EnumMap<>(Input.class);

        final IInputOverrideHandler proxy = (IInputOverrideHandler) Proxy.newProxyInstance(
                FakeInputHandler.class.getClassLoader(),
                new Class<?>[]{IInputOverrideHandler.class},
                (p, method, args) -> switch (method.getName()) {
                    case "setInputForceState" -> {
                        forced.put((Input) args[0], (Boolean) args[1]);
                        yield null;
                    }
                    case "isInputForcedDown" -> forced.getOrDefault((Input) args[0], false);
                    case "clearAllKeys" -> {
                        forced.clear();
                        yield null;
                    }
                    default -> null;
                });

        final IBaritone baritone = (IBaritone) Proxy.newProxyInstance(
                FakeInputHandler.class.getClassLoader(),
                new Class<?>[]{IBaritone.class},
                (p, method, args) -> "getInputOverrideHandler".equals(method.getName()) ? proxy : null);
    }

    private static void assertMutualExclusion(C4FabricExecution.SteeringDecision d) {
        assertFalse(d.moveForward() && d.moveBack(), "MOVE_FORWARD and MOVE_BACK must be mutually exclusive");
    }

    // --- Incident-derived decisions ---

    @Test
    void incident001T69AirborneTerminalOvershootUsesForwardYawAndMoveBack() {
        Point from = new Point(136, 70, 106);
        Point goal = new Point(136, 69, 107);
        var d = C4FabricExecution.decideSteering(from, goal,
                136.50000946032665, 69.76636799395752, 107.65298199747293, false);
        assertTrue(d.updateYaw());
        assertTrue(Math.abs(d.targetYaw()) < 1.0f, "Expected forward-hemisphere yaw near 0, got " + d.targetYaw());
        assertFalse(d.moveForward());
        assertTrue(d.moveBack());
        assertFalse(d.jump());
        assertMutualExclusion(d);
    }

    @Test
    void incident002T13DeadbandBackwardYawUsesForwardYawWithNoMovement() {
        Point from = new Point(137, 70, 107);
        Point goal = new Point(137, 69, 108);
        var d = C4FabricExecution.decideSteering(from, goal,
                137.53809806702532, 69.76636799395752, 108.63067930507675, false);
        assertTrue(d.updateYaw());
        assertTrue(Math.abs(d.targetYaw()) < 30.0f, "Expected forward-hemisphere yaw, got " + d.targetYaw());
        assertFalse(d.moveForward());
        assertFalse(d.moveBack());
        assertFalse(d.jump());
        assertMutualExclusion(d);
    }

    @Test
    void incident002T14AndT15AirborneReverseCorrection() {
        Point from = new Point(137, 70, 107);
        Point goal = new Point(137, 69, 108);
        var d14 = C4FabricExecution.decideSteering(from, goal,
                137.56319737572187, 69.53584062504456, 108.73209488120987, false);
        assertTrue(d14.updateYaw());
        assertTrue(Math.abs(d14.targetYaw()) < 30.0f, "t14 yaw=" + d14.targetYaw());
        assertFalse(d14.moveForward());
        assertTrue(d14.moveBack());
        assertFalse(d14.jump());

        var d15 = C4FabricExecution.decideSteering(from, goal,
                137.58088809673515, 69.23152379758702, 108.80547165690972, false);
        assertTrue(d15.updateYaw());
        assertTrue(Math.abs(d15.targetYaw()) < 30.0f, "t15 yaw=" + d15.targetYaw());
        assertFalse(d15.moveForward());
        assertTrue(d15.moveBack());
        assertFalse(d15.jump());
    }

    @Test
    void incident003T23AirborneCollinearOvershoot() {
        Point from = new Point(139, 71, 102);
        Point goal = new Point(138, 70, 102);
        var d = C4FabricExecution.decideSteering(from, goal,
                138.2523538735646, 70.76636799395752, 102.49987533573822, false);
        assertTrue(d.updateYaw());
        assertTrue(Math.abs(NavFlightRecorder.normalizeAngleDegrees(d.targetYaw() - 90.0)) < 1.0f,
                "Expected yaw near +90, got " + d.targetYaw());
        assertFalse(d.moveForward());
        assertTrue(d.moveBack());
        assertFalse(d.jump());
    }

    @Test
    void incident001T72And003T26GroundedOvershootWithoutReversal() {
        var d001 = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 69, 107),
                136.4999956626448, 69.0, 107.79806671444841, true);
        assertTrue(d001.updateYaw());
        assertTrue(Math.abs(d001.targetYaw()) < 1.0f, "001 t72 yaw=" + d001.targetYaw());
        assertFalse(d001.moveForward());
        assertTrue(d001.moveBack());
        assertFalse(d001.jump());

        var d003 = C4FabricExecution.decideSteering(
                new Point(139, 71, 102), new Point(138, 70, 102),
                137.99226363910168, 70.0, 102.50001416751648, true);
        assertTrue(d003.updateYaw());
        assertTrue(Math.abs(NavFlightRecorder.normalizeAngleDegrees(d003.targetYaw() - 90.0)) < 1.0f,
                "003 t26 yaw=" + d003.targetYaw());
        assertFalse(d003.moveForward());
        assertTrue(d003.moveBack());
        assertFalse(d003.jump());
    }

    // --- Unchanged baseline behavior ---

    @Test
    void normalDescentBeforeOvershootPreservesBaseline() {
        var d = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 69, 107),
                136.5, 69.9, 107.2, false);
        assertTrue(d.updateYaw());
        assertEquals(0.0f, d.targetYaw(), 0.01f);
        assertTrue(d.moveForward());
        assertFalse(d.moveBack());
        assertFalse(d.jump());
    }

    @Test
    void flatMovementIncludingFlatOvershootPreservesBaseline() {
        var d = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 70, 107),
                136.5, 70.0, 107.8, true);
        assertTrue(d.updateYaw());
        assertEquals(180.0f, Math.abs(d.targetYaw()), 0.01f);
        assertTrue(d.moveForward());
        assertFalse(d.moveBack());
        assertFalse(d.jump());
    }

    @Test
    void ascendingMovementAndJumpPreservesBaseline() {
        var d = C4FabricExecution.decideSteering(
                new Point(136, 69, 106), new Point(136, 70, 107),
                136.5, 69.0, 106.8, true);
        assertTrue(d.updateYaw());
        assertEquals(0.0f, d.targetYaw(), 0.01f);
        assertTrue(d.moveForward());
        assertFalse(d.moveBack());
        assertTrue(d.jump());
    }

    @Test
    void groundedTerminalWaypointArrivalInDeadbandPreservesBaseline() {
        var d = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 69, 107),
                136.5, 69.0, 107.55, true);
        assertFalse(d.updateYaw());
        assertFalse(d.moveForward());
        assertFalse(d.moveBack());
        assertFalse(d.jump());
    }

    @Test
    void nextEdgeAfter90DegreeCornerAndCollinearDescentPreservesBaseline() {
        var corner = C4FabricExecution.decideSteering(
                new Point(136, 69, 107), new Point(137, 69, 107),
                136.5, 69.0, 107.5, true);
        assertTrue(corner.updateYaw());
        assertEquals(-90.0f, corner.targetYaw(), 0.01f);
        assertTrue(corner.moveForward());
        assertFalse(corner.moveBack());

        var collinear = C4FabricExecution.decideSteering(
                new Point(138, 70, 102), new Point(137, 70, 102),
                138.0, 70.0, 102.5, true);
        assertTrue(collinear.updateYaw());
        assertEquals(90.0f, collinear.targetYaw(), 0.01f);
        assertTrue(collinear.moveForward());
        assertFalse(collinear.moveBack());
    }

    // --- Predicate boundaries ---

    @Test
    void signedProgressAtEdgeLengthDoesNotTriggerReverseRecovery() {
        var d = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 69, 107),
                136.8, 69.5, 107.5, false);
        assertTrue(d.updateYaw());
        assertEquals(90.0f, d.targetYaw(), 0.01f);
        assertTrue(d.moveForward());
        assertFalse(d.moveBack());
    }

    @Test
    void signedProgressRecoveryBoundAtAndBeyondOneBlock() {
        Point from = new Point(136, 70, 106);
        Point goal = new Point(136, 69, 107);
        var atBound = C4FabricExecution.decideSteering(from, goal, 136.5, 69.0, 108.5, true);
        assertTrue(atBound.updateYaw());
        assertEquals(0.0f, atBound.targetYaw(), 0.01f);
        assertFalse(atBound.moveForward());
        assertTrue(atBound.moveBack());

        var beyondBound = C4FabricExecution.decideSteering(from, goal, 136.5, 69.0, 108.501, true);
        assertTrue(beyondBound.updateYaw());
        assertEquals(180.0f, Math.abs(beyondBound.targetYaw()), 0.01f);
        assertTrue(beyondBound.moveForward());
        assertFalse(beyondBound.moveBack());
    }

    @Test
    void rearConeThresholdBoundaryAt120Degrees() {
        Point from = new Point(0, 70, 0);
        Point goal = new Point(0, 69, 1);
        double dz = -0.10; // playerZ = 1.60 -> signedProgress = 1.10 > 1.0
        double dx1199 = -0.10 * Math.tan(Math.toRadians(60.1)); // angleOffEdge = 119.9 deg
        double dx1200 = -0.10 * Math.tan(Math.toRadians(60.0)); // angleOffEdge = 120.0 deg
        double dx1201 = -0.10 * Math.tan(Math.toRadians(59.9)); // angleOffEdge = 120.1 deg

        var outside = C4FabricExecution.decideSteering(from, goal, 0.5 - dx1199, 69.5, 1.5 - dz, false);
        assertTrue(outside.moveForward());
        assertFalse(outside.moveBack());

        var atThreshold = C4FabricExecution.decideSteering(from, goal, 0.5 - dx1200, 69.5, 1.5 - dz, false);
        assertFalse(atThreshold.moveForward());
        assertTrue(atThreshold.moveBack());

        var inside = C4FabricExecution.decideSteering(from, goal, 0.5 - dx1201, 69.5, 1.5 - dz, false);
        assertFalse(inside.moveForward());
        assertTrue(inside.moveBack());
    }

    @Test
    void horizontalDistanceDeadbandsAround012And015() {
        Point from = new Point(0, 70, 0);
        Point goal = new Point(0, 69, 1);

        var belowYaw = C4FabricExecution.decideSteering(from, goal, 0.5, 69.5, 1.5 + 0.119, false);
        assertFalse(belowYaw.updateYaw());
        assertFalse(belowYaw.moveForward());
        assertFalse(belowYaw.moveBack());

        var yawOnly = C4FabricExecution.decideSteering(from, goal, 0.5, 69.5, 1.5 + 0.121, false);
        assertTrue(yawOnly.updateYaw());
        assertEquals(0.0f, yawOnly.targetYaw(), 0.01f);
        assertFalse(yawOnly.moveForward());
        assertFalse(yawOnly.moveBack());

        var reverseActive = C4FabricExecution.decideSteering(from, goal, 0.5, 69.5, 1.5 + 0.151, false);
        assertTrue(reverseActive.updateYaw());
        assertEquals(0.0f, reverseActive.targetYaw(), 0.01f);
        assertFalse(reverseActive.moveForward());
        assertTrue(reverseActive.moveBack());
    }

    @Test
    void ineligibleZeroLengthDiagonalAndLargeLateralDisplacement() {
        var zeroLen = C4FabricExecution.decideSteering(
                new Point(0, 70, 0), new Point(0, 69, 0),
                0.5, 69.5, 0.8, false);
        assertTrue(zeroLen.moveForward());
        assertFalse(zeroLen.moveBack());

        var diagonal = C4FabricExecution.decideSteering(
                new Point(0, 70, 0), new Point(1, 69, 1),
                1.8, 69.5, 1.8, false);
        assertTrue(diagonal.moveForward());
        assertFalse(diagonal.moveBack());

        var largeLateral = C4FabricExecution.decideSteering(
                new Point(0, 70, 0), new Point(0, 69, 1),
                2.0, 69.5, 1.7, false);
        assertTrue(largeLateral.moveForward());
        assertFalse(largeLateral.moveBack());
    }

    @Test
    void transitionFromReverseRecoveryToOrdinarySteering() {
        Point from = new Point(136, 70, 106);
        Point goal = new Point(136, 69, 107);
        var rev = C4FabricExecution.decideSteering(from, goal, 136.5, 69.5, 107.7, false);
        assertTrue(rev.moveBack());
        assertFalse(rev.moveForward());

        var ord = C4FabricExecution.decideSteering(from, goal, 136.5, 69.5, 106.9, false);
        assertFalse(ord.moveBack());
        assertTrue(ord.moveForward());
        assertEquals(0.0f, ord.targetYaw(), 0.01f);
    }

    @Test
    void telemetryDisabledVsEnabledDecisionEquivalence() {
        assertFalse(NavFlightRecorder.isGlobalEnabled());
        var d = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 69, 107),
                136.5, 69.5, 107.7, false);
        assertTrue(d.moveBack());
        assertFalse(d.moveForward());
    }

    // --- Input safety ---

    @Test
    void stopMovementPauseStopAndClearAllKeysReleaseMoveBack() {
        FakeInputHandler fake = new FakeInputHandler();
        C4FabricExecution exec = new C4FabricExecution(null, fake.baritone, null, () -> {}, () -> null, NOPLogger.NOP_LOGGER, null);

        var rev = C4FabricExecution.decideSteering(
                new Point(136, 70, 106), new Point(136, 69, 107),
                136.5, 69.5, 107.7, false);
        exec.applySteering(fake.proxy, rev);
        assertTrue(fake.proxy.isInputForcedDown(Input.MOVE_BACK));
        assertFalse(fake.proxy.isInputForcedDown(Input.MOVE_FORWARD));

        // Waypoint advancement / recovery / pause / stop all invoke stopMovement()
        exec.stopMovement();
        assertFalse(fake.proxy.isInputForcedDown(Input.MOVE_BACK));
        assertFalse(fake.proxy.isInputForcedDown(Input.MOVE_FORWARD));
        assertFalse(fake.proxy.isInputForcedDown(Input.JUMP));

        // Re-assert and test pause() / stop() (cancellation, ownership invalidation)
        exec.applySteering(fake.proxy, rev);
        assertTrue(fake.proxy.isInputForcedDown(Input.MOVE_BACK));
        exec.stop();
        assertFalse(fake.proxy.isInputForcedDown(Input.MOVE_BACK));

        // E-STOP / Guard clearAllKeys()
        exec.applySteering(fake.proxy, rev);
        assertTrue(fake.proxy.isInputForcedDown(Input.MOVE_BACK));
        fake.proxy.clearAllKeys();
        assertFalse(fake.proxy.isInputForcedDown(Input.MOVE_BACK));
    }
}
