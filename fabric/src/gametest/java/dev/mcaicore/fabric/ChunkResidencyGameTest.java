package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.TaskOutcome;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.LoggerFactory;

/** Covers the 26.3 client cache boundary used by HOME validation and by an active C3 task. */
public final class ChunkResidencyGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream()
                .filter(MinecraftAiCoreClient.class::isInstance).map(MinecraftAiCoreClient.class::cast)
                .findFirst().orElseThrow();
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksDownload();
            world.getServer().runCommand("gamemode creative @a");
            context.waitFor(c -> c.player != null && c.player.onGround() && core.taskSnapshot() != null
                    && core.taskSnapshot().inputReady() && core.taskSnapshot().activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS, 160);
            context.runOnClient(c -> {
                var port = new FabricWorldPort(c, null, null);
                var here = c.player.blockPosition();
                var absent = here.offset(2048, 0, 0);
                String loaded = port.validateHomeGround(here, true);
                String missing = port.validateHomeGround(absent, true);
                if (loaded != null || !"HOME_CHUNK_UNLOADED".equals(missing)) {
                    throw new AssertionError("HOME ground validation: loaded=" + loaded + ", absent=" + missing);
                }
            });
            var target = context.computeOnClient(c -> c.player.blockPosition().offset(5, 0, 0));
            world.getServer().runOnServer(s -> s.overworld().setBlockAndUpdate(target, Blocks.STONE.defaultBlockState()));
            context.waitFor(c -> c.level.getBlockState(target).is(Blocks.STONE), 60);
            context.getInput().pressKey(InputConstants.KEY_F6);
            context.waitFor(c -> core.taskSnapshot().owner() == ControlOwner.AGENT
                    && core.taskSnapshot().activeTaskId() != null, 40);
            var task = context.computeOnClient(c -> core.taskSnapshot().activeTaskId());
            var chunk = context.computeOnClient(c -> c.player.chunkPosition());
            world.getServer().runOnServer(s -> s.getPlayerList().getPlayers().getFirst().connection
                    .send(new ClientboundForgetLevelChunkPacket(chunk)));
            context.waitFor(c -> !c.level.getChunkSource().hasChunk(chunk.x(), chunk.z())
                    && task.equals(core.taskSnapshot().lastTaskId()), 40);
            var state = context.computeOnClient(c -> core.taskSnapshot());
            if (state.lastTaskOutcome() != TaskOutcome.CHUNK_UNLOADED || state.lastTaskConfirmedDelta() != 0
                    || state.activeTaskId() != null || state.baritone().issued() || state.baritone().pathing()) {
                throw new AssertionError("C3 did not release its route on chunk loss: " + state);
            }
        }
        LoggerFactory.getLogger(ChunkResidencyGameTest.class).info("HOME and C3 chunk residency assertions passed");
    }
}
