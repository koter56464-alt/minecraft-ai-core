package dev.mcaicore;

/** Navigation operations supplied by the game adapter on the game thread. */
public interface BaritonePort {
    /** Sample live Baritone signals just before a new task can take control. */
    default boolean isExternalBusy() { return false; }

    enum BusyReason { MINE_PROCESS_ACTIVE, CUSTOM_GOAL_PROCESS_ACTIVE, PATHING, ROUTE_CALCULATION_PENDING, LIVE_GOAL, PORT_BUSY }

    default BusyReason externalBusyReason() {
        return isExternalBusy() ? BusyReason.PORT_BUSY : null;
    }

    void startMine(String targetBlockId, int maxRadius);
    void cancelBaritoneRoute();
}
