package dev.mcaicore;

import dev.mcaicore.C4SegmentedRoute.Point;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Tick-driven search. The probe must return UNLOADED without reading absent chunks. */
public final class C4TreeSearch {
    public static final int DEFAULT_RADIUS = 8;
    public static final int CHECKS_PER_TICK = 8192;
    public static final int TIMEOUT = 200;
    public static final int EXCLUSION_TICKS = 1200;
    static final int DIAGNOSTIC_LIMIT = 12;
    static final int LEAF_ID_LIMIT = 96;
    private static final int[][] FACES = {{-1,0,0}, {1,0,0}, {0,-1,0}, {0,1,0}, {0,0,-1}, {0,0,1}};
    public enum Block { UNLOADED, OTHER, LOG, LEAF }
    public record Tree(Point anchor, List<Point> logs) { }
    @FunctionalInterface
    public interface BlockProbe {
        /** A non-null callback requests the ID of a leaf from the state already read for this position. */
        Block read(Point point, BiConsumer<Point, String> leafIdentity);
    }
    public enum ComponentResult { TOO_SMALL, TOO_LARGE, NO_LEAVES, ACCEPTED }
    public record LeafSample(Point point, String blockId) { }
    public record ComponentSample(Point representative, int size, ComponentResult result) { }
    public record ScanDetails(Point min, Point max, int leafBlocks, List<Point> oakSamples,
                              List<LeafSample> leafSamples, List<ComponentSample> componentSamples,
                              boolean truncated) { }
    public record ScanCounts(int oakLogs, int logComponents, int rejectedTooSmall,
                             int rejectedTooLarge, int rejectedNoLeaves, int acceptedTrees) { }

    private final Point center;
    private final int radius;
    private final double dx, dy, dz;
    private final BlockProbe probe;
    private final List<Point> oakSamples = new ArrayList<>();
    private final List<LeafSample> leafSamples = new ArrayList<>();
    private final List<ComponentSample> componentSamples = new ArrayList<>();
    private final BiConsumer<Point, String> leafIdentity = this::recordLeafIdentity;
    private final LinkedHashSet<Point> logs = new LinkedHashSet<>();
    private final Set<Point> leaves = new HashSet<>();
    private final ArrayDeque<Point> open = new ArrayDeque<>();
    private final ArrayList<Point> component = new ArrayList<>();
    private final ArrayList<Tree> trees = new ArrayList<>();
    private final Comparator<Point> order;
    private int x, y, z;
    private int loaded, skipped, oakLogs, logComponents, leafBlocks, componentSize;
    private boolean leafIdTruncated;
    private int rejectedTooSmall, rejectedTooLarge, rejectedNoLeaves;
    private boolean oversized, done;

    public C4TreeSearch(double px, double py, double pz, int radius, Function<Point, Block> probe) {
        this(px, py, pz, radius, (point, leaf) -> probe.apply(point));
    }

    public C4TreeSearch(double px, double py, double pz, int radius, BlockProbe probe) {
        if (radius < 1 || radius > 64) throw new IllegalArgumentException("Radius must be 1–64");
        this.radius = radius;
        this.probe = probe;
        center = new Point((int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz));
        dx = center.x() + .5 - px;
        dy = center.y() - py;
        dz = center.z() + .5 - pz;
        x = y = z = -radius;
        order = Comparator.comparingDouble((Point p) -> squared(p.x() + .5 - px, p.y() - py, p.z() + .5 - pz))
                .thenComparingInt(Point::y).thenComparingInt(Point::x).thenComparingInt(Point::z);
    }

    public boolean tick() {
        if (done) return true;
        int budget = CHECKS_PER_TICK;
        while (x <= radius && budget > 0) {
            if (squared(x + dx, y + dy, z + dz) <= radius * radius) {
                budget--;
                Point p = center.offset(x, y, z);
                switch (probe.read(p, leafSamples.size() < DIAGNOSTIC_LIMIT ? leafIdentity : null)) {
                    case UNLOADED -> skipped++;
                    case OTHER -> loaded++;
                    case LOG -> {
                        loaded++;
                        oakLogs++;
                        logs.add(p);
                        if (oakSamples.size() < DIAGNOSTIC_LIMIT) oakSamples.add(p);
                    }
                    case LEAF -> { loaded++; leafBlocks++; leaves.add(p); }
                }
            }
            if (++z > radius) {
                z = -radius;
                if (++y > radius) {
                    y = -radius;
                    x++;
                }
            }
        }
        while (x > radius && budget-- > 0) {
            if (open.isEmpty()) {
                finishComponent();
                if (logs.isEmpty()) {
                    trees.sort(Comparator.comparing(Tree::anchor, order));
                    done = true;
                    break;
                }
                open.add(logs.removeFirst());
            }
            Point p = open.removeFirst();
            componentSize++;
            if (component.size() < 64) component.add(p);
            else oversized = true;
            for (int[] face : FACES) {
                Point next = p.offset(face[0], face[1], face[2]);
                if (logs.remove(next)) open.add(next);
            }
        }
        return done;
    }

    private void finishComponent() {
        if (component.isEmpty()) return;
        logComponents++;
        Point representative = component.getFirst();
        ComponentResult result;
        if (oversized) {
            rejectedTooLarge++;
            result = ComponentResult.TOO_LARGE;
        } else if (component.size() < 3) {
            rejectedTooSmall++;
            result = ComponentResult.TOO_SMALL;
        } else if (component.stream().noneMatch(this::nearLeaf)) {
            rejectedNoLeaves++;
            result = ComponentResult.NO_LEAVES;
        } else {
            component.sort(order);
            trees.add(new Tree(component.getFirst(), List.copyOf(component)));
            result = ComponentResult.ACCEPTED;
        }
        if (componentSamples.size() < DIAGNOSTIC_LIMIT) {
            componentSamples.add(new ComponentSample(representative, componentSize, result));
        }
        component.clear();
        componentSize = 0;
        oversized = false;
    }

    private boolean nearLeaf(Point p) {
        for (int dx = -2; dx <= 2; dx++)
            for (int dy = -2; dy <= 2; dy++)
                for (int dz = -2; dz <= 2; dz++)
                    if (dx * dx + dy * dy + dz * dz <= 4 && leaves.contains(p.offset(dx, dy, dz))) return true;
        return false;
    }

    public int loaded() { return loaded; }
    public int skipped() { return skipped; }
    public List<Tree> trees() { return List.copyOf(trees); }

    /** Component counts cover only completed components if called before the scan finishes. */
    public ScanCounts scanCounts() {
        return new ScanCounts(oakLogs, logComponents, rejectedTooSmall, rejectedTooLarge, rejectedNoLeaves, trees.size());
    }

    public ScanDetails scanDetails() {
        return new ScanDetails(center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius),
                leafBlocks, List.copyOf(oakSamples), List.copyOf(leafSamples), List.copyOf(componentSamples),
                oakLogs > oakSamples.size() || leafBlocks > leafSamples.size()
                        || logComponents > componentSamples.size() || leafIdTruncated);
    }

    private void recordLeafIdentity(Point point, String blockId) {
        if (leafSamples.size() >= DIAGNOSTIC_LIMIT) return;
        if (blockId.length() > LEAF_ID_LIMIT) {
            blockId = blockId.substring(0, LEAF_ID_LIMIT);
            leafIdTruncated = true;
        }
        leafSamples.add(new LeafSample(point, blockId));
    }

    private static double squared(double x, double y, double z) { return x * x + y * y + z * z; }
}
