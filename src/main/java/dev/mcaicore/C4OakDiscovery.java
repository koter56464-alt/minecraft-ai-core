package dev.mcaicore;

/** Stages local oak discovery within the radius authorized when the mission starts. */
public final class C4OakDiscovery {
    public static final int MAX_RADIUS = 16;
    private static final int SECOND_RADIUS = 12;

    private C4OakDiscovery() { }

    public static int limit(int radius, boolean standaloneLocal) {
        return standaloneLocal && radius == C4TreeSearch.DEFAULT_RADIUS ? MAX_RADIUS : radius;
    }

    /** Called after exhausting the candidates from a completed scan. */
    public static int nextRadius(int radius, int limit) {
        if (radius >= Math.min(limit, MAX_RADIUS)) return radius;
        return Math.min(limit, radius < SECOND_RADIUS ? SECOND_RADIUS : MAX_RADIUS);
    }
}
