package dev.mcaicore.fabric;

import dev.mcaicore.C4OakDiscovery;
import dev.mcaicore.C4OakMission.Phase;
import dev.mcaicore.C4OakMission.Step;
import dev.mcaicore.C4SegmentedRoute;
import dev.mcaicore.C4SegmentedRoute.Point;
import dev.mcaicore.C4TreeSearch.Tree;
import dev.mcaicore.fabric.C4FabricExecution.TreeExit;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

final class C4TreeExhaustionTest {
    @Test
    void l01FiveUnreachableAndTwoExhaustedLeaveCandidatesEightAndNineEligible() {
        var actor = actor();
        var trees = candidates(9);
        actor.seedCandidates(C4OakDiscovery.MAX_RADIUS, C4OakDiscovery.MAX_RADIUS, trees);
        long tick = 4000;

        for (int i = 0; i < 5; i++) {
            assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
            assertEquals(trees.get(i).anchor(), actor.currentTarget().anchor());
            Step excluded = actor.excludeTree(tick++, TreeExit.UNREACHABLE);
            assertEquals(Phase.SELECTING_TARGET, excluded.phase());
        }
        assertEquals(5, actor.replans());

        for (int i = 5; i < 7; i++) {
            assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
            assertEquals(trees.get(i).anchor(), actor.currentTarget().anchor());
            Step excluded = actor.excludeTree(tick++, TreeExit.EXHAUSTED);
            assertEquals(Phase.SELECTING_TARGET, excluded.phase());
            assertEquals(5, actor.replans());
        }

        assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
        assertEquals(trees.get(7).anchor(), actor.currentTarget().anchor());
        assertEquals(Phase.SELECTING_TARGET, actor.excludeTree(tick++, TreeExit.EXHAUSTED).phase());
        assertEquals(5, actor.replans());

        assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
        assertEquals(trees.get(8).anchor(), actor.currentTarget().anchor());
        assertEquals(Phase.SELECTING_TARGET, actor.excludeTree(tick++, TreeExit.EXHAUSTED).phase());
        assertEquals(5, actor.replans());

        Step finished = actor.selectCandidate(tick, ignored -> true);
        assertEquals(Phase.FAILED, finished.phase());
        assertEquals("TARGET_UNREACHABLE", finished.reason());
    }

    @Test
    void normalExhaustionWorksWithFullFailureBudgetWhileGenuineFailuresRetainLimit() {
        var actor = actor();
        var trees = candidates(C4SegmentedRoute.TASK_MAX_REPLANS + 2);
        actor.seedCandidates(C4OakDiscovery.MAX_RADIUS, C4OakDiscovery.MAX_RADIUS, trees);
        long tick = 1000;

        for (int i = 0; i < C4SegmentedRoute.TASK_MAX_REPLANS; i++) {
            assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
            assertEquals(Phase.SELECTING_TARGET, actor.excludeTree(tick++, TreeExit.UNREACHABLE).phase());
        }
        assertEquals(C4SegmentedRoute.TASK_MAX_REPLANS, actor.replans());

        assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
        assertEquals(trees.get(C4SegmentedRoute.TASK_MAX_REPLANS).anchor(), actor.currentTarget().anchor());
        Step exhausted = actor.excludeTree(tick++, TreeExit.EXHAUSTED);
        assertEquals(Phase.SELECTING_TARGET, exhausted.phase());
        assertEquals(C4SegmentedRoute.TASK_MAX_REPLANS, actor.replans());

        assertEquals(Phase.ROUTE, actor.selectCandidate(tick++, ignored -> true).phase());
        assertEquals(trees.get(C4SegmentedRoute.TASK_MAX_REPLANS + 1).anchor(), actor.currentTarget().anchor());
        Step overflow = actor.excludeTree(tick, TreeExit.UNREACHABLE);
        assertEquals(Phase.FAILED, overflow.phase());
        assertEquals("TARGET_UNREACHABLE", overflow.reason());
    }

    private static List<Tree> candidates(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> {
                    var base = new Point(100 + i * 4, 70, 100);
                    return new Tree(base, List.of(base, base.offset(0, 1, 0), base.offset(0, 2, 0)));
                })
                .toList();
    }

    private static C4FabricExecution actor() {
        var logger = (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[]{Logger.class},
                (proxy, method, args) -> null);
        return new C4FabricExecution(null, null, null, () -> { }, () -> null, logger);
    }
}
