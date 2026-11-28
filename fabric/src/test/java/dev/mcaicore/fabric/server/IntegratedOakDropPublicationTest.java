package dev.mcaicore.fabric.server;

import dev.mcaicore.CoreEngine;
import dev.mcaicore.DropProvenanceLedger;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.AbstractList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class IntegratedOakDropPublicationTest {
    @Test
    void committedBreakChangesAbsentSnapshotToLinkedDropAndDespawnClosesWithoutCredit() {
        var token = new CoreEngine.Token(UUID.randomUUID(), 1);
        var breakId = UUID.randomUUID();
        var entity = UUID.randomUUID();
        var second = UUID.randomUUID();
        var block = new BlockPos(116, 69, 104);
        var oak = "minecraft:oak_log";
        IntegratedServerProvenance.resetSession();
        try {
            IntegratedServerProvenance.setActiveTask(token, UUID.randomUUID());
            assertTrue(IntegratedServerProvenance.latestOakDrop(token).isEmpty());
            var observed = List.of(new IntegratedServerProvenance.Spawn(entity, oak, 1),
                    new IntegratedServerProvenance.Spawn(second, oak, 1));
            var checked = new AbstractList<IntegratedServerProvenance.Spawn>() {
                private int reads;

                @Override public int size() { return observed.size(); }

                @Override public IntegratedServerProvenance.Spawn get(int index) {
                    // The first pass counts loot. On the second pass the first entity is
                    // already linked when the producer asks for the second entity.
                    if (++reads == 4) {
                        assertTrue(Thread.holdsLock(IntegratedServerProvenance.class));
                        assertTrue(IntegratedServerProvenance.latestOakDrop(token).isEmpty());
                    }
                    return observed.get(index);
                }
            };
            IntegratedServerProvenance.commitObservedBreak(
                    new DropProvenanceLedger.BreakRecord(breakId, "minecraft:overworld", oak, "axe", 1),
                    token, block, checked);
            assertEquals(4, checked.reads);
            var link = IntegratedServerProvenance.latestOakDrop(token).orElseThrow();
            assertEquals(breakId, link.breakId());
            assertEquals(block, link.block());
            assertEquals(List.of(entity, second), link.entities());
            assertNull(IntegratedServerProvenance.poll());

            IntegratedServerProvenance.despawned(entity);
            assertEquals(List.of(second), IntegratedServerProvenance.latestOakDrop(token).orElseThrow().entities());
            IntegratedServerProvenance.despawned(second);
            var closed = IntegratedServerProvenance.latestOakDrop(token).orElseThrow();
            assertEquals(breakId, closed.breakId());
            assertTrue(closed.entities().isEmpty());
            assertNull(IntegratedServerProvenance.poll());

            IntegratedServerProvenance.setActiveTask(new CoreEngine.Token(token.taskId(), 2), UUID.randomUUID());
            assertTrue(IntegratedServerProvenance.latestOakDrop(token).isEmpty());
        } finally {
            IntegratedServerProvenance.resetSession();
        }
    }

    @Test
    void activeOakDropsRetainsEarlierUncollectedBreaksAcrossSubsequentBreaks() {
        var token = new CoreEngine.Token(UUID.randomUUID(), 3);
        var break1 = UUID.randomUUID();
        var break2 = UUID.randomUUID();
        var entity1 = UUID.randomUUID();
        var entity2 = UUID.randomUUID();
        var oak = "minecraft:oak_log";
        IntegratedServerProvenance.resetSession();
        try {
            IntegratedServerProvenance.setActiveTask(token, UUID.randomUUID());
            IntegratedServerProvenance.commitObservedBreak(
                    new DropProvenanceLedger.BreakRecord(break1, "minecraft:overworld", oak, "axe", 10),
                    token, new BlockPos(10, 67, 10), List.of(new IntegratedServerProvenance.Spawn(entity1, oak, 1)));
            IntegratedServerProvenance.commitObservedBreak(
                    new DropProvenanceLedger.BreakRecord(break2, "minecraft:overworld", oak, "axe", 20),
                    token, new BlockPos(10, 66, 10), List.of(new IntegratedServerProvenance.Spawn(entity2, oak, 1)));

            // latestOakDrop only sees break2, while activeOakDrops retains both live task-owned drops.
            assertEquals(break2, IntegratedServerProvenance.latestOakDrop(token).orElseThrow().breakId());
            var active = IntegratedServerProvenance.activeOakDrops(token);
            assertEquals(2, active.size());
            assertEquals(break1, active.get(0).breakId());
            assertEquals(break2, active.get(1).breakId());

            // Despawning entity1 removes break1 without crediting any receipt.
            IntegratedServerProvenance.despawned(entity1);
            var afterDespawn = IntegratedServerProvenance.activeOakDrops(token);
            assertEquals(1, afterDespawn.size());
            assertEquals(break2, afterDespawn.getFirst().breakId());
            assertNull(IntegratedServerProvenance.poll());
        } finally {
            IntegratedServerProvenance.resetSession();
        }
    }
}
