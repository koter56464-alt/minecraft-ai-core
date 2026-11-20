package dev.mcaicore.fabric;

import baritone.api.utils.BlockOptionalMeta;
import dev.mcaicore.BlockValidationPort;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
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

        // Resolve common transformed vanilla drops even when Baritone's loot
        // lookup has no candidates. All C3 observations use this one item ID.
        Item vanillaDrop = switch (BuiltInRegistries.BLOCK.getKey(block).toString()) {
            case "minecraft:stone" -> Items.COBBLESTONE;
            case "minecraft:deepslate" -> Items.COBBLED_DEEPSLATE;
            case "minecraft:coal_ore", "minecraft:deepslate_coal_ore" -> Items.COAL;
            case "minecraft:iron_ore", "minecraft:deepslate_iron_ore" -> Items.RAW_IRON;
            case "minecraft:copper_ore", "minecraft:deepslate_copper_ore" -> Items.RAW_COPPER;
            case "minecraft:gold_ore", "minecraft:deepslate_gold_ore" -> Items.RAW_GOLD;
            case "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore" -> Items.REDSTONE;
            case "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore" -> Items.LAPIS_LAZULI;
            case "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore" -> Items.DIAMOND;
            case "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore" -> Items.EMERALD;
            case "minecraft:nether_gold_ore" -> Items.GOLD_NUGGET;
            case "minecraft:nether_quartz_ore" -> Items.QUARTZ;
            default -> null;
        };
        if (vanillaDrop != null) {
            return new Block(false, hardness, BuiltInRegistries.ITEM.getKey(vanillaDrop).toString());
        }

        // For other blocks keep the existing vanilla loot candidate selection.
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
