package dev.mcaicore;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** New Round 5 domain regressions; no claim of Fabric/in-game integration. */
class Round5RegressionTest {
    private static final String DIAMOND = "minecraft:diamond";

    @Test void emergencyClearReappliesIdenticalDangerousGuardPlan() {
        World w = new World();
        CoreEngine engine = new CoreEngine(w);
        GuardV1 guard = new GuardV1(engine, w);
        w.inLava = true;
        guard.tick();
        assertEquals(1, w.planUpdates);
        assertEquals(GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, w.plan.action());
        engine.onLocalUserEmergencyStop();
        guard.tick();
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, engine.status());
        engine.onLocalUserClearEmergencyStop();
        guard.tick();
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, engine.status());
        assertEquals(GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, w.plan.action());
        assertEquals(2, w.planUpdates);
    }

    @Test void emergencyClearReappliesSameSoftPausePlan() {
        World w = new World();
        w.lavaNearby = true;
        CoreEngine engine = new CoreEngine(w);
        GuardV1 guard = new GuardV1(engine, w);
        guard.tick();
        assertEquals(GuardPlan.Action.NONE, w.plan.action());
        engine.onLocalUserEmergencyStop();
        guard.tick();
        engine.onLocalUserClearEmergencyStop();
        guard.tick();
        assertEquals(CoreEngine.Status.GUARD_PAUSED, engine.status());
        assertEquals(CoreEngine.GuardMode.SOFT_PAUSE, w.plan.mode());
        assertEquals(2, w.planUpdates);
    }

    @Test void conflictingBreakReplayCannotReplaceOriginalLootCap() {
        DropProvenanceLedger ledger = new DropProvenanceLedger();
        UUID block = UUID.randomUUID();
        var original = new DropProvenanceLedger.BreakRecord(block,"overworld","diamond_ore","silk0",10);
        var forged = new DropProvenanceLedger.BreakRecord(block,"nether","diamond_block","fortune99",11);
        ledger.noteBreak(original, r -> Map.of(DIAMOND,new DropProvenanceLedger.Range(0,1)));
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        assertTrue(ledger.linkDropFromAuthoritativeEvent(first,block,DIAMOND,1));
        ledger.noteBreak(forged, r -> Map.of(DIAMOND,new DropProvenanceLedger.Range(0,64)));
        // A contradiction taints this break, including pre-linked entities.
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,ledger.confirmPickup(first,DIAMOND,1,true));
        assertFalse(ledger.linkDropFromAuthoritativeEvent(second,block,DIAMOND,1));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,ledger.confirmPickup(second,DIAMOND,1,true));
        assertTrue(ledger.hasAnomaly());
    }

    @Test void identicalBreakReplayDoesNotReinvokeOracle() {
        DropProvenanceLedger ledger = new DropProvenanceLedger();
        var record = new DropProvenanceLedger.BreakRecord(UUID.randomUUID(),"overworld","ore","tool",7);
        AtomicInteger calls = new AtomicInteger();
        DropProvenanceLedger.LootOracle oracle = r -> {
            calls.incrementAndGet();
            return Map.of(DIAMOND, new DropProvenanceLedger.Range(0,1));
        };
        ledger.noteBreak(record, oracle);
        ledger.noteBreak(record, r -> { throw new AssertionError("oracle must not be re-invoked"); });
        assertEquals(1, calls.get());
        assertFalse(ledger.hasAnomaly());
    }

    @Test void invalidOracleDoesNotAuthorizeEntity() {
        DropProvenanceLedger ledger = new DropProvenanceLedger();
        var record = new DropProvenanceLedger.BreakRecord(UUID.randomUUID(),"overworld","ore","tool",2);
        Map<String, DropProvenanceLedger.Range> invalid = new HashMap<>();
        invalid.put(DIAMOND, null);
        ledger.noteBreak(record, r -> invalid);
        UUID entity = UUID.randomUUID();
        assertFalse(ledger.linkDropFromAuthoritativeEvent(entity,record.breakId(),DIAMOND,1));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,ledger.confirmPickup(entity,DIAMOND,1,true));
        assertTrue(ledger.hasAnomaly());
    }

    @Test void failedInventoryVerificationCannotCreditPickup() {
        DropProvenanceLedger ledger = new DropProvenanceLedger();
        var record = new DropProvenanceLedger.BreakRecord(UUID.randomUUID(),"overworld","ore","tool",5);
        ledger.noteBreak(record,r -> Map.of(DIAMOND,new DropProvenanceLedger.Range(1,1)));
        UUID entity = UUID.randomUUID();
        assertTrue(ledger.linkDropFromAuthoritativeEvent(entity,record.breakId(),DIAMOND,1));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,ledger.confirmPickup(entity,DIAMOND,1,false));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,ledger.confirmPickup(entity,DIAMOND,1,true));
        assertEquals(DropProvenanceLedger.Receipt.DUPLICATE,ledger.confirmPickup(entity,DIAMOND,1,true));
    }

    private static final class World implements GuardPort {
        boolean inLava, lavaNearby, safe;
        int planUpdates;
        GuardPlan plan = GuardPlan.SAFE;
        public Map<String,Integer> inventorySnapshot() { return Map.of(); }
        public int inventoryCount(String item) { return 0; }
        public boolean hasUsablePickaxe() { return true; }
        public boolean isGuardSafetyRestored() { return safe; }
        public void stopTaskMovement() {}
        public void pauseTaskMovement() {}
        public void resumeOrReplanTaskMovement() {}
        public void stopAllMovement() { plan = GuardPlan.SAFE; }
        public void performGuardStep() {}
        public SafetyReading readSafety() {
            return new SafetyReading(true, inLava, lavaNearby, 300, 300, 20,
                    true, true, false, false, false, true);
        }
        public void setSafetyRestored(boolean restored) { safe = restored; }
        public void setGuardPlan(GuardPlan newPlan) { plan = newPlan; planUpdates++; }
    }
}
