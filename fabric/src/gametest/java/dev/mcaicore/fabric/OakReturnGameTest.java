package dev.mcaicore.fabric;

import dev.mcaicore.TaskOutcome;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

public final class OakReturnGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var core = GameplayTestSupport.core();
        try (var world = context.worldBuilder().create()) {
            var home = GameplayTestSupport.ready(context, world, core);
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_axe");
            world.getServer().runOnServer(s -> {
                for (int x : new int[]{5, 10}) {
                    for (int z : new int[]{0, 5}) {
                        var base = home.offset(x, 0, z);
                        for (int y = 0; y < 4; y++) s.overworld().setBlockAndUpdate(base.above(y), Blocks.OAK_LOG.defaultBlockState());
                        s.overworld().setBlockAndUpdate(base.above(4), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
                    }
                }
            });
            context.waitFor(c -> c.player.getMainHandItem().is(Items.DIAMOND_AXE)
                    && java.util.stream.Stream.of(home.offset(5, 0, 0), home.offset(5, 0, 5),
                            home.offset(10, 0, 0), home.offset(10, 0, 5)).allMatch(base ->
                            c.level.getBlockState(base.above(4)).is(Blocks.OAK_LEAVES)
                            && java.util.stream.IntStream.range(0, 4).allMatch(y ->
                                    c.level.getBlockState(base.above(y)).is(Blocks.OAK_LOG))), 100);
            int before = context.computeOnClient(c -> c.player.getInventory().countItem(Items.OAK_LOG));
            GameplayTestSupport.command(context, "mcaicore-c4 oak 16");
            context.waitFor(c -> core.taskSnapshot().activeTaskId() != null, 60);
            String task = context.computeOnClient(c -> core.taskSnapshot().activeTaskId());
            context.waitFor(c -> task.equals(core.taskSnapshot().lastTaskId()), 3000);
            var result = context.computeOnClient(c -> core.taskSnapshot());
            int count = context.computeOnClient(c -> c.player.getInventory().countItem(Items.OAK_LOG));
            if (result.lastTaskOutcome() != TaskOutcome.COMPLETED_CONFIRMED || result.lastTaskConfirmedDelta() != 16
                    || count - before != 16 || !context.computeOnClient(c -> c.player.onGround()
                    && c.player.position().distanceToSqr(Vec3.atBottomCenterOf(home)) <= 4.0)
                    || result.baritone().issued() || result.baritone().pathing()) {
                throw new AssertionError("Native HOME mission: " + result + ", logs=" + count);
            }
            LoggerFactory.getLogger(OakReturnGameTest.class).info("Native HOME mission passed task={} delta=16", task);

        }
    }
}
