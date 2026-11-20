package dev.mcaicore.fabric;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class C3DiagnosticsTest {
    @Test void pauseReportsOnlyTransitionsWithFrozenWorldTick() {
        var diagnostics = new C3Diagnostics();
        assertNull(diagnostics.pauseTransition(false, 20, 90));
        assertEquals("pause_enter paused=true activeWorldTick=20 clientTick=91",
                diagnostics.pauseTransition(true, 20, 91));
        assertNull(diagnostics.pauseTransition(true, 20, 200));
        assertEquals("pause_exit paused=false activeWorldTick=20 clientTick=201",
                diagnostics.pauseTransition(false, 20, 201));
    }

    @Test void stopObservationsUseWorldTicksAndAreDeliveredOnce() {
        var diagnostics = new C3Diagnostics();
        var before = new C3Diagnostics.Position(-10.125, 64, 0.0625);
        diagnostics.acceptedStop("session", "first", 4, 20, before);
        diagnostics.acceptedStop("session", "second", 6, 22, before);
        assertTrue(diagnostics.dueStops(29).isEmpty());
        assertTrue(diagnostics.dueStops(29).isEmpty());
        assertEquals("first", diagnostics.dueStops(30).getFirst().taskId());
        assertTrue(diagnostics.dueStops(30).isEmpty());
        assertEquals("second", diagnostics.dueStops(32).getFirst().taskId());
        assertEquals("x=-10.125 y=64.0 z=0.0625", before.toString());
        assertEquals("(0.5,0.0,-0.0625)", new C3Diagnostics.Position(-9.625, 64, 0).deltaFrom(before));
    }

    @Test void sessionResetDropsPendingObservationsAndPauseState() {
        var diagnostics = new C3Diagnostics();
        diagnostics.pauseTransition(true, 20, 21);
        diagnostics.acceptedStop("old", "task", 2, 20, null);
        diagnostics.reset();
        assertTrue(diagnostics.dueStops(100).isEmpty());
        assertNull(diagnostics.pauseTransition(false, 100, 110));
    }
}
