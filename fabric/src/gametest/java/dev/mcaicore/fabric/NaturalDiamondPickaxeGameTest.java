package dev.mcaicore.fabric;

import dev.mcaicore.autonomy.UniversalGoalMission;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.LoggerFactory;

/** Unmodified world generation. Supplies are limited to what a player can carry into a cave. */
public final class NaturalDiamondPickaxeGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = GameplayTestSupport.core();
        try (var world = context.worldBuilder().adjustSettings(settings -> {
            settings.setWorldType(settings.getNormalPresetList().stream()
                    .filter(entry -> entry.preset() != null && entry.preset().is(WorldPresets.NORMAL))
                    .findFirst().orElseThrow());
            settings.setSeed("5567601237584859178");
            settings.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
            settings.setDifficulty(Difficulty.PEACEFUL);
            settings.setBonusChest(false);
        }).create()) {
            GameplayTestSupport.ready(context, world, core);
            var start = new BlockPos(-286, -8, -180);
            world.getServer().runCommand("tp @p -285.5 -8 -179.5");
            world.getServer().runCommand("item replace entity @p hotbar.0 with minecraft:stone_pickaxe");
            world.getServer().runCommand("item replace entity @p hotbar.1 with minecraft:oak_log 3");
            world.getServer().runCommand("item replace entity @p hotbar.2 with minecraft:cobblestone 8");
            world.getServer().runCommand("item replace entity @p hotbar.3 with minecraft:raw_iron");
            context.waitFor(c -> c.player.blockPosition().equals(start) && c.player.onGround()
                    && c.player.getInventory().countItem(Items.RAW_IRON) == 1 && c.level.getChunkSource().hasChunk(
                    SectionPos.blockToSectionCoord(start.getX()), SectionPos.blockToSectionCoord(start.getZ())), 240);
            world.getConnection().waitForChunksDownload();
            context.waitTicks(12);
            context.runOnClient(c -> core.guiController().resetDefaults());
            GameplayTestSupport.command(context, "mcaicore goal diamond_pickaxe 1 48");
            context.waitFor(c -> core.universalGoal().active()
                    || core.universalGoal().state().phase() == UniversalGoalMission.Phase.FAILED, 100);
            context.waitFor(c -> !core.universalGoal().active(), 4200);
            var state = context.computeOnClient(c -> core.universalGoal().state());
            if (state.phase() != UniversalGoalMission.Phase.SUCCEEDED
                    || !world.getServer().computeOnServer(s -> {
                        var inventory = s.getPlayerList().getPlayers().getFirst().getInventory();
                        return inventory.countItem(Items.IRON_PICKAXE) == 1
                                && inventory.countItem(Items.DIAMOND_PICKAXE) == 1
                                && inventory.countItem(Items.RAW_IRON) == 0;
                    })) {
                throw new AssertionError("Natural survival diamond goal failed " + state);
            }
            LoggerFactory.getLogger(getClass()).info("NATURAL_DIAMOND_PICKAXE_PASSED {}", state);
        } finally {
            context.restoreDefaultGameOptions();
        }
    }
}
