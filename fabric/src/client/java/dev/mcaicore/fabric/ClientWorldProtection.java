package dev.mcaicore.fabric;

import dev.mcaicore.autonomy.ProtectionPolicy;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/**
 * Pure client-side, Paper-compatible village and player-built structure protection analyzer.
 *
 * <p>Uses fast loaded-chunk {@link LevelChunk#getBlockEntities()} scanning, client-visible
 * villager/golem/decor entity queries, and local man-made block cluster scoring — never calling
 * privileged server APIs or loading chunks.
 */
final class ClientWorldProtection {
    private static final int STORAGE_PROTECT_RADIUS_SQ = 6 * 6;
    private static final int UTILITY_PROTECT_RADIUS_SQ = 8 * 8;
    private static final int VILLAGE_ENTITY_RADIUS = 12;
    private static final int DECOR_ENTITY_RADIUS = 8;

    private final Minecraft client;
    private final WorldKnowledgeStore knowledge;

    ClientWorldProtection(Minecraft client, WorldKnowledgeStore knowledge) {
        this.client = Objects.requireNonNull(client, "client");
        this.knowledge = knowledge;
    }

    /** Travel-cell protection (always vetoes portals; never blocks walking through safe open ground). */
    boolean isProtectedForTravel(BlockPos feetPos) {
        if (client.level == null || feetPos == null) return false;
        return isPortalBlock(client.level.getBlockState(feetPos))
                || isPortalBlock(client.level.getBlockState(feetPos.above()));
    }

    /** Full protection verdict for harvesting/breaking or modifying blocks at {@code target}. */
    ProtectionPolicy.Verdict inspectHarvestTarget(BlockPos target, boolean structureProtectionEnabled) {
        if (client.level == null || target == null) return ProtectionPolicy.Verdict.SAFE;
        boolean portal = isPortalBlock(client.level.getBlockState(target))
                || isPortalBlock(client.level.getBlockState(target.above()));
        if (portal) {
            return new ProtectionPolicy.Verdict(true, "PORTAL_CELL", 100.0);
        }
        if (!structureProtectionEnabled) {
            return ProtectionPolicy.Verdict.SAFE;
        }

        String dim = client.level.dimension().identifier().toString();
        boolean inUserZone = knowledge != null && knowledge.isInsideProtectedZone(dim, target);

        int storageBe = 0;
        int utilityBe = 0;
        int centerChunkX = SectionPos.blockToSectionCoord(target.getX());
        int centerChunkZ = SectionPos.blockToSectionCoord(target.getZ());
        for (int cx = centerChunkX - 1; cx <= centerChunkX + 1; cx++) {
            for (int cz = centerChunkZ - 1; cz <= centerChunkZ + 1; cz++) {
                LevelChunk chunk = client.level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos bePos = entry.getKey();
                    double distSq = bePos.distSqr(target);
                    if (distSq > UTILITY_PROTECT_RADIUS_SQ) continue;
                    BlockEntity be = entry.getValue();
                    if (isStorageBlockEntity(be)) {
                        if (distSq <= STORAGE_PROTECT_RADIUS_SQ) storageBe++;
                        if (knowledge != null) knowledge.rememberStorage(dim, bePos);
                    } else if (isUtilityBlockEntity(be)) {
                        utilityBe++;
                        if (knowledge != null && be instanceof AbstractFurnaceBlockEntity) {
                            knowledge.rememberFurnace(dim, bePos);
                        }
                    }
                }
            }
        }

        AABB villageBox = new AABB(
                target.getX() - VILLAGE_ENTITY_RADIUS, target.getY() - 6, target.getZ() - VILLAGE_ENTITY_RADIUS,
                target.getX() + VILLAGE_ENTITY_RADIUS + 1, target.getY() + 6, target.getZ() + VILLAGE_ENTITY_RADIUS + 1);
        int villagersOrGolems = client.level.getEntitiesOfClass(Entity.class, villageBox,
                e -> e.isAlive() && (e instanceof AbstractVillager || e instanceof IronGolem)).size();

