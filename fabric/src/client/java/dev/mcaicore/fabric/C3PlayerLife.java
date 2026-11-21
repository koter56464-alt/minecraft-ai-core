package dev.mcaicore.fabric;

/** Tracks identity within a connection. A transient null is not a new life. */
final class C3PlayerLife {
    private Object lastPlayerRef;
    private boolean wasAlive;

    boolean observe(Object player, boolean alive) {
        if (player == null) return false;
        boolean changed = lastPlayerRef != null && (player != lastPlayerRef || (wasAlive && !alive));
        lastPlayerRef = player;
        wasAlive = alive;
        return changed;
    }

    void reset() {
        lastPlayerRef = null;
        wasAlive = false;
    }
}
