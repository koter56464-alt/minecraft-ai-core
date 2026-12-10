package dev.mcaicore.fabric;

import dev.mcaicore.autonomy.UniversalGoalMission;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.LoggerFactory;

/** Empty inventory at the vanilla spawn, on naturally generated survival terrain. */
public final class NaturalDiamondPickaxeGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = GameplayTestSupport.core();
        try (var world = context.worldBuilder().adjustSettings(settings -> {
            settings.setWorldType(settings.getNormalPresetList().stream()
                    .filter(entry -> entry.preset() != null && entry.preset().is(WorldPresets.NORMAL))
                    .findFirst().orElseThrow());
            settings.setSeed("5567601237584859178");
            settings.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
            settings.setDifficulty(Difficulty.NORMAL);
            settings.setBonusChest(false);
        }).create()) {
            GameplayTestSupport.ready(context, world, core);
            world.getConnection().waitForChunksDownload();
            context.waitFor(c -> c.player.onGround(), 240);
            context.waitTicks(12);
            context.runOnClient(c -> core.guiController().resetDefaults());
            if (!world.getServer().computeOnServer(s ->
                    s.getPlayerList().getPlayers().getFirst().getInventory().isEmpty())) {
                throw new AssertionError("Natural survival must start with an empty inventory");
            }
            GameplayTestSupport.command(context, "mcaicore goal diamond_pickaxe 1 48");
            context.waitFor(c -> core.universalGoal().active()
                    || core.universalGoal().state().phase() == UniversalGoalMission.Phase.FAILED, 100);
            context.waitFor(c -> !core.universalGoal().active(), 14400);
            var state = context.computeOnClient(c -> core.universalGoal().state());
            var home = context.computeOnClient(c -> core.recordedMissionHome());
            if (state.phase() != UniversalGoalMission.Phase.SUCCEEDED
                    || !"GOAL_REACHED_AT_HOME".equals(state.reason())
                    || home == null
                    || !world.getServer().computeOnServer(s -> {
                        var player = s.getPlayerList().getPlayers().getFirst();
                        var inventory = player.getInventory();
                        return home.equals(player.blockPosition()) && player.onGround()
                                && inventory.countItem(Items.IRON_PICKAXE) == 1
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
