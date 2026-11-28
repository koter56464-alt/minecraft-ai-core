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
        assertNotNull(C4Commands.parseSequence("enqueue world 42 cmd task 16"));
        assertNull(C4Commands.parseSequence("enqueue world 42 cmd task 17"));
        assertNull(C4Commands.parseSequence("enqueue world 42 cmd task 65"));
        assertNull(C4Commands.parseSequence("enqueue world -1 cmd task 8"));
        assertNull(C4Commands.parseSequence("run world 42 cmd sequence 8"));
        assertNull(C4Commands.parseSequence("open world 42 cmd"));
        assertNull(C4Commands.parseSequence("open world 42 cmd sequence;"));
    }

    @Test
    void logsCorrelatedOpenRejectionsFromTheFabricFenceAndDomain() {
        var events = new java.util.ArrayList<java.util.List<Object>>();
        var logger = (org.slf4j.Logger) java.lang.reflect.Proxy.newProxyInstance(
                org.slf4j.Logger.class.getClassLoader(), new Class<?>[]{org.slf4j.Logger.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("warn")) {
                        assertEquals("MCAICORE C4 open_rejected branch={} predicate={} commandId={} controlEpoch={} result={} readiness=[{}] input=[{}]", args[0]);
                        events.add(java.util.List.of((Object[]) args[1]));
                    }
                    return null;
                });
        var commands = new C4Commands(() -> null, logger);
        var request = new C4Sequence.Request(C4Sequence.Action.OPEN, "world", 42, "cmd-42", "seq", 0);
        assertEquals("REJECTED_NOT_READY", commands.submitSequence(request, false));

        var world = (dev.mcaicore.WorldPort) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{dev.mcaicore.WorldPort.class},
                (proxy, method, args) -> { throw new AssertionError(method.getName()); });
        var game = (dev.mcaicore.C4OakMission.Game) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{dev.mcaicore.C4OakMission.Game.class},
                (proxy, method, args) -> { throw new AssertionError(method.getName()); });
        var baritone = (dev.mcaicore.BaritonePort) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{dev.mcaicore.BaritonePort.class},
                (proxy, method, args) -> { throw new AssertionError(method.getName()); });
        var engine = new dev.mcaicore.CoreEngine(world, baritone, id -> null);
        engine.observeWorldTick("world", new dev.mcaicore.CoreEngine.WorldTick(true, false, false,
                true, true, true, false, false, dev.mcaicore.StatusSnapshot.BaritoneStatus.INACTIVE));
        var mission = new dev.mcaicore.C4OakMission(engine, game, ignored -> { });
        commands.attach(new C4Sequence(engine, mission, new dev.mcaicore.C4SessionCredit(), () -> true,
                () -> { throw new AssertionError("proof must be short-circuited"); }, () -> false));
        long epoch = engine.statusSnapshot().controlEpoch();
        assertEquals("REJECTED_NOT_READY", commands.submitSequence(
                new C4Sequence.Request(C4Sequence.Action.OPEN, "world", epoch, "cmd-domain", "seq", 0), true,
                C4InputReadiness.sample(19, false, () -> false, () -> false, () -> false)));
        assertEquals(java.util.List.of(
                java.util.List.of("C4Commands.tick", "integrated", "cmd-42", 42L, "REJECTED_NOT_READY", "UNKNOWN", "UNKNOWN"),
                java.util.List.of("C4Sequence.submit", "ready(snapshot) && !paused", "cmd-domain", epoch, "REJECTED_NOT_READY")),
                events.stream().map(event -> event.get(0).equals("C4Commands.tick") ? event : event.subList(0, 5)).toList());
        for (String field : java.util.List.of("ready", "inputReady", "controlReady", "proofReady", "pausedCheck",
                "pausedSample", "inWorld", "playerReady", "worldReady", "baritoneReady", "localInputReady",
                "bootstrapReady", "activeWorldTick", "proofOperands")) {
            assertTrue(events.get(1).get(5).toString().contains(field + "="), field);
        }
        assertTrue(events.get(1).get(6).toString().contains("clientTick=19 windowActive=FALSE"));
        assertEquals(epoch, engine.statusSnapshot().controlEpoch());
        assertEquals(dev.mcaicore.ControlOwner.NONE, engine.statusSnapshot().owner());
    }


    @Test
    void samplesFocusScreenAndOverlayOnlyWhenTheAdmissionExpressionReachesThem() {
        java.util.function.BooleanSupplier skipped = () -> { throw new AssertionError("unexpected GUI read"); };
        var unfocused = C4InputReadiness.sample(11, false, skipped, skipped, skipped);
        assertFalse(unfocused.inputReady());
        assertEquals("clientTick=11 windowActive=FALSE guiPresent=NOT_EVALUATED screenOpen=NOT_EVALUATED overlayOpen=NOT_EVALUATED",
                unfocused.evidence());
        assertTrue(C4InputReadiness.sample(12, true, () -> false, skipped, skipped).inputReady());
        assertFalse(C4InputReadiness.sample(13, true, () -> true, () -> true, skipped).inputReady());
        assertFalse(C4InputReadiness.sample(14, true, () -> true, () -> false, () -> true).inputReady());
        assertTrue(C4InputReadiness.sample(15, true, () -> true, () -> false, () -> false).inputReady());
    }


    @Test
    void rateLimitIsCheckedBeforeSchema() {
        var clock = new AtomicLong();
        var commands = new C4Commands(() -> null, NOPLogger.NOP_LOGGER, clock::get);
        for (int i = 0; i < 16; i++) assertEquals("REJECTED_SCHEMA", commands.offerSequence("invalid"));
        assertEquals("REJECTED_RATE_LIMIT", commands.offerSequence("invalid"));
        clock.set(TimeUnit.SECONDS.toNanos(1));
        assertEquals("REJECTED_SCHEMA", commands.offerSequence("invalid"));
        assertEquals("REJECTED_NOT_READY", commands.offerSequence("open world 42 cmd seq"));
    }

    @Test
    void anchorSpaceAllowsPassableNonFluidNonHazardousBlocksAndRejectsObstacles() {
        assertTrue(FabricWorldPort.isClearAnchorSpace(true, true, false));
        assertFalse(FabricWorldPort.isClearAnchorSpace(false, true, false));
        assertFalse(FabricWorldPort.isClearAnchorSpace(true, false, false));
        assertFalse(FabricWorldPort.isClearAnchorSpace(true, true, true));
    }

    @Test
    void startRejectionReportsClearReasonToChatFeedback() {
        var chat = new java.util.ArrayList<String>();
        var world = (dev.mcaicore.WorldPort) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{dev.mcaicore.WorldPort.class},
                (proxy, method, args) -> { throw new AssertionError(method.getName()); });
        var baritone = (dev.mcaicore.BaritonePort) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{dev.mcaicore.BaritonePort.class},
                (proxy, method, args) -> { throw new AssertionError(method.getName()); });
        var engine = new dev.mcaicore.CoreEngine(world, baritone, id -> null);
        for (int i = 0; i <= dev.mcaicore.CoreEngine.BOOTSTRAP_MIN_TICKS; i++) {
            engine.observeWorldTick("world", new dev.mcaicore.CoreEngine.WorldTick(true, false, true,
                    true, true, true, false, false, dev.mcaicore.StatusSnapshot.BaritoneStatus.INACTIVE));
        }
        var snapshot = engine.statusSnapshot();
        var commands = new C4Commands(() -> snapshot, NOPLogger.NOP_LOGGER, chat::add);
        var game = (dev.mcaicore.C4OakMission.Game) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{dev.mcaicore.C4OakMission.Game.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("safeHome")) {
                        @SuppressWarnings("unchecked")
                        var rejection = (java.util.function.Consumer<String>) args[0];
                        rejection.accept("check=HOME reason=FEET_OCCUPIED home=(-368, 64, 419)");
                        return null;
                    }
                    return null;
                });
        var mission = new dev.mcaicore.C4OakMission(engine, game, msg -> chat.add("MCAICORE C4 start rejected: " + msg));

        assertEquals("NOT_IN_WORLD", commands.queue(null, false, 16));
        assertNull(commands.queue(snapshot, false, 16));
        assertEquals("START_PENDING", commands.queue(snapshot, false, 16));

        // Non-integrated world should reject with clear chat feedback.
        commands.tick(mission, snapshot, false, null);
        assertEquals(java.util.List.of("MCAICORE C4 start rejected: INTEGRATED_SERVER_REQUIRED"), chat);

        chat.clear();
        assertNull(commands.queue(snapshot, false, 16));
        // Integrated world with unsafe HOME should surface exact HOME rejection to chat.
        commands.tick(mission, snapshot, true, null);
        assertEquals(java.util.List.of("MCAICORE C4 start rejected: check=HOME reason=FEET_OCCUPIED home=(-368, 64, 419)"), chat);
    }
}
