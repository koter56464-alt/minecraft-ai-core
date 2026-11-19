> Round 5.2.3 Gemini-audit CANDIDATE: see [docs/ROUND5_2_3_GEMINI_AUDIT_DELTA.md](docs/ROUND5_2_3_GEMINI_AUDIT_DELTA.md). Domain 65/0/1; Stage B NOT ACCEPTED.

# Minecraft AI Core — Round 5.2.2 (Argon audit corrections)

**Java 21 domain: 60 PASS / 0 FAIL / 1 DISABLED.** This is an isolated
`javac --release 21` assertion-shim runner, not JUnit/Gradle or Minecraft.
**Fabric: NOT COMPILED.** JDK 25 / Gradle 9 and real 26.3 artifacts are unavailable here;
server Mixins and client mappings remain unverified. **Stage B NOT ACCEPTED;
Codex/MCP OFF.**

See `docs/ROUND5_2_2_DELTA.md` for the RED evidence, source changes, limitations,
remaining blockers and Windows build commands. Older README sections below are
retained as historical handoff notes, NOT current status.

---

# Round 5.2 — targeted arbiter corrections

**Java 21 offline check: 50 PASS / 0 FAIL / 1 DISABLED.**
**Fabric build: NOT compiled (preflight exit=3, no JDK 25).**
**Stage B: NOT ACCEPTED.**

See [`docs/ROUND5_2_DELTA.md`](docs/ROUND5_2_DELTA.md) for the exact
red-to-green evidence, ledger/session changes, missing original Gemini test
sources, and remaining Paper-server/Gradle/in-game blockers.

---

# Minecraft AI Core — Round 5 arbiter fixes (NOT ACCEPTED)

**Current results:** 46 PASS / 0 FAIL / 1 DISABLED (offline Java 21 assertion-shim runner). **Fabric build:** preflight exit=3 (JDK 25 unavailable). **Minecraft world tests:** not performed. Full detail in [`docs/ROUND5_ARBITER_DELTA.md`](docs/ROUND5_ARBITER_DELTA.md), integrated proof tests in [`docs/ROUND5_ARBITER_IN_GAME_ADDENDUM.md`](docs/ROUND5_ARBITER_IN_GAME_ADDENDUM.md). Codex/MCP remains disconnected.

The previous Round 5 source and all Round 4 tests remain in this working tree. Frozen APIs and versions are unchanged. Provenance integration code and mixins are *uncompiled prototypes* until the actual 26.3 build and in-game observations are available. An official Gradle wrapper can be generated locally with `fabric/generate-wrapper.sh` or `fabric/generate-wrapper.ps1`; the unavailable wrapper JAR is not claimed to be included.

---

# Round 5 handoff (current working copy; Stage B NOT ACCEPTED)

This archive extends the exact Round 4 sources without renaming any frozen
`dev.mcaicore` CoreEngine or WorldPort APIs. See
`docs/ROUND5_DELTA.md`, `docs/STAGE_B_SERVER_PROVENANCE_CONTRACT.md`, and
`docs/ROUND5_IN_GAME_RUNBOOK.md`. Actual Java 21 offline run:
**41 PASS / 0 FAIL / 1 DISABLED** (`checks/round5-offline-results.txt`).
The original Round 4 baseline was independently reproduced at 35/0/1.

**Fabric 26.3 compile: BLOCKED, NOT ATTEMPTED WITH REAL DEPENDENCIES.**
`checks/fabric-gradle-local.log` shows JDK21 instead of JDK25 (exit 3).
Gradle9 and network access are also absent here. Use
`fabric/build-windows.ps1` on a Windows JDK25/Gradle9 machine or
`fabric/build-locally.sh` on Linux, and attach the real Gradle transcript.
The SDL3 hotkey migration and other Fabric edits were *not* compiled or
in-game tested. Provenance server companion and Stage C route executor are
not implemented. Codex/MCP remain OFF.

---

## Preserved Round 4 README (historical evidence below)

# Minecraft AI Core — Round 4 / Stage B (NOT ACCEPTED)

Frozen target: **Minecraft 26.3**, **Fabric Loader 0.20.1**, **Loom 1.19-SNAPSHOT**, **Baritone v1.20.0**. Java 21 for the isolated domain and Java 25 for the client code. Codex/MCP remains disconnected.

