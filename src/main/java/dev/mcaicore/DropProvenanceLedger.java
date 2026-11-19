package dev.mcaicore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Fail-closed journal of independently server-verified break, spawn, merge and pickup events.
 * A client-side ItemEntity load/unload event must NEVER call these methods as proof.
 * All state changes are single-threaded (the authoritative logical-server tick).
 */
public final class DropProvenanceLedger {
    public enum Flag {
        MISSING_LOOT_ORACLE, UNKNOWN_BREAK, UNPROVEN_ENTITY_LINK,
        DUPLICATE_PICKUP, OVER_EXPECTED_LOOT, INVENTORY_MISMATCH,
        CONFLICTING_BREAK_REPLAY, INVALID_LOOT_ORACLE, UNVERIFIED_MERGE, ENTITY_DESPAWNED,
        UNCOMMITTED_BREAK
    }
    public enum Receipt { VERIFIED_MINING, FLAGGED, DUPLICATE }
    public record BreakRecord(UUID breakId, String dimension, String blockId,
                              String toolFingerprint, long gameTick) {
        public BreakRecord {
            Objects.requireNonNull(breakId, "breakId");
            if (dimension == null || dimension.isBlank() || blockId == null || blockId.isBlank()
                    || toolFingerprint == null || toolFingerprint.isBlank() || gameTick < 0) {
                throw new IllegalArgumentException("invalid authoritative break record");
            }
        }
    }
    public record Range(int min, int max) {
        public Range { if (min < 0 || max < min) throw new IllegalArgumentException("loot range"); }
    }
    /** Server-calculated loot bounds. null means no trusted oracle is available. */
    public interface LootOracle { Map<String, Range> expectedDrops(BreakRecord record); }

    /** Individual origin remains distinct after two ItemEntity stacks merge. */
    private static final class Trace {
        final UUID breakId;
        final String item;
        int remaining;
        Trace(UUID breakId, String item, int remaining) {
            this.breakId = breakId;
            this.item = item;
            this.remaining = remaining;
        }
    }

    private final Map<UUID, BreakRecord> breaks = new HashMap<>();
    private final Map<UUID, Map<String, Range>> expectations = new HashMap<>();
    private final Map<UUID, List<Trace>> linkedEntities = new HashMap<>();
    private final Map<UUID, Integer> remainingByEntity = new HashMap<>();
    private final Set<UUID> pickups = new HashSet<>();
    private final Set<UUID> absorbedEntities = new HashSet<>();
    private final Set<UUID> despawnedEntities = new HashSet<>();
    private final Set<UUID> quarantinedEntities = new HashSet<>();
    private final Set<UUID> quarantinedBreaks = new HashSet<>();
    private final Map<UUID, Map<String,Integer>> totals = new HashMap<>();
    private final Set<Flag> flags = new HashSet<>();

    private static final class CommitGate {
        boolean committed;
        CommitGate(boolean committed) { this.committed = committed; }
    }

    private final Map<UUID, CommitGate> breakCommitGates = new HashMap<>();

    public void noteBreak(BreakRecord record, LootOracle oracle) {
        registerBreak(record, oracle, true);
    }

    public void beginStagedBreak(BreakRecord record, LootOracle oracle) {
        registerBreak(record, oracle, false);
    }

    private void registerBreak(BreakRecord record, LootOracle oracle, boolean startCommitted) {
        Objects.requireNonNull(record);
        BreakRecord previous = breaks.get(record.breakId());
        if (previous != null) {
            if (!previous.equals(record)) {
                flags.add(Flag.CONFLICTING_BREAK_REPLAY);
                quarantinedBreaks.add(record.breakId());
            }
            return;
        }
        Map<String, Range> expected = oracle == null ? null : oracle.expectedDrops(record);
        Map<String, Range> prepared;
        if (expected == null) {
            flags.add(Flag.MISSING_LOOT_ORACLE);
            prepared = Map.of();
        } else if (expected.entrySet().stream().anyMatch(e -> e.getKey() == null
                || e.getKey().isBlank() || e.getValue() == null)) {
            flags.add(Flag.INVALID_LOOT_ORACLE);
            prepared = Map.of();
        } else {
            prepared = Map.copyOf(expected);
        }
        // A throwing oracle must leave the ID available for retry. A rejected
        // oracle result still seals the ID, with no eligible loot.
        CommitGate gate = new CommitGate(false);
        breakCommitGates.put(record.breakId(), gate);
        breaks.put(record.breakId(), record);
        expectations.put(record.breakId(), prepared);
        if (startCommitted) {
            gate.committed = true;
        }
    }

    public boolean commitBreak(UUID breakId) {
        if (breakId == null || quarantinedBreaks.contains(breakId)) return false;
        CommitGate gate = breakCommitGates.get(breakId);
        if (gate == null || !breaks.containsKey(breakId) || !expectations.containsKey(breakId)) {
            return false;
        }
        gate.committed = true;
        return true;
    }

