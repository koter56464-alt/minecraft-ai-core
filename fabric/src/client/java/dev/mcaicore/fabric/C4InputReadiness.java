package dev.mcaicore.fabric;

import dev.mcaicore.C4Sequence;
import java.util.function.BooleanSupplier;

/** Same tick input sample, separating human-input readiness from opt-in background autonomous readiness. */
record C4InputReadiness(long clientTick, boolean windowActive, boolean backgroundAutonomy,
                        boolean bridgeEstopAvailable, Boolean guiPresent, Boolean screenOpen,
                        Boolean overlayOpen, boolean humanInputReady, boolean autonomousReady) {
    static final String BACKGROUND_AUTONOMY_PROPERTY = "mcaicore.backgroundAutonomy";

    static boolean isBackgroundAutonomyEnabled() {
        return Boolean.getBoolean(BACKGROUND_AUTONOMY_PROPERTY);
    }

    static C4InputReadiness sample(long tick, boolean windowActive, BooleanSupplier gui, BooleanSupplier screen,
                                   BooleanSupplier overlay) {
        return sample(tick, windowActive, isBackgroundAutonomyEnabled(), false, gui, screen, overlay);
    }

    static C4InputReadiness sample(long tick, boolean windowActive, boolean backgroundAutonomy,
                                   boolean bridgeEstopAvailable, BooleanSupplier gui,
                                   BooleanSupplier screen, BooleanSupplier overlay) {
        boolean backgroundAllowed = backgroundAutonomy && bridgeEstopAvailable;
        Boolean guiPresent = null;
        Boolean screenOpen = null;
        Boolean overlayOpen = null;
        boolean guiClear = (windowActive || backgroundAllowed)
                && !((guiPresent = gui.getAsBoolean()) && ((screenOpen = screen.getAsBoolean())
                || (overlayOpen = overlay.getAsBoolean())));
        boolean humanInputReady = windowActive && guiClear;
        boolean autonomousReady = (windowActive || backgroundAllowed) && guiClear;
        return new C4InputReadiness(tick, windowActive, backgroundAutonomy, bridgeEstopAvailable,
                guiPresent, screenOpen, overlayOpen, humanInputReady, autonomousReady);
    }

    boolean inputReady() {
        return autonomousReady;
    }

    String evidence() {
        String base = "clientTick=" + clientTick + " windowActive=" + C4Sequence.value(windowActive)
                + " guiPresent=" + C4Sequence.value(guiPresent) + " screenOpen=" + C4Sequence.value(screenOpen)
                + " overlayOpen=" + C4Sequence.value(overlayOpen);
        if (!backgroundAutonomy) return base;
        return base + " backgroundAutonomy=TRUE bridgeEstop=" + C4Sequence.value(bridgeEstopAvailable)
                + " humanInputReady=" + C4Sequence.value(humanInputReady)
                + " autonomousReady=" + C4Sequence.value(autonomousReady);
    }
}

