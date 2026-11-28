package dev.mcaicore;

import dev.mcaicore.C4SegmentedRoute.Point;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static dev.mcaicore.C4TreeSearch.Block.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4TargetingTest {
    @Test
    void discoveryWidensOnlyUntilItFindsAnOakComponent() {
        assertEquals(List.of(8), discoveryStages(4));
        assertEquals(List.of(8, 12), discoveryStages(10));
        assertEquals(List.of(8, 12, 16), discoveryStages(14));
    }

    @Test
    void discoveryStopsAtSixteenWithNoOakOrOakOutsideTheLimit() {
        assertEquals(List.of(8, 12, 16), discoveryStages(null));
        assertEquals(List.of(8, 12, 16), discoveryStages(17));
        assertEquals(16, C4OakDiscovery.nextRadius(16, 64));
        assertEquals(8, C4OakDiscovery.nextRadius(8, C4OakDiscovery.limit(8, false)));
    }

    @Test
    void discoveryCanWidenAfterTheOnlyCandidateIsExcludedAsUnreachable() {
        C4TreeSearch.Tree unreachable = scanWithTwoTrees(12).getFirst();
        assertEquals(10, unreachable.anchor().x());
        int wider = C4OakDiscovery.nextRadius(12, C4OakDiscovery.limit(8, true));
        assertEquals(16, wider);
        assertEquals(List.of(14), scanWithTwoTrees(wider).stream()
                .filter(tree -> !tree.anchor().equals(unreachable.anchor()))
                .map(tree -> tree.anchor().x())
                .toList());
        assertEquals(12, C4OakDiscovery.nextRadius(12, 12));
    }

    private static List<C4TreeSearch.Tree> scanWithTwoTrees(int radius) {
        var scan = new C4TreeSearch(.5, 64, .5, radius, p -> {
            if ((p.x() != 10 && p.x() != 14) || p.z() != 0) return OTHER;
            if (p.y() == 67) return LEAF;
            return p.y() >= 64 && p.y() < 67 ? LOG : OTHER;
        });
        while (!scan.tick()) { }
        return scan.trees();
    }

    private static List<Integer> discoveryStages(Integer treeX) {
        var stages = new ArrayList<Integer>();
        int radius = 8;
        int limit = C4OakDiscovery.limit(radius, true);
        while (true) {
            stages.add(radius);
            int stageRadius = radius;
            var scan = new C4TreeSearch(.5, 64, .5, radius, p -> {
                int dy = p.y() - 64;
                assertTrue(p.x() * p.x() + dy * dy + p.z() * p.z() <= stageRadius * stageRadius);
                if (treeX == null || p.x() != treeX || p.z() != 0) return OTHER;
                if (dy == 3) return LEAF;
                return dy >= 0 && dy < 3 ? LOG : OTHER;
            });
            while (!scan.tick()) { }
            if (!scan.trees().isEmpty()) return stages;
            int next = C4OakDiscovery.nextRadius(radius, limit);
            if (next == radius) return stages;
            radius = next;
        }
    }

    @Test
    void sortsConnectedOakWithinSphereAndSkipsUnloadedAndOutsideCells() {
        var blocks = new HashMap<Point, C4TreeSearch.Block>();
        for (int x : new int[] {-3, 3, 9}) {
            for (int y = 64; y < 67; y++) blocks.put(new Point(x, y, 0), LOG);
            blocks.put(new Point(x, 67, 0), LEAF);
        }
        var scan = new C4TreeSearch(.5, 64, .5, 8, p -> {
            int dy = p.y() - 64;
            assertTrue(p.x() * p.x() + dy * dy + p.z() * p.z() <= 64);
            return p.z() > 4 ? UNLOADED : blocks.getOrDefault(p, OTHER);
        });
        assertTrue(scan.tick());
        assertEquals(2, scan.trees().size());
        assertEquals(new Point(-3, 64, 0), scan.trees().getFirst().anchor());
        assertEquals(3, scan.trees().getFirst().logs().size());
        assertTrue(scan.skipped() > 0);
    }

    @Test
    void refusesOversizedAndLeaflessComponentsAndBoundsReadsPerTick() {
        var count = new AtomicInteger();
        var scan = new C4TreeSearch(.5, 64, .5, 64, p -> {
            count.incrementAndGet();
            if (p.z() == 0 && p.y() == 64 && Math.abs(p.x()) <= 40) return LOG;
            if (p.equals(new Point(0, 65, 0))) return LEAF;
            return p.z() == 10 && p.y() >= 64 && p.y() <= 66 && p.x() == 0 ? LOG : OTHER;
        });
        int ticks = 0;
        boolean done;
        do {
            count.set(0);
            done = scan.tick();
            assertTrue(count.get() <= C4TreeSearch.CHECKS_PER_TICK);
        } while (!done && ++ticks < C4TreeSearch.TIMEOUT);
        assertTrue(done);
        assertTrue(scan.trees().isEmpty());
    }

    @Test
    void findsOnlyExplicitlyAdmissibleEdgesAndCanWalkUpOneBlock() {
        var start = new Point(0, 64, 0);
        var stair = new Point(1, 65, 0);
        var end = new Point(2, 66, 0);
        var pending = new C4WalkSearch(start);
        assertTrue(pending.tick(end::equals, (from, to) -> from.equals(start) && to.equals(stair)
                || from.equals(stair) && to.equals(end)));
        assertEquals(java.util.List.of(start, stair, end), pending.path());
        var blocked = new C4WalkSearch(start);
        assertTrue(blocked.tick(end::equals, (from, to) -> false));
        assertTrue(blocked.path().isEmpty());
    }

    @Test
    void requiresTenConsecutiveQuietArrivalTicks() {
        var arrival = new C4HomeArrival();
        for (int i = 0; i < 9; i++) assertFalse(arrival.observe(true, false));
        assertFalse(arrival.observe(true, true));
        assertEquals(0, arrival.stableTicks());
        for (int i = 0; i < 9; i++) assertFalse(arrival.observe(true, false));
        assertFalse(arrival.observe(false, false));
        for (int i = 0; i < 9; i++) assertFalse(arrival.observe(true, false));
        assertTrue(arrival.observe(true, false));
    }
}
