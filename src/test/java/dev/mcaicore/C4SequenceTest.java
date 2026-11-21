package dev.mcaicore;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.mcaicore.C4Sequence.Action.*;
import static org.junit.jupiter.api.Assertions.*;

final class C4SequenceTest {
    @Test
    void fifoRotatesTokensOnlyAfterTerminalReleaseAndSettle() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        var first = f.engine.currentToken();
        assertNotNull(first);
        assertEquals("one", f.sequence.state().activeTask());
        assertEquals(1, f.sequence.state().queued());

        f.pickup(0, 16, UUID.randomUUID());
        f.complete = true;
        f.tick();
        assertNull(f.engine.currentToken());
        assertEquals(List.of("arm:one", "drain", "release"), f.events);
        assertEquals(ControlManager.Authority.AGENT, f.control.owner());
        assertEquals(first.controlEpoch(), f.sequence.state().controlEpoch());
        assertFalse(f.engine.acceptsExternalPickup(first));
        assertEquals(0, f.sequence.history().getFirst().confirmedDelta(),
                "The aggregate can support success independently of the indicative task delta");
        assertEquals("ATTRIBUTION_UNVERIFIED", f.sequence.history().getFirst().attribution());
        assertEquals(16, f.sequence.history().getFirst().sessionConfirmedTotal());

