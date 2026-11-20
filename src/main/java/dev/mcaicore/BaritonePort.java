package dev.mcaicore;

/** Navigation operations supplied by the game adapter on the game thread. */
public interface BaritonePort {
    void startMine(String targetBlockId, int maxRadius);
    void cancelBaritoneRoute();
}
