package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.fabric.server.IntegratedServerProvenance;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.LoggerFactory;

/** Delay actual outbound mining packets after provenance capture and release them in order. */
public final class DelayedBreakGameTest implements FabricClientGameTest {
    private static Connection connection;
    private static final List<ServerboundPlayerActionPacket> held = new ArrayList<>();

    public static boolean hold(Connection source, ServerboundPlayerActionPacket packet) {
        if (source != connection) return false;
        held.add(packet);
        return true;
    }

    @Override public void runTest(ClientGameTestContext context) {
        var core = GameplayTestSupport.core();
        try (var world = context.worldBuilder().create()) {
            var first = GameplayTestSupport.ready(context, world, core).below();
            var distant = first.east(24).above();
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_pickaxe");
            world.getServer().runOnServer(s -> {
                s.overworld().setBlockAndUpdate(first, Blocks.STONE.defaultBlockState());
                s.overworld().setBlockAndUpdate(distant, Blocks.COBBLESTONE.defaultBlockState());
            });
            context.waitFor(c -> c.player.getMainHandItem().is(Items.DIAMOND_PICKAXE) && c.level.getBlockState(first).is(Blocks.STONE), 60);
            int before = context.computeOnClient(c -> c.player.getInventory().countItem(Items.COBBLESTONE));
            context.runOnClient(c -> connection = c.getConnection().getConnection());
            context.getInput().pressKey(InputConstants.KEY_F6);
            context.waitFor(c -> held.stream().anyMatch(p -> first.equals(p.getPos()) && p.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK), 180);
            var a = context.computeOnClient(c -> IntegratedServerProvenance.armedToken());
            if (a == null || !world.getServer().computeOnServer(s -> s.overworld().getBlockState(first).is(Blocks.STONE))) throw new AssertionError("A's break was not held before delivery");
            context.getInput().pressKey(InputConstants.KEY_F8);
            var stopped = context.computeOnClient(c -> core.taskSnapshot());
            context.getInput().pressKey(InputConstants.KEY_F9);
            context.waitFor(c -> core.taskSnapshot().activeWorldTick() >= stopped.activeWorldTick() + CoreEngine.SETTLE_TICKS, 100);
            GameplayTestSupport.command(context, "mcaicore start minecraft:cobblestone 1 --radius 32 --task delayed-b");
            context.waitFor(c -> "delayed-b".equals(core.taskSnapshot().activeTaskId()) && IntegratedServerProvenance.armedToken() != null, 60);
            context.runOnClient(c -> {
                if (a.equals(IntegratedServerProvenance.armedToken())) throw new AssertionError("Task token did not rotate");
                var transport = connection;
                connection = null;
                held.forEach(transport::send);
                held.clear();
            });
            world.getServer().waitFor(s -> s.overworld().getBlockState(first).isAir(), 80);
            // Keep the controlled pickup in range while B travels toward its distant target.
            world.getServer().runOnServer(s -> {
                var player = s.getPlayerList().getPlayers().getFirst();
                var drops = s.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(first).inflate(3), item -> item.getItem().is(Items.COBBLESTONE));
                if (drops.size() != 1) throw new AssertionError("Expected the old block's single drop");
                var drop = drops.getFirst();
                drop.setPos(player.position());
                drop.setNoPickUpDelay();
                drop.playerTouch(player);
            });
            context.waitFor(c -> c.player.getInventory().countItem(Items.COBBLESTONE) == before + 1, 80);
            context.getInput().pressKey(InputConstants.KEY_F8);
            context.waitFor(c -> "delayed-b".equals(core.taskSnapshot().lastTaskId()), 40);
            if (context.computeOnClient(c -> core.taskSnapshot().lastTaskConfirmedDelta()) != 0 ||
                    !world.getServer().computeOnServer(s -> s.overworld().getBlockState(distant).is(Blocks.COBBLESTONE))) throw new AssertionError("Late break credited to B or B target changed");
            LoggerFactory.getLogger(DelayedBreakGameTest.class).info("Late untagged handoff passed: A broke after B armed, inventory +1, B credit 0");
        } finally {
            context.runOnClient(c -> { connection = null; held.clear(); });
        }
    }
}
