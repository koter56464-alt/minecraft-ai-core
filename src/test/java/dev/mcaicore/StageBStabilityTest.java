package dev.mcaicore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Stage B stability regression suite:
 * - B2 Guard rescue latch & escalation
 * - C1 hotbar alignment & 60-tick eat timeout
 * - C2 ConsumptionProof / ATTRIBUTED_CONSUMPTION & container return
 * - Sensor containment (>= 20 ticks sustained emergency stop)
 * - Historical incident replays (19:14, 19:19-19:22) without fabricated raw values
 * - ARB-B10a-v1.0 stale controlEpoch rejection & B-01/B-02 regression smoke
 */
class StageBStabilityTest {

    private static final class ReplayPort implements GuardPort {
        private final List<SafetyReading> script = new ArrayList<>();
        private int cursor;
        private boolean safetyRestored;
        private boolean airSearchFailed;
        private boolean throwOnRead;
        private GuardPlan plan = GuardPlan.SAFE;
        private final Map<String, Integer> inventory = new HashMap<>();
        final List<GuardPlan> planHistory = new ArrayList<>();
        int stopTaskCalls, pauseTaskCalls, resumeCalls, stopAllCalls, routeCancels;

        void enqueue(SafetyReading... readings) {
            for (SafetyReading r : readings) script.add(r);
        }

        @Override public SafetyReading readSafety() {
            if (throwOnRead) throw new IllegalArgumentException("Invalid safety sensor values");
            int idx = Math.min(cursor, script.size() - 1);
            cursor++;
            return script.get(idx);
        }

        @Override public void setSafetyRestored(boolean restored) { safetyRestored = restored; }
        @Override public void setGuardPlan(GuardPlan next) {
            if (plan.action() != next.action() && plan.action() == GuardPlan.Action.SEEK_AIR) {
                routeCancels++;
            }
            plan = next;
            planHistory.add(next);
        }
        @Override public Map<String, Integer> inventorySnapshot() { return Map.copyOf(inventory); }
        @Override public int inventoryCount(String itemId) { return inventory.getOrDefault(itemId, 0); }
        @Override public boolean hasUsablePickaxe() { return true; }
        @Override public boolean isGuardSafetyRestored() { return safetyRestored && !airSearchFailed; }
        @Override public void stopTaskMovement() { stopTaskCalls++; }
        @Override public void pauseTaskMovement() { pauseTaskCalls++; }
        @Override public void resumeOrReplanTaskMovement() { resumeCalls++; }
        @Override public void stopAllMovement() { stopAllCalls++; plan = GuardPlan.SAFE; }
        @Override public void performGuardStep() { }
    }

    private static SafetyReading sanitizedReading(int rawAir, int food, boolean hasFood, boolean connected) {
        return new SafetyReading(
                connected, false, false,
                FabricAdapterPolicy.sanitizeAir(rawAir),
                FabricAdapterPolicy.sanitizeMaxAir(300),
                FabricAdapterPolicy.sanitizeFood(food),
                hasFood, true, false, false, true, true);
    }

