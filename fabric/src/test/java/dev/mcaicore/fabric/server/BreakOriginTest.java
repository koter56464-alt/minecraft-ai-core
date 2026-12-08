package dev.mcaicore.fabric.server;

import dev.mcaicore.CoreEngine.Token;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BreakOriginTest {
    @Test void delayedPacketCannotBorrowTheNewlyArmedTask() {
        var pos = new BlockPos(2, 65, 1);
        var a = new Token(UUID.randomUUID(), 1);
        var b = new Token(a.taskId(), 2);
        var action = ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        var packet = new ServerboundPlayerActionPacket(action, pos, Direction.UP, 7);
        var pending = new BreakOrigin.Pending();
        pending.send(packet, a);
        var other = new ServerboundPlayerActionPacket(action, pos, Direction.UP, 7);
        assertFalse(BreakOrigin.permits(pos, b));
        ScopedValue.where(BreakOrigin.CURRENT, pending.receive(other)).run(() -> {
            assertFalse(BreakOrigin.permits(pos, b));
            assertTrue(BreakOrigin.permits(pos, a));
            assertFalse(BreakOrigin.permits(pos.above(), a));
        });
        assertNull(pending.receive(other));
    }
}
