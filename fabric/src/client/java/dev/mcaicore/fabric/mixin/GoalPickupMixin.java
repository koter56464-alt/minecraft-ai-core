package dev.mcaicore.fabric.mixin;

import dev.mcaicore.fabric.MinecraftAiCoreClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class GoalPickupMixin {
    @Inject(method = "handleTakeItemEntity", at = @At("HEAD"))
    private void mcaicore$observeGoalPickup(ClientboundTakeItemEntityPacket packet, CallbackInfo callback) {
        MinecraftAiCoreClient.observeGoalPickup(packet);
    }
}
