package dev.mcaicore.autonomy;

import java.util.List;

/**
 * Pure Java 21 client-observable hostile mob threat assessor (Paper-compatible).
 *
 * <p>Paper servers do not sync mob AI targets or Brain memory to clients. This policy evaluates
 * strictly client-synced signals: Creeper ignition/swell state, close-range proximity, line of sight,
 * and player health.
 */
public final class HostileThreatPolicy {
    public static final double CREEPER_IGNITED_RADIUS_SQ = 36.0; // 6.0 blocks
    public static final double CREEPER_PROXIMITY_RADIUS_SQ = 20.25; // 4.5 blocks
    public static final double MELEE_CLOSE_RADIUS_SQ = 12.25; // 3.5 blocks
    public static final double LOW_HEALTH_HOSTILE_RADIUS_SQ = 36.0; // 6.0 blocks
    public static final float LOW_HEALTH_SENSITIVITY = 12.0f;

    public record HostileObservation(
            String entityType,
            double distanceSq,
            boolean creeper,
            boolean creeperIgnitedOrSwelling,
            boolean hasLineOfSight, int entityId, double x, double y, double z,
            boolean charged, int fuseBudget) {
        public HostileObservation(String type, double distanceSq, boolean creeper,
                                  boolean swelling, boolean visible) {
            this(type, distanceSq, creeper, swelling, visible, -1, 0, 0, 0, false, 0);
        }

        public double blastRadius() { return charged ? 12 : 6; }

        public boolean urgent() {
            return creeper && creeperIgnitedOrSwelling && distanceSq <= blastRadius() * blastRadius();
        }

        public double distanceTo(double px, double py, double pz) {
            double dx = x - px, dy = y - py, dz = z - pz;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    /** One client tick. Never retain live Entity objects or infer a server fuse from first sight. */
    public record Snapshot(long tick, List<HostileObservation> observations) {
        public Snapshot { observations = List.copyOf(observations); }

        public static final int CAPACITY = 32;
        public boolean crowded() { return observations.size() > CAPACITY; }

        public ThreatVerdict assess(float health) {
            return crowded() ? new ThreatVerdict(true, "HOSTILE_SCAN_LIMIT", 0) : evaluate(health, observations);
        }

        public int escapeBudget() {
            return observations.stream().filter(HostileObservation::urgent)
                    .mapToInt(HostileObservation::fuseBudget).min().orElse(Integer.MAX_VALUE);
        }

        public boolean safeDestination(double x, double y, double z) {
            if (crowded()) return false;
            for (var mob : observations) {
                double clearance = mob.creeper() ? Math.max(9, mob.blastRadius() + 1) : 9;
                if (mob.distanceTo(x, y, z) <= clearance) return false;
            }
            return true;
        }
    }

    // A newly tracked lit creeper may already be at the end of its server fuse.
    // Only an observed transition earns a nominal budget, reduced for lag and swelling.
    public static int fuseBudget(HostileObservation previous, float swelling) {
        if (previous == null || !previous.creeper() || !Float.isFinite(swelling)
                || swelling < 0 || swelling >= 1) return 0;
        int remaining = previous.creeperIgnitedOrSwelling() ? previous.fuseBudget() - 1 : 24;
        return Math.max(0, Math.min(remaining, (int) ((1 - swelling) * 28) - 5));
    }

    public record ThreatVerdict(boolean imminentThreat, String reason, double closestDistanceSq) {
        public static final ThreatVerdict SAFE = new ThreatVerdict(false, "NONE", Double.POSITIVE_INFINITY);
    }

    private HostileThreatPolicy() { }

    public static ThreatVerdict evaluate(float health, List<HostileObservation> hostiles) {
        if (hostiles == null || hostiles.isEmpty()) return ThreatVerdict.SAFE;
        double closest = Double.POSITIVE_INFINITY;
        boolean creeperDanger = false;
        boolean meleeDanger = false;

        for (HostileObservation h : hostiles) {
            if (h == null || h.distanceSq() < 0) continue;
            closest = Math.min(closest, h.distanceSq());
            if (h.creeper()) {
                if (h.urgent()
                        || (h.hasLineOfSight() && h.distanceSq() <= CREEPER_PROXIMITY_RADIUS_SQ)) {
                    creeperDanger = true;
                }
            } else if (h.hasLineOfSight()) {
                if (h.distanceSq() <= MELEE_CLOSE_RADIUS_SQ
                        || (health <= LOW_HEALTH_SENSITIVITY && h.distanceSq() <= LOW_HEALTH_HOSTILE_RADIUS_SQ)) {
                    meleeDanger = true;
                }
            }
        }
        if (creeperDanger) return new ThreatVerdict(true, "CREEPER_IMMINENT", closest);
        if (meleeDanger) return new ThreatVerdict(true, "HOSTILE_PROXIMITY", closest);
        return new ThreatVerdict(false, "NONE", closest);
    }
}
