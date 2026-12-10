package dev.mcaicore.fabric;

import dev.mcaicore.ControlOwner;
import dev.mcaicore.autonomy.FoodPolicy;
import dev.mcaicore.autonomy.UniversalGoalMission;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Items;
import org.slf4j.LoggerFactory;

/**
 * Focused live gameplay verification starting with zero food:
 * 1. Idle autonomous food acquisition (hunts/harvests, eats to restore hunger, and replenishes inventory reserve).
 * 2. Mission-independent preemption & resumption (suspends an active UniversalGoalMission to replenish food, then completes the mission).
 */
public final class FoodAcquisitionGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        var log = LoggerFactory.getLogger(getClass());
        var core = GameplayTestSupport.core();
        try (var world = context.worldBuilder().adjustSettings(settings ->
                settings.setDifficulty(Difficulty.NORMAL)).create()) {
            BlockPos start = GameplayTestSupport.ready(context, world, core);
            context.runOnClient(c -> core.guiController().resetDefaults());

            int x = start.getX();
            int y = start.getY();
            int z = start.getZ();
            world.getServer().runCommand("gamemode survival @p");
            world.getServer().runCommand("gamerule doMobSpawning false");
            world.getServer().runCommand("time set day");
            world.getServer().runCommand("fill " + (x - 14) + " " + (y - 1) + " " + (z - 14) + " "
                    + (x + 14) + " " + (y - 1) + " " + (z + 14) + " minecraft:grass_block");
            world.getServer().runCommand("fill " + (x - 14) + " " + y + " " + (z - 14) + " "
                    + (x + 14) + " " + (y + 5) + " " + (z + 14) + " minecraft:air");
            world.getServer().runCommand("tp @p " + (x + 0.5) + " " + y + " " + (z + 0.5));
            world.getServer().runCommand("clear @p");
            context.waitFor(c -> c.player.onGround() && c.player.getInventory().isEmpty(), 80);

            // Part 1: Idle survival starting with zero food and hungry player.
            spawnPastureAnimals(world, x, y, z);
            world.getServer().runOnServer(s -> {
                var p = s.getPlayerList().getPlayers().getFirst();
                p.getFoodData().setFoodLevel(8);
                p.getFoodData().setSaturation(0.0f);
            });
            context.waitFor(c -> core.foodSurvival().active(), 100);
            context.waitFor(c -> !core.foodSurvival().isBusy()
                    && c.player.getFoodData().getFoodLevel() > 12
                    && FoodPolicy.calculateCleanFoodScore(
                            collectFoodCandidatesOnClient(c)) >= 16, 2400);

            var part1Summary = context.computeOnClient(c -> "food=" + c.player.getFoodData().getFoodLevel()
                    + " cleanScore=" + FoodPolicy.calculateCleanFoodScore(collectFoodCandidatesOnClient(c)));
            log.info("FOOD_PART1_IDLE_PASSED {}", part1Summary);

            // Part 2: Mid-mission food depletion independent of active mission.
            world.getServer().runCommand("kill @e[tag=mcaicore_food_mob]");
            world.getServer().runCommand("kill @e[type=minecraft:item]");
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("tp @p " + (x + 0.5) + " " + y + " " + (z + 0.5));
            for (int ty = 0; ty < 4; ty++) {
                world.getServer().runCommand("setblock " + (x + 8) + " " + (y + ty) + " " + z + " minecraft:oak_log");
                world.getServer().runCommand("setblock " + (x + 12) + " " + (y + ty) + " " + z + " minecraft:oak_log");
            }
            world.getServer().runOnServer(s -> {
                var p = s.getPlayerList().getPlayers().getFirst();
                p.getFoodData().setFoodLevel(20);
            });
            context.waitTicks(45);
            GameplayTestSupport.command(context, "mcaicore goal oak_planks 16 48");
            context.waitFor(c -> core.universalGoal().owns(core.taskSnapshot()), 100);

            // Drop food to hungry with no food mid-mission and summon fresh pasture animals.
            spawnPastureAnimals(world, x, y, z);
            world.getServer().runOnServer(s -> {
                var p = s.getPlayerList().getPlayers().getFirst();
                p.getFoodData().setFoodLevel(8);
                p.getFoodData().setSaturation(0.0f);
            });

            context.waitFor(c -> core.foodSurvival().active() && core.universalGoal().suspended(), 120);
            context.waitFor(c -> !core.universalGoal().active() && !core.foodSurvival().isBusy(), 3000);

            var goalState = context.computeOnClient(c -> core.universalGoal().state());
            boolean verified = world.getServer().computeOnServer(s -> {
                var p = s.getPlayerList().getPlayers().getFirst();
                return p.getFoodData().getFoodLevel() > 12
                        && p.getInventory().countItem(Items.OAK_PLANKS) >= 16;
            });
            int finalReserve = context.computeOnClient(c ->
                    FoodPolicy.calculateCleanFoodScore(collectFoodCandidatesOnClient(c)));
            if (goalState.phase() != UniversalGoalMission.Phase.SUCCEEDED
                    || !verified || finalReserve < 16
                    || core.taskSnapshot().owner() != ControlOwner.NONE) {
                throw new AssertionError("FoodAcquisitionGameTest failed: goal=" + goalState
                        + " verified=" + verified + " reserve=" + finalReserve);
            }
            log.info("FOOD_ACQUISITION_GAMETEST_PASSED goal={} reserve={}", goalState, finalReserve);
        } finally {
            context.restoreDefaultGameOptions();
        }
    }

    private static void spawnPastureAnimals(net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext world,
                                            int x, int y, int z) {
        world.getServer().runCommand("summon minecraft:cow " + (x + 5) + " " + y + " " + (z + 2)
                + " {Age:0,PersistenceRequired:1b,Tags:[\"mcaicore_food_mob\"]}");
        world.getServer().runCommand("summon minecraft:cow " + (x - 5) + " " + y + " " + (z + 3)
                + " {Age:0,PersistenceRequired:1b,Tags:[\"mcaicore_food_mob\"]}");
        world.getServer().runCommand("summon minecraft:pig " + (x + 3) + " " + y + " " + (z - 5)
                + " {Age:0,PersistenceRequired:1b,Tags:[\"mcaicore_food_mob\"]}");
        world.getServer().runCommand("summon minecraft:pig " + (x - 4) + " " + y + " " + (z - 4)
                + " {Age:0,PersistenceRequired:1b,Tags:[\"mcaicore_food_mob\"]}");
        world.getServer().runCommand("summon minecraft:sheep " + (x + 7) + " " + y + " " + (z - 2)
                + " {Age:0,PersistenceRequired:1b,Tags:[\"mcaicore_food_mob\"]}");
    }

    private static java.util.List<FoodPolicy.FoodCandidate> collectFoodCandidatesOnClient(
            net.minecraft.client.Minecraft client) {
        var inv = client.player.getInventory();
        var list = new java.util.ArrayList<FoodPolicy.FoodCandidate>();
        for (int slot = 0; slot < 36; slot++) {
            var stack = inv.getItem(slot);
            if (stack.isEmpty()) continue;
            var food = stack.get(net.minecraft.core.component.DataComponents.FOOD);
            if (food == null) continue;
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            list.add(new FoodPolicy.FoodCandidate(slot, slot < 9, id, food.nutrition(), food.saturation(),
                    false, stack.getCount()));
        }
        return list;
    }
}
