package dev.mcaicore.fabric;

import dev.mcaicore.BaritonePort;
import dev.mcaicore.BlockValidationPort;
import dev.mcaicore.ControlManager;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.WorldPort;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class C3DevCommandsTest {
    @Test
    void delayedStartKeepsItsSubmitEpochEvenAfterAnotherTaskCompletes() {
        var f = new Fixture();
        assertEquals(1, f.commands.submit(C3DevCommands.Action.START,
                "minecraft:stone 1 --task deferred --delay 5", null));
        long atSubmit = f.engine.statusSnapshot().controlEpoch();
        f.engine.startExternalTask("world", atSubmit, "start", "other", "minecraft:stone", 1, 8);
        f.engine.finishExternalTask("other", atSubmit + 1, dev.mcaicore.TaskOutcome.STUCK_TIMEOUT, "test");
        f.advance(5);
        assertEquals(1, f.starts);
        assertEquals(atSubmit + 2, f.engine.statusSnapshot().controlEpoch());
    }

    @Test
    void invalidatingThePendingSlotLetsANewExplicitStartBeScheduled() {
        var f = new Fixture();
        assertEquals(1, f.commands.submit(C3DevCommands.Action.START,
                "minecraft:stone 1 --task old --delay 5", null));
        f.control.humanStop("F8");
        f.commands.invalidatePending(f.engine.statusSnapshot().controlEpoch(), "HUMAN_STOP");
        f.control.humanRelease("F9");
        f.advance(5);
        assertEquals(0, f.starts);
        assertEquals(1, f.commands.submit(C3DevCommands.Action.START,
                "minecraft:stone 1 --task fresh --delay 5", null));
        f.advance(5);
        assertEquals(1, f.starts);
        assertEquals("fresh", f.engine.statusSnapshot().activeTaskId());
    }

    @Test
    void case21aDelayedStartQueuedBeforeF8NeverArmsAfterExplicitReset() {
        var f = new Fixture();
        assertEquals(1, f.commands.submit(C3DevCommands.Action.START,
                "minecraft:stone 1 --task before-f8 --delay 40", null));
        long submittedEpoch = f.engine.statusSnapshot().controlEpoch();
        f.advance(1);
        var stopped = f.control.humanStop("LOCAL_F8");
        assertEquals(ControlManager.TransitionKind.HUMAN_STOP, stopped.kind());
        assertEquals(submittedEpoch, stopped.epochBefore());
        assertEquals(submittedEpoch + 1, stopped.epochAfter());
        f.commands.invalidatePending(stopped.epochAfter(), stopped.kind().name());

        var released = f.control.humanRelease("LOCAL_F9");
        assertEquals(submittedEpoch + 2, released.epochAfter());
        assertEquals(1, f.commands.submit(C3DevCommands.Action.START,
                "minecraft:stone 1 --task after-f9 --delay 45", null));
        f.advance(39); // The old command is now due.
        assertEquals(0, f.starts);
        assertNull(f.engine.statusSnapshot().activeTaskId());
        f.advance(6);
        assertEquals(1, f.starts);
        assertEquals("after-f9", f.engine.statusSnapshot().activeTaskId());
    }

    private static final class Fixture implements WorldPort, BaritonePort {
        final CoreEngine engine = new CoreEngine(this, this, id -> new BlockValidationPort.Block(false, 1));
        final ControlManager control = new ControlManager(engine, this);
        final C3DevCommands commands = new C3DevCommands(engine::statusSnapshot, () -> null, NOPLogger.NOP_LOGGER);
        int starts;

        Fixture() { advance(CoreEngine.BOOTSTRAP_MIN_TICKS + 1); }

        void advance(int ticks) {
            for (int i = 0; i < ticks; i++) {
                engine.observeWorldTick("world", new CoreEngine.WorldTick(true, false, true, true, true,
                        true, false, false, StatusSnapshot.BaritoneStatus.INACTIVE));
                commands.tick(engine, () -> { });
            }
        }

        @Override public void startMine(String blockId, int radius) { starts++; }
        @Override public void cancelBaritoneRoute() { }
        @Override public Map<String, Integer> inventorySnapshot() { return Map.of(); }
        @Override public int inventoryCount(String itemId) { return 0; }
        @Override public boolean hasUsablePickaxe() { return true; }
        @Override public boolean isGuardSafetyRestored() { return false; }
        @Override public void stopTaskMovement() { }
        @Override public void pauseTaskMovement() { }
        @Override public void resumeOrReplanTaskMovement() { }
        @Override public void stopAllMovement() { }
        @Override public void performGuardStep() { }
    }
}
