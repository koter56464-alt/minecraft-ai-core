# Minecraft AI Core — Round 5 delta for Qwen & Gemini

Base: exact `MC_AI_Core_R4_transfer_20261116.zip` (identical bytes to earlier
`minecraft-ai-core-round4.zip`). **Same frozen CoreEngine/WorldPort/GuardPort
API and same Minecraft/Fabric/Baritone versions.** No Codex/MCP integration.

## Code changes

- `GuardV1`: F8 emergency invalidates its cached safety plan and safe-sensor
  counter. After local F9, identical lava/soft-pause conditions reapply the
  adapter's physical Guard plan. Fixes a real mismatch between
  `CoreEngine.onLocalUserEmergencyStop` -> `world.stopAllMovement` and the
  cached `GuardV1.previousPlan`.
- `DropProvenanceLedger`: conflicting replay of an existing `breakId` no longer
  replaces immutable metadata/loot limits; the break is quarantined. Exact
  duplicate is idempotent and doesn't rerun oracle. Invalid oracle map/null
  values and malformed entity links fail closed with explicit flags.
- `MinecraftAiCoreClient`: removed Round4's GLFW window/key polling, which
  cannot work on Minecraft 26.3's SDL3 backend. Uses Fabric's 26.3
  `KeyMappingHelper`, `InputConstants.KEY_F6`–`KEY_F10`, `consumeClick()`;
  physical SDL F8 fallback is designed to allow emergency stop even when
  GUI is open, but in-game verification remains mandatory.
  Added English/Russian key names. API shape cross-checked against 26.3
  documentation, NOT real Gradle compilation.
- `FabricWorldPort`: air BFS validates both feet/head traversability and
  rejects lava at either level. Cancels Guard-issued Baritone route before
  relinquishing control, logs `route_replan_blocked` because Stage C missing.
  **Not compiled/game-tested.**
- `fabric/build-locally.sh` and `fabric/build-windows.ps1`: preflight JDK25,
  Gradle9, official Baritone SHA256; logs even blocked attempts; never claim
  preflight success as a Fabric build. `libs/install-baritone-api.sh` now
  validates downloaded file before atomic replacement.
- `docs/STAGE_B_SERVER_PROVENANCE_CONTRACT.md`: explicit trusted multiplayer
  chain and adversarial scenarios, no fabricated server hooks. Added
  `docs/ROUND5_IN_GAME_RUNBOOK.md`.

## Actual evidence this run

- Base, unchanged Round4: `checks/round5-baseline-actual.log` -> 35 PASS,
  0 FAIL, 1 DISABLED (Java 21 shim runner).
- New `Round5RegressionTest` (6 cases): 5 specifically fail against original
  Round4 Java sources while 1 already passes:
  `checks/round5-regression-proof-red-on-round4.log` -> 36 PASS, 5 FAIL,
  1 DISABLED. Re-tested after restoring patched files.
- Patched Round5: `checks/round5-offline-results.txt` -> 41 PASS, 0 FAIL,
  1 DISABLED. Still not Gradle/JUnit nor in Minecraft.
- `checks/fabric-gradle-local.log` -> `MCAICORE_BUILD_EXIT=3`, JDK 21 instead
  of 25. No Gradle installed / resolvable Fabric Maven DNS here.
- Stage D `commandId` replay remains intentionally disabled and unimplemented.

## Open acceptance blockers

A: Real JDK25 + Gradle9 + dependencies compile, fix any actual compiler errors.
B: Owner-approved server-authoritative provenance and authenticated pickup
protocol; client UUID observation alone is insufficient.
C: Stage C template route restore after HARD_HANDOFF.
D: Actual local-world and authorized-server logs from the original checklist.

**Status: Stage B NOT ACCEPTED; Codex/MCP OFF; no claims of autonomous mining.**
