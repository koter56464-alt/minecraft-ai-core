package dev.mcaicore.fabric;

import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import org.slf4j.Logger;

/** The client readiness inputs sampled in the tick that can cancel an active C4 task. */
record C4InputReadiness(boolean windowActive, boolean screenOpen, boolean overlayOpen, long clientTick) {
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
