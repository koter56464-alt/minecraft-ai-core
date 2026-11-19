# Minecraft AI Core — Round 5.2.2 / Argon audit corrections

2026-11-16 · **Stage B NOT ACCEPTED. Codex/MCP OFF.** The frozen CoreEngine / WorldPort / GuardV1 public APIs, versions and Stage D disabled check remain unchanged.

## Evidence (all actually executed, Java 21 isolation only)

| Step | PASS | FAIL | DISABLED | Evidence |
|---|---:|---:|---:|---|
| Unmodified 5.2.1 archive | 54 | 0 | 1 | `checks/round5.2.2-baseline.log` |
| Three Argon-style attacks before fixes | 54 | 3 | 1 | `checks/round5.2.2-red-argon.log` (exit_code=1) |
| After ledger fixes + fourth replay-after-merge attack + two receipt-batch checks | **60** | **0** | **1** | `checks/round5.2.2-green-final.log` |
| Fabric build attempt | — | — | — | `checks/fabric-gradle-local.log`: **preflight exit 3**, Java 21; NO Gradle compilation |

Runner: `./run-offline-checks.sh` (JDK 21 `javac --release 21` with test shims; **not JUnit 5, Gradle or Minecraft**). JSON and shell scripts passed syntax checks. Fabric classes remain **uncompiled and untested** against MC 26.3.

### Domain: `DropProvenanceLedger`

1. `linkDropFromAuthoritativeEvent` rejects an item missing from authoritative `expectations`. No trace is created. This does **not** reject an oversized stack of a *known* item on link: the protected 5.2.1 contracts `overExpectedLootMustLeaveRemainingAndTotalsUnchanged` and Gemini's `failedConfirmPickupDoesNotMutateRemainingOrTotals` deliberately assert that those traces may be linked and that safe partial pickups may still be credited. Tightening `count > range.max()` here would break the frozen 54; enforcing the limit at `confirmPickup` is intentional.
2. `mergeDropEntities` refuses and quarantines both UUIDs if **any** origin trace has a conflicting break replay or no valid oracle mapping; self-merges quarantine the existing UUID.
3. `confirmPickup` preflights **all** traces of a mixed-origin entity *before* partial allocation, including traces that would not be consumed by the requested quantity. Untrusted mixed stacks receive `FLAGGED` and zero credit; trace quantities, totals and linked identities remain unchanged (only flags/quarantine can change).
4. New executable tests: `taintedBreakTraceInMergedStackMustRejectPartialPickup`, `linkDropRejectsItemMissingFromOracleExpectations`, `selfMergeQuarantinesEntityAndRejectsSubsequentPickup`, `replayTaintsAlreadyMergedStackEvenWhenPartialPickupStartsClean`.

### Fabric integration: targeted source corrections, not compiled

- `fabric/build.gradle`: both `compileJava` (server Mixins and Java 25 Minecraft class references) and `compileClientJava` now target **25**. The standalone root Java 21 domain compilation remains unchanged. This matches Fabric's official 26.3 example: https://github.com/FabricMC/fabric-example-mod/blob/26.3/build.gradle
- `FabricWorldPort.readSafety` clears the F10 return request **when at home**, before Guard chooses SAFE, and `nearbyLedge` checks physical collision shapes instead of `isSolidRender`.
- `FabricWorldPort.setGuardPlan` retains an active `RETREAT_TO_SAFE_ANCHOR` route across a transition from `IN_LAVA` to `LAVA_NEARBY` while the engine still owns HARD_HANDOFF; a later fully SAFE/other hazard transition cancels it normally. Real Baritone path behavior remains to be tested.
- `IntegratedServerProvenance` separates a short **break-arming** window (Baritone MineProcess active) from the active **pickup-confirmation** task token. Existing `ENTITY_TASK` links remain eligible during vanilla pickup delay after MineProcess stops, but only while `CoreEngine.currentToken()` is valid. New session/disconnect clears both windows.
- `MinecraftAiCoreClient.processServerProofs` uses additive `ProvenanceProofBatch` (Java 21) to select interleaved receipt chains of the same item, preserving receipts for other items. Two executable tests assert `[diamond, stone, diamond]` selection and rejection of a discontinuous same-item chain. In-game inventory-sync ordering still requires verification.
- Test attribution and remote-provenance documentation corrected.

## Unresolved / DO NOT MARK ACCEPTED

1. Java 25 / Gradle 9 / Loom / MC 26.3 compilation and Mixins (input mapping, injection targets, `require=0`, actual spawns) not run here.
2. The singleplayer server pipeline still does not cryptographically prove **Baritone-owned** breaks, only a player-scoped active MineProcess window. Needs controlled in-game proof and explicit acceptance policy.
3. Multiplayer Paper requires an owner-approved trusted plugin/protocol. The JVM-local integrated server implementation does not work on Paper.
4. HARD_HANDOFF restoration requires Stage C; Guard is not guaranteed invulnerable. All real in-game checklist entries remain unchecked.
5. Stage D `commandId` replay test intentionally remains disabled. No claim of token savings.

## Windows collection (run from project root with JDK25 + Gradle9)

```powershell
java -version
javac -version
gradle --version
powershell -ExecutionPolicy Bypass -File .\fabric\generate-wrapper.ps1
powershell -ExecutionPolicy Bypass -File .\fabric\build-windows.ps1
```

Validate `fabric/libs/baritone-api-fabric-1.20.0.jar` SHA-256 equals `49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6` before building. Send the actual `checks/fabric-gradle-windows.log` **even if it fails**. A real `BUILD SUCCESSFUL` would settle compilation only, not in-game/provenance acceptance.
