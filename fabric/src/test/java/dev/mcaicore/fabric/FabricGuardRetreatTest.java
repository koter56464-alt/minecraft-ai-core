package dev.mcaicore.fabric;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class FabricGuardRetreatTest {
    private static final BlockPos PLAYER = new BlockPos(66, 72, 644);

    @Test
    void activeRetreatCannotIssueAnAlreadyReachedGoal() {
        assertNull(FabricWorldPort.selectRetreatAnchor(PLAYER, PLAYER.offset(3, 0, 0),
                PLAYER, true, position -> true));
    }

    @Test
    void activeRetreatCanFallBackToADistantVerifiedAnchor() {
        BlockPos remembered = PLAYER.offset(4, 0, 0);
        assertEquals(remembered, FabricWorldPort.selectRetreatAnchor(PLAYER, PLAYER,
                remembered, true, remembered::equals));
        assertNull(FabricWorldPort.selectRetreatAnchor(PLAYER, PLAYER,
                remembered, true, position -> false));
    }
}