        f.complete = false;
        f.ticks(CoreEngine.SETTLE_TICKS - 1);
        assertNull(f.engine.currentToken());
        f.tick();
        var second = f.engine.currentToken();
        assertNotNull(second);
        assertNotEquals(first, second);
        assertEquals(first.controlEpoch(), second.controlEpoch());
        assertEquals("two", f.sequence.state().activeTask());
        assertFalse(f.engine.finishExternalTask("one", f.epoch(), TaskOutcome.CANCELLED_BY_STOP, "late"));
        f.pickup(16, 32, UUID.randomUUID());
        f.complete = true;
        f.tick();
        assertEquals(List.of("one", "two"), f.sequence.history().stream().map(C4Sequence.Terminal::taskId).toList());
        assertEquals(32, f.sequence.state().sessionConfirmedTotal());
        assertEquals(ControlManager.Authority.NONE, f.control.owner());
    }

    @Test
    void commandEpochPrecedesReplayAndEveryEpochChangeClearsQueuedWork() {
        var f = new Fixture();
        long old = f.epoch();
        f.prepare();
        long admitted = f.epoch();
        assertEquals("REJECTED_STALE_EPOCH", f.send(ENQUEUE, old, "add1", "three"));
        assertEquals("REJECTED_DUPLICATE_COMMAND", f.send(ENQUEUE, admitted, "add1", "three"));
        f.control.humanStop("F8");
        f.tick();
        assertEquals(0, f.sequence.state().queued());
        assertEquals("REJECTED_STALE_EPOCH", f.send(RUN, admitted, "run", "seq"));
        f.control.humanRelease("F9");
        f.ticks(CoreEngine.SETTLE_TICKS + 1);
        assertTrue(f.events.stream().noneMatch(event -> event.startsWith("arm")));
    }

    @Test
    void stopDrainsReleasesAndInvalidatesAllQueuedTasks() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        var token = f.engine.currentToken();
        assertEquals("ACCEPTED", f.send(STOP, f.epoch(), "stop", "seq"));
        assertEquals(List.of("arm:one", "drain", "release"), f.events);
        assertNull(f.engine.currentToken());
        assertFalse(f.engine.acceptsExternalPickup(token));
        assertEquals(TaskOutcome.CANCELLED_BY_STOP, f.sequence.history().getFirst().outcome());
        assertEquals(0, f.sequence.state().queued());
    }

    @Test
    void settleRequiresWorldProgressAndKnownClearBreakWithoutTimeoutBypass() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        f.pickup(0, 16, UUID.randomUUID());
        f.complete = true;
        f.tick();
        f.complete = false;
        long terminalTick = f.engine.statusSnapshot().activeWorldTick();
        f.paused = true;
        f.ticks(150);
        assertEquals(terminalTick, f.engine.statusSnapshot().activeWorldTick());
        assertNull(f.engine.currentToken());
        f.paused = false;
        f.breakClear = false;
        f.ticks(150);
        assertNull(f.engine.currentToken());
        f.breakClear = true;
        f.pendingProofs = 1;
        f.ticks(150);
        assertNull(f.engine.currentToken());
        assertEquals(0, f.discarded);
        f.pendingProofs = 0;
        f.tick();
        assertEquals("two", f.sequence.state().activeTask());
    }

    @Test
    void inputOrControlReadinessLossRevokesActiveTaskWithoutResume() {
        for (boolean controls : List.of(false, true)) {
            var f = new Fixture();
            f.prepare();
            f.tick();
            f.inputReady = controls;
            f.controlReady = !controls;
            f.tick();
            assertNull(f.engine.currentToken());
            assertEquals("CONTROL_UNAVAILABLE", f.sequence.history().getFirst().reason());
            f.inputReady = f.controlReady = true;
            f.ticks(50);
            assertEquals(List.of("arm:one", "drain", "release"), f.events);
        }
    }

    @Test
    void humanGuardAndRespawnKeepTheQueueCancelledAfterRelease() {
        for (String interruption : List.of("HUMAN", "GUARD", "RESPAWN")) {
            var f = new Fixture();
            f.prepare();
            f.tick();
            switch (interruption) {
                case "HUMAN" -> f.control.onHumanInput(true, false);
                case "GUARD" -> f.control.acquireSurvivalGuard("test");
                case "RESPAWN" -> f.engine.revokeExternalForRespawn();
                default -> fail(interruption);
            }
            f.sequence.observe();
            assertEquals(0, f.sequence.state().queued());
            assertEquals(switch (interruption) {
                case "HUMAN" -> TaskOutcome.CANCELLED_BY_HUMAN;
                case "GUARD" -> TaskOutcome.CANCELLED_BY_GUARD;
                default -> TaskOutcome.CANCELLED_BY_RESPAWN;
            }, f.sequence.history().getFirst().outcome());
            if (interruption.equals("GUARD")) f.control.releaseSurvivalGuard("test");
            else f.control.humanRelease("F9");
            f.ticks(50);
            assertEquals(List.of("arm:one", "drain", "release"), f.events);
        }
    }

    @Test
    void humanOverrideAlsoAppliesBetweenTokens() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        f.pickup(0, 16, UUID.randomUUID());
        f.complete = true;
        f.tick();
        assertNull(f.engine.currentToken());
        assertEquals(ControlManager.TransitionKind.HUMAN_OVERRIDE, f.control.onHumanInput(true, false).kind());
        f.tick();
        assertEquals(0, f.sequence.state().queued());
        assertEquals(ControlManager.Authority.HUMAN, f.control.owner());
    }

    @Test
    void repeatedReceiptCannotIncrementSessionTotalAndFailsClosed() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        var entity = UUID.randomUUID();
        f.pickup(0, 8, entity);
        f.pickup(8, 16, entity);
        assertEquals(16, f.sequence.state().sessionConfirmedTotal());
        f.pickup(0, 8, entity);
        assertEquals(16, f.sequence.state().sessionConfirmedTotal());
        assertFalse(f.sequence.state().accountingAvailable());
        f.tick();
        assertNull(f.engine.currentToken());
        assertEquals(0, f.sequence.state().queued());
        f.credit.observeSession("other");
        assertEquals(0, f.credit.total());
        assertTrue(f.credit.available());
    }

    @Test
    void duplicateAtTerminalDrainDowngradesTheTaskAndRevokesTheSequence() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        var entity = UUID.randomUUID();
        f.pickup(0, 16, entity);
        f.onDrain = () -> f.pickup(0, 16, entity);
        f.complete = true;
        f.tick();
        assertEquals(TaskOutcome.COMPLETED_UNCONFIRMED, f.sequence.history().getFirst().outcome());
        assertEquals("SESSION_PROOF_UNAVAILABLE", f.sequence.history().getFirst().reason());
        assertEquals(0, f.sequence.state().queued());
    }

    @Test
    void gameCompletionWithoutProvenanceCannotSucceedOrAdvanceQueue() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        f.complete = true;
        f.tick();
        assertEquals(TaskOutcome.COMPLETED_UNCONFIRMED, f.sequence.history().getFirst().outcome());
        assertEquals(0, f.sequence.state().queued());
    }

    @Test
    void physicalInputPreventsOpeningEvenWhenMovementSnapshotIsClear() {
        var f = new Fixture();
        f.physicalInput = true;
        assertEquals("REJECTED_HUMAN_INPUT_ACTIVE", f.send(OPEN, f.epoch(), "open", "seq"));
        assertEquals(ControlManager.Authority.NONE, f.control.owner());
    }

    @Test
    void frozenStageBGateRejectsUntrustedInventoryAndFeedsVerifiedCredit() {
        var f = new Fixture();
        f.prepare();
        f.tick();
        var gate = new InventoryProvenanceGate(f.engine, f);
        gate.onTaskAccepted();
        var receipt = new C4SessionCredit.Receipt(UUID.randomUUID(), C4OakMission.OAK, 0, 16);

        f.oakCount = 5; // Raw movement alone is not an exact server/client match.
        var untrusted = gate.onVerifiedMiningPickup(C4OakMission.OAK, 0, 16);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA, untrusted);
        f.credit.record("world", untrusted, List.of(receipt), 16);
        assertEquals(0, f.credit.total());

        f.oakCount = 21;
        var trusted = gate.onVerifiedMiningPickup(C4OakMission.OAK, 5, 16);
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED, trusted);
        f.credit.record("world", trusted, List.of(
                new C4SessionCredit.Receipt(UUID.randomUUID(), C4OakMission.OAK, 5, 21)), 16);
        assertEquals(16, f.credit.total());
    }

    private static final class Fixture implements WorldPort, BaritonePort, C3TaskReceipts, C4OakMission.Game {
        final List<String> events = new ArrayList<>();
        final CoreEngine engine = new CoreEngine(this, this,
                id -> new BlockValidationPort.Block(false, 1), CoreEngine.PLANNING_TIMEOUT, this);
        final ControlManager control = new ControlManager(engine, this);
        final C4SessionCredit credit = new C4SessionCredit();
        final C4OakMission mission = new C4OakMission(engine, this);
        final C4Sequence sequence = new C4Sequence(engine, mission, credit, () -> this.breakClear,
                () -> true, () -> this.physicalInput);
        boolean paused, complete, physicalInput;
        boolean inputReady = true, controlReady = true, breakClear = true;
        int pendingProofs, discarded, oakCount;
        Runnable onDrain = () -> { };

        Fixture() { ticks(CoreEngine.BOOTSTRAP_MIN_TICKS + 1); }

        void prepare() {
            assertEquals("ACCEPTED", send(OPEN, epoch(), "open", "seq"));
            assertEquals("ACCEPTED", send(ENQUEUE, epoch(), "add1", "one"));
            assertEquals("ACCEPTED", send(ENQUEUE, epoch(), "add2", "two"));
            assertEquals("ACCEPTED", send(RUN, epoch(), "run", "seq"));
        }

        String send(C4Sequence.Action action, long epoch, String id, String task) {
            return control.tick(() -> sequence.submit(new C4Sequence.Request(action, "world", epoch, id, task,
                    action == ENQUEUE ? 8 : 0)));
        }
        long epoch() { return engine.statusSnapshot().controlEpoch(); }
        void ticks(int count) { for (int i = 0; i < count; i++) tick(); }
        void tick() {
            control.runLocked(() -> {
                engine.observeWorldTick("world", new CoreEngine.WorldTick(true, paused, inputReady,
                        controlReady, true, true, false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
                sequence.observe();
                sequence.tick();
            });
        }
        void pickup(int before, int after, UUID entity) {
            credit.record("world", InventoryProvenanceGate.Attribution.CREDITED, List.of(new C4SessionCredit.Receipt(entity, "minecraft:oak_log", before, after)),
                    after - before);
        }

        @Override public void startMine(String blockId, int radius) { fail("Must use the existing C4 action"); }
        @Override public void cancelBaritoneRoute() { }
        @Override public Map<String, Integer> inventorySnapshot() { return Map.of(C4OakMission.OAK, oakCount); }
        @Override public int inventoryCount(String itemId) { return C4OakMission.OAK.equals(itemId) ? oakCount : 0; }
        @Override public boolean hasUsablePickaxe() { return true; }
        @Override public boolean isGuardSafetyRestored() { return true; }
        @Override public void stopTaskMovement() { }
        @Override public void pauseTaskMovement() { }
        @Override public void resumeOrReplanTaskMovement() { }
        @Override public void stopAllMovement() { }
        @Override public void performGuardStep() { }
        @Override public void drain(CoreEngine.Token token, long tick, boolean valid) { events.add("drain"); onDrain.run(); }
        @Override public void release(CoreEngine.Token token) {
            assertNull(engine.currentToken());
            assertNotNull(engine.statusSnapshot().lastTaskId());
            events.add("release");
        }
        @Override public int pending(CoreEngine.Token token) { return pendingProofs; }
        @Override public void discard(CoreEngine.Token token) { discarded++; }

        @Override public C4OakMission.Home safeHome() { return new C4OakMission.Home("overworld", 0, 64, 0); }
        @Override public void begin(C4OakMission.Home home, int radius, long tick) {
            events.add("arm:" + engine.statusSnapshot().activeTaskId());
        }
        @Override public void miningAccepted() { }
        @Override public C4OakMission.Step tick(C4OakMission.Phase phase, long tick, int confirmed) {
            return new C4OakMission.Step(complete ? C4OakMission.Phase.SUCCEEDED : phase, "test");
        }
        @Override public void stop() { }
    }
}