    private boolean isBreakCommitted(UUID breakId) {
        CommitGate gate = breakCommitGates.get(breakId);
        return gate != null && gate.committed;
    }

    /** Entity was spawned by this exact server-side block-break operation. */
    public boolean linkDropFromAuthoritativeEvent(UUID entityId, UUID breakId, String item, int count) {
        if (entityId == null || item == null || item.isBlank() || count <= 0) {
            flags.add(Flag.UNPROVEN_ENTITY_LINK); return false;
        }
        if (!breaks.containsKey(breakId)) { flags.add(Flag.UNKNOWN_BREAK); return false; }
        if (quarantinedBreaks.contains(breakId)) {
            flags.add(Flag.CONFLICTING_BREAK_REPLAY); return false;
        }
        Map<String, Range> allowed = expectations.get(breakId);
        if (allowed == null || !allowed.containsKey(item)) {
            // Never materialize a trace for an item absent from the trusted loot oracle.
            // Quantity caps remain checked at confirmPickup: existing contracts allow
            // a partial valid pickup from a stack whose total exceeds the oracle cap.
            flags.add(Flag.MISSING_LOOT_ORACLE); return false;
        }
        if (linkedEntities.containsKey(entityId) || pickups.contains(entityId)
                || absorbedEntities.contains(entityId) || despawnedEntities.contains(entityId)
                || quarantinedEntities.contains(entityId)) {
            flags.add(Flag.UNPROVEN_ENTITY_LINK); return false;
        }
        linkedEntities.put(entityId, new ArrayList<>(List.of(new Trace(breakId, item, count))));
        remainingByEntity.put(entityId, count);
        return true;
    }

    /**
     * Called ONLY after authoritative ItemEntity merge is observed on the logical server.
     * Moving the distinct traces avoids charging the combined stack to only one break.
     * Unknown/tainted input is fail-closed: never treat the merged survivor as verified.
     */
    public boolean mergeDropEntities(UUID survivingEntityId, UUID absorbedEntityId) {
        if (survivingEntityId == null || absorbedEntityId == null) {
            flags.add(Flag.UNVERIFIED_MERGE); return false;
        }
        if (survivingEntityId.equals(absorbedEntityId)) {
            flags.add(Flag.UNVERIFIED_MERGE);
            if (linkedEntities.containsKey(survivingEntityId))
                quarantinedEntities.add(survivingEntityId);
            return false;
        }
        List<Trace> survivor = linkedEntities.get(survivingEntityId);
        List<Trace> absorbed = linkedEntities.get(absorbedEntityId);
        if (survivor == null || absorbed == null || quarantinedEntities.contains(survivingEntityId)
                || quarantinedEntities.contains(absorbedEntityId)) {
            flags.add(Flag.UNVERIFIED_MERGE);
            // If an unverified entity was merged into a trusted one, its remaining
            // contents cannot be separated safely by the receiving client.
            if (survivor != null) quarantinedEntities.add(survivingEntityId);
            if (absorbed != null) quarantinedEntities.add(absorbedEntityId);
            return false;
        }
        if (containsUntrustedOrigin(survivor) || containsUntrustedOrigin(absorbed)) {
            flags.add(Flag.UNVERIFIED_MERGE);
            quarantinedEntities.add(survivingEntityId);
            quarantinedEntities.add(absorbedEntityId);
            return false;
        }
        if (!survivor.get(0).item.equals(absorbed.get(0).item)) {
            // An authoritative cross-item merge contradicts vanilla stack merging.
            // Quarantine both identities: a later pickup from either UUID is untrusted.
            // Keep account totals, remaining quantities and origin links unchanged.
            flags.add(Flag.UNVERIFIED_MERGE);
            quarantinedEntities.add(survivingEntityId);
            quarantinedEntities.add(absorbedEntityId);
            return false;
        }
        int before = remainingByEntity.get(survivingEntityId);
        int added = remainingByEntity.get(absorbedEntityId);
        if ((long) before + added > Integer.MAX_VALUE) {
            flags.add(Flag.UNVERIFIED_MERGE);
            quarantinedEntities.add(survivingEntityId);
            quarantinedEntities.add(absorbedEntityId);
            return false;
        }
        survivor.addAll(absorbed);
        remainingByEntity.put(survivingEntityId, before + added);
        linkedEntities.remove(absorbedEntityId);
        remainingByEntity.remove(absorbedEntityId);
        absorbedEntities.add(absorbedEntityId);
        return true;
    }

