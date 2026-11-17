package dev.mcaicore.fabric.server.mixin;

import dev.mcaicore.FabricAdapterPolicy;
import dev.mcaicore.fabric.server.IntegratedServerProvenance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Captures actual item-entity UUID at the server resource-spawn call, not by proximity.
 * require=0 is fail-closed for an unknown 26.3 bytecode shape: no capture -> no credit.
 * The production mixin injection must be checked in latest.log during game tests.
 */
@Mixin(Block.class)
public abstract class BlockResourceMixin {
    @Redirect(
        method = "popResource(Lnet/minecraft/world/level/Level;Ljava/util/function/Supplier;Lnet/minecraft/world/item/ItemStack;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
        require = 1
    )
    private static boolean mcaicore$spawn(Level level, Entity entity) {
        return FabricAdapterPolicy.safeAddFreshEntityWithProvenance(
                level == null || level.isClientSide(),
                () -> level.addFreshEntity(entity),
                () -> IntegratedServerProvenance.onBlockDropSpawn(level, entity));
    }
}
