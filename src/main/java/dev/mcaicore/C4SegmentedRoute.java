package dev.mcaicore;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/** Experimental route coordinator. Its caller supplies policy, validated paths and fenced leg terminals. */
final class C4SegmentedRoute {
    record Policy(int maxPathSteps, int maxSegments, int maxRecoveriesPerSegment) {
        Policy {
            if (maxPathSteps < 1 || maxSegments < 1 || maxRecoveriesPerSegment < 0) {
                throw new IllegalArgumentException("Invalid segment budget");
            }
        }
    }

    record Point(int x, int y, int z) { }
    record Leg(Point from, Point waypoint) { }
    enum Outcome { REACHED, STALLED, PATH_FAILED, CHUNK_UNAVAILABLE, REVOKED }
    enum Status { NEED_PATH, RUNNING, ROUTE_COMPLETE, RECOVERY_EXHAUSTED, SEGMENT_LIMIT, REVOKED }

    private final Point destination;
    private final Policy policy;
    private final Set<Leg> failedLegs = new HashSet<>();
    private final Set<Point> reached = new HashSet<>();
    private Point position;
    private Status status;
    private Leg active;
    private int completed;
    private int recoveries;

    C4SegmentedRoute(Point position, Point destination, Policy policy) {
        this.position = Objects.requireNonNull(position);
        this.destination = Objects.requireNonNull(destination);
        this.policy = Objects.requireNonNull(policy);
        reached.add(position);
        status = position.equals(destination) ? Status.ROUTE_COMPLETE : Status.NEED_PATH;
    }

    Status status() { return status; }

    /**
     * Select the farthest admissible stop in an observed path prefix towards destination.
     * The caller checks the path's provenance, traversability and loaded chunks before handing it in.
     */
    Leg next(List<Point> path, Predicate<Point> safeStop) {
        if (status != Status.NEED_PATH || path.isEmpty() || !position.equals(path.getFirst())) return null;
        int end = Math.min(path.size() - 1, policy.maxPathSteps());
        for (int i = 1; i <= end; i++) {
            if (destination.equals(path.get(i))) {
                end = i;
                break;
            }
        }
        for (int i = end; i > 0; i--) {
            Point stop = path.get(i);
            var candidate = new Leg(position, stop);
            if (!position.equals(stop) && !reached.contains(stop) && !failedLegs.contains(candidate)
                    && safeStop.test(stop)) {
                active = candidate;
                status = Status.RUNNING;
                return active;
            }
        }
        return null;
    }

    /** Only the exact issued leg may change state. The caller also checks session, epoch and lease. */
    boolean terminal(Leg leg, Outcome outcome, Point observedPosition) {
        if (status != Status.RUNNING || active != leg) return false;
        Objects.requireNonNull(outcome);
        Objects.requireNonNull(observedPosition);
        if (outcome == Outcome.REACHED && !leg.waypoint().equals(observedPosition)) return false;
        position = observedPosition;
        active = null;
        switch (outcome) {
            case REVOKED -> status = Status.REVOKED;
            case REACHED -> {
                reached.add(position);
                failedLegs.clear();
                recoveries = 0;
                completed++;
                status = destination.equals(position) ? Status.ROUTE_COMPLETE
                        : completed >= policy.maxSegments() ? Status.SEGMENT_LIMIT : Status.NEED_PATH;
            }
            case STALLED, PATH_FAILED, CHUNK_UNAVAILABLE -> {
                failedLegs.add(leg);
                status = recoveries >= policy.maxRecoveriesPerSegment()
                        ? Status.RECOVERY_EXHAUSTED : Status.NEED_PATH;
                if (status == Status.NEED_PATH) recoveries++;
            }
        }
        return true;
    }

    void revoke() {
        if (status == Status.RUNNING || status == Status.NEED_PATH) {
            active = null;
            status = Status.REVOKED;
        }
    }
}
