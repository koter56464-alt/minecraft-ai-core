package dev.mcaicore;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Bounded path search for a breathable cell through passable water/air. */
public final class AirEscapePlanner {
    public record Cell(int x, int y, int z) {
        public Cell add(int dx, int dy, int dz) { return new Cell(x + dx, y + dy, z + dz); }
        public int horizontalDistance(Cell other) {
            return Math.abs(x - other.x) + Math.abs(z - other.z);
        }
    }
    public interface Probe {
        /** A cell may be traversed without mining or entering a hazardous fluid. */
        boolean traversable(Cell cell);
        /** Feet and head have breathable space, not just an air block inside water. */
        boolean breathable(Cell cell);
    }
    public record Result(Cell target, int explored, boolean rescueRouteFound) { }
    private static final int[][] ADJACENT = {
            {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}
    };
    private AirEscapePlanner() { }

    /** Search lateral tunnels as well as vertical shafts. No guess if inaccessible. */
    public static Result find(Cell origin, Probe probe, int radius, int maxNodes) {
        Objects.requireNonNull(origin);
        Objects.requireNonNull(probe);
        if (radius < 1 || maxNodes < 1) throw new IllegalArgumentException("Search bound");
        ArrayDeque<Cell> queue = new ArrayDeque<>();
        Set<Cell> visited = new HashSet<>();
        queue.add(origin);
        visited.add(origin);
        int inspected = 0;
        while (!queue.isEmpty() && inspected < maxNodes) {
            Cell current = queue.removeFirst();
            inspected++;
            if (probe.breathable(current)) return new Result(current, inspected, true);
            for (int[] delta : ADJACENT) {
                Cell next = current.add(delta[0], delta[1], delta[2]);
                if (Math.abs(next.y() - origin.y()) > radius
                        || next.horizontalDistance(origin) > radius || visited.contains(next)
                        || !probe.traversable(next)) continue;
                visited.add(next);
                queue.addLast(next);
            }
        }
        return new Result(null, inspected, false);
    }
}
