package dev.mcaicore;

import dev.mcaicore.C4SegmentedRoute.Point;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Incremental search over validated walking edges. Neither reads the world nor loads chunks. */
public final class C4WalkSearch {
    private static final int[][] HORIZONTAL = {{1,0}, {-1,0}, {0,1}, {0,-1}};
    private static final int[] HEIGHT = {0, 1, -1};
    private static final int EXPANSIONS_PER_TICK = 512;
    private static final int MAX_DEPTH = C4SegmentedRoute.MAX_LENGTH * C4SegmentedRoute.MAX_COUNT;
    private record Node(Point point, Node parent, int depth) { }

    private final ArrayDeque<Node> queue = new ArrayDeque<>();
    private final Map<Point, Node> visited = new HashMap<>();
    private List<Point> path = List.of();
    private boolean done;

    public C4WalkSearch(Point start) {
        var root = new Node(start, null, 0);
        queue.add(root);
        visited.put(start, root);
    }

    public boolean tick(Predicate<Point> goal, BiPredicate<Point, Point> safeEdge) {
        for (int i = 0; !done && i < EXPANSIONS_PER_TICK; i++) {
            Node current = queue.poll();
            if (current == null || goal.test(current.point())) {
                done = true;
                if (current != null) {
                    var result = new ArrayList<Point>();
                    for (Node node = current; node != null; node = node.parent()) result.add(node.point());
                    path = List.copyOf(result.reversed());
                }
                break;
            }
            if (current.depth() >= MAX_DEPTH) continue;
            for (int[] dir : HORIZONTAL) for (int dy : HEIGHT) {
                Point p = current.point().offset(dir[0], dy, dir[1]);
                if (visited.containsKey(p) || !safeEdge.test(current.point(), p)) continue;
                var node = new Node(p, current, current.depth() + 1);
                visited.put(p, node);
                queue.add(node);
            }
        }
        return done;
    }

    public List<Point> path() { return path; }
}
