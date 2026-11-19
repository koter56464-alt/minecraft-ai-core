package dev.mcaicore;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Objects;

/**
 * Pure Java 21 selection logic for item-specific server pickup receipt chains.
 * Receipts of other items can be interleaved; their indices must not be
 * consumed when reconciling the first item's client inventory delta.
 * Does not authenticate receipts or credit inventory by itself.
 */
public final class ProvenanceProofBatch {
    private ProvenanceProofBatch() { }

    public interface Receipt {
        String itemId();
        CoreEngine.Token taskToken();
        int quantity();
        int serverInventoryBefore();
        int serverInventoryAfter();
    }

    public record Selection(List<Integer> indices, int before, int after, int quantity) {
        public Selection { indices = List.copyOf(indices); }
    }

    public static Selection select(List<? extends Receipt> pending) {
        if (pending.isEmpty()) throw new IllegalArgumentException("no pending receipts");
        return selectFrom(pending, 0);
    }
    /** A server-proof receipt with the local tick at which it entered the queue. */
    public interface TimedReceipt extends Receipt { long firstSeenTick(); }

    /** Selection for one item; indices remain relative to the original pending list. */
    public record Ready(String itemId, Selection selection, int clientCount, boolean matches) { }

    /**
     * Scan the earliest receipt of every different item, rather than letting
     * one unsynchronized item block the entire queue. Same-item ordering is
     * preserved. A newer same-item proof cannot jump an older one.
     */
    public static Optional<Ready> nextReady(List<? extends Receipt> pending,
                                            Map<String, Integer> clientCounts) {
        Objects.requireNonNull(pending, "pending");
        Objects.requireNonNull(clientCounts, "clientCounts");
        Set<String> inspectedItems = new HashSet<>();
        for (int head = 0; head < pending.size(); head++) {
            Receipt first = Objects.requireNonNull(pending.get(head), "receipt");
            if (!inspectedItems.add(first.itemId())) continue;
            Selection selected = selectFrom(pending, head);
            int observed = clientCounts.getOrDefault(first.itemId(), -1);
            if (observed >= selected.after()) {
                return Optional.of(new Ready(first.itemId(), selected, observed,
                        observed == selected.after()));
            }
        }
        return Optional.empty();
    }

    /**
     * Expire every record independently, including tails behind an unready
     * head. Invalid epochs are also removed, even before their time window.
     */
    public static List<Integer> expiredIndices(List<? extends TimedReceipt> pending,
                                                long now, long maximumAge,
                                                CoreEngine.Token active) {
        if (maximumAge < 0) throw new IllegalArgumentException("maximumAge");
        List<Integer> expired = new ArrayList<>();
        for (int i=0; i<pending.size(); i++) {
            TimedReceipt proof = Objects.requireNonNull(pending.get(i), "receipt");
            if (active == null || !active.equals(proof.taskToken())
                    || proof.firstSeenTick() > now
                    || now - proof.firstSeenTick() > maximumAge) expired.add(i);
        }
        return List.copyOf(expired);
    }

    /** Start from a specific item's head in the full interleaved queue. */
    public static Selection selectFrom(List<? extends Receipt> pending, int head) {
        if (head < 0 || head >= pending.size())
            throw new IllegalArgumentException("head outside pending");
        Receipt first = Objects.requireNonNull(pending.get(head), "receipt");
        int start = first.serverInventoryBefore();
        int end = first.serverInventoryAfter();
        long quantity = first.quantity();
        if (quantity <= 0 || end < start || (long) end - start != quantity)
            throw new IllegalArgumentException("invalid first receipt");
        List<Integer> selected = new ArrayList<>();
        selected.add(head);
        for (int i = head + 1; i < pending.size(); i++) {
            Receipt later = Objects.requireNonNull(pending.get(i), "receipt");
            if (!Objects.equals(first.itemId(), later.itemId())) continue;
            if (!Objects.equals(first.taskToken(), later.taskToken())
                    || later.serverInventoryBefore() != end) break;
            long nextQuantity = quantity + later.quantity();
            if (later.quantity() <= 0 || nextQuantity > Integer.MAX_VALUE
                    || later.serverInventoryAfter() < end
                    || (long) later.serverInventoryAfter() - end != later.quantity()) break;
            end = later.serverInventoryAfter();
            quantity = nextQuantity;
            selected.add(i);
        }
        return new Selection(selected, start, end, (int) quantity);
    }
}
