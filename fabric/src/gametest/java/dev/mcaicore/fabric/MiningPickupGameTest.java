package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.TaskOutcome;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.LoggerFactory;

/** Exercise the full C3 receipt path, including real loot, pickup and client inventory reconciliation. */
public final class MiningPickupGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream()
                .filter(MinecraftAiCoreClient.class::isInstance).map(MinecraftAiCoreClient.class::cast)
                .findFirst().orElseThrow();
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksDownload();
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_pickaxe");
            context.waitFor(c -> c.player.onGround() && c.player.getMainHandItem().is(Items.DIAMOND_PICKAXE)
                    && core.taskSnapshot() != null && core.taskSnapshot().inputReady()
                    && core.taskSnapshot().activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS, 160);
            var stone = context.computeOnClient(c -> c.player.blockPosition().below());
            world.getServer().runOnServer(s -> s.overworld().setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState()));
            context.waitFor(c -> c.level.getBlockState(stone).is(Blocks.STONE), 60);
            int before = context.computeOnClient(c -> c.player.getInventory().countItem(Items.COBBLESTONE));
            context.getInput().pressKey(InputConstants.KEY_F6);
            context.waitFor(c -> core.taskSnapshot().activeTaskId() != null, 40);
            String task = context.computeOnClient(c -> core.taskSnapshot().activeTaskId());
            context.waitFor(c -> task.equals(core.taskSnapshot().lastTaskId()), 600);
            var result = context.computeOnClient(c -> core.taskSnapshot());
            int after = context.computeOnClient(c -> c.player.getInventory().countItem(Items.COBBLESTONE));
            if (result.lastTaskOutcome() != TaskOutcome.COMPLETED_CONFIRMED || result.lastTaskConfirmedDelta() != 1
                    || after != before + 1 || !world.getServer().computeOnServer(s -> s.overworld().getBlockState(stone).isAir())) {
                throw new AssertionError("C3 pickup control: " + result + ", inventory " + before + " -> " + after);
            }
            LoggerFactory.getLogger(MiningPickupGameTest.class).info("C3 pickup control passed task={} block={} delta=1", task, stone);
        }
    }
}
