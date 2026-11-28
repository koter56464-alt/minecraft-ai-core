package dev.mcaicore;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Round 4 reproductions of the five missing Gemini scenarios; not Gemini's original file. */
class Round3AttackTest {
    @Test void guardReleaseCannotResurrectTimedOutTask() {
        SimWorld w = new SimWorld();
        CoreEngine e = new CoreEngine(w);
        e.tryStartMining("diamond", 10, 1);
        e.tick();
        assertEquals(CoreEngine.Status.TIMEOUT_STOPPED, e.status());
        e.hardHandoffToGuard();
        w.safe = true;
        e.tick();
        assertEquals(CoreEngine.Status.TIMEOUT_STOPPED, e.status());
        assertEquals(0, w.resumes);
    }
    @Test void reportAfterLocalEmergencyClearDoesNotMisreportRunning() {
        SimWorld w = new SimWorld();
        CoreEngine e = new CoreEngine(w);
        e.tryStartMining("diamond", 2, 100);
        w.items.put("diamond", 1);
        e.onVerifiedMiningPickup("diamond");
        e.tick();
        assertEquals(1, e.confirmedMined("diamond"));
        assertEquals(1, e.elapsedTicks());
        e.onLocalUserEmergencyStop();
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, e.report().status());
        e.onLocalUserClearEmergencyStop();
        assertEquals(CoreEngine.Status.IDLE, e.report().status());
        assertNull(e.report().taskId());
        // Aborted task report keeps the counters until the NEXT accepted start.
        assertEquals(1, e.report().confirmedTargetCount());
        assertEquals(1, e.report().elapsedTicks());
    }
    @Test void tokenBeforeEmergencyAndClearCanNeverStopNextTask() {
        SimWorld w = new SimWorld();
        CoreEngine e = new CoreEngine(w);
        CoreEngine.Token old = e.tryStartMining("diamond", 3, 100).token();
        e.onLocalUserEmergencyStop();
        e.onLocalUserClearEmergencyStop();
        e.tryStartMining("iron", 3, 100);
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, e.stopTask(old));
        assertEquals(CoreEngine.Status.RUNNING, e.status());
    }
    @Test void airRescueFindsSideTunnelUnderSolidCeiling() {
        AirEscapePlanner.Cell origin = new AirEscapePlanner.Cell(0, 40, 0);
        AirEscapePlanner.Result result = AirEscapePlanner.find(origin, new AirEscapePlanner.Probe() {
            @Override public boolean traversable(AirEscapePlanner.Cell c) {
                return c.y() == 40 && c.z() == 0 && c.x() >= 0 && c.x() <= 4;
            }
            @Override public boolean breathable(AirEscapePlanner.Cell c) {
                return c.x() == 4 && c.y() == 40 && c.z() == 0;
            }
        }, 8, 256);
        assertTrue(result.rescueRouteFound());
        assertEquals(new AirEscapePlanner.Cell(4, 40, 0), result.target());
    }
    @Test void safeAnchorRejectsNearbyHostileAndCliff() {
        assertFalse(SafeAnchorPolicy.acceptable(anchor(true, true), 0, 64, 0,
                failed -> assertEquals("HOSTILE_MOB_NEARBY", failed)));
        assertFalse(SafeAnchorPolicy.acceptable(anchor(false, true), 0, 64, 0,
                failed -> assertEquals("UNSAFE_LEDGE", failed)));
        assertTrue(SafeAnchorPolicy.acceptable(anchor(false, false), 0, 64, 0,
                failed -> fail("Unexpected HOME rejection: " + failed)));
    }
    @Test void softPauseUnpauseSoftPauseKeepsTaskBudgetFrozen() {
        SimWorld w = new SimWorld();
        CoreEngine e = new CoreEngine(w);
        e.tryStartMining("diamond", 3, 100);
        e.softPauseForGuard();
        e.tick(); e.tick();
        assertEquals(0, e.elapsedTicks());
        w.safe = true;
        e.tick();
        assertEquals(CoreEngine.Status.RUNNING, e.status());
        w.safe = false;
        e.softPauseForGuard();
        e.tick();
        assertEquals(0, e.elapsedTicks());
        assertEquals(2, w.pauses);
        assertEquals(1, w.resumes);
    }
    @Test void disconnectedGuardDoesNotConsumeBudget() {
        SimWorld w = new SimWorld();
        CoreEngine e = new CoreEngine(w);
        GuardV1 guard = new GuardV1(e, w);
        e.tryStartMining("diamond", 3, 10);
        w.connected = false;
        for (int i=0; i<20; i++) guard.tick();
        assertEquals(0, e.elapsedTicks());
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, e.status());
    }
    @Test void unverifiedChestThenOneLegitimatePickupCountsOnlyOne() {
        SimWorld w = new SimWorld();
        CoreEngine e = new CoreEngine(w);
        InventoryProvenanceGate g = new InventoryProvenanceGate(e,w);
        e.tryStartMining("diamond", 3, 100); g.onTaskAccepted();
        w.items.put("diamond", 5);
        assertEquals(1, g.reconcileUnattributedChanges());
        w.items.put("diamond", 6);
        assertEquals(InventoryProvenanceGate.Attribution.CREDITED,
                g.onVerifiedMiningPickup("diamond", 5, 1));
        assertEquals(1, e.confirmedMined("diamond"));
    }
    @Test void provenanceRejectsDuplicateAndLootOverflowWithoutClipping() {
        DropProvenanceLedger ledger = new DropProvenanceLedger();
        UUID block = UUID.randomUUID(), drop = UUID.randomUUID(), extra = UUID.randomUUID();
        ledger.noteBreak(new DropProvenanceLedger.BreakRecord(block,"overworld","diamond_ore","fortune0",1),
                r -> Map.of("diamond", new DropProvenanceLedger.Range(1,1)));
        assertTrue(ledger.linkDropFromAuthoritativeEvent(drop,block,"diamond",1));
        assertEquals(DropProvenanceLedger.Receipt.VERIFIED_MINING,
                ledger.confirmPickup(drop,"diamond",1,true));
        assertEquals(DropProvenanceLedger.Receipt.DUPLICATE,
                ledger.confirmPickup(drop,"diamond",1,true));
        assertTrue(ledger.linkDropFromAuthoritativeEvent(extra,block,"diamond",1));
        assertEquals(DropProvenanceLedger.Receipt.FLAGGED,
                ledger.confirmPickup(extra,"diamond",1,true));
        assertTrue(ledger.flags().contains(DropProvenanceLedger.Flag.OVER_EXPECTED_LOOT));
    }
    private static SafeAnchorPolicy.Probe anchor(boolean mobs,boolean ledge) {
        return new SafeAnchorPolicy.Probe() {
            public boolean loaded(int x,int y,int z){return true;}
            public boolean solidFloor(int x,int y,int z){return true;}
            public String feetAndHeadFailure(int x,int y,int z){return null;}
            public String fluidFailure(int x,int y,int z,int r){return null;}
            public boolean hostileMobWithin(int x,int y,int z,int r){return mobs;}
            public String ledgeFailure(int x,int y,int z,int r,int d){return ledge ? "UNSAFE_LEDGE" : null;}
        };
    }
    private static final class SimWorld implements GuardPort {
        final Map<String,Integer> items = new HashMap<>();
        boolean safe, connected = true;
        int pauses, resumes, stops;
        public Map<String,Integer> inventorySnapshot(){return new HashMap<>(items);}
        public int inventoryCount(String id){return items.getOrDefault(id,0);}
        public boolean hasUsablePickaxe(){return true;}
        public boolean isGuardSafetyRestored(){return safe;}
        public void stopTaskMovement(){stops++;}
        public void pauseTaskMovement(){pauses++;}
        public void resumeOrReplanTaskMovement(){resumes++;}
        public void stopAllMovement(){stops++;}
        public void performGuardStep(){}
        public SafetyReading readSafety(){return new SafetyReading(connected,false,false,250,300,20,true,true,false,false,false,false);}
        public void setSafetyRestored(boolean s){safe=s;}
        public void setGuardPlan(GuardPlan p){}
    }
}
