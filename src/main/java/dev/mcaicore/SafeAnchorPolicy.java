package dev.mcaicore;

import java.util.Objects;

/** Conservative anchor admissibility, distinct from a navigation reachability proof. */
public final class SafeAnchorPolicy {
    public enum Rejection {
        LEVEL_OR_PLAYER_MISSING, CHUNK_UNLOADED, NO_FLOOR_COLLISION,
        FEET_OCCUPIED, HEAD_OCCUPIED, LAVA_NEARBY, ENEMY_NEARBY,
        UNSAFE_COLUMN, UNLOADED_SUPPORT_PROBE, UNLOADED_FLUID_PROBE,
        FOOT_SPACE_REJECTED, HAZARD_PROBE_REJECTED, HOME_UNAVAILABLE
    }

    public record Failure(Rejection reason, Integer x, Integer y, Integer z, String entityType, Double distance) {
        public static Failure at(Rejection reason, int x, int y, int z) {
            return new Failure(reason, x, y, z, null, null);
        }

        public static Failure withoutPosition(Rejection reason) {
            return new Failure(reason, null, null, null, null, null);
        }
    }

    public interface Probe {
        boolean loaded(int x, int y, int z);
        boolean solidFloor(int x, int y, int z);
        boolean clearFeetAndHead(int x, int y, int z);
        boolean hazardousFluidWithin(int x, int y, int z, int radius);
        boolean hostileMobWithin(int x, int y, int z, int radius);
        boolean nearbyLedge(int x, int y, int z, int radius, int maxDrop);

        default Failure occupied(int x, int y, int z) {
            return clearFeetAndHead(x, y, z) ? null : Failure.at(Rejection.FOOT_SPACE_REJECTED, x, y, z);
        }

        default Failure fluidHazard(int x, int y, int z, int radius) {
            return hazardousFluidWithin(x, y, z, radius) ? Failure.at(Rejection.HAZARD_PROBE_REJECTED, x, y, z) : null;
        }

        default Failure enemyHazard(int x, int y, int z, int radius) {
            return hostileMobWithin(x, y, z, radius) ? Failure.at(Rejection.ENEMY_NEARBY, x, y, z) : null;
        }

        default Failure ledgeHazard(int x, int y, int z, int radius, int maxDrop) {
            return nearbyLedge(x, y, z, radius, maxDrop) ? Failure.at(Rejection.HAZARD_PROBE_REJECTED, x, y, z) : null;
        }
    }
    /** Individual observations shared by Fabric and the offline decision tests. */
    public interface SpatialProbe extends Probe {
        boolean air(int x, int y, int z);
        boolean lava(int x, int y, int z);

        @Override Failure enemyHazard(int x, int y, int z, int radius);

        @Override default boolean clearFeetAndHead(int x, int y, int z) {
            return occupied(x, y, z) == null;
        }

        @Override default Failure occupied(int x, int y, int z) {
            if (!air(x, y, z)) return Failure.at(Rejection.FEET_OCCUPIED, x, y, z);
            return air(x, y + 1, z) ? null : Failure.at(Rejection.HEAD_OCCUPIED, x, y + 1, z);
        }

        @Override default boolean hazardousFluidWithin(int x, int y, int z, int radius) {
            return fluidHazard(x, y, z, radius) != null;
        }

        @Override default Failure fluidHazard(int x, int y, int z, int radius) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        int px = x + dx, py = y + dy, pz = z + dz;
                        if (!loaded(px, py, pz)) return Failure.at(Rejection.UNLOADED_FLUID_PROBE, px, py, pz);
                        if (lava(px, py, pz)) return Failure.at(Rejection.LAVA_NEARBY, px, py, pz);
                    }
                }
            }
            return null;
        }

        @Override default boolean hostileMobWithin(int x, int y, int z, int radius) {
            return enemyHazard(x, y, z, radius) != null;
        }

        @Override default boolean nearbyLedge(int x, int y, int z, int radius, int maxDrop) {
            return ledgeHazard(x, y, z, radius, maxDrop) != null;
        }

        @Override default Failure ledgeHazard(int x, int y, int z, int radius, int maxDrop) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int px = x + dx, pz = z + dz;
                    boolean hasFloor = false;
                    for (int drop = 0; drop < maxDrop; drop++) {
                        int py = y - 1 - drop;
                        if (!loaded(px, py, pz)) return Failure.at(Rejection.UNLOADED_SUPPORT_PROBE, px, py, pz);
                        if (solidFloor(px, py, pz)) {
                            hasFloor = true;
                            break;
                        }
                    }
                    if (!hasFloor) return Failure.at(Rejection.UNSAFE_COLUMN, px, y - 1, pz);
                }
            }
            return null;
        }
    }

    private SafeAnchorPolicy() { }
    public static boolean acceptable(Probe p, int x, int y, int z) {
        return firstFailure(p, x, y, z) == null;
    }

    /** A null result means all checks passed. Each probe is evaluated once, in admission order. */
    public static Failure firstFailure(Probe p, int x, int y, int z) {
        Objects.requireNonNull(p);
        if (!p.loaded(x, y, z)) return Failure.at(Rejection.CHUNK_UNLOADED, x, y, z);
        if (!p.solidFloor(x, y - 1, z)) return Failure.at(Rejection.NO_FLOOR_COLLISION, x, y - 1, z);
        Failure failure = p.occupied(x, y, z);
        if (failure == null) failure = p.fluidHazard(x, y, z, 2);
        if (failure == null) failure = p.enemyHazard(x, y, z, 8);
        if (failure == null) failure = p.ledgeHazard(x, y, z, 2, 3);
        return failure;
    }
}
