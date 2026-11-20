package dev.mcaicore.fabric;

import java.util.ArrayList;
import java.util.List;

/** Session-scoped observations. All callers run on the client thread. */
final class C3Diagnostics {
    private static final long STOP_OBSERVATION_TICKS = 10;
    private final List<StopObservation> stops = new ArrayList<>();
    private boolean paused;

    record Position(double x, double y, double z) {
        @Override public String toString() {
            return "x=" + x + " y=" + y + " z=" + z;
        }

        String deltaFrom(Position before) {
            return "(" + (x - before.x) + "," + (y - before.y) + "," + (z - before.z) + ")";
        }
    }

    record StopObservation(String sessionId, String taskId, long acceptedEpoch,
                           long stopTick, Position before) { }

    void acceptedStop(String sessionId, String taskId, long acceptedEpoch, long stopTick, Position before) {
        stops.add(new StopObservation(sessionId, taskId, acceptedEpoch, stopTick, before));
    }

    List<StopObservation> dueStops(long activeWorldTick) {
        if (stops.isEmpty()) return List.of();
        var ready = new ArrayList<StopObservation>();
        for (var stop : stops) {
            if (activeWorldTick - stop.stopTick() >= STOP_OBSERVATION_TICKS) ready.add(stop);
        }
        stops.removeAll(ready);
        return ready;
    }

    String pauseTransition(boolean nowPaused, long activeWorldTick, long clientTick) {
        if (paused == nowPaused) return null;
        paused = nowPaused;
        return (paused ? "pause_enter" : "pause_exit") + " paused=" + paused
                + " activeWorldTick=" + activeWorldTick + " clientTick=" + clientTick;
    }

    void reset() {
        stops.clear();
        paused = false;
    }
}