    // --- Scenario 1 (A): Negative airSupply during drowning (historical 19:14 incident) ---
    @Test void scenario1_negativeAirSanitizedToSeekAirNeverFalseSafe() {
        boolean threw = false;
        try {
            new SafetyReading(true, false, false, -1, 300, 20, true, true, false, false, false, true);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw, "Raw negative air must fail SafetyReading contract");

        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        assertEquals(CoreEngine.StartOutcome.ACCEPTED,
                engine.tryStartMining("minecraft:diamond", 10, 2400).outcome());

        port.enqueue(
                sanitizedReading(0, 20, true, true),
                sanitizedReading(-1, 20, true, true),
                sanitizedReading(-20, 20, true, true));

        for (int i = 0; i < 3; i++) {
            GuardPlan p = guard.tick();
            assertEquals(CoreEngine.GuardMode.HARD_HANDOFF, p.mode());
            assertEquals(GuardPlan.Action.SEEK_AIR, p.action());
        }
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, engine.status());
        assertEquals(0, engine.elapsedTicks());
    }

    // --- Scenario 2 (B2): LOW_AIR + LOW_FOOD must NOT preempt SEEK_AIR with EAT_FOOD ---
    @Test void scenario2_lowAirWithLowFoodDoesNotPreemptSeekAirUntilRestored() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        assertEquals(CoreEngine.StartOutcome.ACCEPTED,
                engine.tryStartMining("minecraft:diamond", 10, 2400).outcome());

        port.enqueue(
                sanitizedReading(100, 10, true, true),
                sanitizedReading(121, 10, true, true),
                sanitizedReading(250, 10, true, true),
                sanitizedReading(300, 10, true, true),
                sanitizedReading(300, 10, true, true));

        assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
        assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
        assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
        assertEquals(0, port.routeCancels);
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, engine.status());

        // 1st qualifying tick (air=300): still held by latch
        assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, engine.status());

        // 2nd consecutive qualifying tick (air=300): releases SEEK_AIR, re-evaluates fresh sensors -> EAT_FOOD
        GuardPlan released = guard.tick();
        assertEquals(GuardPlan.Action.EAT_FOOD, released.action());
        assertEquals(CoreEngine.GuardMode.NONE, engine.guardMode());
    }

    // --- Scenario 3 (B2): air oscillation around 120 holds latch & GuardRoutePolicy.preserveActiveRescue ---
    @Test void scenario3_airOscillationAround120HoldsSeekAirLatchAndEmergencyResetsIt() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        assertEquals(CoreEngine.StartOutcome.ACCEPTED,
                engine.tryStartMining("minecraft:diamond", 10, 2400).outcome());

        port.enqueue(
                sanitizedReading(118, 20, true, true),
                sanitizedReading(122, 20, true, true),
                sanitizedReading(125, 20, true, true),
                sanitizedReading(118, 20, true, true));

        for (int i = 0; i < 4; i++) {
            assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
            assertEquals(CoreEngine.Status.GUARD_HANDOFF, engine.status());
        }

        // GuardRoutePolicy.preserveActiveRescue preserves route across NONE/SEEK_AIR/EAT_FOOD
        assertTrue(GuardRoutePolicy.preserveActiveRescue(
                true, new GuardPlan(CoreEngine.GuardMode.SOFT_PAUSE, GuardPlan.Action.EAT_FOOD, "LOW_FOOD"),
                true, false));
        assertFalse(GuardRoutePolicy.preserveActiveRescue(
                true, new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF, GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, "IN_LAVA"),
                true, false));

        // EMERGENCY_STOPPED resets latch
        engine.onLocalUserEmergencyStop();
        assertEquals(GuardPlan.SAFE, guard.tick());
        engine.onLocalUserClearEmergencyStop();
        port.enqueue(sanitizedReading(300, 20, true, true));
        assertEquals(GuardPlan.SAFE, guard.tick());
        assertEquals(CoreEngine.Status.IDLE, engine.status());
    }

    // --- Scenario 4 (B1 + Escalation): Unreachable air, surface breathing, 20-tick stalled escalation ---
    @Test void scenario4_unreachableAirFailsClosedAndEscalationTriggersOnStalledFallingAir() {
        AirEscapePlanner.Probe enclosed = new AirEscapePlanner.Probe() {
            @Override public boolean traversable(AirEscapePlanner.Cell c) {
                return Math.abs(c.x()) <= 1 && Math.abs(c.z()) <= 1 && c.y() >= 60 && c.y() <= 61;
            }
            @Override public boolean breathable(AirEscapePlanner.Cell c) { return false; }
        };
        assertFalse(AirEscapePlanner.find(new AirEscapePlanner.Cell(0, 60, 0), enclosed, 12, 3000).rescueRouteFound());

        // 20 consecutive ticks of falling air while submerged & NOT physically moving (even if Baritone isPathing=true)
        int stalled = 0;
        for (int t = 0; t < 19; t++) {
            stalled = FabricAdapterPolicy.updateFallingAirStalledTicks(stalled, true, 100 - t - 1, 100 - t, false);
            assertFalse(FabricAdapterPolicy.shouldEscalateSeekAir(100 - t - 1, stalled, 1, 3));
        }
        stalled = FabricAdapterPolicy.updateFallingAirStalledTicks(stalled, true, 80, 81, false);
        assertEquals(20, stalled);
        assertTrue(FabricAdapterPolicy.shouldEscalateSeekAir(80, stalled, 1, 3));

        // Physically moving resets stalled counter (do not cancel progressing route due to air trend)
        assertEquals(0, FabricAdapterPolicy.updateFallingAirStalledTicks(stalled, true, 79, 80, true));
        // air <= 0 or exhausted attempts also escalate
        assertTrue(FabricAdapterPolicy.shouldEscalateSeekAir(0, 0, 1, 3));
        assertTrue(FabricAdapterPolicy.shouldEscalateSeekAir(100, 0, 3, 3));
    }

    // --- Scenario 5 (C1): Food outside hotbar + 60-tick eat timeout ---
    @Test void scenario5_foodOutsideHotbarAndEatTimeoutPreventInfiniteSoftPause() {
        boolean[] hotbarEdible = new boolean[9];
        assertFalse(FabricAdapterPolicy.hasHotbarFood(hotbarEdible));

        assertFalse(FabricAdapterPolicy.shouldAbortEat(59));
        assertTrue(FabricAdapterPolicy.shouldAbortEat(60));

        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);
        port.enqueue(sanitizedReading(300, 10, false, true));
        assertEquals(GuardPlan.SAFE, guard.tick());
        assertEquals(CoreEngine.Status.RUNNING, engine.status());
    }

    // --- Scenario 6 (C2): ATTRIBUTED_CONSUMPTION + container return vs unknown delta ---
    @Test void scenario6_verifiedConsumptionAttributesWithoutMiningCreditAndQuarantinesUnknown() {
        ReplayPort port = new ReplayPort();
        port.inventory.put("minecraft:bread", 5);
        port.inventory.put("minecraft:mushroom_stew", 1);
        CoreEngine engine = new CoreEngine(port);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(engine, port);
        assertEquals(CoreEngine.StartOutcome.ACCEPTED,
                engine.tryStartMining("minecraft:diamond", 10, 2400).outcome());
        gate.onTaskAccepted();

        // Unknown +5 diamond chest delta remains quarantined (1 anomaly, 0 mined)
        port.inventory.put("minecraft:diamond", 5);
        assertEquals(1, gate.reconcileUnattributedChanges(Set.of()));
        assertEquals(0, engine.report().confirmedTargetCount());

        // Server-verified bread consumption (-1): ATTRIBUTED_CONSUMPTION, 0 mining credit, 0 anomaly
        port.inventory.put("minecraft:bread", 4);
        assertEquals(InventoryProvenanceGate.Attribution.ATTRIBUTED_CONSUMPTION,
                gate.onVerifiedConsumption("p-s6-bread", "minecraft:bread", 0, 0, 1L, 1L, 2L, 5, 4, 5, 4, null, 0));
        assertEquals(0, gate.reconcileUnattributedChanges(Set.of()));
        assertEquals(0, engine.report().confirmedTargetCount());
        assertEquals(CoreEngine.Status.RUNNING, engine.status());

        // Container return (mushroom_stew -> bowl): ATTRIBUTED_CONSUMPTION, 0 anomaly
        port.inventory.put("minecraft:mushroom_stew", 0);
        port.inventory.put("minecraft:bowl", 1);
        assertEquals(InventoryProvenanceGate.Attribution.ATTRIBUTED_CONSUMPTION,
                gate.onVerifiedConsumption("p-s6-stew", "minecraft:mushroom_stew", 1, 1, 1L, 1L, 2L, 1, 0, 1, 0, "minecraft:bowl", 1));
        assertEquals(0, gate.reconcileUnattributedChanges(Set.of()));
    }

    // --- Scenario 7: Sensor containment & sustained >= 20 ticks emergency stop ---
    @Test void scenario7_sensorContainmentAndSustainedEmergencyStopFor20Ticks() {
        assertFalse(FabricAdapterPolicy.isReliableReading(0, 20, 20.0f));
        assertFalse(FabricAdapterPolicy.isReliableReading(300, -1, 20.0f));
        assertFalse(FabricAdapterPolicy.isReliableReading(300, 20, Float.NaN));
        assertTrue(FabricAdapterPolicy.isReliableReading(300, 20, 20.0f));

        ReplayPort port = new ReplayPort();
        port.throwOnRead = true;
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);

        boolean threw = false;
        try {
            guard.tick();
        } catch (IllegalArgumentException expected) {
            threw = true;
            engine.onLocalUserEmergencyStop();
        }
        assertTrue(threw);
        assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, engine.status());

        // Sustained >= 20 ticks in EMERGENCY_STOPPED without movement or budget spent
        for (int t = 0; t < 25; t++) {
            assertEquals(GuardPlan.SAFE, guard.tick());
            engine.tick();
            assertEquals(CoreEngine.Status.EMERGENCY_STOPPED, engine.status());
            assertEquals(0, engine.elapsedTicks());
        }
    }

    // --- Historical 19:19-19:22 disconnect continuity + ARB-B10a-v1.0 old controlEpoch rejection ---
    @Test void historical1919DisconnectAndArbB10aOldEpochRejectedAfterHandoff() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        SessionContinuity session = new SessionContinuity(engine, guard, port);

        CoreEngine.Token preHandoffToken = engine.tryStartMining("minecraft:diamond", 10, 2400).token();
        assertNotNull(preHandoffToken);

        // 19:19-19:22 disconnect freezes budget & holds HARD_HANDOFF
        port.enqueue(sanitizedReading(300, 20, true, false));
        session.disconnectedTick();
        assertEquals(CoreEngine.Status.GUARD_HANDOFF, engine.status());
        assertEquals(0, engine.elapsedTicks());
        session.resumed();

        // ARB-B10a-v1.0: 2 safe ticks release Guard, old controlEpoch token MUST be rejected as STALE_COMMAND
        port.enqueue(sanitizedReading(300, 20, true, true), sanitizedReading(300, 20, true, true));
        guard.tick();
        guard.tick();
        assertEquals(CoreEngine.Status.RUNNING, engine.status());
        assertEquals(CoreEngine.StopResult.STALE_COMMAND, engine.stopTask(preHandoffToken));
        assertTrue(port.resumeCalls >= 1);
    }

    // --- B-01 / B-02 regression smoke ---
    @Test void b01AndB02RegressionSmokeUnchanged() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);

        // B-01: lavaNearby -> SOFT_PAUSE
        port.enqueue(new SafetyReading(true, false, true, 300, 300, 20, true, true, false, false, false, true));
        assertEquals(CoreEngine.GuardMode.SOFT_PAUSE, guard.tick().mode());
        assertEquals(CoreEngine.Status.GUARD_PAUSED, engine.status());

        // B-02: inLava with safeAnchorKnown -> HARD_HANDOFF / RETREAT_TO_SAFE_ANCHOR
        port.enqueue(new SafetyReading(true, true, true, 300, 300, 20, true, true, false, false, false, true));
        GuardPlan retreat = guard.tick();
        assertEquals(CoreEngine.GuardMode.HARD_HANDOFF, retreat.mode());
        assertEquals(GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, retreat.action());
    }

    @Test void boundedDiagnosticTraceCapsAtCapacityAndFormatsAllFields() {
        FabricAdapterPolicy.BoundedDiagnosticTrace trace =
                new FabricAdapterPolicy.BoundedDiagnosticTrace(4);
        for (int i = 0; i < 10; i++) {
            trace.record(FabricAdapterPolicy.BoundedDiagnosticTrace.format(
                    i - 5, Math.max(0, i - 5), 18.5f, 12, true,
                    new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF, GuardPlan.Action.SEEK_AIR, "LOW_AIR"),
                    7L, "goalActive=true,pathing=false,issued=true"));
        }
        assertEquals(4, trace.size());
        String last = trace.recent(1).get(0);
        assertTrue(last.contains("rawAir=4"));
        assertTrue(last.contains("mappedAir=4"));
        assertTrue(last.contains("health=18.5"));
        assertTrue(last.contains("food=12"));
        assertTrue(last.contains("headInWater=true"));
        assertTrue(last.contains("plan=HARD_HANDOFF:SEEK_AIR:LOW_AIR"));
        assertTrue(last.contains("controlEpoch=7"));
        assertTrue(last.contains("baritone=goalActive=true,pathing=false,issued=true"));
    }

    // --- P0-1 GREEN: air=0 with moved=true escalates; progressing keeps route on exhausted/blocked ascent ---
    @Test void p01_airZeroWithMovedTrueMustStillEscalate() {
        assertTrue(FabricAdapterPolicy.isRouteProgressing(true, true, false));
        assertTrue(FabricAdapterPolicy.isRouteProgressing(true, false, true));
        assertFalse(FabricAdapterPolicy.isRouteProgressing(false, true, true));

        assertEquals(FabricAdapterPolicy.SeekAirEscalation.VERTICAL_ASCENT,
                FabricAdapterPolicy.decideSeekAirEscalation(0, 0, 1, 3, true, true, true, 0));
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.RESCAN_KEEPING_ROUTE,
                FabricAdapterPolicy.decideSeekAirEscalation(0, 0, 1, 3, true, false, true, 0));
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.NONE,
                FabricAdapterPolicy.decideSeekAirEscalation(0, 0, 1, 3, true, false, true, 15));
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.KEEP_PROGRESSING_EXHAUSTED,
                FabricAdapterPolicy.decideSeekAirEscalation(50, 0, 3, 3, true, false, false, 0));
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.EXHAUSTED,
                FabricAdapterPolicy.decideSeekAirEscalation(0, 20, 3, 3, false, false, false, 0));
    }

    // --- P0-2 GREEN: fail-closed ConsumptionProof (delta -2, replay, slot, gen, window, container) ---
    @Test void p02_deltaMinusTwoAndNegativeCasesFailClosedWithoutMutatingBaseline() {
        ReplayPort port = new ReplayPort();
        port.inventory.put("minecraft:bread", 5);
        port.inventory.put("minecraft:mushroom_stew", 1);
        CoreEngine engine = new CoreEngine(port);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);
        gate.onTaskAccepted();

        // 1. Delta -2 -> UNTRUSTED_DELTA, baseline NOT updated (quarantine sees 1)
        port.inventory.put("minecraft:bread", 3);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-bad-delta", "minecraft:bread", 0, 0, 1L, 1L, 5L, 5, 3, 5, 3, null, 0));
        assertEquals(1, gate.reconcileUnattributedChanges(Set.of()));

        // Reset bread to 5 via clean state
        port.inventory.put("minecraft:bread", 5);
        gate.reconcileUnattributedChanges(Set.of());

        // 2. Slot mismatch, generation mismatch, expired (>40), future (<0) -> all UNTRUSTED_DELTA
        port.inventory.put("minecraft:bread", 4);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-slot", "minecraft:bread", 0, 1, 1L, 1L, 5L, 5, 4, 5, 4, null, 0));
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-gen", "minecraft:bread", 0, 0, 2L, 1L, 5L, 5, 4, 5, 4, null, 0));
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-exp", "minecraft:bread", 0, 0, 1L, 1L, 41L, 5, 4, 5, 4, null, 0));
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-fut", "minecraft:bread", 0, 0, 1L, 1L, -1L, 5, 4, 5, 4, null, 0));
        assertEquals(1, gate.reconcileUnattributedChanges(Set.of()));

        // 3. Valid single-use proof succeeds, replay with same proofId fails
        port.inventory.put("minecraft:bread", 3);
        assertEquals(InventoryProvenanceGate.Attribution.ATTRIBUTED_CONSUMPTION,
                gate.onVerifiedConsumption("p-once", "minecraft:bread", 0, 0, 1L, 1L, 5L, 4, 3, 4, 3, null, 0));
        port.inventory.put("minecraft:bread", 2);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-once", "minecraft:bread", 0, 0, 1L, 1L, 5L, 3, 2, 3, 2, null, 0));
        assertEquals(1, gate.reconcileUnattributedChanges(Set.of()));

        // 4. Atomic container return failure: bowl did NOT arrive -> mushroom_stew baseline NOT mutated
        port.inventory.put("minecraft:mushroom_stew", 0);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-cont", "minecraft:mushroom_stew", 0, 0, 1L, 1L, 5L, 1, 0, 1, 0, "minecraft:bowl", 1));
        assertEquals(1, gate.reconcileUnattributedChanges(Set.of()));
    }

    // --- P1-3 GREEN: atomic SEEK_AIR latch clears before next action & obeys invariant ---
    @Test void p13_atomicSeekAirLatchClearsBeforeNextActionAndObeysInvariant() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);

        port.enqueue(
                sanitizedReading(100, 10, true, true),
                sanitizedReading(300, 10, true, true),
                sanitizedReading(300, 10, true, true));

        assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
        assertTrue(guard.isSeekAirLatchActive());

        // 1st qualifying tick: latch remains true => action MUST be SEEK_AIR
        assertEquals(GuardPlan.Action.SEEK_AIR, guard.tick().action());
        assertTrue(guard.isSeekAirLatchActive());

        // 2nd qualifying tick: latch clears BEFORE choosing next action (EAT_FOOD)
        GuardPlan second = guard.tick();
        assertFalse(guard.isSeekAirLatchActive());
        assertEquals(GuardPlan.Action.EAT_FOOD, second.action());
    }

    // --- Final P0 GREEN tests ---
    @Test void finalP0_seekAirProgressingExhaustedAndAirZeroBlockedAscent() {
        // attempts=MAX + progressing -> KEEP_PROGRESSING_EXHAUSTED (no HALT, no cancel)
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.KEEP_PROGRESSING_EXHAUSTED,
                FabricAdapterPolicy.decideSeekAirEscalation(50, 0, 3, 3, true, false, false, 0));
        // air=0 + progressing + blocked ascent -> RESCAN_KEEPING_ROUTE (no cancel, 20t cooldown)
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.RESCAN_KEEPING_ROUTE,
                FabricAdapterPolicy.decideSeekAirEscalation(0, 0, 1, 3, true, false, true, 0));
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.NONE,
                FabricAdapterPolicy.decideSeekAirEscalation(0, 0, 1, 3, true, false, true, 20));
    }

    @Test void finalP0_slotMismatchProof3Actual5MustQuarantine() {
        ReplayPort port = new ReplayPort();
        port.inventory.put("minecraft:bread", 5);
        CoreEngine engine = new CoreEngine(port);
        InventoryProvenanceGate gate = new InventoryProvenanceGate(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);
        gate.onTaskAccepted();

        port.inventory.put("minecraft:bread", 4);
        assertEquals(InventoryProvenanceGate.Attribution.UNTRUSTED_DELTA,
                gate.onVerifiedConsumption("p-slot-3-vs-5", "minecraft:bread", 3, 5, 1L, 1L, 2L, 1, 0, 5, 4, null, 0));
        assertEquals(1, gate.reconcileUnattributedChanges(Set.of()));
        assertEquals(0, engine.report().confirmedTargetCount());
    }

    // --- Normative ARB-B10a-v1.0: manual #goto without engine task -> IDLE >=20 ticks, no COMPLETED ---
    @Test void finalP0_arbB10aNormativeIdleManualGotoWithoutEngineTask() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        assertEquals(CoreEngine.Status.IDLE, engine.status());
        long initialEpoch = engine.report().controlEpoch();

        // Hazard triggers HARD_HANDOFF & cancels manual #goto; controlEpoch increments
        port.enqueue(new SafetyReading(true, true, true, 300, 300, 20, true, true, false, false, false, true));
        assertEquals(CoreEngine.GuardMode.HARD_HANDOFF, guard.tick().mode());
        assertTrue(port.stopTaskCalls >= 1);
        assertTrue(engine.report().controlEpoch() > initialEpoch);

        // Rescue completes -> 2 SAFE ticks -> >= 20 ticks idle stillness, no COMPLETED
        port.enqueue(sanitizedReading(300, 20, true, true), sanitizedReading(300, 20, true, true));
        guard.tick();
        guard.tick();
        assertEquals(CoreEngine.Status.IDLE, engine.status());
        for (int t = 0; t < 25; t++) {
            port.enqueue(sanitizedReading(300, 20, true, true));
            assertEquals(GuardPlan.SAFE, guard.tick());
            assertEquals(CoreEngine.Status.IDLE, engine.status());
        }
        assertTrue(engine.status() != CoreEngine.Status.COMPLETED);
    }

    @Test void finalP0_arbB10aDocsMustContainAllSixNormativeSteps() throws Exception {
        String checklist = java.nio.file.Files.readString(java.nio.file.Path.of("docs/STAGE_B_IN_GAME_CHECKLIST.md"));
        String addendum = java.nio.file.Files.readString(java.nio.file.Path.of("docs/ROUND5_ARBITER_IN_GAME_ADDENDUM.md"));
        for (String doc : List.of(checklist, addendum)) {
            assertTrue(doc.contains("ARB-B10a-v1.0"));
            assertTrue(doc.contains("#goto"));
            assertTrue(doc.contains("HARD_HANDOFF"));
            assertTrue(doc.contains("controlEpoch"));
            assertTrue(doc.contains("SAFE"));
            assertTrue(doc.contains("20"));
            assertTrue(doc.contains("IDLE"));
            assertTrue(doc.contains("COMPLETED"));
        }
    }

    // --- Follow-up A RED: attempts=MAX, !progressing, breathableCellFound=true must NOT HALT ---
    @Test void followupA_exhaustedWithBreathableCellFoundMustReRouteNotHalt() {
        var escReady = FabricAdapterPolicy.decideSeekAirEscalation(
                80, 20, 3, 3, false, false, true, 0);
        assertTrue(escReady != FabricAdapterPolicy.SeekAirEscalation.EXHAUSTED,
                "attempts=MAX, !progressing, breathableCellFound=true must NOT emit EXHAUSTED/HALT");
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.RESCAN_CANCEL_ROUTE, escReady);

        var escCooldown = FabricAdapterPolicy.decideSeekAirEscalation(
                80, 20, 3, 3, false, false, true, 10);
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.NONE, escCooldown);

        // Only when !progressing && !vertical && !breathable is EXHAUSTED/HALT allowed:
        assertEquals(FabricAdapterPolicy.SeekAirEscalation.EXHAUSTED,
                FabricAdapterPolicy.decideSeekAirEscalation(80, 20, 3, 3, false, false, false, 0));
    }

    // --- Follow-up B GREEN (C2 server-side per-slot delta-set + gate) ---
    @Test void followupB_simultaneousDecreaseInOtherSlotMustRejectConsumptionProof() {
        // 1. Positive: bread -1 in activeSlot=3
        Map<Integer, FabricAdapterPolicy.SlotStack> beforeBread = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bread", 5));
        Map<Integer, FabricAdapterPolicy.SlotStack> afterBread = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bread", 4));
        var okBread = FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeBread, afterBread, 3, "minecraft:bread", null);
        assertTrue(okBread.valid());
        assertEquals(5, okBread.slotBefore());
        assertEquals(4, okBread.slotAfter());

        // 2. Positive: mushroom_stew -1 in activeSlot=3 + +1 bowl (registry remainder)
        Map<Integer, FabricAdapterPolicy.SlotStack> beforeStew = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:mushroom_stew", 1));
        Map<Integer, FabricAdapterPolicy.SlotStack> afterStew = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bowl", 1));
        var okStew = FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeStew, afterStew, 3, "minecraft:mushroom_stew", "minecraft:bowl");
        assertTrue(okStew.valid());
        assertEquals("minecraft:bowl", okStew.returnItemId());
        assertEquals(1, okStew.returnDelta());

        // 3. Negative: simultaneous decrease in foreign slot=5 (apple 2->1) while bread slot=3 (5->4)
        Map<Integer, FabricAdapterPolicy.SlotStack> beforeMulti = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bread", 5),
                5, new FabricAdapterPolicy.SlotStack("minecraft:apple", 2));
        Map<Integer, FabricAdapterPolicy.SlotStack> afterForeign = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bread", 4),
                5, new FabricAdapterPolicy.SlotStack("minecraft:apple", 1));
        assertFalse(FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeMulti, afterForeign, 3, "minecraft:bread", null).valid());

        // 4. Negative: second consumption of same item in slot=4
        Map<Integer, FabricAdapterPolicy.SlotStack> beforeTwoSame = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bread", 5),
                4, new FabricAdapterPolicy.SlotStack("minecraft:bread", 2));
        Map<Integer, FabricAdapterPolicy.SlotStack> afterTwoSame = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bread", 4),
                4, new FabricAdapterPolicy.SlotStack("minecraft:bread", 1));
        assertFalse(FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeTwoSame, afterTwoSame, 3, "minecraft:bread", null).valid());

        // 5. Negative: wrong remainder (diamond instead of bowl) and multiple positive deltas
        Map<Integer, FabricAdapterPolicy.SlotStack> afterWrongRem = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:diamond", 1));
        assertFalse(FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeStew, afterWrongRem, 3, "minecraft:mushroom_stew", "minecraft:bowl").valid());
        Map<Integer, FabricAdapterPolicy.SlotStack> afterMultiPos = Map.of(
                3, new FabricAdapterPolicy.SlotStack("minecraft:bowl", 1),
                6, new FabricAdapterPolicy.SlotStack("minecraft:stick", 1));
        assertFalse(FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeStew, afterMultiPos, 3, "minecraft:mushroom_stew", "minecraft:bowl").valid());
    }

    // --- Minimal Mixin Safety Patch tests (Section 4) ---
    @Test void mixinSafety1_clientSideExecutionNeverEmitsProofOrMutatesLedger() {
        assertFalse(FabricAdapterPolicy.shouldEmitServerProof(true, true));
        assertFalse(FabricAdapterPolicy.shouldEmitServerProof(false, false));
        assertTrue(FabricAdapterPolicy.shouldEmitServerProof(false, true));

        int[] spawnCalls = { 0 };
        int[] provenanceCalls = { 0 };
        boolean result = FabricAdapterPolicy.safeAddFreshEntityWithProvenance(
                true, () -> { spawnCalls[0]++; return true; }, () -> provenanceCalls[0]++);
        assertTrue(result);
        assertEquals(1, spawnCalls[0]);
        assertEquals(0, provenanceCalls[0]);
    }

    @Test void mixinSafety2_provenanceErrorDoesNotCancelOrDuplicateVanillaSpawn() {
        int[] spawnCalls = { 0 };
        boolean result = FabricAdapterPolicy.safeAddFreshEntityWithProvenance(
                false,
                () -> { spawnCalls[0]++; return true; },
                () -> { throw new IllegalStateException("provenance boom"); });
        assertTrue(result);
        assertEquals(1, spawnCalls[0]);

        // Failed addFreshEntity returns false without duplicate spawn or provenance call
        int[] spawnFalseCalls = { 0 };
        int[] provCalls = { 0 };
        assertFalse(FabricAdapterPolicy.safeAddFreshEntityWithProvenance(
                false, () -> { spawnFalseCalls[0]++; return false; }, () -> provCalls[0]++));
        assertEquals(1, spawnFalseCalls[0]);
        assertEquals(0, provCalls[0]);

        // Vanilla exception from addFreshEntity must NOT be swallowed
        boolean threw = false;
        try {
            FabricAdapterPolicy.safeAddFreshEntityWithProvenance(
                    false, () -> { throw new RuntimeException("vanilla boom"); }, () -> {});
        } catch (RuntimeException expected) {
            threw = "vanilla boom".equals(expected.getMessage());
        }
        assertTrue(threw);
    }

    @Test void mixinSafety3_disconnectAndCapabilityResetRejectOldProofsWithZeroCredit() {
        assertTrue(FabricAdapterPolicy.canTrustServerProof(FabricAdapterPolicy.ConnectionCapability.INTEGRATED_SERVER));
        assertFalse(FabricAdapterPolicy.canTrustServerProof(FabricAdapterPolicy.ConnectionCapability.CLIENT_ONLY));

        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        SessionContinuity session = new SessionContinuity(engine, guard, port);
        CoreEngine.Token preDisconnectToken = engine.tryStartMining("minecraft:diamond", 10, 2400).token();

        port.enqueue(sanitizedReading(300, 20, true, false));
        session.disconnectedTick();
        session.resumed();
        port.enqueue(sanitizedReading(300, 20, true, true), sanitizedReading(300, 20, true, true));
        guard.tick();
        guard.tick();

        // New epoch after reconnect rejects old token receipts
        assertTrue(engine.currentToken() != null && !preDisconnectToken.equals(engine.currentToken()));
        assertEquals(0, engine.report().confirmedTargetCount());
    }

    @Test void mixinSafety4_sameWorldReconnectPreservesCoreEngineAndTaskBudget() {
        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        SessionContinuity session = new SessionContinuity(engine, guard, port);

        CoreEngine.Token initial = engine.tryStartMining("minecraft:diamond", 10, 2400).token();
        port.enqueue(sanitizedReading(300, 20, true, true));
        guard.tick();
        assertEquals(1, engine.elapsedTicks());

        // Disconnect for 20 ticks: budget must NOT advance and taskId must stay identical
        for (int i = 0; i < 20; i++) {
            port.enqueue(sanitizedReading(300, 20, true, false));
            session.disconnectedTick();
        }
        assertEquals(1, engine.elapsedTicks());
        assertEquals(initial.taskId(), engine.report().taskId());

        // Reconnect to same world preserves taskId and elapsedTicks
        session.resumed();
        port.enqueue(sanitizedReading(300, 20, true, true), sanitizedReading(300, 20, true, true));
        guard.tick();
        guard.tick();
        assertEquals(CoreEngine.Status.RUNNING, engine.status());
        assertEquals(1, engine.elapsedTicks());
        assertEquals(initial.taskId(), engine.report().taskId());
    }

    // --- R1–R9: B-03 P0 SEEK_AIR Episode & Manual Priority Verification ---
    @Test void r1_100TicksExhaustedNoProgressCapsVerticalCancelAtOneAndNoPerTickAttempts() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        // Tick 1: lateral route -> air=0 with vertical exit -> 1 vertical escalation cancel
        var d0 = ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, true, true, true, true, false, false, false));
        assertTrue(d0.cancelBaritoneForVerticalEscalation());
        assertTrue(d0.holdSwimUp());

        // Tick 2: ceiling blocks vertical & no breathable cell; 100 ticks exhausted/no progress
        int totalHalt = 0;
        for (int t = 0; t < 100; t++) {
            var d = ep.step(new FabricAdapterPolicy.SeekAirInput(
                    0, true, false, false, false, false, false, false, false, false, false));
            if (d.issueHaltAndAlert()) totalHalt++;
            assertFalse(d.cancelBaritoneForVerticalEscalation());
        }
        assertEquals(1, ep.verticalCancelCount());
        assertTrue(ep.attempts() <= 3);
        assertEquals(1, totalHalt);
    }

    @Test void r2_ascentHoldsSwimUpAcrossConsecutiveTicksWithoutRepeatedCancel() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        var enter = ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, true, true, true, true, false, false, false));
        assertTrue(enter.cancelBaritoneForVerticalEscalation());
        assertTrue(enter.holdSwimUp());

        for (int t = 0; t < 15; t++) {
            var stay = ep.step(new FabricAdapterPolicy.SeekAirInput(
                    0, true, t % 2 == 0, false, false, false, true, true, false, false, false));
            assertTrue(stay.holdSwimUp());
            assertFalse(stay.cancelBaritoneForVerticalEscalation());
            assertFalse(stay.cancelBaritoneForReroute());
            assertFalse(stay.issueBaritoneReroute());
        }
        assertEquals(1, ep.verticalCancelCount());
        assertEquals(0, ep.attempts());
    }

    @Test void r3_attemptsIncrementsOnlyOnRouteIssuanceAndResetsOnlyOnI2Release() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        // Route 1 issued (vertical=false, breathable=true)
        var r1 = ep.step(new FabricAdapterPolicy.SeekAirInput(
                100, true, false, false, false, false, false, true, false, false, false));
        assertTrue(r1.issueBaritoneReroute());
        assertEquals(1, ep.attempts());

        // Progressing ticks do NOT increment attempts
        ep.step(new FabricAdapterPolicy.SeekAirInput(
                90, true, true, true, true, true, false, true, false, false, false));
        assertEquals(1, ep.attempts());

        // Switch to ascent then back to ceiling re-route -> attempts=2 (not reset!)
        ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, true, true, true, true, false, false, false));
        var r2 = ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, false, false, false, true, false, false, false));
        assertTrue(r2.issueBaritoneReroute());
        assertEquals(2, ep.attempts());

        // Transient SAFE (safetyRestored=false) must NOT reset attempts
        ep.onGuardActionExit(GuardPlan.Action.NONE, false);
        assertEquals(2, ep.attempts());

        // Confirmed I2 release (safetyRestored=true) resets attempts for next episode
        ep.onGuardActionExit(GuardPlan.Action.NONE, true);
        assertEquals(0, ep.attempts());
        assertEquals(0, ep.verticalCancelCount());
    }

    @Test void r4_unrecoverableConjunctionFiresSingleShotHaltAndAlert() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        var d1 = ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, false, false, false, false, false, false, false));
        assertTrue(d1.issueHaltAndAlert());
        for (int t = 0; t < 20; t++) {
            var d = ep.step(new FabricAdapterPolicy.SeekAirInput(
                    0, true, false, false, false, false, false, false, false, false, false));
            assertFalse(d.issueHaltAndAlert());
        }
        assertEquals(1, ep.haltCount());
    }

    @Test void r5_dynamicCeilingReleasesSwimUpBeforeRerouteAndPreservesProgressingLateralAndLatch() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, false, false, true, true, false, false, false));
        assertTrue(ep.isAscentMode());
        assertTrue(ep.isSwimUpOverrideActive());

        // Ceiling appears dynamically while breathable cell exists -> release swim-up first, then reroute
        var ceil = ep.step(new FabricAdapterPolicy.SeekAirInput(
                40, true, false, false, false, false, false, true, false, false, false));
        assertTrue(ceil.releaseSwimUpFirst());
        assertFalse(ceil.holdSwimUp());
        assertTrue(ceil.issueBaritoneReroute());
        assertFalse(ep.isSwimUpOverrideActive());

        // Progressing lateral route with air > 0 is preserved & Guard latch stays active
        var prog = ep.step(new FabricAdapterPolicy.SeekAirInput(
                80, true, true, true, true, true, true, true, false, false, false));
        assertFalse(prog.cancelBaritoneForVerticalEscalation());
        assertFalse(prog.cancelBaritoneForReroute());

        ReplayPort port = new ReplayPort();
        CoreEngine engine = new CoreEngine(port);
        GuardV1 guard = new GuardV1(engine, port);
        engine.tryStartMining("minecraft:diamond", 10, 2400);
        port.enqueue(sanitizedReading(80, 20, true, true), sanitizedReading(150, 20, true, true));
        guard.tick();
        guard.tick();
        assertTrue(guard.isSeekAirLatchActive());
    }

    @Test void r6_50TicksOscillatingStateNoFalseResetAndVerticalCancelAtMostOnce() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        boolean routeActive = false;
        for (int t = 0; t < 50; t++) {
            boolean vert = (t % 3 == 0);
            boolean breath = (t % 2 == 0);
            boolean moved = (t % 4 == 1);
            int air = (t % 5 == 0) ? 0 : 80;
            var d = ep.step(new FabricAdapterPolicy.SeekAirInput(
                    air, true, moved, moved, routeActive, routeActive, vert, breath, false, false, false));
            if (d.cancelBaritoneForVerticalEscalation() || d.cancelBaritoneForReroute()) routeActive = false;
            if (d.issueBaritoneReroute()) routeActive = true;
            // Transient SAFE tick without I2 release must not reset episode
            if (t == 25) ep.onGuardActionExit(GuardPlan.Action.NONE, false);
        }
        assertTrue(ep.isEpisodeActive());
        assertTrue(ep.verticalCancelCount() <= 1);
    }

    @Test void r7_strictOrderingCancelBeforeSwimUpAndReleaseBeforeRerouteNeverSimultaneous() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        // Active Baritone route -> critical vertical escalation
        boolean routeIssued = true;
        var toAscent = ep.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, false, false, routeIssued, true, true, true, false, false, false));
        assertTrue(toAscent.cancelBaritoneForVerticalEscalation());
        assertTrue(toAscent.holdSwimUp());
        routeIssued = false; // cancelled before activating swim-up
        assertFalse(routeIssued && ep.isSwimUpOverrideActive());

        // Dynamic ceiling -> release swim-up BEFORE issuing Baritone reroute
        var toReroute = ep.step(new FabricAdapterPolicy.SeekAirInput(
                20, true, false, false, routeIssued, false, false, true, false, false, false));
        assertTrue(toReroute.releaseSwimUpFirst());
        assertTrue(toReroute.issueBaritoneReroute());
        assertFalse(ep.isSwimUpOverrideActive());
    }

    @Test void r8_emergencyDeathGuiDisconnectActionChangeAndManualTakeoverReleaseSwimUpSameTick() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        // 1. Manual takeover
        ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, false, false));
        assertTrue(ep.isSwimUpOverrideActive());
        var manual = ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, true, false, false));
        assertTrue(manual.releaseSwimUpFirst());
        assertFalse(manual.holdSwimUp());
        assertFalse(ep.isSwimUpOverrideActive());

        // 2. GUI open
        ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, false, false));
        var gui = ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, true, false));
        assertTrue(gui.releaseSwimUpFirst());
        assertFalse(ep.isSwimUpOverrideActive());

        // 3. Death/respawn
        ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, false, false));
        var death = ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, false, true));
        assertTrue(death.releaseSwimUpFirst());
        assertFalse(ep.isSwimUpOverrideActive());

        // 4. GuardAction change
        ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, false, false));
        assertTrue(ep.onGuardActionExit(GuardPlan.Action.EAT_FOOD, false));
        assertFalse(ep.isSwimUpOverrideActive());

        // 5. F8 / disconnect reset
        ep.step(new FabricAdapterPolicy.SeekAirInput(0, true, false, false, false, false, true, true, false, false, false));
        ep.resetOnReleaseOrEmergency();
        assertFalse(ep.isSwimUpOverrideActive());
    }

    @Test void r9_zeroDeltaYFreeGeometryNoFalseStallAndAirZeroImmediateAndPhaseReset() {
        var ep = new FabricAdapterPolicy.SeekAirEpisode(3);
        // Ascent with verticalAscentViable=true and deltaY=0 (!moved) for 25 ticks -> no false stall
        ep.step(new FabricAdapterPolicy.SeekAirInput(80, true, false, false, false, false, true, true, false, false, false));
        for (int t = 0; t < 25; t++) {
            ep.step(new FabricAdapterPolicy.SeekAirInput(80 - t, true, false, false, false, false, true, true, false, false, false));
            assertEquals(0, ep.phaseStagnationTicks());
            assertTrue(ep.isAscentMode());
        }

        // Normal falling air requires N=20 ticks without progress
        var ep2 = new FabricAdapterPolicy.SeekAirEpisode(3);
        ep2.step(new FabricAdapterPolicy.SeekAirInput(100, true, false, false, false, false, false, true, false, false, false)); // issues route 1
        for (int t = 1; t <= 19; t++) {
            var d = ep2.step(new FabricAdapterPolicy.SeekAirInput(
                    100 - t, true, false, false, true, true, false, true, false, false, false));
            assertEquals(t, ep2.phaseStagnationTicks());
            assertFalse(d.issueBaritoneReroute());
        }
        // Tick 20 triggers reroute and resets phaseStagnationTicks
        var stall20 = ep2.step(new FabricAdapterPolicy.SeekAirInput(
                80, true, false, false, true, true, false, true, false, false, false));
        assertTrue(stall20.issueBaritoneReroute());
        assertEquals(0, ep2.phaseStagnationTicks());

        // air==0 triggers immediate critical escalation on tick 1 without waiting N=20
        var ep3 = new FabricAdapterPolicy.SeekAirEpisode(3);
        var crit = ep3.step(new FabricAdapterPolicy.SeekAirInput(
                0, true, true, true, true, true, true, true, false, false, false));
        assertTrue(crit.cancelBaritoneForVerticalEscalation());
        assertTrue(crit.holdSwimUp());
    }
}
