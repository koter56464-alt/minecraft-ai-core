package dev.mcaicore;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class DropProvenanceLedgerOracleFailureTest {
    private static final String DIAMOND = "minecraft:diamond";

    @Test
    void throwingOracleLeavesNoPartialBreakAndSameIdCanBeRetried() throws ReflectiveOperationException {
        var ledger = new DropProvenanceLedger();
        UUID breakId = UUID.randomUUID();
        UUID rejectedEntity = UUID.randomUUID();
        UUID validEntity = UUID.randomUUID();
        var record = new DropProvenanceLedger.BreakRecord(
                breakId, "minecraft:overworld", "minecraft:diamond_ore", "pickaxe", 10);
        var failure = new IllegalStateException("oracle failed before publishing loot");
        RuntimeException observedFailure = null;
        try {
            ledger.noteBreak(record, ignored -> { throw failure; });
        } catch (RuntimeException exception) {
            observedFailure = exception;
        }
        assertTrue(observedFailure == failure, "the original oracle exception must propagate");

        boolean breakPresentAfterFailure = contains(ledger, "breaks", breakId);
        boolean expectationsPresentAfterFailure = contains(ledger, "expectations", breakId);
        assertFalse(ledger.linkDropFromAuthoritativeEvent(rejectedEntity, breakId, DIAMOND, 1));
        assertEquals(0, ledger.remaining(rejectedEntity));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED, ledger.confirmPickup(rejectedEntity, DIAMOND, 1, true));
        assertFalse(contains(ledger, "totals", breakId), "no credit before a successful retry");

        var retryCalls = new AtomicInteger();
        ledger.noteBreak(record, ignored -> {
            retryCalls.incrementAndGet();
            return Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 1));
        });
        boolean breakPresentAfterRetry = contains(ledger, "breaks", breakId);
        boolean expectationsPresentAfterRetry = contains(ledger, "expectations", breakId);
        boolean linkedAfterRetry = ledger.linkDropFromAuthoritativeEvent(validEntity, breakId, DIAMOND, 1);
        var receiptAfterRetry = ledger.confirmPickup(validEntity, DIAMOND, 1, true);
        int credited = totals(ledger, breakId);

        String actual = "after exception: breaks=" + breakPresentAfterFailure
                + ", expectations=" + expectationsPresentAfterFailure
                + "; after retry: breaks=" + breakPresentAfterRetry
                + ", expectations=" + expectationsPresentAfterRetry + ", oracle calls=" + retryCalls.get()
                + ", linked=" + linkedAfterRetry + ", receipt=" + receiptAfterRetry + ", credit=" + credited;
        assertFalse(breakPresentAfterFailure || expectationsPresentAfterFailure, actual);
        assertTrue(breakPresentAfterRetry && expectationsPresentAfterRetry, actual);
        assertEquals(1, retryCalls.get(), actual);
        assertTrue(linkedAfterRetry, actual);
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, receiptAfterRetry, actual);
        assertEquals(1, credited, actual);
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED, ledger.confirmPickup(rejectedEntity, DIAMOND, 1, true));
        assertEquals(1, totals(ledger, breakId), "rejected entity must not add credit after a valid retry");
    }

    private static boolean contains(DropProvenanceLedger ledger, String field, UUID key)
            throws ReflectiveOperationException {
        return readMap(ledger, field).containsKey(key);
    }

    private static int totals(DropProvenanceLedger ledger, UUID breakId) throws ReflectiveOperationException {
        Object totals = readMap(ledger, "totals").get(breakId);
        return totals instanceof Map<?, ?> items && items.get(DIAMOND) instanceof Integer count ? count : 0;
    }

    private static Map<?, ?> readMap(DropProvenanceLedger ledger, String name) throws ReflectiveOperationException {
        var field = DropProvenanceLedger.class.getDeclaredField(name);
        field.setAccessible(true);
        return (Map<?, ?>) field.get(ledger);
    }
}
