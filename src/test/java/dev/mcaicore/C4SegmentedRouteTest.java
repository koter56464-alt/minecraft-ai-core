package dev.mcaicore;

import java.util.List;
import org.junit.jupiter.api.Test;

import static dev.mcaicore.C4SegmentedRoute.Outcome.*;
import static dev.mcaicore.C4SegmentedRoute.Status.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4SegmentedRouteTest {
    @Test
    void selectsSafeStopsAlongPathAndRequiresTheObservedWaypointBeforeAdvancing() {
        var route = new C4SegmentedRoute(point(0), point(4), new C4SegmentedRoute.Policy(2, 3, 1));
        var first = route.next(path(0, 1, 2, 3, 4), p -> !p.equals(point(2)));
        assertEquals(point(1), first.waypoint());
        assertFalse(route.terminal(first, REACHED, point(2)));
        assertTrue(route.terminal(first, REACHED, point(1)));
        var second = route.next(path(1, 2, 3, 4), p -> true);
        assertEquals(point(3), second.waypoint());
        assertFalse(route.terminal(first, STALLED, point(1)));
        assertTrue(route.terminal(second, REACHED, point(3)));
        var last = route.next(path(3, 4, 5), p -> true);
        assertEquals(point(4), last.waypoint());
        assertTrue(route.terminal(last, REACHED, point(4)));
        assertEquals(ROUTE_COMPLETE, route.status());
    }

    @Test
    void recoversFromObservedPositionAndRejectsAnIdenticalFailedLeg() {
        var route = new C4SegmentedRoute(point(0), point(5), new C4SegmentedRoute.Policy(3, 2, 2));
        var first = route.next(path(0, 1, 2, 3, 4, 5), p -> true);
        assertTrue(route.terminal(first, STALLED, point(0)));
        var alternate = route.next(path(0, 1, 2, 3, 4, 5), p -> true);
        assertEquals(point(2), alternate.waypoint());
        assertTrue(route.terminal(alternate, PATH_FAILED, point(1)));
        assertNull(route.next(path(0, 1, 2, 3, 4, 5), p -> true));
        var moved = route.next(path(1, 2, 3, 4, 5), p -> true);
        assertEquals(point(1), moved.from());
        assertTrue(route.terminal(moved, CHUNK_UNAVAILABLE, point(1)));
        assertEquals(RECOVERY_EXHAUSTED, route.status());
        assertNull(route.next(path(1, 2, 3), p -> true));
    }

    @Test
    void respectsSegmentBudgetAndCannotResumeAfterRevocation() {
        var limited = new C4SegmentedRoute(point(0), point(3), new C4SegmentedRoute.Policy(2, 1, 0));
        assertNull(limited.next(path(0, 1, 2, 3), p -> false));
        var leg = limited.next(path(0, 1, 2, 3), p -> true);
        assertTrue(limited.terminal(leg, REACHED, point(2)));
        assertEquals(SEGMENT_LIMIT, limited.status());

        var revoked = new C4SegmentedRoute(point(0), point(3), new C4SegmentedRoute.Policy(2, 1, 0));
        var pending = revoked.next(path(0, 1, 2, 3), p -> true);
        revoked.revoke();
        assertEquals(C4SegmentedRoute.Status.REVOKED, revoked.status());
        assertFalse(revoked.terminal(pending, REACHED, point(2)));
        assertNull(revoked.next(path(0, 1, 2, 3), p -> true));
    }

    private static C4SegmentedRoute.Point point(int x) {
        return new C4SegmentedRoute.Point(x, 64, 0);
    }

    private static List<C4SegmentedRoute.Point> path(int... xs) {
        return java.util.Arrays.stream(xs).mapToObj(C4SegmentedRouteTest::point).toList();
    }
}
