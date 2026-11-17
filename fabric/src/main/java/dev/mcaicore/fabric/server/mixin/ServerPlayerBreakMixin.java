package dev.mcaicore.fabric.server.mixin;

import dev.mcaicore.fabric.server.IntegratedServerProvenance;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerBreakMixin {
    @Shadow @Final protected ServerPlayer player;

    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void mcaicore$before(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (player == null || player.level().isClientSide()) return;
        IntegratedServerProvenance.beginBreak(player,pos);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void mcaicore$after(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (player == null || player.level().isClientSide()) return;
        IntegratedServerProvenance.finishBreak(player,cir.getReturnValue());
    }
}
