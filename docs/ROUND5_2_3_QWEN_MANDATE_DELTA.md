# Minecraft AI Core — Round 5.2.3 Qwen mandate follow-up (candidate, NOT ACCEPTED)

Base: actual `minecraft-ai-core-round5.2.3-gemini-candidate.zip`; no API renames or version changes. Round 5.2.2 verified source was also checked separately. Previous 65 JDK21 checks pass independently before follow-up.

## Actual evidence
- Original 5.2.2 + first two ledger regressions: `checks/round5.2.3-ledger-red-from-5.2.2.log`: 60 PASS / 2 FAIL / 1 DISABLED, *prior genuine Round 5.2.3 RED log*.
- 5.2.3 source before new tests: `checks/round5.2.3-candidate-65-green.log`: 65 PASS / 0 FAIL / 1 DISABLED.
- New Qwen follow-up Java 21 test methods before corresponding helper methods: `checks/round5.2.3-qwen-followup-red.log`: javac failed (missing APIs), exit=1.
- New follow-up tests using deliberately incorrect TEMPORARY helper stubs: `checks/round5.2.3-qwen-followup-runtime-red.log`: **65 PASS / 3 FAIL / 1 DISABLED**, exit=1. Stubs were REMOVED from final project. This is a test contract validation, NOT a claim that Fabric was executed.
- With actual helper implementations and adapter wiring: `checks/round5.2.3-qwen-green.log`: **68 PASS / 0 FAIL / 1 DISABLED** (65 unchanged + 3 new).
- Fabric build: `checks/fabric-gradle-local.log`: JDK 21 instead of JDK 25, `MCAICORE_BUILD_EXIT=3`, **preflight only**. No Gradle compilation/BUILD SUCCESSFUL.

## Additive changes
1. `GuardRoutePolicy.preserveActiveRetreat` uses explicit sticky retreat-route ownership; ignores diagnostic reason strings and requires a currently safe destination. Legacy `preserveRetreat` retained for existing tests.
2. `FabricWorldPort` maintains `retreatRouteActive`/`retreatRecoveryPending` separately from current `GuardPlan`, always updates `plan`, validates destination on each Guard tick, cancels unsafe paths and can re-attempt a verified destination; F8, disconnect and completed rescue reset ownership. `GuardV1` untouched.
3. F10 completion is idempotently checked in `onConnectedTick` (before `GuardV1.tick`) as well as on state transitions; no F10 mutation in `readSafety`.
4. `ProvenanceProofBatch` adds `nextReady`, `expiredIndices`, and `selectFrom` for item-head selection and per-receipt expiry scanning. Existing `select` semantics retained.
5. `MinecraftAiCoreClient.processServerProofs` prunes every expired/invalid receipt and processes any ready per-item chain; an unready head for one item no longer blocks other ready items. The 40-tick deadline is checked for every queued record.
6. New JDK21 regression tests for repeated SAFE plans, cross-item head-of-line blocking and non-head expiry.

## Security and limitations
- The 54 accepted Round 5.2.1 tests plus 11 previous 5.2.2/5.2.3 tests remain green. Stage D replay test disabled.
- A positive result from the offline runner is NOT Minecraft, Baritone, Fabric, mixin application or Paper provenance evidence.
- The same-item chain still intentionally waits for its contiguous server inventory counts to be visible; expiry may conservatively undercount if sync is late.
- Proofs from a prior control epoch or during GUARD_HANDOFF are discarded; server ledger credit is not retroactively revoked if client transport drops a receipt. Paper-side bridge remains not implemented.
- Java 25 + Gradle 9.x + Baritone jars not available in this runtime. User must run actual Windows/Linux build and in-game checklist. No claim of in-game rescue reliability.
- Codex/MCP remain OFF; Stage B NOT ACCEPTED; Stage C route replan not implemented.
