package dev.mcaicore;

import dev.mcaicore.C4SegmentedRoute.Point;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static dev.mcaicore.C4TreeSearch.Block.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4TargetingTest {
    @Test
    void detectsAnOrdinaryOakBesideThePlayer() {
        var blocks = new HashMap<Point, C4TreeSearch.Block>();
        for (int y = 64; y <= 68; y++) blocks.put(new Point(3, y, 0), LOG);
        for (int x = 1; x <= 5; x++) {
            for (int z = -2; z <= 2; z++) {
                blocks.putIfAbsent(new Point(x, 68, z), LEAF);
            }
        }
        blocks.put(new Point(3, 69, 0), LEAF);
        var scan = new C4TreeSearch(.5, 64, .5, 8, p -> blocks.getOrDefault(p, OTHER));

        assertTrue(scan.tick());
        assertEquals(new C4TreeSearch.ScanCounts(5, 1, 0, 0, 0, 1), scan.scanCounts());
        assertEquals(new Point(3, 64, 0), scan.trees().getFirst().anchor());
        assertTrue(scan.tick());
        assertEquals(new C4TreeSearch.ScanCounts(5, 1, 0, 0, 0, 1), scan.scanCounts());
    }

    @Test
    void boundsEmptyScanSamplesWithoutChangingTotalsOrReadingPositionsTwice() {
        int[] requestedLeafIds = {0};
        var probed = new java.util.HashSet<Point>();
        var scan = new C4TreeSearch(.5, 64, .5, 8, (p, leafIdentity) -> {
            assertTrue(probed.add(p), "Second probe of " + p);
            if (p.x() < -4 || p.x() > 4 || p.x() % 2 != 0
                    || p.z() < -3 || p.z() > 3 || p.z() % 2 == 0) return OTHER;
            if (p.y() == 64) return LOG;
            if (p.y() != 65) return OTHER;
            if (leafIdentity != null) {
                requestedLeafIds[0]++;
                leafIdentity.accept(p, "minecraft:birch_leaves");
            }
            return LEAF;
        });

        assertTrue(scan.tick());
        assertEquals(probed.size(), scan.loaded());
        assertEquals(new C4TreeSearch.ScanCounts(20, 20, 20, 0, 0, 0), scan.scanCounts());
        var detail = scan.scanDetails();
        assertEquals(new Point(-8, 56, -8), detail.min());
        assertEquals(new Point(8, 72, 8), detail.max());
        assertEquals(20, detail.leafBlocks());
        assertEquals(12, requestedLeafIds[0]);
        assertEquals(12, detail.oakSamples().size());
        assertEquals(12, detail.leafSamples().size());
        assertEquals(12, detail.componentSamples().size());
        assertEquals(new C4TreeSearch.LeafSample(new Point(-4, 65, -3), "minecraft:birch_leaves"),
                detail.leafSamples().getFirst());
        assertEquals(new C4TreeSearch.ComponentSample(new Point(-4, 64, -3), 1,
                C4TreeSearch.ComponentResult.TOO_SMALL), detail.componentSamples().getFirst());
        assertTrue(detail.truncated());
    }

    @Test
    void marksATruncatedLeafIdEvenWithOneLeaf() {
        var leaf = new Point(0, 65, 0);
        var scan = new C4TreeSearch(.5, 64, .5, 8, (p, leafIdentity) -> {
            if (!p.equals(leaf)) return OTHER;
            leafIdentity.accept(p, "synthetic:" + "a".repeat(150));
            return LEAF;
        });

        assertTrue(scan.tick());
        var detail = scan.scanDetails();
        assertEquals(1, detail.leafBlocks());
        assertEquals(96, detail.leafSamples().getFirst().blockId().length());
        assertTrue(detail.truncated());
    }

    @Test
    void reportsAnEmptyLoadedSphereAtTheLoggedFractionalPosition() {
        var scan = new C4TreeSearch(-0.5394543220346012, 67, 6.3777038113545, 8, p -> OTHER);

        assertTrue(scan.tick());
        assertEquals(2132, scan.loaded());
        assertEquals(0, scan.skipped());
        assertEquals(new C4TreeSearch.ScanCounts(0, 0, 0, 0, 0, 0), scan.scanCounts());
    }

    @Test
    void distinguishesTooSmallFaceComponentsFromLeaflessComponents() {
        var blocks = new HashMap<Point, C4TreeSearch.Block>();
        blocks.put(new Point(-3, 64, 0), LOG);
        blocks.put(new Point(-3, 65, 0), LOG);
        blocks.put(new Point(-2, 66, 0), LOG); // Diagonal contact is not connected.
        blocks.put(new Point(-3, 66, 1), LEAF);
        for (int y = 64; y < 67; y++) blocks.put(new Point(4, y, 0), LOG);
        var scan = new C4TreeSearch(.5, 64, .5, 8, p -> blocks.getOrDefault(p, OTHER));

        assertTrue(scan.tick());
        assertEquals(new C4TreeSearch.ScanCounts(6, 3, 2, 0, 1, 0), scan.scanCounts());
    }

    @Test
    void includesLeavesOnTheSphereBoundaryButIgnoresLeavesOutsideIt() {
        for (int leafY : new int[] {72, 73}) {
            var scan = new C4TreeSearch(.5, 64, .5, 8, p -> {
                if (p.x() != 0 || p.z() != 0) return OTHER;
                if (p.y() == leafY) return LEAF;
                return p.y() >= 69 && p.y() <= 71 ? LOG : OTHER;
            });

            assertTrue(scan.tick());
            int accepted = leafY == 72 ? 1 : 0;
            assertEquals(new C4TreeSearch.ScanCounts(3, 1, 0, 0, 1 - accepted, accepted), scan.scanCounts());
        }
    }

    @Test
    void keepsUnloadedPositionsSeparateFromLeafRejection() {
        var scan = new C4TreeSearch(.5, 64, .5, 8, p -> {
            if (p.equals(new Point(0, 67, 0))) return UNLOADED;
            return p.x() == 0 && p.z() == 0 && p.y() >= 64 && p.y() <= 66 ? LOG : OTHER;
        });

        assertTrue(scan.tick());
        assertEquals(1, scan.skipped());
        assertEquals(new C4TreeSearch.ScanCounts(3, 1, 0, 0, 1, 0), scan.scanCounts());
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
        assertEquals(new C4TreeSearch.ScanCounts(6, 2, 0, 0, 0, 2), scan.scanCounts());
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
        assertEquals(new C4TreeSearch.ScanCounts(84, 2, 0, 1, 1, 0), scan.scanCounts());
        assertEquals(81, scan.scanDetails().componentSamples().stream()
                .filter(c -> c.result() == C4TreeSearch.ComponentResult.TOO_LARGE).findFirst().orElseThrow().size());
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
