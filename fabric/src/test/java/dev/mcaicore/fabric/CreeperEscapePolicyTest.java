package dev.mcaicore.fabric;

import dev.mcaicore.autonomy.HostileThreatPolicy;
import dev.mcaicore.autonomy.HostileThreatPolicy.HostileObservation;
import dev.mcaicore.autonomy.HostileThreatPolicy.Snapshot;
import dev.mcaicore.autonomy.LocalEscape;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CreeperEscapePolicyTest {
    private static HostileObservation creeper(boolean lit, boolean charged, int budget) {
        return new HostileObservation("minecraft:creeper", 16, true, lit, false, 11, 4, 0, 0, charged, budget);
    }
    @Test void unknownAndObservedFuse() {
        assertEquals(0, HostileThreatPolicy.fuseBudget(null, 0));
        assertEquals(0, HostileThreatPolicy.fuseBudget(creeper(true, false, 0), 0));
        assertEquals(0, HostileThreatPolicy.fuseBudget(creeper(false, false, 0), Float.NaN));
        assertTrue(HostileThreatPolicy.fuseBudget(creeper(false, false, 0), .1f) > 0);
        assertEquals(4, HostileThreatPolicy.fuseBudget(creeper(true, false, 5), .1f));
    }
    @Test void immutableSnapshotAndChargedClearance() {
        var input = new ArrayList<>(List.of(creeper(true, true, 0)));
        var snapshot = new Snapshot(12, input);
        input.clear();
        assertTrue(snapshot.assess(20).imminentThreat());
        assertFalse(snapshot.safeDestination(-6, 0, 0));
        assertTrue(snapshot.safeDestination(-10, 0, 0));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.observations().clear());
    }
    @Test void rejectUnknownFusePathAndImpassableTerrain() {
        var snapshot = new Snapshot(12, List.of(creeper(true, false, 0)));
        var terrain = new LocalEscape.Terrain() {
            public boolean canWalk(double x, double y, double z) { return x < 0 && Math.abs(z) < .1; }
            public boolean screened(HostileObservation mob, double x, double y, double z) { return false; }
        };
        var lane = LocalEscape.choose(snapshot, terrain, 0, 0, 0);
        assertNotNull(lane);
        assertTrue(lane.dx() < 0);
        assertFalse(lane.timeForPath(snapshot.escapeBudget()));
        assertNull(LocalEscape.choose(snapshot, terrain, 100, 0, 100));
    }
}
