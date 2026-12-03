package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.TaskOutcome;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class PickupHandoffGameTest implements FabricClientGameTest {
    private record Observation(String kind, BlockPos block, String task) {}
    private static volatile ConcurrentLinkedQueue<Observation> recording;

    static {
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            var trace = recording;
            if (trace != null) trace.add(new Observation(level.isClientSide() ? "client-start" : "server-start",
                    pos.immutable(), level.isClientSide() ? GameplayTestSupport.core().taskSnapshot().activeTaskId() : null));
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            var trace = recording;
            if (trace != null) trace.add(new Observation("server-break", pos.immutable(), null));
        });
    }

    @Override public void runTest(ClientGameTestContext context) {
        var core = GameplayTestSupport.core();
        var trace = new ConcurrentLinkedQueue<Observation>();
        try (var world = context.worldBuilder().create()) {
            var home = GameplayTestSupport.ready(context, world, core);
            var first = home.east();
            var second = home.below();
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:wooden_pickaxe");
            world.getServer().runOnServer(s -> {
                s.overworld().setBlockAndUpdate(first, Blocks.STONE.defaultBlockState());
                s.overworld().setBlockAndUpdate(second, Blocks.COBBLESTONE.defaultBlockState());
            });
            context.waitFor(c -> c.player.getMainHandItem().is(Items.WOODEN_PICKAXE)
                    && c.level.getBlockState(first).is(Blocks.STONE) && c.level.getBlockState(second).is(Blocks.COBBLESTONE), 100);
            int before = context.computeOnClient(c -> c.player.getInventory().countItem(Items.COBBLESTONE));
            recording = trace;
            context.getInput().pressKey(InputConstants.KEY_F6);
            context.waitFor(c -> core.taskSnapshot().activeTaskId() != null && c.level.getBlockState(first).is(Blocks.STONE)
                    && trace.contains(new Observation("client-start", first, core.taskSnapshot().activeTaskId()))
                    && trace.stream().anyMatch(o -> o.kind.equals("server-start") && o.block.equals(first)), 180);
            String a = context.computeOnClient(c -> core.taskSnapshot().activeTaskId());
            stopAndSettle(context, core, a);
            GameplayTestSupport.command(context, "mcaicore start minecraft:cobblestone 1 --task pickup-b");
            context.waitFor(c -> "pickup-b".equals(core.taskSnapshot().activeTaskId()), 80);
            context.waitFor(c -> "pickup-b".equals(core.taskSnapshot().lastTaskId()), 600);
            var result = context.computeOnClient(c -> core.taskSnapshot());
            var breaks = trace.stream().filter(o -> o.kind.equals("server-break")).map(Observation::block).toList();
            var count = context.computeOnClient(c -> c.player.getInventory().countItem(Items.COBBLESTONE));
            if (!trace.contains(new Observation("client-start", first, a))
                    || !trace.contains(new Observation("client-start", second, "pickup-b"))
                    || !trace.contains(new Observation("server-start", second, null))
                    || !breaks.equals(List.of(second)) || !world.getServer().computeOnServer(s ->
                    s.overworld().getBlockState(first).is(Blocks.STONE) && s.overworld().getBlockState(second).isAir())
                    || result.lastTaskOutcome() != TaskOutcome.COMPLETED_CONFIRMED || result.lastTaskConfirmedDelta() != 1
                    || count != before + 1) {
                throw new AssertionError("Unexpected pickup handoff: " + result + ", inventory=" + count + ", events=" + trace);
            }
            LoggerFactory.getLogger(PickupHandoffGameTest.class).info("C3 pickup handoff passed A={} delta=0 B=pickup-b delta=1 events={}", a, trace);
        } finally {
            recording = null;
        }
        taggedDropSurvivesHandoff(context, core);
    }

    private static void stopAndSettle(ClientGameTestContext context, MinecraftAiCoreClient core, String task) {
        context.getInput().pressKey(InputConstants.KEY_F8);
        context.waitFor(c -> task.equals(core.taskSnapshot().lastTaskId()), 40);
        var stopped = context.computeOnClient(c -> core.taskSnapshot());
        if (stopped.lastTaskOutcome() != TaskOutcome.CANCELLED_BY_HUMAN
                || stopped.lastTaskConfirmedDelta() != 0 || stopped.owner() != ControlOwner.HUMAN) {
            throw new AssertionError("Unexpected stopped task: " + stopped);
        }
        context.getInput().pressKey(InputConstants.KEY_F9);
        context.waitFor(c -> core.taskSnapshot().owner() == ControlOwner.NONE
                && core.taskSnapshot().activeWorldTick() >= stopped.activeWorldTick() + CoreEngine.SETTLE_TICKS, 100);
    }

    private static void taggedDropSurvivesHandoff(ClientGameTestContext context, MinecraftAiCoreClient core) {
        try (var world = context.worldBuilder().create()) {
            var home = GameplayTestSupport.ready(context, world, core);
            var first = home.below();
            var distant = home.east(20);
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_pickaxe");
            world.getServer().runOnServer(s -> {
                s.overworld().setBlockAndUpdate(first, Blocks.STONE.defaultBlockState());
                s.overworld().setBlockAndUpdate(distant, Blocks.COBBLESTONE.defaultBlockState());
            });
            context.waitFor(c -> c.player.getMainHandItem().is(Items.DIAMOND_PICKAXE)
                    && c.level.getBlockState(first).is(Blocks.STONE), 100);
            int before = context.computeOnClient(c -> c.player.getInventory().countItem(Items.COBBLESTONE));
            context.getInput().pressKey(InputConstants.KEY_F6);
            context.waitFor(c -> core.taskSnapshot().activeTaskId() != null, 40);
            String a = context.computeOnClient(c -> core.taskSnapshot().activeTaskId());
            var area = new AABB(first).inflate(2);
            world.getServer().waitFor(s -> !s.overworld().getEntitiesOfClass(ItemEntity.class, area,
                    drop -> drop.getItem().is(Items.COBBLESTONE)).isEmpty(), 160);
            var entity = world.getServer().computeOnServer(s -> {
                var drops = s.overworld().getEntitiesOfClass(ItemEntity.class, area, d -> d.getItem().is(Items.COBBLESTONE));
                if (drops.size() != 1) throw new AssertionError("Expected one real cobblestone drop");
                var drop = drops.getFirst();
                // Control only when vanilla playerTouch can succeed. Preserve the actual break, loot and identity.
                drop.setPickUpDelay(200);
                return drop.getUUID();
            });
            stopAndSettle(context, core, a);
            GameplayTestSupport.command(context, "mcaicore start minecraft:cobblestone 1 --radius 32 --task tagged-b");
            context.waitFor(c -> "tagged-b".equals(core.taskSnapshot().activeTaskId()), 40);
            world.getServer().runOnServer(s -> {
                var item = s.overworld().getEntity(entity);
                if (!(item instanceof ItemEntity drop) || !drop.getItem().is(Items.COBBLESTONE)) {
                    throw new AssertionError("Original drop disappeared before the second task armed: " + entity);
                }
                drop.setNoPickUpDelay();
            });
            context.waitFor(c -> c.player.getInventory().countItem(Items.COBBLESTONE) == before + 1, 60);
            var b = context.computeOnClient(c -> core.taskSnapshot());
            if (!"tagged-b".equals(b.activeTaskId()) || b.minedCount() != 0
                    || !world.getServer().computeOnServer(s -> s.overworld().getEntity(entity) == null
                            && s.overworld().getBlockState(distant).is(Blocks.COBBLESTONE))) {
                throw new AssertionError("Old pickup contaminated second task: " + b);
            }
            context.getInput().pressKey(InputConstants.KEY_F8);
            context.waitFor(c -> "tagged-b".equals(core.taskSnapshot().lastTaskId()), 40);
            if (context.computeOnClient(c -> core.taskSnapshot().lastTaskConfirmedDelta()) != 0) {
                throw new AssertionError("Old pickup gained credit during terminal drain");
            }
            LoggerFactory.getLogger(PickupHandoffGameTest.class).info(
                    "Tagged pickup handoff passed A={} entity={} B=tagged-b inventoryDelta=1 confirmedDelta=0", a, entity);
        }
    }
}
