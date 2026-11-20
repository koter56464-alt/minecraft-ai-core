package dev.mcaicore.fabric;

import baritone.api.utils.BlockOptionalMeta;
import dev.mcaicore.BlockValidationPort;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class FabricBlockValidationPort implements BlockValidationPort {
    private final Minecraft client;

    FabricBlockValidationPort(Minecraft client) { this.client = client; }

    static net.minecraft.world.level.block.Block findBlock(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? null : BuiltInRegistries.BLOCK.getOptional(key).orElse(null);
    }

    @Override public Block lookup(String id) {
        var block = findBlock(id);
        if (block == null || client.level == null || client.player == null) return null;
        var state = block.defaultBlockState();
        float hardness = state.getDestroySpeed(client.level, client.player.blockPosition());
        if (state.isAir() || hardness < 0) return new Block(state.isAir(), hardness);

        // MineProcess uses the same vanilla loot candidates. Prefer the block's
        // own item when it is a candidate, otherwise pick by registry ID.
        var drops = new BlockOptionalMeta(block);
        var own = block.asItem();
        if (own != Items.AIR && drops.matches(new ItemStack(own))) {
            return new Block(false, hardness, BuiltInRegistries.ITEM.getKey(own).toString());
        }
        String drop = BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR)
                .filter(item -> drops.matches(new ItemStack(item)))
                .map(item -> BuiltInRegistries.ITEM.getKey(item).toString())
                .min(String::compareTo).orElse(id);
        return new Block(false, hardness, drop);
    }
}
