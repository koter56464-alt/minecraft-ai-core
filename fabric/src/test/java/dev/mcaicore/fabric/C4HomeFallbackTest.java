package dev.mcaicore.fabric;

import dev.mcaicore.C4HomeArrival;
import dev.mcaicore.C4OakMission;
import dev.mcaicore.C4OakMission.Home;
import dev.mcaicore.C4OakMission.Phase;
import dev.mcaicore.C4SegmentedRoute.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.*;

final class C4HomeFallbackTest {

    private static final Home L02_EXACT_HOME = new Home(
            "minecraft:overworld", -368.6211114417802, 67.0, 429.5795623303364);
    private static final Point L02_HOME_BLOCK = new Point(-369, 67, 429);
    private static final Home L02_START_POS = new Home(
            "minecraft:overworld", -373.4967082611133, 64.0, 431.0173695816031);

    @Test
    void airborneTicksAtExactHomeCannotCountTowardSettlement() {
        var exec = new C4FabricExecution(null, null, null, () -> { }, () -> null, NOPLogger.NOP_LOGGER, null);
        exec.seedHomeForTest(L02_EXACT_HOME, L02_HOME_BLOCK);
        for (int tick = 0; tick < C4HomeArrival.REQUIRED_STABLE_TICKS * 2; tick++) {
            boolean grounded = tick >= C4HomeArrival.REQUIRED_STABLE_TICKS;
            var step = exec.returnHomeStep(tick, C4OakMission.REQUIRED, () -> true,
                    () -> L02_EXACT_HOME, () -> L02_HOME_BLOCK, () -> grounded,
                    p -> true, p -> true, () -> true,
                    (t, fallback, goals) -> { throw new AssertionError("Already at HOME"); });
            assertEquals(tick + 1 == 2 * C4HomeArrival.REQUIRED_STABLE_TICKS
                    ? Phase.SUCCEEDED : Phase.RETURNING_HOME, step.phase());
        }
    }

    @Test
    void homeGroundValidationRejectsMidAirAirAndLeavesAndAcceptsSolidGround() {
        assertEquals("NOT_ON_GROUND",
                FabricWorldPort.validateHomeGround(false, true, false, true, true, true, false, false));
        assertEquals("HOME_CHUNK_UNLOADED",
                FabricWorldPort.validateHomeGround(true, false, false, true, true, true, false, false));
        assertEquals("NO_FLOOR_COLLISION",
                FabricWorldPort.validateHomeGround(true, true, true, false, false, true, false, false));
        assertEquals("LEAF_GROUND",
                FabricWorldPort.validateHomeGround(true, true, false, true, true, true, true, false));
        assertEquals("UNSUPPORTED_GROUND",
                FabricWorldPort.validateHomeGround(true, true, false, true, false, true, false, false));
        assertEquals("UNSUPPORTED_GROUND",
                FabricWorldPort.validateHomeGround(true, true, false, true, true, false, false, false));
        assertEquals("UNSUPPORTED_GROUND",
                FabricWorldPort.validateHomeGround(true, true, false, true, true, true, false, true));
        assertNull(
                FabricWorldPort.validateHomeGround(true, true, false, true, true, true, false, false));
    }

    @Test
    void commandsSurfaceHomeStartRejectionInSequenceStatus() {
        var commands = new C4Commands(() -> null, NOPLogger.NOP_LOGGER);
        assertFalse(commands.sequenceStatusLine().contains("lastRejection="));
        commands.noteStartRejection("check=HOME reason=LEAF_GROUND home=(-369, 67, 429)");
        assertEquals("check=HOME reason=LEAF_GROUND home=(-369, 67, 429)", commands.lastStartRejection());
        assertTrue(commands.sequenceStatusLine().contains("lastRejection=check=HOME reason=LEAF_GROUND home=(-369, 67, 429)"));
    }

    @Test
    void unsupportedMidAirExactHomeFallsBackToNearestGroundCellAndSucceeds() {
        var exec = new C4FabricExecution(null, null, null, () -> { }, () -> null, NOPLogger.NOP_LOGGER, null);
        exec.seedHomeForTest(L02_EXACT_HOME, L02_HOME_BLOCK);

        // Ground plane at y=64; elevated HOME at y=67 is suspended in mid-air after tree harvest.
        var pos = new AtomicReference<>(L02_START_POS);
        var block = new AtomicReference<>(new Point(-374, 64, 431));
        var fallbackRouteSeen = new AtomicBoolean(false);
        var seenGoals = new ArrayList<Point>();

        C4FabricExecution.HomeRouteRunner routeRunner = (tick, fallback, goals) -> {
            assertTrue(fallback, "Unsupported mid-air HOME should route directly via HOME_FALLBACK");
            fallbackRouteSeen.set(true);
            seenGoals.clear();
            seenGoals.addAll(goals);
            Point target = goals.getFirst();
            // Simulate player arriving at the nearest ground fallback cell directly below exactHome.
            pos.set(new Home("minecraft:overworld", target.x() + 0.5, target.y(), target.z() + 0.5));
            block.set(target);
            return C4FabricExecution.RouteResult.REACHED;
        };

        var step = exec.returnHomeStep(
                100, C4OakMission.REQUIRED, () -> true, pos::get, block::get, () -> true,
                p -> p.y() == 64,
                p -> p.y() == 64,
                () -> true,
                routeRunner);
        assertEquals(Phase.RETURNING_HOME, step.phase());
        assertTrue(fallbackRouteSeen.get());
        assertTrue(exec.isUsingHomeFallback());
        assertEquals(new Point(-369, 64, 429), seenGoals.getFirst());
        assertEquals(new Point(-369, 64, 429), exec.activeHomeBlock());

        // Settle at fallback ground cell for required stable ticks.
        C4OakMission.Step settled = step;
        for (int i = 0; i < C4HomeArrival.REQUIRED_STABLE_TICKS; i++) {
            settled = exec.returnHomeStep(
                    101 + i, C4OakMission.REQUIRED, () -> true, pos::get, block::get, () -> true,
                    p -> p.y() == 64,
                    p -> p.y() == 64,
                    () -> true,
                    (t, fb, g) -> { throw new AssertionError("Should not re-route while settling"); });
        }
        assertEquals(Phase.SUCCEEDED, settled.phase());
        assertEquals("CONFIRMED_AND_HOME", settled.reason());
    }

