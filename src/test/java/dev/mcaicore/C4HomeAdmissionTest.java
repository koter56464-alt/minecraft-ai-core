package dev.mcaicore;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static dev.mcaicore.SafeAnchorPolicy.Rejection.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4HomeAdmissionTest {
    @ParameterizedTest
    @CsvSource({
            "CHUNK_UNLOADED,0,64,0", "NO_FLOOR_COLLISION,0,63,0", "FEET_OCCUPIED,0,64,0",
            "HEAD_OCCUPIED,0,65,0", "UNLOADED_FLUID_PROBE,-2,63,-2", "LAVA_NEARBY,-2,63,-2",
            "ENEMY_NEARBY,4,64,0", "UNSAFE_COLUMN,-2,63,-2", "UNLOADED_SUPPORT_PROBE,-2,62,-2"
    })
    void keepsLegacyDecisionAndProbeOrderAndReportsTheActualPosition(
            SafeAnchorPolicy.Rejection reason, int x, int y, int z) {
        SpatialFixture observed = new SpatialFixture(reason);
        var rejected = SafeAnchorPolicy.firstFailure(observed, 0, 64, 0);
        assertEquals(reason, rejected.reason());
        assertEquals(List.of(x,y,z), List.of(rejected.x(), rejected.y(), rejected.z()));
        SpatialFixture legacy = new SpatialFixture(reason);
        assertFalse(legacyAccepts(legacy));
        assertEquals(legacy.reads, observed.reads);
        if (reason == ENEMY_NEARBY) {
            assertEquals("minecraft:zombie", rejected.entityType());
            assertEquals(4.0, rejected.distance());
        }
    }

    @Test
    void aClearAnchorKeepsTheSameChecksAndShortCircuitsEachSupportColumn() {
        var observed = new SpatialFixture(null);
        var legacy = new SpatialFixture(null);
        assertNull(SafeAnchorPolicy.firstFailure(observed, 0, 64, 0));
        assertTrue(legacyAccepts(legacy));
        assertEquals(legacy.reads, observed.reads);
        assertEquals(75, observed.reads.stream().filter(read -> read.startsWith("lava")).count());
        assertEquals(26, observed.reads.stream().filter(read -> read.startsWith("floor")).count());
        assertEquals(1, observed.reads.stream().filter(read -> read.startsWith("enemy")).count());
    }

    private static boolean legacyAccepts(SpatialFixture p) {
        return p.loaded(0, 64, 0) && p.solidFloor(0, 63, 0)
                && p.clearFeetAndHead(0, 64, 0) && !p.hazardousFluidWithin(0, 64, 0, 2)
                && !p.hostileMobWithin(0, 64, 0, 8) && !p.nearbyLedge(0, 64, 0, 2, 3);
    }

    private static final class SpatialFixture implements SafeAnchorPolicy.SpatialProbe {
        private final SafeAnchorPolicy.Rejection failure;
        final List<String> reads = new ArrayList<>();

        SpatialFixture(SafeAnchorPolicy.Rejection failure) { this.failure = failure; }

        @Override public boolean loaded(int x, int y, int z) {
            reads.add("load " + x + " " + y + " " + z);
            if (x == 0 && y == 64 && z == 0) return failure != CHUNK_UNLOADED;
            if (x == -2 && z == -2 && y == 63) return failure != UNLOADED_FLUID_PROBE;
            return x != -2 || z != -2 || y != 62 || failure != UNLOADED_SUPPORT_PROBE;
        }

        @Override public boolean solidFloor(int x, int y, int z) {
            reads.add("floor " + x + " " + y + " " + z);
            if (x == -2 && z == -2 && (failure == UNSAFE_COLUMN || failure == UNLOADED_SUPPORT_PROBE)) return false;
            return failure != NO_FLOOR_COLLISION;
        }

        @Override public boolean air(int x, int y, int z) {
            reads.add("air " + x + " " + y + " " + z);
            return y == 64 ? failure != FEET_OCCUPIED : failure != HEAD_OCCUPIED;
        }

        @Override public boolean lava(int x, int y, int z) {
            reads.add("lava " + x + " " + y + " " + z);
            return failure == LAVA_NEARBY;
        }

        @Override public SafeAnchorPolicy.Failure enemyHazard(int x, int y, int z, int radius) {
            reads.add("enemy " + x + " " + y + " " + z + " " + radius);
            return failure == ENEMY_NEARBY
                    ? new SafeAnchorPolicy.Failure(ENEMY_NEARBY, 4, 64, 0, "minecraft:zombie", 4.0) : null;
        }
    }
}
