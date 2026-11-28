package dev.mcaicore.fabric;

import dev.mcaicore.ControlManager;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.TaskOutcome;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.helpers.MessageFormatter;

import static org.junit.jupiter.api.Assertions.*;

final class C4InputReadinessTest {
    private final List<String> messages = new ArrayList<>();
    private final Logger log = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(),
            new Class<?>[] {Logger.class}, (proxy, method, args) -> {
                assertEquals("info", method.getName());
                messages.add(MessageFormatter.arrayFormat((String) args[0], (Object[]) args[1]).getMessage());
                return null;
            });
    private final CoreEngine.Token token = new CoreEngine.Token(UUID.randomUUID(), 13);

    @ParameterizedTest
    @CsvSource({"false, false, false", "true, true, false", "true, false, true"})
    void logsTheDistinctReadinessInputsAtCancellation(boolean focus, boolean screen, boolean overlay) {
        var sample = new C4InputReadiness(focus, screen, overlay, 57590);
        assertFalse(sample.inputReady());
        sample.logCancellation(log, terminal("CONTROL_UNAVAILABLE", false), token);
        assertEquals(List.of("MCAICORE C4 control_unavailable windowActive=" + focus
                + " screenOpen=" + screen + " overlayOpen=" + overlay
                + " inputReady=false engineInputReady=false clientTick=57590 controlEpoch=13 taskId=oak-task"),
                messages);
    }

    @Test
    void otherTerminalReasonsDoNotEmitControlUnavailable() {
        var sample = new C4InputReadiness(true, false, false, 57590);
        assertTrue(sample.inputReady());
        sample.logCancellation(log, terminal("LOCAL_F8", true), token);
        assertTrue(messages.isEmpty());
    }

    @Test
    void clientAndEngineReadinessAreReportedIndependently() {
        var sample = new C4InputReadiness(true, false, false, 57590);
        sample.logCancellation(log, terminal("CONTROL_UNAVAILABLE", false), token);
        assertTrue(messages.getFirst().contains("inputReady=true engineInputReady=false"));
    }

    private static StatusSnapshot terminal(String reason, boolean ready) {
        return new StatusSnapshot("world", 14, ControlOwner.NONE, ControlManager.HumanHold.NONE,
                CoreEngine.Status.IDLE, true, false, ready, 57129, false, false, false,
                StatusSnapshot.BaritoneStatus.INACTIVE, null, null, null, null, null, null,
                "oak-task", TaskOutcome.CANCELLED_BY_STOP, reason, 0, 3);
    }
}
