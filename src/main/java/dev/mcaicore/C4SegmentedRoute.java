package dev.mcaicore;

/** Shared grid coordinates and mission routing budgets. */
public final class C4SegmentedRoute {
    private C4SegmentedRoute() {}
    public static final int PLANNING_TIMEOUT = 120;
    public static final int TASK_MAX_REPLANS = 6;

    public record Point(int x, int y, int z) {
        public Point offset(int dx, int dy, int dz) { return new Point(x + dx, y + dy, z + dz); }
    }
}
