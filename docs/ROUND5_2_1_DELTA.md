# Minecraft AI Core — Round 5.2.1, arbiter contract correction

**2026-11-16. Stage B NOT ACCEPTED. Codex/MCP OFF.**

## Scope / unchanged contracts

Base: `minecraft-ai-core-round5.2.zip`. Retained exactly as in that archive: `CoreEngine`, `WorldPort`, `GuardV1`, `IntegratedServerProvenance`, `MinecraftAiCoreClient`, configuration/version pins (MC 26.3, Loader 0.20.1, Loom 1.19-SNAPSHOT, Baritone 1.20.0; Java 21 domain, Java 25 Fabric). No app/service or Stage D API changes.

## Exact corrections

- `src/test/java/dev/mcaicore/Round5AttackTest.java`: appended the four tests supplied in full by Qwen/Gemini in the conversation, with unchanged test bodies:
  - `crossItemMergeQuarantinesBothAndRejectsPickup`
  - `failedConfirmPickupDoesNotMutateRemainingOrTotals`
  - `wrongItemOnMergedEntityFlagsWithoutMutatingRemaining`
  - `despawnedEntityClosesRemainderAndRejectsSubsequentPickupOrMerge`
- Red run **before** the ledger fix, with all four new tests added: `passed=53 failed=1 disabled=1`, process exit **1**. Failing test: `crossItemMergeQuarantinesBothAndRejectsPickup` (`expected FLAGGED, got VERIFIED_MINING`). Evidence: `checks/round5.2.1-red-gemini-verbatim.log`.
- `src/main/java/dev/mcaicore/DropProvenanceLedger.java`: when an authoritative merge claims two **different item IDs**, add `UNVERIFIED_MERGE` and quarantine **both** entity UUIDs. Return `false`; do not change `totals`, `remainingByEntity`, `linkedEntities` or their `Trace.remaining` values. Future pickups from either quarantined UUID return `FLAGGED` without ledger accounting changes. Compatible-item verified merges continue to work.
- **Disclosed change to one programmer-authored Round 5.2 test:** `crossItemMergeFailureMustNotMutateEitherLiveTrace` renamed to `crossItemMergeFailureQuarantinesWithoutMutatingTraces`, and its post-failure pickup expectations changed from `VERIFIED_MINING` to `FLAGGED`. Its exact remaining and credited-total checks before and after the failed pickups remain, confirming no accounting mutation. This was not a protected pre-Round 5.2 test.

## Verification evidence (new local runs, OpenJDK 21)

| Stage | PASS | FAIL | DISABLED | Exit | Artifact |
|---|---:|---:|---:|---:|---|
| Baseline Round 5.2, unchanged | 50 | 0 | 1 | 0 | `checks/round5.2.1-baseline.log` |
| Four supplied tests, before fix | 53 | 1 | 1 | 1 | `checks/round5.2.1-red-gemini-verbatim.log` |
| After fix + corrected programmer test | **54** | **0** | **1** | 0 | `checks/round5-arbiter-offline-results.log` and `checks/round5.2.1-green-verbatim.log` |
| Fabric build script preflight | — | — | — | 3 | `checks/fabric-gradle-local.log` |

Runner: `./run-offline-checks.sh`; Java 21 compiler, testing shims, **NOT real JUnit/Gradle/Minecraft**. The disabled Stage D replay test remains disabled.

### Immutability review

`confirmPickup` performs validation of UUID, item, quantity, quarantine, inventory verification, break and loot oracle, and all per-break caps *before* its first mutation of `totals`, `Trace.remaining`, `remainingByEntity` or `linkedEntities`. Its `FLAGGED` paths add only anomaly flags. The impossible cross-item `mergeDropEntities` branch modifies only `flags` and the separate `quarantinedEntities` set. No `Receipt.FLAGGED` branch mutates provenance accounting.

## Open blockers

Actual `fabric/build-locally.sh` in this environment stopped with **exit=3**, JDK 21 instead of JDK 25; compilation/Gradle/Mixins were not attempted. Integrated-server proof still needs compile/runtime validation. Remote Paper-server provenance needs a separately trusted server component. All in-game checks remain pending, as does Stage C route restoration. Stage B stays **NOT ACCEPTED**.
