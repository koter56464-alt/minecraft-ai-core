package dev.mcaicore;

import java.util.Objects;
import java.util.function.Consumer;

/** Conservative anchor admissibility, distinct from a navigation reachability proof. */
public final class SafeAnchorPolicy {
    public interface Probe {
        boolean loaded(int x, int y, int z);
        boolean solidFloor(int x, int y, int z);
        String feetAndHeadFailure(int x, int y, int z);
        String fluidFailure(int x, int y, int z, int radius);
        boolean hostileMobWithin(int x, int y, int z, int radius);
        String ledgeFailure(int x, int y, int z, int radius, int maxDrop);
    }
    private SafeAnchorPolicy() { }
    public static boolean acceptable(Probe p, int x, int y, int z, Consumer<String> rejection) {
        Objects.requireNonNull(p);
        String failed;
        if (!p.loaded(x, y, z)) failed = "HOME_CHUNK_UNLOADED";
        else if (!p.solidFloor(x, y - 1, z)) failed = "NO_FLOOR_COLLISION";
        else failed = p.feetAndHeadFailure(x, y, z);
        if (failed == null) failed = p.fluidFailure(x, y, z, 2);
        if (failed == null && p.hostileMobWithin(x, y, z, 8)) failed = "HOSTILE_MOB_NEARBY";
        if (failed == null) failed = p.ledgeFailure(x, y, z, 2, 3);
        if (failed == null) return true;

        if (rejection != null) rejection.accept(failed);
        return false;
    }
}
