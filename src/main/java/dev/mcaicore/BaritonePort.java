package dev.mcaicore;

/** Navigation operations supplied by the game adapter on the game thread. */
public interface BaritonePort {
    /** Sample live Baritone signals just before a new task can take control. */
    default boolean isExternalBusy() { return false; }

    void startMine(String targetBlockId, int maxRadius);
    void cancelBaritoneRoute();
}
