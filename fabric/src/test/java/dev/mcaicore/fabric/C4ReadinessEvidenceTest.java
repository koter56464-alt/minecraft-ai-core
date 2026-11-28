package dev.mcaicore.fabric;

import dev.mcaicore.ControlManager;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.GuardPlan;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.TaskOutcome;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.helpers.MessageFormatter;

import static dev.mcaicore.fabric.C4ReadinessEvidence.Stage.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4ReadinessEvidenceTest {
    private static final CoreEngine.Token TOKEN = new CoreEngine.Token(UUID.randomUUID(), 13);
    private final C4ReadinessEvidence evidence = new C4ReadinessEvidence();
    private final List<String> logs = new ArrayList<>();
    private final Logger logger = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[]{Logger.class},
            (proxy, method, args) -> {
                logs.add(MessageFormatter.arrayFormat((String) args[0], (Object[]) args[1]).getMessage());
                return null;
            });

    @Test
    void linksFirstChatEdgeToSameTaskPreviouslyHeldLeaseAndTerminalRelease() {
        evidence.observe(sample(REFRESHED, 40, true, false, false, false, true, false, false));
        evidence.observe(sample(OBSERVED, 41, true, true, false, false, false, false, false));
        evidence.observe(sample(REFRESHED, 41, true, true, false, false, false, false, false));
        evidence.terminal(logger, 41, terminal("oak", "world"), TOKEN, false);
        assertEquals(2, logs.size());
        assertTrue(logs.getFirst().contains("failedInputs=[screenOpen]"));
        assertTrue(logs.getFirst().contains("Change[input=screenOpen, before=false, after=true]"));
        assertTrue(logs.getFirst().contains("currentScreen=ChatScreen"));
        assertTrue(logs.getFirst().contains("leaseExpiresInTicks=599"));
        assertTrue(logs.getFirst().contains("monotonicNs=4100"));
        assertTrue(logs.getLast().contains("link=EDGE_LINKED edgeId=world/41/OBSERVED"));
        assertTrue(logs.getLast().contains("preEpoch=13 postEpoch=14"));
        assertTrue(logs.getLast().contains("postOwner=NONE postActiveTask=null postLease=null"));
        evidence.flush(logger);
        assertEquals(2, logs.size());
    }

    @Test
    void doesNotInferAnEdgeFromMissingSampleOrTickGap() {
        evidence.observe(sample(REFRESHED, 30, true, false, false, false, true, false, false));
        evidence.observe(sample(UNMEASURED, 31, true, false, false, false, true, false, false));
        assertEquals("UNMEASURED", evidence.link(31, terminal("oak", "world"), TOKEN, true));
        evidence.observe(sample(REFRESHED, 32, false, false, false, false, false, false, false));
        assertEquals("NO_RECORDED_EDGE", evidence.link(32, terminal("oak", "world"), TOKEN, false));
        evidence.observe(sample(REFRESHED, 40, true, false, false, false, true, false, false));
        evidence.observe(sample(REFRESHED, 42, false, false, false, false, false, false, false));
        assertEquals("NO_RECORDED_EDGE", evidence.link(42, terminal("oak", "world"), TOKEN, false));
        evidence.flush(logger);
        assertEquals(1, logs.size());
        assertTrue(logs.getFirst().contains("NO_ENGINE_SAMPLE"));
    }

    @Test
    void doesNotAttributeAChangedBlockerOrDifferentTaskOrCompetingGate() {
        evidence.observe(sample(REFRESHED, 40, true, false, false, false, true, false, false));
        evidence.observe(sample(OBSERVED, 41, false, false, false, false, false, false, false));
        evidence.observe(sample(REFRESHED, 41, true, true, false, false, false, false, false));
        assertEquals("NO_RECORDED_EDGE", evidence.link(41, terminal("oak", "world"), TOKEN, false));
        assertEquals("TASK_CONTEXT_CHANGED", evidence.link(41, terminal("different", "world"), TOKEN, false));
        assertEquals("TASK_CONTEXT_CHANGED", evidence.link(41, terminal("oak", "other"), TOKEN, false));
        evidence.observe(sample(REFRESHED, 42, true, true, false, true, false, true, false));
        assertEquals("COMPETING_GATE", evidence.link(42, terminal("oak", "world"), TOKEN, false));
    }

    @Test
    void distinguishesFallingPredicateWithoutMeasuredInputFromOtherPredicates() {
        evidence.observe(sample(REFRESHED, 40, true, false, false, false, true, false, false));
        evidence.observe(sample(REFRESHED, 41, true, false, false, false, false, false, false));
        evidence.flush(logger);
        assertTrue(logs.getFirst().contains("PREDICATE_FELL_WITHOUT_CHANGED_INPUT"));
        assertEquals("NO_RECORDED_EDGE", evidence.link(41, terminal("oak", "world"), TOKEN, false));
        evidence.observe(sample(REFRESHED, 42, true, false, false, false, true, false, true));
        assertEquals("OTHER_PREDICATE", evidence.link(42, terminal("oak", "world"), TOKEN, false));
    }

    private static C4ReadinessEvidence.Sample sample(C4ReadinessEvidence.Stage stage, long tick,
            boolean focus, boolean screen, boolean overlay, boolean paused, boolean effective, boolean threat, boolean manual) {
        var ui = new C4InputReadiness(focus, screen, overlay, tick, screen, screen ? "ChatScreen" : null, tick * 100 - 1);
        boolean present = stage != UNMEASURED;
        var reading = present ? new CoreEngine.WorldTick(true, paused, ui.inputReady(), true, true, true,
                threat, manual, StatusSnapshot.BaritoneStatus.INACTIVE) : null;
        var status = new StatusSnapshot("world", 13, ControlOwner.AGENT, ControlManager.HumanHold.NONE,
                CoreEngine.Status.RUNNING, true, paused, effective, tick, false, threat, manual,
                StatusSnapshot.BaritoneStatus.INACTIVE, "oak", "minecraft:oak_log", 16, 8, 0, 599L,
                null, null, null, null, null);
        return new C4ReadinessEvidence.Sample(stage, tick * 100, ui, present, present, reading, status,
                CoreEngine.GuardMode.NONE, present ? GuardPlan.SAFE : null, true);
    }

    private static StatusSnapshot terminal(String task, String session) {
        return new StatusSnapshot(session, 14, ControlOwner.NONE, ControlManager.HumanHold.NONE, CoreEngine.Status.IDLE,
                true, false, false, 41, false, false, false, StatusSnapshot.BaritoneStatus.INACTIVE,
                null, null, null, null, null, null, task, TaskOutcome.CANCELLED_BY_STOP, "CONTROL_UNAVAILABLE", 0, 0);
    }
}
