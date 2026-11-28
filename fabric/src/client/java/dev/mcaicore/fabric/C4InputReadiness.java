package dev.mcaicore.fabric;

import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import org.slf4j.Logger;

/** The client readiness inputs sampled in the tick that can cancel an active C4 task. */
record C4InputReadiness(boolean windowActive, boolean screenOpen, boolean overlayOpen, long clientTick,
                        boolean chatScreen, String currentScreen, long sampleNs) {
    C4InputReadiness(boolean windowActive, boolean screenOpen, boolean overlayOpen, long clientTick,
                     boolean chatScreen) {
        this(windowActive, screenOpen, overlayOpen, clientTick, chatScreen, null, 0);
    }
    C4InputReadiness(boolean windowActive, boolean screenOpen, boolean overlayOpen, long clientTick) {
        this(windowActive, screenOpen, overlayOpen, clientTick, false);
    }

    String startWaitReason(boolean paused) {
        if (!windowActive) return "NO_WINDOW_FOCUS";
        if (overlayOpen) return "OVERLAY_ACTIVE";
        if (screenOpen) return chatScreen ? "CHAT_SCREEN_OPEN" : "OTHER_SCREEN_OPEN";
        return paused ? "PAUSED" : "INPUT_NOT_READY";
    }

    boolean inputReady() {
        return windowActive && !screenOpen && !overlayOpen;
    }

    void logCancellation(Logger log, StatusSnapshot terminal, CoreEngine.Token released) {
        if (!"CONTROL_UNAVAILABLE".equals(terminal.lastTaskReason())) return;
        // The terminal snapshot has the new epoch. The released token still has the old one.
        log.info("MCAICORE C4 control_unavailable windowActive={} screenOpen={} overlayOpen={} inputReady={} "
                        + "engineInputReady={} clientTick={} controlEpoch={} taskId={}",
                windowActive, screenOpen, overlayOpen, inputReady(), terminal.inputReady(),
                clientTick, released.controlEpoch(), terminal.lastTaskId());
    }
}
