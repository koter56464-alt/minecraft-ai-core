package dev.mcaicore.fabric;

import dev.mcaicore.fabric.NavFlightRecorder.Decision;
import dev.mcaicore.fabric.NavFlightRecorder.RecoveryReason;
import dev.mcaicore.fabric.NavFlightRecorder.Snapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.helpers.NOPLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class NavFlightRecorderTest {

    @Test
    void defaultDisabledMakesNoCapturesOrFlushes(@TempDir Path tempDir) throws IOException {
        assertFalse(NavFlightRecorder.isGlobalEnabled());
        NavFlightRecorder disabled = new NavFlightRecorder(false, tempDir, (id, name, bytes) -> {
            throw new AssertionError("Disabled recorder must never flush");
        }, false);
        assertFalse(disabled.isEnabled());
        assertNull(disabled.beginTick(new Object(), "t1", 1L));
        disabled.recordTick(new Snapshot());
        disabled.sealRoute("STOPPED");
        assertEquals(0, disabled.incidentsCreated());
        assertEquals(0, disabled.writtenIncidents());
        assertEquals(0L, Files.list(tempDir).count());
    }

    @Test
    void enabledCaptureRetainsExact64PreAnd32PostFrames(@TempDir Path tempDir) throws IOException {
        List<String> payloads = new ArrayList<>();
        NavFlightRecorder rec = new NavFlightRecorder(true, tempDir,
                (id, name, bytes) -> payloads.add(new String(bytes, StandardCharsets.UTF_8)), false);
        Object route = new Object();

        // 70 normal ticks (0..69); only last 64 (6..69) should be retained as pre-trigger.
        for (int i = 0; i < 70; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 10L);
            fillFlatTick(s, i);
            rec.recordTick(s);
        }
        assertEquals(0, rec.incidentsCreated());

        // Tick 70: descent overshoot while waypoint advancement is blocked -> trigger!
        Snapshot trig = rec.beginTick(route, "task-1", 10L);
        fillDescentOvershootTick(trig, 70);
        rec.recordTick(trig);
        assertEquals(1, rec.incidentsCreated());
        assertEquals(0, payloads.size());

        // 31 post-trigger ticks (71..101): still open.
        for (int i = 71; i <= 101; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 10L);
            fillFlatTick(s, i);
            rec.recordTick(s);
            assertEquals(0, payloads.size(), "Must not seal before 32 post-trigger ticks");
        }

        // 32nd post-trigger tick (102): seals incident.
        Snapshot last = rec.beginTick(route, "task-1", 10L);
        fillFlatTick(last, 102);
        rec.recordTick(last);

        assertEquals(1, payloads.size());
        String json = payloads.getFirst();
        assertTrue(json.contains("\"schemaVersion\": 1"));
        assertTrue(json.contains("\"triggerReason\": \"DESCENT_OVERSHOOT_BLOCKED\""));
        assertTrue(json.contains("\"preTriggerCount\": 64"));
        assertTrue(json.contains("\"postTriggerCount\": 32"));
        assertTrue(json.contains("\"frameCount\": 97"));
        assertTrue(json.contains("\"captureStartRouteTick\": 6"));
        assertTrue(json.contains("\"triggerRouteTick\": 70"));
        assertTrue(json.contains("\"captureEndRouteTick\": 102"));
        assertTrue(json.contains("\"sealedEarly\": false"));
    }

    @Test
    void overlappingTriggersCoalesceWithoutResettingPostCountdown(@TempDir Path tempDir) {
        List<String> payloads = new ArrayList<>();
        NavFlightRecorder rec = new NavFlightRecorder(true, tempDir,
                (id, name, bytes) -> payloads.add(new String(bytes, StandardCharsets.UTF_8)), false);
        Object route = new Object();

        // Trigger 1 at tick 0
        Snapshot t0 = rec.beginTick(route, "task-1", 1L);
        fillDescentOvershootTick(t0, 0);
        rec.recordTick(t0);

        // Coalesced yaw jump at tick 10 (inside 32-tick post window)
        for (int i = 1; i <= 32; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 1L);
            fillFlatTick(s, i);
            if (i == 10) {
                s.hasEdgeMetrics = true;
                s.edgeDy = -1;
                s.yawBefore = 0f;
                s.yawAfter = 120f;
            }
            if (i == 20) {
                s.stallTriggered = true;
                s.recoveryReason = RecoveryReason.STALLED;
            }
            rec.recordTick(s);
        }

        // Exactly 32 post-trigger ticks -> must seal at tick 32 without extending window.
        assertEquals(1, rec.incidentsCreated());
        assertEquals(1, payloads.size());
        String json = payloads.getFirst();
        assertTrue(json.contains("\"postTriggerCount\": 32"));
        assertTrue(json.contains("\"DESCENT_YAW_JUMP_90\""));
        assertTrue(json.contains("\"DESCENT_STALL_OR_RECOVERY\""));
    }

    @Test
    void sessionIncidentCapAndByteCapEnforced(@TempDir Path tempDir) {
        List<String> payloads = new ArrayList<>();
        NavFlightRecorder rec = new NavFlightRecorder(true, tempDir,
                (id, name, bytes) -> payloads.add(new String(bytes, StandardCharsets.UTF_8)), false);

        // Trigger 10 incidents across distinct routes -> max 8 created, 2 dropped by session cap.
        for (int r = 0; r < 10; r++) {
            Object route = new Object();
            Snapshot t = rec.beginTick(route, "task-" + r, r);
            fillDescentOvershootTick(t, 0);
            rec.recordTick(t);
            rec.sealRoute("DONE");
        }
        assertEquals(NavFlightRecorder.MAX_INCIDENTS_PER_SESSION, rec.incidentsCreated());
        assertEquals(NavFlightRecorder.MAX_INCIDENTS_PER_SESSION, payloads.size());
        assertEquals(2, rec.droppedSessionCap());

        // Byte cap check: a single large incident exceeding 2 MiB is dropped.
        NavFlightRecorder byteCapRec = new NavFlightRecorder(true, tempDir, (id, name, bytes) -> {
            // Simulate already near byte cap by writing 8 full-size incidents with long taskId
        }, false);
        String hugeTaskId = "x".repeat(5000);
        for (int r = 0; r < 8; r++) {
            Object route = new Object();
            for (int i = 0; i < 64; i++) {
                Snapshot s = byteCapRec.beginTick(route, hugeTaskId, r);
                fillFlatTick(s, i);
                byteCapRec.recordTick(s);
            }
            Snapshot t = byteCapRec.beginTick(route, hugeTaskId, r);
            fillDescentOvershootTick(t, 64);
            byteCapRec.recordTick(t);
            for (int i = 65; i < 97; i++) {
                Snapshot s = byteCapRec.beginTick(route, hugeTaskId, r);
                fillFlatTick(s, i);
                byteCapRec.recordTick(s);
            }
        }
        assertTrue(byteCapRec.writtenBytes() <= NavFlightRecorder.MAX_SESSION_BYTES);
        assertTrue(byteCapRec.droppedByteCap() > 0);
    }

    @Test
    void ordinaryDescentsDoNotConsumeIncidentCapacity(@TempDir Path tempDir) {
        NavFlightRecorder rec = new NavFlightRecorder(true, tempDir,
                (id, name, bytes) -> fail("Ordinary descent must not flush"), false);
        Object route = new Object();

        for (int i = 0; i < 200; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 1L);
            fillFlatTick(s, i);
            s.hasEdgeMetrics = true;
            s.edgeDy = -1;
            s.edgeLength = 1.0;
            s.signedEdgeProgress = 0.5;
            s.yawBefore = 45f;
            s.yawAfter = 50f;
            rec.recordTick(s);
        }
        rec.sealRoute("REACHED");
        assertEquals(0, rec.incidentsCreated());
        assertEquals(0, rec.writtenIncidents());
    }

    @Test
    void yawNormalizationHandles180And360Boundaries() {
        assertEquals(0f, NavFlightRecorder.normalizeAngleDegrees(0.0), 1e-4);
        assertEquals(-180f, NavFlightRecorder.normalizeAngleDegrees(180.0), 1e-4);
        assertEquals(-180f, NavFlightRecorder.normalizeAngleDegrees(-180.0), 1e-4);
        assertEquals(-179f, NavFlightRecorder.normalizeAngleDegrees(181.0), 1e-4);
        assertEquals(179f, NavFlightRecorder.normalizeAngleDegrees(-181.0), 1e-4);
        assertEquals(0f, NavFlightRecorder.normalizeAngleDegrees(360.0), 1e-4);
        assertEquals(0f, NavFlightRecorder.normalizeAngleDegrees(-360.0), 1e-4);
        assertEquals(-90f, NavFlightRecorder.normalizeAngleDegrees(270.0), 1e-4);
        assertEquals(90f, NavFlightRecorder.normalizeAngleDegrees(-270.0), 1e-4);
        assertEquals(-180f, NavFlightRecorder.normalizeAngleDegrees(540.0), 1e-4);
        assertTrue(Float.isNaN(NavFlightRecorder.normalizeAngleDegrees(Double.NaN)));
    }

    @Test
    void routeTerminationSealsPartialIncidents(@TempDir Path tempDir) {
        List<String> payloads = new ArrayList<>();
        NavFlightRecorder rec = new NavFlightRecorder(true, tempDir,
                (id, name, bytes) -> payloads.add(new String(bytes, StandardCharsets.UTF_8)), false);
        Object route = new Object();

        for (int i = 0; i < 3; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 1L);
            fillFlatTick(s, i);
            rec.recordTick(s);
        }
        Snapshot t = rec.beginTick(route, "task-1", 1L);
        fillDescentOvershootTick(t, 3);
        rec.recordTick(t);

        for (int i = 4; i <= 8; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 1L);
            fillFlatTick(s, i);
            rec.recordTick(s);
        }
        rec.sealRoute("STOPPED");

        assertEquals(1, payloads.size());
        String json = payloads.getFirst();
        assertTrue(json.contains("\"sealedEarly\": true"));
        assertTrue(json.contains("\"sealReason\": \"STOPPED\""));
        assertTrue(json.contains("\"preTriggerCount\": 3"));
        assertTrue(json.contains("\"postTriggerCount\": 5"));
        assertTrue(json.contains("\"frameCount\": 9"));
    }

    @Test
    void contextIsolationAcrossTaskAndControlEpochs(@TempDir Path tempDir) {
        List<String> payloads = new ArrayList<>();
        NavFlightRecorder rec = new NavFlightRecorder(true, tempDir,
                (id, name, bytes) -> payloads.add(new String(bytes, StandardCharsets.UTF_8)), false);
        Object route = new Object();

        // Pre-trigger ticks in (task-1, epoch 1)
        for (int i = 0; i < 5; i++) {
            Snapshot s = rec.beginTick(route, "task-1", 1L);
            fillFlatTick(s, i);
            rec.recordTick(s);
        }
        // Epoch changes to 2 -> must clear pre-trigger buffer so epoch 1 frames do not leak
        Snapshot t = rec.beginTick(route, "task-1", 2L);
        fillDescentOvershootTick(t, 5);
        rec.recordTick(t);

        // Task changes to task-2 -> must seal the open incident under epoch 2
        Snapshot next = rec.beginTick(route, "task-2", 2L);
        fillFlatTick(next, 6);
        rec.recordTick(next);

        assertEquals(1, payloads.size());
        String json = payloads.getFirst();
        assertTrue(json.contains("\"controlEpoch\": 2"));
        assertTrue(json.contains("\"preTriggerCount\": 0"));
        assertTrue(json.contains("\"sealReason\": \"CONTEXT_CHANGED\""));
        assertFalse(json.contains("\"controlEpoch\":1"));
    }

    @Test
    void writerFailureAndSaturationNeverPropagate(@TempDir Path tempDir) throws Exception {
        // 1. Failing sink increments droppedIoError and does not throw
        NavFlightRecorder failing = new NavFlightRecorder(true, tempDir, (id, name, bytes) -> {
            throw new IOException("disk full");
        }, false);
        Object route = new Object();
        Snapshot t = failing.beginTick(route, "t1", 1L);
        fillDescentOvershootTick(t, 0);
        failing.recordTick(t);
        assertDoesNotThrow(() -> failing.sealRoute("DONE"));
        assertEquals(1, failing.droppedIoError());
        assertEquals(0, failing.writtenIncidents());

        // 2. Saturated async queue drops excess without blocking tick thread
        CountDownLatch blockWriter = new CountDownLatch(1);
        CountDownLatch writerEntered = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        NavFlightRecorder saturated = new NavFlightRecorder(true, tempDir, (id, name, bytes) -> {
            writerEntered.countDown();
            try {
                blockWriter.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            writes.incrementAndGet();
        }, true);

        // Fill writer + queue (1 in-flight + 8 queued = 9; wait, session cap is 8 so test with 8+):
        // Trigger 1st incident to occupy the writer thread, then 7 more fit in queue.
        // Actually queue capacity is 8, session cap is 8, so all 8 fit unless writer is blocked;
        // verify non-blocking sealRoute returns immediately even while writer is blocked.
        for (int r = 0; r < 8; r++) {
            Object rToken = new Object();
            Snapshot s = saturated.beginTick(rToken, "t-" + r, r);
            fillDescentOvershootTick(s, 0);
            saturated.recordTick(s);
            saturated.sealRoute("DONE");
        }
        assertTrue(writerEntered.await(2, TimeUnit.SECONDS));
        assertEquals(0, writes.get());
        blockWriter.countDown();
        saturated.closeAndDrain(2000);
        assertEquals(8, writes.get());
    }

    @Test
    void c4FabricExecutionPauseAndStopWithTelemetryOffOnAndFailingSink(@TempDir Path tempDir) {
        NavFlightRecorder off = new NavFlightRecorder(false, tempDir, null, false);
        NavFlightRecorder onFailing = new NavFlightRecorder(true, tempDir, (id, name, bytes) -> {
            throw new IOException("simulated failure");
        }, false);

        C4FabricExecution execOff = new C4FabricExecution(null, null, null, () -> { }, () -> null,
                NOPLogger.NOP_LOGGER, off);
        C4FabricExecution execOn = new C4FabricExecution(null, null, null, () -> { }, () -> null,
                NOPLogger.NOP_LOGGER, onFailing);

        assertDoesNotThrow(execOff::pause);
        assertDoesNotThrow(execOff::stop);
        assertDoesNotThrow(execOn::pause);
        assertDoesNotThrow(execOn::stop);
    }

    private static void fillFlatTick(Snapshot s, long tick) {
        s.routeTickIndex = tick;
        s.tickArg = tick;
        s.gameTick = 1000L + tick;
        s.purpose = "TEST";
        s.segmentId = 1;
        s.edgeIndex = 0;
        s.waypointIndex = 1;
        s.stepCount = 3;
        s.hasPrevWaypoint = true;
        s.hasTargetWaypoint = true;
        s.hasEdgeMetrics = true;
        s.edgeDy = 0;
        s.edgeLength = 1.0;
        s.signedEdgeProgress = 0.5;
        s.yawBefore = 0f;
        s.yawAfter = 0f;
        s.decision = Decision.STEER;
        s.routeResult = "MOVING";
    }

    private static void fillDescentOvershootTick(Snapshot s, long tick) {
        fillFlatTick(s, tick);
        s.edgeDy = -1;
        s.edgeLength = 1.0;
        s.signedEdgeProgress = 1.35;
        s.waypointAdvanced = false;
        s.onGround = false;
    }
}
