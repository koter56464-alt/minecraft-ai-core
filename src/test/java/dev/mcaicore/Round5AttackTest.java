package dev.mcaicore;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Round 5 reproductions plus four verbatim Gemini contracts (5.2.1) and new Argon attacks. */
class Round5AttackTest {
    private static final String DIAMOND = "minecraft:diamond";
    private static DropProvenanceLedger.BreakRecord br(UUID id, int tick) {
        return new DropProvenanceLedger.BreakRecord(id,"minecraft:overworld",
                "minecraft:diamond_ore","pickaxe",tick);
    }

    @Test void partialPickupOneThenTwoIsNotFlaggedOrClosedEarly() {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b = UUID.randomUUID(), e = UUID.randomUUID();
        l.noteBreak(br(b,1), r -> Map.of(DIAMOND,new DropProvenanceLedger.Range(0,3)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e,b,DIAMOND,3));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,l.confirmPickup(e,DIAMOND,1,true));
        assertEquals(2,l.remaining(e));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,l.confirmPickup(e,DIAMOND,2,true));
        assertEquals(0,l.remaining(e));
        assertEquals(DropProvenanceLedger.Receipt.DUPLICATE,l.confirmPickup(e,DIAMOND,1,true));
        assertFalse(l.flags().contains(DropProvenanceLedger.Flag.OVER_EXPECTED_LOOT));
    }

    @Test void mergedDropsFromTwoBlocksKeepIndependentCaps() {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b1=UUID.randomUUID(), b2=UUID.randomUUID(), e1=UUID.randomUUID(), e2=UUID.randomUUID();
        l.noteBreak(br(b1,1), r->Map.of(DIAMOND,new DropProvenanceLedger.Range(1,1)));
        l.noteBreak(br(b2,2), r->Map.of(DIAMOND,new DropProvenanceLedger.Range(1,1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e1,b1,DIAMOND,1));
        assertTrue(l.linkDropFromAuthoritativeEvent(e2,b2,DIAMOND,1));
        assertTrue(l.mergeDropEntities(e1,e2));
        assertEquals(2,l.remaining(e1));
        assertEquals(0,l.remaining(e2));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,l.confirmPickup(e2,DIAMOND,1,true));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,l.confirmPickup(e1,DIAMOND,1,true));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,l.confirmPickup(e1,DIAMOND,1,true));
        assertFalse(l.flags().contains(DropProvenanceLedger.Flag.OVER_EXPECTED_LOOT));
    }

    @Test void unknownMergeQuarantinesSurvivingStack() {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b=UUID.randomUUID(), known=UUID.randomUUID();
        l.noteBreak(br(b,2), r->Map.of(DIAMOND,new DropProvenanceLedger.Range(1,5)));
        assertTrue(l.linkDropFromAuthoritativeEvent(known,b,DIAMOND,1));
        assertFalse(l.mergeDropEntities(known,UUID.randomUUID()));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,l.confirmPickup(known,DIAMOND,1,true));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.UNVERIFIED_MERGE));
    }

    @Test void disconnectedSessionRetainsEngineAndBudgetForSameWorld() {
        FakeWorld w = new FakeWorld();
        CoreEngine e = new CoreEngine(w);
        GuardV1 guard = new GuardV1(e,w);
        SessionContinuity session = new SessionContinuity(e,guard,w);
        e.tryStartMining(DIAMOND,10,600);
        for (int i=0;i<10;i++) session.connectedTick();
        w.inventory.put(DIAMOND,3);
        e.onVerifiedMiningPickup(DIAMOND);
        UUID taskId = e.report().taskId();
        w.connected=false;
        for (int i=0;i<500;i++) session.disconnectedTick();
        assertEquals(CoreEngine.Status.GUARD_HANDOFF,e.status());
        assertEquals(taskId,e.report().taskId());
        assertEquals(10,e.elapsedTicks());
        assertEquals(3,e.confirmedMined(DIAMOND));
        w.connected=true;
        session.resumed();
        session.connectedTick();
        session.connectedTick();
        assertEquals(CoreEngine.Status.RUNNING,e.status());
        assertEquals(taskId,e.report().taskId());
        assertEquals(3,e.confirmedMined(DIAMOND));
        assertEquals(10,e.elapsedTicks());
        assertEquals(1,w.replans); // Stage C required for real navigation
    }

    @Test void chestPlusFiveThenProvenPickupOneCreditsExactlyOne() {
        FakeWorld w = new FakeWorld();
        CoreEngine e = new CoreEngine(w);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(e,w);
        e.tryStartMining(DIAMOND,5,100);gate.onTaskAccepted();
        w.inventory.put(DIAMOND,5);
        assertEquals(1,gate.reconcileUnattributedChanges());
        assertEquals(0,e.confirmedMined(DIAMOND));
        DropProvenanceLedger ledger = new DropProvenanceLedger();
        UUID b=UUID.randomUUID(), drop=UUID.randomUUID();
        ledger.noteBreak(br(b,1), r->Map.of(DIAMOND,new DropProvenanceLedger.Range(1,1)));
        assertTrue(ledger.linkDropFromAuthoritativeEvent(drop,b,DIAMOND,1));
        w.inventory.put(DIAMOND,6);
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,ledger.confirmPickup(drop,DIAMOND,1,true));
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED,
                gate.onVerifiedMiningPickup(DIAMOND,5,1));
        assertEquals(1,e.confirmedMined(DIAMOND));
    }

    // These first four Round 5.2 tests were programmer-authored reproductions;
    // the four Gemini/Qwen verbatim contracts appear later in this file.
    @Test void despawnClosesTraceWithoutAnomalyAndRejectsStalePickup() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b = UUID.randomUUID(), e = UUID.randomUUID();
        l.noteBreak(br(b, 30), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 3)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e, b, DIAMOND, 3));
        assertEquals(3, l.remaining(e));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, l.confirmPickup(e, DIAMOND, 1, true));
        assertEquals(2, l.remaining(e));
        assertTrue(l.noteDespawn(e));
        assertEquals(0, l.remaining(e));
        assertEquals(1, credited(l, b, DIAMOND));
        assertFalse(l.hasAnomaly());
        assertFalse(l.noteDespawn(e));
        assertFalse(l.noteDespawn(UUID.randomUUID()));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e, DIAMOND, 1, true));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.ENTITY_DESPAWNED));
        assertEquals(0, l.remaining(e));
    }

    @Test void crossItemMergeFailureQuarantinesWithoutMutatingTraces() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
        String emerald = "minecraft:emerald";
        l.noteBreak(br(b1, 40), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 1)));
        l.noteBreak(br(b2, 41), r -> Map.of(emerald, new DropProvenanceLedger.Range(1, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e1, b1, DIAMOND, 1));
        assertTrue(l.linkDropFromAuthoritativeEvent(e2, b2, emerald, 1));
        assertFalse(l.mergeDropEntities(e1, e2));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.UNVERIFIED_MERGE));
        assertEquals(1, l.remaining(e1));
        assertEquals(1, l.remaining(e2));
        assertEquals(0, credited(l, b1, DIAMOND));
        assertEquals(0, credited(l, b2, emerald));
        // Quarantine is a separate security state, not a mutation of the
        // original traces, remaining amounts or already-credited totals.
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(e1, DIAMOND, 1, true));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(e2, emerald, 1, true));
        assertEquals(1, l.remaining(e1));
        assertEquals(1, l.remaining(e2));
        assertEquals(0, credited(l, b1, DIAMOND));
        assertEquals(0, credited(l, b2, emerald));
    }

    @Test void overExpectedLootMustLeaveRemainingAndTotalsUnchanged() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b = UUID.randomUUID(), e = UUID.randomUUID();
        l.noteBreak(br(b, 50), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e, b, DIAMOND, 2));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e, DIAMOND, 2, true));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.OVER_EXPECTED_LOOT));
        assertEquals(2, l.remaining(e));
        assertEquals(0, credited(l, b, DIAMOND));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, l.confirmPickup(e, DIAMOND, 1, true));
        assertEquals(1, l.remaining(e));
        // A second unit would exceed the server oracle's cap. The failed attempt
        // must not consume the trace, and the subsequent valid-state check is stable.
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e, DIAMOND, 1, true));
        assertEquals(1, l.remaining(e));
        assertEquals(1, credited(l, b, DIAMOND));
    }

    @Test void wrongItemOrExcessPickupMustNotMutateValidTrace() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b = UUID.randomUUID(), e = UUID.randomUUID();
        l.noteBreak(br(b, 60), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 2)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e, b, DIAMOND, 2));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(e, "minecraft:emerald", 1, true));
        assertEquals(2, l.remaining(e));
        assertEquals(0, credited(l, b, DIAMOND));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e, DIAMOND, 3, true));
        assertEquals(2, l.remaining(e));
        assertEquals(0, credited(l, b, DIAMOND));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, l.confirmPickup(e, DIAMOND, 2, true));
        assertEquals(0, l.remaining(e));
        assertEquals(2, credited(l, b, DIAMOND));
    }

    @Test void crossItemMergeQuarantinesBothAndRejectsPickup() {
    DropProvenanceLedger l = new DropProvenanceLedger();
    UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
    UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
    l.noteBreak(br(b1, 1), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 1)));
    l.noteBreak(new DropProvenanceLedger.BreakRecord(b2, "minecraft:overworld",
            "minecraft:coal_ore", "pickaxe", 2),
            r -> Map.of("minecraft:coal", new DropProvenanceLedger.Range(1, 1)));
    assertTrue(l.linkDropFromAuthoritativeEvent(e1, b1, DIAMOND, 1));
    assertTrue(l.linkDropFromAuthoritativeEvent(e2, b2, "minecraft:coal", 1));

    assertFalse(l.mergeDropEntities(e1, e2));
    assertTrue(l.flags().contains(DropProvenanceLedger.Flag.UNVERIFIED_MERGE));
    assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e1, DIAMOND, 1, true));
    assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e2, "minecraft:coal", 1, true));
}

