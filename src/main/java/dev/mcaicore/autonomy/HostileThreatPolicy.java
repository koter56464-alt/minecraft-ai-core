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
            boolean hasLineOfSight) { }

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
                if ((h.creeperIgnitedOrSwelling() && h.distanceSq() <= CREEPER_IGNITED_RADIUS_SQ)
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
