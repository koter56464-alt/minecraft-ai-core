package dev.mcaicore.fabric;

import dev.mcaicore.C4Sequence;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class C4CommandsTest {
    @Test
    void bridgeSchemaKeepsExplicitSessionEpochCommandAndTask() {
        var request = C4Commands.parseSequence("enqueue world 42 cmd-1 task-1 8");
        assertEquals(new C4Sequence.Request(C4Sequence.Action.ENQUEUE, "world", 42, "cmd-1", "task-1", 8), request);
        assertNull(C4Commands.parseSequence("enqueue world 42 cmd task 65"));
        assertNull(C4Commands.parseSequence("enqueue world -1 cmd task 8"));
        assertNull(C4Commands.parseSequence("run world 42 cmd sequence 8"));
        assertNull(C4Commands.parseSequence("open world 42 cmd"));
        assertNull(C4Commands.parseSequence("open world 42 cmd sequence;"));
    }

    @Test
    void rateLimitIsCheckedBeforeSchema() {
        var clock = new AtomicLong();
        var commands = new C4Commands(() -> null, NOPLogger.NOP_LOGGER, clock::get, () -> 0);
        for (int i = 0; i < 16; i++) assertEquals("REJECTED_SCHEMA", commands.offerSequence("invalid"));
        assertEquals("REJECTED_RATE_LIMIT", commands.offerSequence("invalid"));
        clock.set(TimeUnit.SECONDS.toNanos(1));
        assertEquals("REJECTED_SCHEMA", commands.offerSequence("invalid"));
        assertEquals("REJECTED_NOT_READY", commands.offerSequence("open world 42 cmd seq"));
    }
}
