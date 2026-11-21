package dev.mcaicore;

/** Receives one observation per active world tick while holding the HOME lease. */
public final class C4HomeArrival {
    public static final int REQUIRED_STABLE_TICKS = 10;
    private int stable;

    public boolean observe(boolean withinTolerance, boolean pathOrMineActive) {
        stable = withinTolerance && !pathOrMineActive ? stable + 1 : 0;
        return stable >= REQUIRED_STABLE_TICKS;
    }

    public int stableTicks() { return stable; }
}
