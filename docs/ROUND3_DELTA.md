# One-page Round 3 delta

**Frozen:** CoreEngine.java, WorldPort.java, old StageA/2 tests, Stage D disabled red.

**New domain:** GuardPort, SafetyReading, GuardPlan, GuardV1, InventoryProvenanceGate.

**New test:** StageBContractTest (15 scenarios, passing against fake WorldPort via Java 21 offline runner). Total 26/26 PASS, Stage D 1 expected disabled/red.

**New Fabric skeleton:** `fabric/` build files, `BaritonePauseProcess`, `FabricWorldPort`, `MinecraftAiCoreClient` with trusted F6/F7/F8/F9/F10 local test controls.

**Provenance rule:** known chest +5 then verified mining +1 credits 1. Missing chest event +5 then verified +1 quarantines all +6, credits 0, prevents false task completion. Future clean +1 then credits 1. This is a conservative B rule, *not* Stage D block-break cap.

**Still missing:** actual Fabric compile (JDK 25, Loom), real event-source verification, route replanning, world test logs. Codex OFF; no measured percentage promises.