        AABB decorBox = new AABB(
                target.getX() - DECOR_ENTITY_RADIUS, target.getY() - 4, target.getZ() - DECOR_ENTITY_RADIUS,
                target.getX() + DECOR_ENTITY_RADIUS + 1, target.getY() + 4, target.getZ() + DECOR_ENTITY_RADIUS + 1);
        int decorEntities = client.level.getEntitiesOfClass(Entity.class, decorBox,
                e -> e.isAlive() && (e instanceof ArmorStand || e instanceof ItemFrame
                        || e instanceof Painting || (e instanceof TamableAnimal pet && pet.isTame()))).size();

        boolean beehiveAdjacent = false;
        int doorsOrGlass = 0;
        int craftedBlocks = 0;
        int lightFixtures = 0;

        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos probe = target.offset(dx, dy, dz);
                    if (!isChunkLoaded(probe)) continue;
                    BlockState state = client.level.getBlockState(probe);
                    if (state.isAir()) continue;
                    if (state.is(BlockTags.BEEHIVES) && Math.abs(dx) <= 2 && Math.abs(dy) <= 2 && Math.abs(dz) <= 2) {
                        beehiveAdjacent = true;
                    }
                    if (state.is(BlockTags.BEDS)) {
                        utilityBe++;
                    }
                    if (state.is(Blocks.CRAFTING_TABLE)) {
                        if (knowledge != null) knowledge.rememberCraftingTable(dim, probe);
                        // Don't treat a lone player-placed crafting table as a village, count as crafted feature.
                        craftedBlocks++;
                    } else if (isDoorOrGlass(state)) {
                        doorsOrGlass++;
                    } else if (isLightFixture(state)) {
                        lightFixtures++;
                    } else if (isCraftedStructuralBlock(state)) {
                        craftedBlocks++;
                    }
                }
            }
        }

        return ProtectionPolicy.evaluate(new ProtectionPolicy.Observation(
                false,
                inUserZone,
                beehiveAdjacent,
                villagersOrGolems,
                storageBe,
                utilityBe,
                decorEntities,
                doorsOrGlass,
                craftedBlocks,
                lightFixtures));
    }

    private boolean isChunkLoaded(BlockPos pos) {
        return client.level != null && client.level.getChunkSource().hasChunk(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    static boolean isPortalBlock(BlockState state) {
        return state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY);
    }

    private static boolean isStorageBlockEntity(BlockEntity be) {
        return be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity
                || be instanceof ShulkerBoxBlockEntity || be instanceof HopperBlockEntity;
    }

    private static boolean isUtilityBlockEntity(BlockEntity be) {
        return be instanceof AbstractFurnaceBlockEntity
                || be instanceof BellBlockEntity
                || be instanceof LecternBlockEntity
                || be instanceof BrewingStandBlockEntity
                || be instanceof EnchantingTableBlockEntity
                || be instanceof BeaconBlockEntity
                || be instanceof SignBlockEntity
                || be instanceof BannerBlockEntity
                || be instanceof JukeboxBlockEntity
                || be instanceof CampfireBlockEntity
                || be instanceof SpawnerBlockEntity;
    }

    private static boolean isDoorOrGlass(BlockState state) {
        return state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
                || state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE)
                || BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().endsWith("glass_pane");
    }

    private static boolean isLightFixture(BlockState state) {
        return state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH)
                || state.is(Blocks.SOUL_TORCH) || state.is(Blocks.SOUL_WALL_TORCH)
                || state.is(Blocks.LANTERN) || state.is(Blocks.SOUL_LANTERN)
                || state.is(Blocks.GLOWSTONE) || state.is(Blocks.SEA_LANTERN)
                || state.is(Blocks.REDSTONE_LAMP);
    }

    private static boolean isCraftedStructuralBlock(BlockState state) {
        return state.is(BlockTags.PLANKS) || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOODEN_SLABS) || state.is(BlockTags.FENCES)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WOOL_CARPETS)
                || state.is(Blocks.BRICKS) || state.is(Blocks.STONE_BRICKS)
                || state.is(Blocks.CHISELED_STONE_BRICKS) || state.is(Blocks.COBBLESTONE_WALL)
                || state.is(Blocks.BOOKSHELF) || state.is(Blocks.LADDER);
    }
}
