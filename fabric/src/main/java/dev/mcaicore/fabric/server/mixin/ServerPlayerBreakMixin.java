package dev.mcaicore.fabric.server.mixin;

import dev.mcaicore.fabric.server.IntegratedServerProvenance;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerBreakMixin {
    @Shadow @Final protected ServerPlayer player;

    @WrapMethod(method = "destroyBlock", require = 1)
    private boolean mcaicore$destroy(BlockPos pos, Operation<Boolean> original) {
        return IntegratedServerProvenance.duringBreak(player, pos, () -> original.call(pos));
    }
}
