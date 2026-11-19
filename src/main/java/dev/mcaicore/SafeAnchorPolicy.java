package dev.mcaicore;

import java.util.Objects;

/** Conservative anchor admissibility, distinct from a navigation reachability proof. */
public final class SafeAnchorPolicy {
    public interface Probe {
        boolean loaded(int x, int y, int z);
        boolean solidFloor(int x, int y, int z);
        boolean clearFeetAndHead(int x, int y, int z);
        boolean hazardousFluidWithin(int x, int y, int z, int radius);
        boolean hostileMobWithin(int x, int y, int z, int radius);
        boolean nearbyLedge(int x, int y, int z, int radius, int maxDrop);
    }
    private SafeAnchorPolicy() { }
    public static boolean acceptable(Probe p, int x, int y, int z) {
        Objects.requireNonNull(p);
        return p.loaded(x, y, z)
                && p.solidFloor(x, y - 1, z)
                && p.clearFeetAndHead(x, y, z)
                && !p.hazardousFluidWithin(x, y, z, 2)
                && !p.hostileMobWithin(x, y, z, 8)
                && !p.nearbyLedge(x, y, z, 2, 3);
    }
}
