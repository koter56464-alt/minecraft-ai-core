package dev.mcaicore;

/** Immutable client-tick snapshot; never confuse missing client/world data with safety. */
public record SafetyReading(
        boolean connected, boolean inLava, boolean lavaNearby,
        int air, int maximumAir, int food, boolean hasFood,
        boolean pickaxeUsable, boolean returnHomeRequested,
        boolean homeKnown, boolean atHome, boolean safeAnchorKnown) {
    public SafetyReading {
        if (air < 0 || maximumAir < 0 || food < 0 || food > 20) {
            throw new IllegalArgumentException("Invalid safety sensor values");
        }
    }
}