@Test void failedConfirmPickupDoesNotMutateRemainingOrTotals() {
    DropProvenanceLedger l = new DropProvenanceLedger();
    UUID b = UUID.randomUUID(), e = UUID.randomUUID();
    l.noteBreak(br(b, 1), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 2)));
    assertTrue(l.linkDropFromAuthoritativeEvent(e, b, DIAMOND, 3));

    assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, l.confirmPickup(e, DIAMOND, 1, true));
    assertEquals(2, l.remaining(e));

    assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e, DIAMOND, 2, true));
    assertTrue(l.flags().contains(DropProvenanceLedger.Flag.OVER_EXPECTED_LOOT));
    assertEquals(2, l.remaining(e));

    assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, l.confirmPickup(e, DIAMOND, 1, true));
    assertEquals(1, l.remaining(e));
}

@Test void wrongItemOnMergedEntityFlagsWithoutMutatingRemaining() {
    DropProvenanceLedger l = new DropProvenanceLedger();
    UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
    UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
    l.noteBreak(br(b1, 1), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 2)));
    l.noteBreak(br(b2, 2), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 2)));
    assertTrue(l.linkDropFromAuthoritativeEvent(e1, b1, DIAMOND, 1));
    assertTrue(l.linkDropFromAuthoritativeEvent(e2, b2, DIAMOND, 2));
    assertTrue(l.mergeDropEntities(e1, e2));
    assertEquals(3, l.remaining(e1));

    assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
            l.confirmPickup(e1, "minecraft:cobblestone", 1, true));
    assertTrue(l.flags().contains(DropProvenanceLedger.Flag.UNPROVEN_ENTITY_LINK));
    assertEquals(3, l.remaining(e1));

    assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,
            l.confirmPickup(e1, DIAMOND, 3, true));
    assertEquals(0, l.remaining(e1));
}

