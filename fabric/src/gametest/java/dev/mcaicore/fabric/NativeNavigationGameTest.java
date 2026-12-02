package dev.mcaicore.fabric;

import baritone.api.BaritoneAPI;
import baritone.api.utils.input.Input;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.mcaicore.ControlManager.HumanHold;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.TaskOutcome;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

public final class NativeNavigationGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream()
                .filter(MinecraftAiCoreClient.class::isInstance).map(MinecraftAiCoreClient.class::cast)
                .findFirst().orElseThrow();
        String previous = System.getProperty(NativeBaritoneNavigator.NATIVE_NAV_PROPERTY);
        System.setProperty(NativeBaritoneNavigator.NATIVE_NAV_PROPERTY, "true");
        try (var world = context.worldBuilder().create()) {
            var origin = ready(context, world, core);
            var tree = origin.offset(13, 0, 0);
            plant(world, tree);
            context.waitFor(c -> c.level.getBlockState(tree).is(Blocks.OAK_LOG), 100);
            var settings = BaritoneAPI.getSettings();
            var baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            boolean originalBreak = settings.allowBreak.value;
            boolean originalPlace = settings.allowPlace.value;
            context.runOnClient(c -> {
                c.options.keyShift.setKey(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_MIDDLE));
                KeyMapping.resetMapping();
            });
            startOak(context);
            context.waitFor(c -> core.taskSnapshot().owner() == ControlOwner.AGENT
                    && baritone.getCustomGoalProcess().isActive() && baritone.getPathingBehavior().isPathing()
                    && c.player.position().distanceToSqr(Vec3.atBottomCenterOf(origin)) >= 1.0, 160);
            var active = context.computeOnClient(c -> core.taskSnapshot());
            if (settings.allowBreak.value || settings.allowPlace.value) throw new AssertionError("Unsafe route settings");
            context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_MIDDLE);
            context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_MIDDLE);
            var stopped = context.computeOnClient(c -> core.taskSnapshot());
            if (stopped.owner() != ControlOwner.HUMAN || stopped.hold() != HumanHold.CANCELLED
                    || stopped.controlEpoch() != active.controlEpoch() + 1
                    || active.activeTaskId() == null || !active.activeTaskId().equals(stopped.lastTaskId())
                    || stopped.lastTaskOutcome() != TaskOutcome.CANCELLED_BY_HUMAN || stopped.lastTaskConfirmedDelta() != 0) {
                throw new AssertionError("Rebound Sneak did not cancel the moving C4 route: " + stopped);
            }
            context.waitTick();
            context.runOnClient(c -> {
                if (core.taskSnapshot().activeTaskId() != null || baritone.getCustomGoalProcess().isActive()
                        || baritone.getPathingBehavior().isPathing() || baritone.getPathingBehavior().getInProgress().isPresent()
                        || settings.allowBreak.value != originalBreak || settings.allowPlace.value != originalPlace) {
                    throw new AssertionError("Native route or scoped settings survived cancellation");
                }
                for (Input input : Input.values()) {
                    if (baritone.getInputOverrideHandler().isInputForcedDown(input)) {
                        throw new AssertionError("Retained Baritone input: " + input);
                    }
                }
            });
        } finally {
            if (previous == null) System.clearProperty(NativeBaritoneNavigator.NATIVE_NAV_PROPERTY);
            else System.setProperty(NativeBaritoneNavigator.NATIVE_NAV_PROPERTY, previous);
            context.restoreDefaultGameOptions();
        }
        LoggerFactory.getLogger(NativeNavigationGameTest.class).info("C4 native navigation takeover assertions passed");
    }

    private static BlockPos ready(ClientGameTestContext context, TestSingleplayerContext world, MinecraftAiCoreClient core) {
        world.getConnection().waitForChunksDownload();
        context.waitFor(c -> c.player != null && c.level != null && c.player.onGround()
                && core.taskSnapshot() != null && core.taskSnapshot().inputReady()
                && core.taskSnapshot().activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS, 160);
        return context.computeOnClient(c -> c.player.blockPosition());
    }

    private static void plant(TestSingleplayerContext world, BlockPos tree) {
        world.getServer().runOnServer(server -> {
            for (int height = 0; height < 3; height++) {
                server.overworld().setBlockAndUpdate(tree.above(height), Blocks.OAK_LOG.defaultBlockState());
            }
            server.overworld().setBlockAndUpdate(tree.above(3), Blocks.OAK_LEAVES.defaultBlockState());
        });
    }

    private static void startOak(ClientGameTestContext context) {
        context.runOnClient(c -> {
            var dispatcher = ClientCommands.getActiveDispatcher();
            if (dispatcher == null) throw new AssertionError("C4 command dispatcher unavailable");
            try {
                int result = dispatcher.execute("mcaicore-c4 oak 16",
                        (FabricClientCommandSource) c.getConnection().getSuggestionsProvider());
                if (result != 1) throw new AssertionError("C4 command did not queue");
            } catch (CommandSyntaxException ex) {
                throw new AssertionError("C4 command failed", ex);
            }
        });
    }
}