    @Test
    void unreachableElevatedExactHomeFallsBackToStandableGroundAfterRouteFailure() {
        var exec = new C4FabricExecution(null, null, null, () -> { }, () -> null, NOPLogger.NOP_LOGGER, null);
        exec.seedHomeForTest(L02_EXACT_HOME, L02_HOME_BLOCK);

        // Elevated HOME at (-369, 67, 429) is still standable (e.g. isolated pillar),
        // but Baritone (allowPlace=false, allowBreak=false) cannot reach it.
        Set<Point> standable = Set.of(
                L02_HOME_BLOCK,
                new Point(-369, 64, 429),
                new Point(-368, 64, 429),
                new Point(-370, 64, 429));
        var pos = new AtomicReference<>(L02_START_POS);
        var block = new AtomicReference<>(new Point(-374, 64, 431));
        var routeModes = new ArrayList<Boolean>();

        C4FabricExecution.HomeRouteRunner routeRunner = (tick, fallback, goals) -> {
            routeModes.add(fallback);
            if (!fallback) {
                assertEquals(List.of(L02_HOME_BLOCK), goals);
                return C4FabricExecution.RouteResult.FAILED;
            }
            assertFalse(goals.contains(L02_HOME_BLOCK), "Fallback goals must exclude failed exactHome block");
            Point chosen = new Point(-368, 64, 429);
            assertTrue(goals.contains(chosen));
            pos.set(new Home("minecraft:overworld", chosen.x() + 0.5, chosen.y(), chosen.z() + 0.5));
            block.set(chosen);
            return C4FabricExecution.RouteResult.REACHED;
        };

        // Tick 1: exact HOME route fails -> activates fallback instead of failing mission.
        var s1 = exec.returnHomeStep(
                200, C4OakMission.REQUIRED, () -> true, pos::get, block::get, () -> true,
                standable::contains, standable::contains, () -> true, routeRunner);
        assertEquals(Phase.RETURNING_HOME, s1.phase());
        assertTrue(exec.isUsingHomeFallback());

        // Tick 2: fallback route reaches (-368, 64, 429).
        var s2 = exec.returnHomeStep(
                201, C4OakMission.REQUIRED, () -> true, pos::get, block::get, () -> true,
                standable::contains, standable::contains, () -> true, routeRunner);
        assertEquals(Phase.RETURNING_HOME, s2.phase());
        assertEquals(List.of(false, true), routeModes);
        assertEquals(new Point(-368, 64, 429), exec.activeHomeBlock());

        // Settle and succeed.
        C4OakMission.Step settled = s2;
        for (int i = 0; i < C4HomeArrival.REQUIRED_STABLE_TICKS; i++) {
            settled = exec.returnHomeStep(
                    202 + i, C4OakMission.REQUIRED, () -> true, pos::get, block::get, () -> true,
                    standable::contains, standable::contains, () -> true,
                    (t, fb, g) -> { throw new AssertionError("Should not re-route while settling"); });
        }
        assertEquals(Phase.SUCCEEDED, settled.phase());
        assertEquals("CONFIRMED_AND_HOME", settled.reason());
    }

    @Test
    void failsClosedWhenNoStandableGroundExistsWithinHorizontalTolerance() {
        var exec = new C4FabricExecution(null, null, null, () -> { }, () -> null, NOPLogger.NOP_LOGGER, null);
        exec.seedHomeForTest(L02_EXACT_HOME, L02_HOME_BLOCK);

        // Only standable ground is 5 blocks away (outside horizontal tolerance 2.0).
        Point farGround = new Point(-374, 64, 431);
        var step = exec.returnHomeStep(
                300, C4OakMission.REQUIRED, () -> true, () -> L02_START_POS, () -> farGround, () -> true,
                farGround::equals, farGround::equals, () -> true,
                (t, fb, g) -> { throw new AssertionError("Should fail closed without routing"); });
        assertEquals(Phase.FAILED, step.phase());
        assertEquals("HOME_RETURN_FAILED", step.reason());
        assertFalse(exec.isUsingHomeFallback());
    }
}
