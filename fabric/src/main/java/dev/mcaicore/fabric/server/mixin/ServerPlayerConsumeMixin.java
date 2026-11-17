package dev.mcaicore.fabric.server.mixin;

import dev.mcaicore.FabricAdapterPolicy;
import dev.mcaicore.fabric.server.IntegratedServerProvenance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.UseRemainder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * Integrated-server hook on LivingEntity.completeUsingItem() for ServerPlayer.
 * Captures full per-slot server inventory snapshots at HEAD and RETURN.
 */
@Mixin(LivingEntity.class)
public abstract class ServerPlayerConsumeMixin {
    @Unique
    private static final ThreadLocal<ConsumeSpan> mcaicore$consumeSpan = new ThreadLocal<>();

    @Unique
    private record ConsumeSpan(ServerPlayer player, int activeSlot, String consumedItemId,
                               String expectedRemainderId,
                               Map<Integer, FabricAdapterPolicy.SlotStack> beforeSlots) { }

    @Inject(method = "completeUsingItem", at = @At("HEAD"))
    private void mcaicore$beforeCompleteUsingItem(CallbackInfo ci) {
        if (!((Object) this instanceof ServerPlayer player) || player.level().isClientSide()) return;
        ItemStack using = player.getUseItem();
        if (using.isEmpty()) return;
        InteractionHand hand = player.getUsedItemHand();
        int activeSlot = hand == InteractionHand.OFF_HAND ? 40 : player.getInventory().getSelectedSlot();
        String consumedItemId = BuiltInRegistries.ITEM.getKey(using.getItem()).toString();
        UseRemainder useRem = using.get(DataComponents.USE_REMAINDER);
        ItemStackTemplate remTemplate = useRem != null ? useRem.convertInto() : using.getItem().getCraftingRemainder();
        String expectedRemainderId = remTemplate != null
                ? BuiltInRegistries.ITEM.getKey(remTemplate.item().value()).toString()
                : null;
        mcaicore$consumeSpan.set(new ConsumeSpan(
                player, activeSlot, consumedItemId, expectedRemainderId, mcaicore$snapshotSlots(player)));
    }

    @Inject(method = "completeUsingItem", at = @At("RETURN"))
    private void mcaicore$afterCompleteUsingItem(CallbackInfo ci) {
        ConsumeSpan span = mcaicore$consumeSpan.get();
        mcaicore$consumeSpan.remove();
        if (span == null || !((Object) this instanceof ServerPlayer player)
                || player.level().isClientSide() || span.player() != player) return;
        IntegratedServerProvenance.recordConsumptionDeltaSet(
                player, span.activeSlot(), span.consumedItemId(), span.expectedRemainderId(),
                span.beforeSlots(), mcaicore$snapshotSlots(player));
    }

    @Unique
    private static Map<Integer, FabricAdapterPolicy.SlotStack> mcaicore$snapshotSlots(ServerPlayer player) {
        var inv = player.getInventory();
        Map<Integer, FabricAdapterPolicy.SlotStack> snapshot = new HashMap<>();
        for (int s = 0; s < inv.getContainerSize(); s++) {
            ItemStack stack = inv.getItem(s);
            if (!stack.isEmpty()) {
                snapshot.put(s, new FabricAdapterPolicy.SlotStack(
                        BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount()));
            }
        }
        return snapshot;
    }
}