## Verified in this environment

`./run-offline-checks.sh` => `passed=35 failed=0 disabled=1` with OpenJDK 21. This is a plain Java runner executing methods with local testing shims; **not a JUnit 5/Gradle execution and not a game simulation**. The exact output is in `checks/round4-offline-results.txt`.

`./run-offline-checks.sh --include-pending` => `passed=35 failed=1 disabled=0`, expected red `NoSuchMethodException` for `startMiningIdempotent` until Stage D. This is not a Round 4 regression.

The missing Gemini `Round3AttackTest.java` was not supplied. Nine new reproductions in `src/test/java/dev/mcaicore/Round3AttackTest.java` cover the five described gaps plus pause/re-pause, disconnect, nonmining attribution and loot overflow. **These are newly authored tests, NOT Gemini's original test sources**.

## Changes

- `AirEscapePlanner`: bounded BFS over air/water traversability, including horizontal exits under ceilings. Never fabricates a route when no breathable cell is found. Real route feasibility must still be tested in game.
- `SafeAnchorPolicy`: loaded chunks, solid floor, headroom, dangerous fluids, hostile entities and nearby drops. `FabricWorldPort` revalidates stored home/anchor before using it.
- `DropProvenanceLedger`: authoritative break IDs, dimension/block/tool fingerprint/time, externally provided loot-range oracle (Fortune/Silk Touch/mods belong to the oracle), unique drop entity UUID links, idempotence, anomaly flags and no optimistic clipping.
- `ClientDropObserver` + Fabric `ClientEntityEvents.ENTITY_LOAD/ENTITY_UNLOAD`: actual client entity UUID observations, explicitly never treated as authenticated pickup or origin proof.
- CoreEngine / WorldPort external API stays frozen. No Stage D `commandId` work.
- Fabric source has the originally reported corrupted tokens removed. Compilation against actual 26.3 artifacts is **not** proven here.
- `run-offline-checks.sh` restricts its sources to the Java 21 domain/test/check folders, explicitly excluding the Fabric client.

## Two Stage B blockers that remain

1. **Minecraft/Gradle build has not run successfully.** This environment has JDK 21 but no JDK 25, no Gradle installation, no Fabric/Baritone jars and cannot resolve Maven Fabric DNS. The exact failed prerequisite check is `checks/round4-fabric-build-attempt.txt`; do not call that log a build success.
2. **Trusted provenance is NOT solved by the client adapter.** `ClientEntityEvents` can reveal a drop entity UUID, but NOT which block generated it. Neither an observed block-state change nor a disappearing entity proves an authenticated mining pickup (could be a chest, another player, another origin, chunk unload or despawn). `DropProvenanceLedger` requires an independently trusted break->entity->pickup event chain and an accurate server loot oracle. A server companion/plugin or otherwise independently verified authoritative protocol is needed to satisfy that acceptance criterion in multiplayer. No fabricated `mining_pickup` hooks are present.

**Additional Stage B blocker:** HARD_HANDOFF route restoration needs the Stage C template executor. The F6 key starts a domain exercise without giving a mining route. Autonomous play remains disabled.

Known limitation: item pickups during GUARD_HANDOFF are not credited; this intentionally favors undercounting.

## Build on your machine (Java 25)

```sh
cd fabric
bash libs/install-baritone-api.sh  # SHA-256 verified against the official release
bash build-locally.sh
# A real success log must be produced at ../checks/fabric-gradle-local.log
```

Requires Gradle 9.x plus JDK 25 installed (or an IDE-managed Java 25 Gradle toolchain) and external network/dependency access. The client compilation task is Java 25, the shared domain compilation task is Java 21. Run the standalone domain tests separately using the root `./run-offline-checks.sh` script.

The Baritone jar is intentionally not embedded: download exactly `baritone-api-fabric-1.20.0.jar` from the official GitHub v1.20.0 assets, SHA-256 `49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6`.

For the in-game matrix and explicit pending checkboxes, see `docs/ROUND4_IN_GAME_CHECKLIST.md`.


## Round 5.2.3 Qwen follow-up candidate
See `docs/ROUND5_2_3_QWEN_MANDATE_DELTA.md`. Java 21 isolated runner: 68 passed / 0 failed / 1 disabled. This is not Fabric or in-game acceptance.