    /**
     * One entity may be picked up in several independently verified portions.
     * Check ALL affected break caps before mutating anything; never clip excess.
     */
    public Receipt confirmPickup(UUID entityId, String item, int quantity, boolean inventoryDeltaVerified) {
        if (despawnedEntities.contains(entityId)) {
            flags.add(Flag.ENTITY_DESPAWNED); return Receipt.FLAGGED;
        }
        if (entityId == null || item == null || item.isBlank() || quantity <= 0) {
            flags.add(Flag.UNPROVEN_ENTITY_LINK); return Receipt.FLAGGED;
        }
        if (pickups.contains(entityId)) { flags.add(Flag.DUPLICATE_PICKUP); return Receipt.DUPLICATE; }
        List<Trace> traces = linkedEntities.get(entityId);
        Integer remaining = remainingByEntity.get(entityId);
        if (traces == null || remaining == null || !traces.get(0).item.equals(item)
                || quantity > remaining || quarantinedEntities.contains(entityId)) {
            flags.add(Flag.UNPROVEN_ENTITY_LINK); return Receipt.FLAGGED;
        }
        if (!inventoryDeltaVerified) { flags.add(Flag.INVENTORY_MISMATCH); return Receipt.FLAGGED; }
        // Inspect EVERY still-live origin before allocating ANY portion. Merged
        // drops are indistinguishable, even if this pickup is smaller than the
        // remaining stack. An exhausted trace no longer contributes any items.
        // Failures leave linkedEntities, per-trace remaining, totals and the
        // quarantine set untouched (only the specific diagnostic flag changes).
        for (Trace trace : traces) {
            if (trace.remaining == 0) continue;
            if (quarantinedBreaks.contains(trace.breakId)) {
                flags.add(Flag.CONFLICTING_BREAK_REPLAY);
                return Receipt.FLAGGED;
            }
            Map<String,Range> ranges = expectations.get(trace.breakId);
            if (ranges == null || !ranges.containsKey(item)) {
                flags.add(Flag.MISSING_LOOT_ORACLE);
                return Receipt.FLAGGED;
            }
            if (!isBreakCommitted(trace.breakId)) {
                flags.add(Flag.UNCOMMITTED_BREAK);
                return Receipt.FLAGGED;
            }
        }

        Map<UUID,Integer> proposed = new HashMap<>();
        int needed = quantity;
        for (Trace trace : traces) {
            if (needed == 0) break;
            if (trace.remaining == 0) continue;
            int taken = Math.min(needed, trace.remaining);
            proposed.merge(trace.breakId, taken, Integer::sum);
            needed -= taken;
        }
        if (needed != 0) { flags.add(Flag.UNPROVEN_ENTITY_LINK); return Receipt.FLAGGED; }
        for (Map.Entry<UUID,Integer> allocation : proposed.entrySet()) {
            int credited = totals.getOrDefault(allocation.getKey(), Map.of()).getOrDefault(item, 0);
            if ((long) credited + allocation.getValue()
                    > expectations.get(allocation.getKey()).get(item).max()) {
                flags.add(Flag.OVER_EXPECTED_LOOT); return Receipt.FLAGGED;
            }
        }
        for (Map.Entry<UUID,Integer> allocation : proposed.entrySet()) {
            totals.computeIfAbsent(allocation.getKey(), k -> new HashMap<>())
                    .merge(item, allocation.getValue(), Integer::sum);
        }
        needed = quantity;
        for (Trace trace : traces) {
            int taken = Math.min(needed, trace.remaining);
            trace.remaining -= taken;
            needed -= taken;
            if (needed == 0) break;
        }
        int after = remaining - quantity;
        if (after == 0) {
            remainingByEntity.remove(entityId);
            linkedEntities.remove(entityId);
            pickups.add(entityId);
        } else {
            remainingByEntity.put(entityId, after);
        }
        return Receipt.VERIFIED_MINING;
    }

    /** Pure preflight: all origins of an indistinguishable merged stack must be trusted. */
    private boolean containsUntrustedOrigin(List<Trace> traces) {
        for (Trace trace : traces) {
            if (trace.remaining == 0) continue;
            Map<String, Range> ranges = expectations.get(trace.breakId);
            if (quarantinedBreaks.contains(trace.breakId) || ranges == null
                    || !ranges.containsKey(trace.item)
                    || !isBreakCommitted(trace.breakId)) return true;
        }
        return false;
    }

    /** A server-side merge changed stack quantities without a trace-preserving transfer. */
    public void quarantineEntity(UUID entityId) {
        flags.add(Flag.UNVERIFIED_MERGE);
        if (entityId != null) quarantinedEntities.add(entityId);
    }

    /**
     * Closes only an actively linked entity on an authoritative despawn.
     * A disappearance is not a pickup and must not create a mining receipt
     * or mark an otherwise healthy ledger anomalous.
     */
    public boolean noteDespawn(UUID entityId) {
        if (entityId == null || (!linkedEntities.containsKey(entityId)
                && !remainingByEntity.containsKey(entityId))) return false;
        linkedEntities.remove(entityId);
        remainingByEntity.remove(entityId);
        despawnedEntities.add(entityId);
        return true;
    }
    public int remaining(UUID entityId) { return remainingByEntity.getOrDefault(entityId, 0); }
    public void flagInventoryMismatch() { flags.add(Flag.INVENTORY_MISMATCH); }
    public Set<Flag> flags() { return Set.copyOf(flags); }
    public boolean hasAnomaly() { return !flags.isEmpty(); }
}