@Test void despawnedEntityClosesRemainderAndRejectsSubsequentPickupOrMerge() {
    DropProvenanceLedger l = new DropProvenanceLedger();
    UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
    UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
    l.noteBreak(br(b1, 1), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 3)));
    l.noteBreak(br(b2, 2), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(1, 3)));
    assertTrue(l.linkDropFromAuthoritativeEvent(e1, b1, DIAMOND, 3));
    assertTrue(l.linkDropFromAuthoritativeEvent(e2, b2, DIAMOND, 1));

    assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING, l.confirmPickup(e1, DIAMOND, 1, true));
    assertEquals(2, l.remaining(e1));
    assertTrue(l.noteDespawn(e1));
    assertEquals(0, l.remaining(e1));
    assertFalse(l.hasAnomaly(), "Штатный деспавн сам по себе не является аномалией");

    assertFalse(l.noteDespawn(e1));

    assertEquals(DropProvenanceLedger.Receipt.FLAGGED, l.confirmPickup(e1, DIAMOND, 1, true));
    assertTrue(l.flags().contains(DropProvenanceLedger.Flag.ENTITY_DESPAWNED));
    assertFalse(l.mergeDropEntities(e2, e1));
}

    // Round 5.2.2: independently supplied Argon attack scenarios, implemented as
    // new reproducible Java tests. Do not mistake these for the 5.2.1 Gemini methods.
    @Test void taintedBreakTraceInMergedStackMustRejectPartialPickup() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID cleanBreak = UUID.randomUUID(), taintedBreak = UUID.randomUUID();
        UUID cleanEntity = UUID.randomUUID(), taintedEntity = UUID.randomUUID();
        l.noteBreak(br(cleanBreak, 101), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        l.noteBreak(br(taintedBreak, 102), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(cleanEntity, cleanBreak, DIAMOND, 1));
        assertTrue(l.linkDropFromAuthoritativeEvent(taintedEntity, taintedBreak, DIAMOND, 1));
        // Same ID, conflicting authoritative record: taint an already linked origin.
        l.noteBreak(new DropProvenanceLedger.BreakRecord(taintedBreak,
                "minecraft:overworld", "minecraft:coal_ore", "pickaxe", 102),
                r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertFalse(l.mergeDropEntities(cleanEntity, taintedEntity));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.UNVERIFIED_MERGE));
        assertEquals(1, l.remaining(cleanEntity));
        assertEquals(1, l.remaining(taintedEntity));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(cleanEntity, DIAMOND, 1, true));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(taintedEntity, DIAMOND, 1, true));
        assertEquals(0, credited(l, cleanBreak, DIAMOND));
        assertEquals(0, credited(l, taintedBreak, DIAMOND));
    }

    @Test void replayTaintsAlreadyMergedStackEvenWhenPartialPickupStartsClean() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID cleanBreak = UUID.randomUUID(), taintedBreak = UUID.randomUUID();
        UUID survivor = UUID.randomUUID(), absorbed = UUID.randomUUID();
        l.noteBreak(br(cleanBreak, 106), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        l.noteBreak(br(taintedBreak, 107), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(survivor, cleanBreak, DIAMOND, 1));
        assertTrue(l.linkDropFromAuthoritativeEvent(absorbed, taintedBreak, DIAMOND, 1));
        assertTrue(l.mergeDropEntities(survivor, absorbed));
        assertEquals(2, l.remaining(survivor));
        // Replay arrives after the merge: the contaminated origin is second.
        l.noteBreak(new DropProvenanceLedger.BreakRecord(taintedBreak,
                "minecraft:overworld", "minecraft:coal_ore", "pickaxe", 107),
                r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(survivor, DIAMOND, 1, true));
        assertEquals(2, l.remaining(survivor));
        assertEquals(0, credited(l, cleanBreak, DIAMOND));
        assertEquals(0, credited(l, taintedBreak, DIAMOND));
    }

    @Test void linkDropRejectsItemMissingFromOracleExpectations() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID stoneBreak = UUID.randomUUID(), realBreak = UUID.randomUUID();
        UUID fakeEntity = UUID.randomUUID(), realEntity = UUID.randomUUID();
        l.noteBreak(new DropProvenanceLedger.BreakRecord(stoneBreak,
                "minecraft:overworld", "minecraft:stone", "pickaxe", 103),
                r -> Map.of("minecraft:cobblestone", new DropProvenanceLedger.Range(0, 1)));
        l.noteBreak(br(realBreak, 104), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertFalse(l.linkDropFromAuthoritativeEvent(fakeEntity, stoneBreak, DIAMOND, 1));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.MISSING_LOOT_ORACLE));
        assertTrue(l.linkDropFromAuthoritativeEvent(realEntity, realBreak, DIAMOND, 1));
        assertFalse(l.mergeDropEntities(realEntity, fakeEntity));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(realEntity, DIAMOND, 1, true));
        assertEquals(1, l.remaining(realEntity));
        assertEquals(0, credited(l, realBreak, DIAMOND));
    }

    @Test void selfMergeQuarantinesEntityAndRejectsSubsequentPickup() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b = UUID.randomUUID(), e = UUID.randomUUID();
        l.noteBreak(br(b, 105), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e, b, DIAMOND, 1));
        assertFalse(l.mergeDropEntities(e, e));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.UNVERIFIED_MERGE));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(e, DIAMOND, 1, true));
        assertEquals(1, l.remaining(e));
        assertEquals(0, credited(l, b, DIAMOND));
    }

    @Test void interleavedProofsSelectBothDiamondsWithoutConsumingStone() {
        CoreEngine.Token token = new CoreEngine.Token(UUID.randomUUID(), 4);
        record Proof(String itemId, CoreEngine.Token taskToken, int quantity,
                     int serverInventoryBefore, int serverInventoryAfter)
                implements ProvenanceProofBatch.Receipt { }
        var batch = ProvenanceProofBatch.select(java.util.List.of(
                new Proof(DIAMOND, token, 1, 0, 1),
                new Proof("minecraft:cobblestone", token, 1, 0, 1),
                new Proof(DIAMOND, token, 1, 1, 2)));
        assertEquals(java.util.List.of(0, 2), batch.indices());
        assertEquals(0, batch.before());
        assertEquals(2, batch.after());
        assertEquals(2, batch.quantity());
    }

    @Test void discontinuousProofsMustNotBridgeUnverifiedInventoryChange() {
        CoreEngine.Token token = new CoreEngine.Token(UUID.randomUUID(), 4);
        record Proof(String itemId, CoreEngine.Token taskToken, int quantity,
                     int serverInventoryBefore, int serverInventoryAfter)
                implements ProvenanceProofBatch.Receipt { }
        var batch = ProvenanceProofBatch.select(java.util.List.of(
                new Proof(DIAMOND, token, 1, 0, 1),
                new Proof("minecraft:cobblestone", token, 1, 0, 1),
                new Proof(DIAMOND, token, 1, 7, 8)));
        assertEquals(java.util.List.of(0), batch.indices());
        assertEquals(1, batch.after());
        assertEquals(1, batch.quantity());
    }

    /** Inspect exact ledger totals, not just a proxy computed from remaining. */
    @SuppressWarnings("unchecked")
    // Gemini audit follow-up: an untrusted LIVE origin must report the specific
    // conflicting-break flag, not an unrelated entity-link error.
    @Test void lateReplayOfLiveMergedTraceReportsConflictingBreak() throws ReflectiveOperationException {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
        l.noteBreak(br(b1, 301), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        l.noteBreak(br(b2, 302), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e1, b1, DIAMOND, 1));
        assertTrue(l.linkDropFromAuthoritativeEvent(e2, b2, DIAMOND, 1));
        assertTrue(l.mergeDropEntities(e1, e2));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,
                l.confirmPickup(e1, DIAMOND, 1, true));
        l.noteBreak(new DropProvenanceLedger.BreakRecord(b2, "minecraft:overworld",
                "minecraft:coal_ore", "pickaxe", 302),
                r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                l.confirmPickup(e1, DIAMOND, 1, true));
        assertTrue(l.flags().contains(DropProvenanceLedger.Flag.CONFLICTING_BREAK_REPLAY));
        assertFalse(l.flags().contains(DropProvenanceLedger.Flag.UNPROVEN_ENTITY_LINK),
                "A conflicting live break must not masquerade as a missing entity link");
        assertEquals(1, l.remaining(e1));
        assertEquals(1, credited(l, b1, DIAMOND));
        assertEquals(0, credited(l, b2, DIAMOND));
    }

    // Previously exhausted traces no longer contribute an item to the physical
    // stack and must not invalidate still-live traces from another break.
    @Test void lateReplayOfExhaustedTraceDoesNotBlockRemainingCleanTrace() {
        DropProvenanceLedger l = new DropProvenanceLedger();
        UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
        l.noteBreak(br(b1, 303), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        l.noteBreak(br(b2, 304), r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertTrue(l.linkDropFromAuthoritativeEvent(e1, b1, DIAMOND, 1));
        assertTrue(l.linkDropFromAuthoritativeEvent(e2, b2, DIAMOND, 1));
        assertTrue(l.mergeDropEntities(e1, e2));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,
                l.confirmPickup(e1, DIAMOND, 1, true));
        l.noteBreak(new DropProvenanceLedger.BreakRecord(b1, "minecraft:overworld",
                "minecraft:coal_ore", "pickaxe", 303),
                r -> Map.of(DIAMOND, new DropProvenanceLedger.Range(0, 1)));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,
                l.confirmPickup(e1, DIAMOND, 1, true));
        assertEquals(0, l.remaining(e1));
        assertFalse(l.flags().contains(DropProvenanceLedger.Flag.UNPROVEN_ENTITY_LINK));
    }

    // Pure decisions used by FabricWorldPort: these are domain-policy tests,
    // NOT evidence that Baritone actually executes or reaches a path in-game.
    @Test void rescueRouteSurvivesLavaEdgeAndFirstSafeTick() {
        GuardPlan retreat = new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF,
                GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, "IN_LAVA");
        GuardPlan edge = new GuardPlan(CoreEngine.GuardMode.SOFT_PAUSE,
                GuardPlan.Action.NONE, "LAVA_NEARBY");
        assertTrue(GuardRoutePolicy.preserveRetreat(retreat, edge, true, false));
        assertTrue(GuardRoutePolicy.preserveRetreat(retreat, GuardPlan.SAFE, true, false));
        assertFalse(GuardRoutePolicy.preserveRetreat(retreat, GuardPlan.SAFE, true, true));
    }

    @Test void rescueRouteStopsForMoreSeriousGuardAction() {
        GuardPlan retreat = new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF,
                GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, "IN_LAVA");
        GuardPlan seekAir = new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF,
                GuardPlan.Action.SEEK_AIR, "LOW_AIR");
        GuardPlan halt = new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF,
                GuardPlan.Action.HALT_AND_ALERT, "WORLD_NOT_READY");
        assertFalse(GuardRoutePolicy.preserveRetreat(retreat, seekAir, true, false));
        assertFalse(GuardRoutePolicy.preserveRetreat(retreat, halt, true, false));
        assertFalse(GuardRoutePolicy.preserveRetreat(retreat, GuardPlan.SAFE, false, false));
    }

    @Test void rescueRouteMustReachAnchorBeforeControlRestored() {
        assertFalse(GuardRoutePolicy.mayRestoreControl(true, false, true, false));
        assertFalse(GuardRoutePolicy.mayRestoreControl(false, false, true, true));
        assertFalse(GuardRoutePolicy.mayRestoreControl(true, true, false, true));
        assertTrue(GuardRoutePolicy.mayRestoreControl(true, false, true, true));
        assertTrue(GuardRoutePolicy.mayRestoreControl(true, false, false, false));
    }

    // Qwen 5.2.3 follow-up: these domain-only contracts must be red against
    // the shipped 65-pass candidate until the queue and route-state fixes exist.
    @Test void activeRetreatSurvivesRepeatedSafePlansAndInvalidatesUnsafeAnchor() {
        GuardPlan none = GuardPlan.SAFE;
        GuardPlan seekAir = new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF,
                GuardPlan.Action.SEEK_AIR, "LOW_AIR");
        assertTrue(GuardRoutePolicy.preserveActiveRetreat(true, none, true, false, true));
        // The current plan became SAFE on the previous tick; the route is still RETREAT.
        assertTrue(GuardRoutePolicy.preserveActiveRetreat(true, none, true, false, true));
        assertFalse(GuardRoutePolicy.preserveActiveRetreat(true, none, true, true, true));
        assertFalse(GuardRoutePolicy.preserveActiveRetreat(true, none, true, false, false));
        assertFalse(GuardRoutePolicy.preserveActiveRetreat(true, seekAir, true, false, true));
        assertFalse(GuardRoutePolicy.preserveActiveRetreat(false, none, true, false, true));
    }

    @Test void pendingDiamondProofCannotBlockReadyStoneProof() {
        CoreEngine.Token token = new CoreEngine.Token(UUID.randomUUID(), 100);
        record R(String itemId, CoreEngine.Token taskToken, int quantity,
                 int serverInventoryBefore, int serverInventoryAfter)
                 implements ProvenanceProofBatch.Receipt { }
        java.util.List<R> pending = java.util.List.of(
                new R(DIAMOND, token, 1, 0, 1),
                new R("minecraft:cobblestone", token, 1, 0, 1),
                new R(DIAMOND, token, 1, 1, 2));
        var ready = ProvenanceProofBatch.nextReady(pending,
                java.util.Map.of(DIAMOND, 0, "minecraft:cobblestone", 1));
        assertTrue(ready.isPresent());
        assertEquals("minecraft:cobblestone", ready.get().itemId());
        assertEquals(java.util.List.of(1), ready.get().selection().indices());
        assertTrue(ready.get().matches());
    }

    @Test void expiryDetectsNonHeadProofEvenWhenHeadIsWaiting() {
        CoreEngine.Token token = new CoreEngine.Token(UUID.randomUUID(), 101);
        record R(String itemId, CoreEngine.Token taskToken, int quantity,
                 int serverInventoryBefore, int serverInventoryAfter,
                 long firstSeenTick) implements ProvenanceProofBatch.TimedReceipt { }
        java.util.List<R> pending = java.util.List.of(
                new R(DIAMOND, token, 1, 0, 1, 90),
                new R("minecraft:cobblestone", token, 1, 0, 1, 30),
                new R("minecraft:coal", token, 1, 0, 1, 99));
        assertEquals(java.util.List.of(1),
                ProvenanceProofBatch.expiredIndices(pending, 100, 40, token));
    }

    private static int credited(DropProvenanceLedger ledger, UUID breakId, String item)
            throws ReflectiveOperationException {
        var field = DropProvenanceLedger.class.getDeclaredField("totals");
        field.setAccessible(true);
        Map<UUID, Map<String, Integer>> totals =
                (Map<UUID, Map<String, Integer>>) field.get(ledger);
        return totals.getOrDefault(breakId, Map.of()).getOrDefault(item, 0);
    }

    private static final class FakeWorld implements GuardPort {
        final Map<String,Integer> inventory=new HashMap<>();
        boolean connected=true, safe;
        int replans;
        public Map<String,Integer> inventorySnapshot(){return Map.copyOf(inventory);}
        public int inventoryCount(String id){return inventory.getOrDefault(id,0);}
        public boolean hasUsablePickaxe(){return true;}
        public boolean isGuardSafetyRestored(){return safe;}
        public void stopTaskMovement(){}
        public void pauseTaskMovement(){}
        public void resumeOrReplanTaskMovement(){replans++;}
        public void stopAllMovement(){}
        public void performGuardStep(){}
        public SafetyReading readSafety(){return new SafetyReading(connected,false,false,300,300,20,true,true,false,false,false,true);}
        public void setSafetyRestored(boolean s){safe=s;}
        public void setGuardPlan(GuardPlan plan){}
    }
}
