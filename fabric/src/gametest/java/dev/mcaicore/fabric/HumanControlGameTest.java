package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mcaicore.ControlManager.HumanHold;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import dev.mcaicore.TaskOutcome;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.Registries;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.LoggerFactory;

/** Exercises vanilla input handlers and the real control state in a disposable integrated world. */
public final class HumanControlGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream()
                .filter(MinecraftAiCoreClient.class::isInstance).map(MinecraftAiCoreClient.class::cast)
                .findFirst().orElseThrow();
        var input = context.getInput();
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksDownload();
            world.getServer().runCommand("gamemode creative @a");
            world.getServer().runCommand("execute at @p run setblock ~3 ~ ~ minecraft:stone");
            verifyAttackTakeover(context, world, core, () -> {
                input.holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
                input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
            });
            context.runOnClient(client -> {
                client.options.keyAttack.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F17));
                KeyMapping.resetMapping();
            });
            context.waitTicks(CoreEngine.SETTLE_TICKS);
            verifyAttackTakeover(context, world, core, () -> input.pressKey(InputConstants.KEY_F17));

            context.runOnClient(client -> {
                client.options.keyUse.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F16));
                KeyMapping.get("key.mcaicore.emergency_stop")
                        .setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F15));
                KeyMapping.resetMapping();
            });
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("item replace entity @p weapon.offhand with minecraft:shield");
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst().setHealth(4));
            context.waitFor(client -> core.taskSnapshot().owner() == ControlOwner.GUARD
                    && client.player.getOffhandItem().is(Items.SHIELD), 100);
            input.holdKey(InputConstants.KEY_F16);
            expect(context, core, ControlOwner.HUMAN, HumanHold.CANCELLED);
            context.waitTick();
            world.getConnection().waitForServerboundPackets();
            world.getServer().waitFor(server -> server.getPlayerList().getPlayers().getFirst()
                    .getUseItem().is(Items.SHIELD), 20);
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst().setHealth(20));
            world.getConnection().waitForClientboundPackets();

            input.holdKey(InputConstants.KEY_F8);
            long stoppedEpoch = expect(context, core, ControlOwner.HUMAN, HumanHold.EMERGENCY_STOP).controlEpoch();
            context.waitTick();
            world.getConnection().waitForServerboundPackets();
            if (!world.getServer().computeOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .getUseItem().is(Items.SHIELD))) throw new AssertionError("F8 interrupted the player's shield");
            world.getServer().waitFor(server -> server.getPlayerList().getPlayers().getFirst().isBlocking(), 20);
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var blocked = Stats.CUSTOM.get(Stats.DAMAGE_BLOCKED_BY_SHIELD);
                int before = player.getStats().getValue(blocked);
                float health = player.getHealth();
                var type = server.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.MOB_ATTACK);
                var inFront = player.position().add(player.getLookAngle().scale(2));
                player.hurtServer(server.overworld(), new DamageSource(type, inFront), 2.0F);
                if (player.getStats().getValue(blocked) <= before || player.getHealth() != health) {
                    throw new AssertionError("Server did not credit the shield with blocking the hit across F8");
                }
            });
            input.releaseKey(InputConstants.KEY_F16);
            input.holdKey(InputConstants.KEY_F9);
            context.waitTick();
            input.releaseKey(InputConstants.KEY_F8);
            context.runOnClient(client -> client.keyboardHandler.keyPress(client.getWindow().handle(),
                    InputConstants.REPEAT, new KeyEvent(InputConstants.KEY_F9, 0, 0)));
            context.waitTick();
            var held = expect(context, core, ControlOwner.HUMAN, HumanHold.EMERGENCY_STOP);
            if (held.controlEpoch() != stoppedEpoch) throw new AssertionError("Stop epoch changed: " + held);
            input.releaseKey(InputConstants.KEY_F9);
            input.pressKey(InputConstants.KEY_F9);
            context.waitTick();
            var released = expect(context, core, ControlOwner.NONE, HumanHold.NONE);
            if (released.activeTaskId() != null || released.controlEpoch() != stoppedEpoch + 1) {
                throw new AssertionError("Unexpected F9 release: " + released);
            }
        } finally {
            context.restoreDefaultGameOptions();
        }
        LoggerFactory.getLogger(HumanControlGameTest.class).info("Human control gameplay assertions passed");
    }

    private static void verifyAttackTakeover(ClientGameTestContext context, TestSingleplayerContext world,
                                             MinecraftAiCoreClient core, Runnable pressAttack) {
        var input = context.getInput();
        var marker = context.computeOnClient(client -> client.player.blockPosition().offset(0, 1, 2));
        world.getServer().runOnServer(server ->
                server.overworld().setBlockAndUpdate(marker, Blocks.GLASS.defaultBlockState()));
        input.lookAt(marker);
        context.waitFor(client -> {
            var state = core.taskSnapshot();
            return state != null && state.inputReady() && state.activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS
                    && client.level.getBlockState(marker).is(Blocks.GLASS)
                    && client.hitResult instanceof BlockHitResult hit && marker.equals(hit.getBlockPos());
        }, 200);

        input.pressKey(InputConstants.KEY_F6);
        context.waitTick();
        var mining = expect(context, core, ControlOwner.AGENT, HumanHold.NONE);
        pressAttack.run();
        var cancelled = expect(context, core, ControlOwner.HUMAN, HumanHold.CANCELLED);
        if (mining.activeTaskId() == null || !mining.activeTaskId().equals(cancelled.lastTaskId())
                || cancelled.lastTaskOutcome() != TaskOutcome.CANCELLED_BY_HUMAN
                || cancelled.lastTaskConfirmedDelta() != 0) {
            throw new AssertionError("C3 attack takeover: " + cancelled);
        }
        context.waitTick();
        world.getConnection().waitForServerboundPackets();
        if (!world.getServer().computeOnServer(server -> server.overworld().getBlockState(marker).isAir())) {
            throw new AssertionError("The player's attack did not break the glass marker");
        }
        input.pressKey(InputConstants.KEY_F9);
        context.waitTick();
        expect(context, core, ControlOwner.NONE, HumanHold.NONE);
    }

    private static StatusSnapshot expect(ClientGameTestContext context, MinecraftAiCoreClient core,
                                         ControlOwner owner, HumanHold hold) {
        var state = context.computeOnClient(client -> core.taskSnapshot());
        if (state.owner() != owner || state.hold() != hold) {
            throw new AssertionError("Expected " + owner + "/" + hold + ", observed " + state);
        }
        return state;
    }
}
