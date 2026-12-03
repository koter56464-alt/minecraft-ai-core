package dev.mcaicore.fabric;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.mcaicore.CoreEngine;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;

final class GameplayTestSupport {
    private GameplayTestSupport() {}

    static MinecraftAiCoreClient core() {
        return FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream()
                .filter(MinecraftAiCoreClient.class::isInstance).map(MinecraftAiCoreClient.class::cast)
                .findFirst().orElseThrow();
    }

    static BlockPos ready(ClientGameTestContext context, TestSingleplayerContext world, MinecraftAiCoreClient core) {
        world.getConnection().waitForChunksDownload();
        context.waitFor(c -> c.player != null && c.level != null && c.player.onGround()
                && core.taskSnapshot() != null && core.taskSnapshot().inputReady()
                && core.taskSnapshot().activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS, 160);
        return context.computeOnClient(c -> c.player.blockPosition());
    }

    static void command(ClientGameTestContext context, String command) {
        context.runOnClient(c -> {
            var dispatcher = ClientCommands.getActiveDispatcher();
            if (dispatcher == null) throw new AssertionError("Client command dispatcher unavailable");
            try {
                int result = dispatcher.execute(command,
                        (FabricClientCommandSource) c.getConnection().getSuggestionsProvider());
                if (result != 1) throw new AssertionError("Client command did not queue");
            } catch (CommandSyntaxException ex) {
                throw new AssertionError("Client command failed", ex);
            }
        });
    }
}
