package dev.mcaicore.fabric;

import dev.mcaicore.BaritonePort;
import dev.mcaicore.BlockValidationPort;
import dev.mcaicore.C4OakMission;
import dev.mcaicore.C4Sequence;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.WorldPort;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.helpers.MessageFormatter;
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
    void reportsOneQueueAndOneAcceptanceWhileASecondRequestCannotReplaceIt() {
        var f = new AdmissionFixture();
        f.ready();
        assertEquals(1, f.commands.queue(false, 8));
        assertEquals(0, f.commands.queue(false, 9));
        f.tick(true);
        assertEquals(1, f.begins);
        assertEquals(8, f.engine.statusSnapshot().maxRadius());
        assertEquals(1, f.engine.statusSnapshot().controlEpoch());
        f.tick(true);
        assertEquals(1, f.begins);
        assertTrue(f.line("result=QUEUED").contains("deadline=60"));
        assertTrue(f.line("reason=START_ALREADY_QUEUED").contains("check=QUEUE"));
        var accepted = f.line("result=ACCEPTED");
        assertTrue(accepted.contains("controlEpoch=1"));
        assertTrue(accepted.contains("taskId=" + f.engine.statusSnapshot().activeTaskId()));
    }

    @Test
    void reportsWaitingAndExistingActiveWorldDeadlineAndDoesNotStartLate() {
        var f = new AdmissionFixture();
        f.ready();
        assertEquals(1, f.commands.queue(false, 8));
        f.observe(false);
        f.tick(false);
        f.tick(false);
        assertEquals(1, f.logs.stream().filter(m -> m.contains("result=WAITING")).count());
        assertTrue(f.line("result=WAITING").contains("reason=CHAT_SCREEN_OPEN"));
        for (int i = 1; i < 40; i++) f.observe(false);
        f.tick(false);
        assertTrue(f.line("result=EXPIRED").contains("reason=START_DEADLINE_EXPIRED"));
        f.observe(true);
        f.tick(true);
        assertEquals(0, f.begins);
        assertEquals(0, f.engine.statusSnapshot().controlEpoch());
    }

    @Test
    void logsActualInvalidationReasonsAndNeverResurrectsRequests() {
        var f = new AdmissionFixture();
        f.ready();
        for (var reason : List.of("HUMAN_STOP", "HUMAN_OVERRIDE", "GUARD_ACQUIRE", "PLAYER_LIFE_CHANGED", "DISCONNECTED")) {
            assertEquals(1, f.commands.queue(false, 8));
            f.commands.invalidate(f.mission, reason, f.engine, null);
            assertTrue(f.line("reason=" + reason).contains("result=INVALIDATED"));
            f.tick(true);
        }
        assertEquals(0, f.begins);
    }

    @Test
    void includesHomeFailureAndReadinessFromTheCheckedAttempt() {
        var f = new AdmissionFixture();
        f.ready();
        f.homeFailure = dev.mcaicore.SafeAnchorPolicy.Failure.at(
                dev.mcaicore.SafeAnchorPolicy.Rejection.FEET_OCCUPIED, 0, 64, 0);
        assertEquals(1, f.commands.queue(false, 8));
        f.tick(true);
        var rejection = f.line("reason=UNSAFE_HOME");
        assertTrue(rejection.contains("check=MISSION reason=UNSAFE_HOME subreason=FEET_OCCUPIED"));
        assertTrue(rejection.contains("x=0, y=64, z=0"));
        assertTrue(rejection.contains("playerReady=true"));
        assertTrue(rejection.contains("session=world"));
        assertEquals(0, f.begins);
    }

    @Test
    void logsQueueAvailabilityAndTheIntegratedWorldFence() {
        var f = new AdmissionFixture();
        assertEquals(0, f.commands.queue(false, 8));
        assertTrue(f.line("reason=NOT_IN_WORLD").contains("check=QUEUE"));
        var missing = new C4Commands(() -> null, f.log, () -> 0, () -> 100);
        assertEquals(0, missing.queue(false, 8));
        assertTrue(f.line("reason=NO_SNAPSHOT").contains("check=QUEUE"));
        f.ready();
        assertEquals(1, f.commands.queue(false, 8));
        f.commands.tick(f.mission, f.engine, f.engine.statusSnapshot(), false,
                new C4InputReadiness(true, false, false, 100));
        assertTrue(f.line("reason=NO_INTEGRATED_SERVER").contains("result=REJECTED check=TICK"));
        f.tick(true);
        assertEquals(0, f.begins);
    }

    @Test
    void logsEngineSubreasonFromThePortWithoutResampling() {
        var f = new AdmissionFixture();
        f.ready();
        f.busyReason = BaritonePort.BusyReason.ROUTE_CALCULATION_PENDING;
        assertEquals(1, f.commands.queue(false, 8));
        f.tick(true);
        var rejection = f.line("reason=REJECTED_BARITONE_BUSY_EXTERNAL");
        assertTrue(rejection.contains("check=ENGINE"));
        assertTrue(rejection.contains("subreason=ROUTE_CALCULATION_PENDING"));
        assertEquals(1, f.busyReads);
        assertEquals(0, f.begins);
    }

    private static final class AdmissionFixture implements C4OakMission.Game, BaritonePort {
        final List<String> logs = new ArrayList<>();
        final Logger log = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[] {Logger.class},
                (proxy, method, args) -> {
                    if (args[0] instanceof String format) {
                        var values = args.length == 2 && args[1] instanceof Object[] array ? array
                                : java.util.Arrays.copyOfRange(args, 1, args.length);
                        logs.add(MessageFormatter.arrayFormat(format, values).getMessage());
                    }
                    return null;
                });
        final WorldPort world = (WorldPort) Proxy.newProxyInstance(WorldPort.class.getClassLoader(),
                new Class<?>[] {WorldPort.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "inventorySnapshot" -> Map.of();
                    case "inventoryCount" -> 0;
                    case "hasUsablePickaxe" -> true;
                    default -> null;
                });
        final CoreEngine engine = new CoreEngine(world, this, id -> new BlockValidationPort.Block(false, 2),
                CoreEngine.PLANNING_TIMEOUT);
        final C4OakMission mission = new C4OakMission(engine, this);
        final C4Commands commands = new C4Commands(
                () -> new C4Commands.AdmissionSnapshot(engine.statusSnapshot(), engine.startState()), log, () -> 0, () -> 100);
        dev.mcaicore.SafeAnchorPolicy.Failure homeFailure;
        int begins, busyReads;
        BusyReason busyReason;

        void ready() { for (int i = 0; i <= CoreEngine.BOOTSTRAP_MIN_TICKS; i++) observe(true); }
        void observe(boolean ready) {
            engine.observeWorldTick("world", new CoreEngine.WorldTick(true, false, ready,
                    true, true, true, false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
        }
        void tick(boolean ready) {
            commands.tick(mission, engine, engine.statusSnapshot(), true, new C4InputReadiness(true, !ready, false, 100, !ready));
        }
        String line(String pattern) {
            return logs.stream().filter(m -> m.contains(pattern)).findFirst().orElseThrow(() -> new AssertionError(logs));
        }
        @Override public C4OakMission.Home safeHome() { return new C4OakMission.Home("world", .5, 64, .5); }
        @Override public C4OakMission.HomeCheck checkHome() {
            return new C4OakMission.HomeCheck(homeFailure == null ? safeHome() : null, homeFailure);
        }
        @Override public void begin(C4OakMission.Home home, int radius, long tick) { begins++; }
        @Override public void miningAccepted() { }
        @Override public C4OakMission.Step tick(C4OakMission.Phase phase, long tick, int confirmed) {
            return new C4OakMission.Step(phase, null);
        }
        @Override public void stop() { }
        @Override public BusyReason externalBusyReason() { busyReads++; return busyReason; }
        @Override public void startMine(String block, int radius) { }
        @Override public void cancelBaritoneRoute() { }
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
