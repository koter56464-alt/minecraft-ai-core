# Acceptance & Local Branch Status

**Snapshot Date:** 2026-12-10  
**Source of Truth:** Verified local Git commits, build outputs, test reports, Fabric Client GameTest logs, and Modrinth profile artifacts.

This ledger replaces legacy Stage B / J7 Qwen arbitration status tables for active development. Historical J6/J7 records remain preserved in [`docs/C3_J7_RELEASE_GATES.md`](C3_J7_RELEASE_GATES.md) and [`OVERNIGHT_REPORT.md`](../OVERNIGHT_REPORT.md).

## 1. Local Branch & Artifact Matrix

| Branch | HEAD | Built JAR SHA-256 (`mcaicore-0.4.0-dev.jar`) | Automated Verification | Overall Status |
| --- | --- | --- | --- | --- |
| `main` | `2c2eb12` | `e76aee22e195a0c712cf1ca0b390253ff27b9397ed10ffa62779d1cdef2f2b69` *(Dec 9 build)* | Domain + Fabric unit tests & 7 GameTests passed on Dec 9. | **VERIFIED_BASELINE** *(superseded locally by `fix/c4-survival-regressions`)* |
| `fix/c4-survival-regressions` | `9659bb0` | `0226a5d8e7feb16bc62c0250a3995c7dfb93f0ea64fdd2b8d4bedec5138637e3` | Clean build, domain & Fabric tests, C4 background/open-screen/sprint GameTests passed. | **VERIFIED_INTEGRATION_TARGET** *(pending physical acceptance)* |
| `feat/gui-neon` | `bb39dfe` | `3570e4a818d2bf1fed9d2f5550d07133c8f7ff32af568b55d94b4fcae80f4ae1` | Clean build, 106 Fabric unit tests + domain offline checks, all 9 Client GameTests (incl. `AiCoreGuiGameTest`), clean Modrinth profile startup. | **ACCEPTED_WITH_CONDITIONS** *(pending owner physical acceptance & merge authorization)* |
| `feat/autonomous-capabilities` | `99a43f7` + local WIP edits | *(build pending final commit)* | 115 Fabric unit tests passed; live `AutonomyCapabilitiesGameTest` passed (empty-inventory `stone_pickaxe`, structure protection, smart food swap, F8/F9 stop); world-key isolation fix applied for `OpenScreenAutonomyGameTest`. | **EXPERIMENTAL / IN_PROGRESS** *(final full-suite GameTest rerun & commit pending)* |
| `docs/sync-active-docs` | *(this branch)* | *(docs-only, no production code diff)* | Documentation sync only; historical Stage B doc test compatibility preserved. | **DOCS_SYNC_LOCAL** *(pending owner merge authorization)* |

## 2. Installed Modrinth Profile State

- **Profile:** `Minecraft AI Core - C4 Baritone`
- **Installed Mods:**
  - `mcaicore-0.4.0-dev.jar` — SHA-256 `3570e4a818d2bf1fed9d2f5550d07133c8f7ff32af568b55d94b4fcae80f4ae1` (matches `feat/gui-neon` `bb39dfe`)
  - `baritone-api-fabric-1.20.0-3-g5bb372ef.jar`
  - `fabric-api-0.166.2+26.3.jar`
  - `mcpfabric-0.10.0+26.3.jar`
- **Rule:** Do not overwrite this profile without explicit owner authorization.

## 3. Verification Scope Summary

### Automated Verification Completed
- **Core & Survival (`fix/c4-survival-regressions`, `feat/gui-neon`)**:
  - Java 21 domain suite + Java 25 Fabric unit suite (106 tests on `feat/gui-neon`; 115 tests on `feat/autonomous-capabilities` WIP).
  - Live Minecraft 26.3 Fabric Client GameTests on `feat/gui-neon`: 9/9 passed (`AiCoreGuiGameTest`, `HumanControlGameTest`, `OpenScreenAutonomyGameTest`, `NativeNavigationGameTest`, `ChunkResidencyGameTest`, `MiningPickupGameTest`, `OakReturnGameTest`, `PickupHandoffGameTest`, `DelayedBreakGameTest`) with clean `Stopping!` exit.
  - Zero unmanaged `mcaicore` threads and zero new external dependencies added across `feat/gui-neon` and `feat/autonomous-capabilities`.
- **Autonomy Expansion (`feat/autonomous-capabilities` WIP)**:
  - `AutonomyCapabilitiesTest` (9 new JUnit 5 tests): recursive `stone_pickaxe` planning with surplus reuse, inventory pruning, `ProtectionPolicy`, `FoodPolicy` main-inventory swap & starvation fallback, `HostileThreatPolicy` + `SurvivalGuard`, `WorldKnowledgeStore` persistence/eviction/recovery, `UniversalGoalMission` replanning & F8/F9 no-auto-resume.
  - `AutonomyCapabilitiesGameTest` (live Minecraft 26.3): verified end-to-end 12-step `stone_pickaxe` crafting from empty inventory, house/user-zone protection, smart food main-inventory swap (Cooked Beef over Rotten Flesh), and F8/F9 interruption. Full 10-test regression rerun pending after single-player world-key seed isolation fix.

### Pending Physical Acceptance (Open — NOT Completed)
Simulated GameTests and unit tests **do not** close physical-device acceptance. The following checks remain **open** and require hands-on owner verification in Minecraft:
1. **Physical Human Priority & Rebinds**: physical keyboard/mouse Attack, Use, and Sneak (including rebound keys) revoking active `AGENT` and active `GUARD` control.
2. **Physical Shield Block Across F8**: holding physical Use to block with a shield across an `F8` emergency stop and verifying a fresh `F9` release after overlapping stop/release inputs.
3. **Genuine OS Focus / Alt-Tab Transitions**: losing and regaining real OS window focus with movement keys released and held (`backgroundAutonomy` OFF and ON).
4. **Physical GUI Acceptance (`feat/gui-neon`)**: opening/closing GUI via physical `K` / `/mcaicore gui` during an active mission, real mouse clicks/sliders across Simple & Advanced tabs, verifying zero input leak to character movement/attack, and verifying physical `F8` while GUI is open.
5. **Live Paper Multiplayer Verification**: testing client-only mode, paced crafting, structure protection, and SurvivalGuard against an actual Paper 26.3 server (not yet executed).

## 4. Merge & Release Authorization Policy

- No branch merges into `fix/c4-survival-regressions` or `main` and no remote `git push` occur without explicit owner approval.
- Acceptance of future features is determined by deterministic automated test + GameTest evidence plus targeted risk-based review (and hands-on physical verification only when input/focus/UI ergonomics are affected).
