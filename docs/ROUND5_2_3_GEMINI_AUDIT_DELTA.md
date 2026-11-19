# Minecraft AI Core — Round 5.2.3 CANDIDATE (Gemini follow-up)

**Status: NOT ARBITRATED. Stage B remains NOT ACCEPTED. Codex/MCP remains OFF.**

Frozen baseline: Round 5.2.2 = 60 PASS / 0 FAIL / 1 DISABLED, Java 21 offline runner. None of the frozen `CoreEngine`, `WorldPort`, `GuardPort`, `GuardV1`, `SafetyReading` or `GuardPlan` APIs were changed.

## Verified red → green (actual Java 21)

- With two extra ledger regressions and BEFORE the ledger fix: `checks/round5.2.3-red-gemini-ledger.log` => **60 PASS / 2 FAIL / 1 DISABLED**, exit 1. Failing methods: `lateReplayOfLiveMergedTraceReportsConflictingBreak` and `lateReplayOfExhaustedTraceDoesNotBlockRemainingCleanTrace`.
- After the ledger fix, two tests pass; three NEW pure GuardRoutePolicy checks were added. `checks/round5.2.3-green-final.log` => **65 PASS / 0 FAIL / 1 DISABLED**. Every protected Round 5.2.2 test remains passing.
- Java 21 checks do NOT compile Fabric, run Baritone, or prove in-game behavior.

## Changes

1. `DropProvenanceLedger.confirmPickup`: preflight now walks **all LIVE traces** before allocating any partial pickup. A live quarantined break returns `CONFLICTING_BREAK_REPLAY` instead of `UNPROVEN_ENTITY_LINK`. An exhausted trace (`remaining == 0`) is ignored. Only the diagnostic flag changes on a failed confirmation: per-entity trace, totals, remaining and quarantine sets are not modified. The old duplicated checks inside the allocation loop were deleted; per-break quantity caps still checked before commit. `containsUntrustedOrigin` used by merge likewise ignores exhausted traces.
2. `GuardRoutePolicy` is a small additive Java 21 policy, actually called by the Fabric adapter, with three focused tests. While a verified `RETREAT_TO_SAFE_ANCHOR` route remains in progress, neither `LAVA_NEARBY` nor the first (or second) `SAFE` policy result may cancel it or release Guard before reaching the destination. A higher-priority Guard action can still interrupt it. Sensor revalidation must also report safe for two ticks. This is a policy assertion only; actual Baritone navigation remains UNTESTED.
3. `FabricWorldPort`: tracks guard route destination; finishes/cancels route on arrival; cancels and permits a fresh attempt if destination loses safety; `alertNoSafeRoute` resets `guardRouteIssued` and destination. `isGuardSafetyRestored` requires the verified retreat target to be reached (and no unresolved route), preventing premature handoff release. `RETURN_HOME` request clears in `setGuardPlan` on arrival, not `readSafety`; pressing F10 while already home does not latch another request.
4. `MinecraftAiCoreClient`: **no change** to `InputConstants.isKeyDown(InputConstants.KEY_F8)`. Minecraft 26.3 published source `InputQuirks.isQuitShortcutDown()` itself calls `InputConstants.isKeyDown(int)`; Gemini's assertion that a window argument is mandatory is contradicted by that source. See https://mc-packet-reference.netlify.app/26.x/source/net/minecraft/client/input/inputquirks/ . Actual API compatibility must still be established by the JDK 25 compile log.
5. `fabric/build.gradle`: **no change** to `compileJava.options.release = 25`; Java 25 is required for Minecraft 26.3 bytecode. Reverting to 21 merely to manufacture a compilation error would be unsound; red-to-green for Fabric remains unobserved until a real Gradle run.

## Remaining blockers / important limits

- `checks/round5.2.3-fabric-preflight.log`: exit **3**, only JDK 21 installed, **NO Gradle/Fabric compiler execution**. No claim of `BUILD SUCCESSFUL` or verified mappings/Mixins.
- Guard logic has Java-policy tests, but `FabricWorldPort` cannot be linked with the Java 21 runner; its real callbacks, Baritone path ownership, F10 handling and route recovery require an actual 26.3 Minecraft run.
- `BaritonePauseProcess`, server Mixins and `InputConstants` still require a full compile and in-game proof chain. External Paper provenance and Stage C route reconstruction remain open.
- The previous 60 tests remain the accepted baseline; 65 tests are candidate-only until independent arbitration.

## Windows verification (when JDK 25 + Gradle 9 are installed)

From project root:

```powershell
powershell -ExecutionPolicy Bypass -File .\fabric\generate-wrapper.ps1
powershell -ExecutionPolicy Bypass -File .\fabric\build-windows.ps1
```

Collect `checks/fabric-gradle-windows.log` and client/server `latest.log`. Reproduce B-02 (lava → edge → SAFE while still moving → anchor), F10 arriving home then freely walking away, and an invalidated retreat anchor. Do not claim these checks passed until the logs demonstrate them.
