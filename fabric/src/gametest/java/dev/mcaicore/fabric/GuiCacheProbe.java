package dev.mcaicore.fabric;

import baritone.api.BaritoneAPI;
import baritone.api.cache.ICachedWorld;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;

public final class GuiCacheProbe implements ClientModInitializer {
    private final BlockPos marker = new BlockPos(5, -59, 5);
    private ICachedWorld cache;
    private Thread serverThread;
    private int phase;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft c) {
        switch (phase) {
            case 0 -> {
                if (c.player == null || c.level == null || c.getSingleplayerServer() == null
                        || !c.level.getChunkSource().hasChunk(0, 0) || !c.player.onGround()) return;
                var server = c.getSingleplayerServer();
                if (!Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve("mcaicore-gui-cache-fixture"))) {
                    throw new IllegalStateException("Select the marked disposable GUI cache fixture world");
                }
                serverThread = server.getRunningThread();
                cache = BaritoneAPI.getProvider().getPrimaryBaritone().getWorldProvider().getCurrentWorld().getCachedWorld();
                server.execute(() -> server.overworld().setBlockAndUpdate(marker, Blocks.BEACON.defaultBlockState()));
                phase++;
            }
            case 1 -> {
                if (!c.level.getBlockState(marker).is(Blocks.BEACON)) return;
                cache.queueForPacking(c.level.getChunkAt(marker));
                phase++;
            }
            case 2 -> {
                if (!cache.getLocationsOf("beacon", 1, 5, 5, 0).contains(marker)) return;
                System.out.println("GUI_CACHE dirty beacon=" + marker);
                if (Boolean.getBoolean("fixture.cache.saveControl")) {
                    cache.save();
                    System.out.println("GUI_CACHE explicit save control");
                }
                c.pauseGame(false);
                phase++;
            }
            case 3 -> {
                if (!(c.gui.screen() instanceof PauseScreen)) return;
                press(c, "menu.returnToMenu");
                phase++;
            }
            case 4 -> {
                if (!(c.gui.screen() instanceof TitleScreen) || c.level != null || serverThread.isAlive()) return;
                press(c, "menu.quit");
                if (c.isRunning()) throw new AssertionError("Title Quit did not stop the client");
                System.out.println("GUI_CACHE Quit stopped client after integrated server termination");
                phase++;
            }
        }
    }

    private static void press(Minecraft c, String key) {
        String label = Component.translatable(key).getString();
        var button = c.gui.screen().children().stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(b -> b.getMessage().getString().equals(label))
                .findFirst().orElseThrow(() -> new AssertionError("Missing " + key + " on " + c.gui.screen()));
        button.onPress(new MouseButtonInfo(0, 0));
    }
}
