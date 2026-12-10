# Acceptance & Local Branch Status

**Snapshot Date:** 2026-12-10  
**Source of Truth:** Verified local Git commits, build outputs, test reports, Fabric Client GameTest logs, and Modrinth profile artifacts.

This ledger tracks current local branches, verified artifacts, automated test results, and open physical acceptance items. Historical early-prototype records are preserved in [`docs/archive/`](archive/README.md) (including [`docs/archive/C3_J7_RELEASE_GATES.md`](archive/C3_J7_RELEASE_GATES.md) and [`docs/archive/OVERNIGHT_REPORT.md`](archive/OVERNIGHT_REPORT.md)).

## 1. Branch & Artifact Matrix

| Branch | HEAD | Built JAR SHA-256 (`mcaicore-0.4.0-dev.jar`) | Verification Scope | Overall Status |
| --- | --- | --- | --- | --- |
| `main` | `66888ba` | *(baseline release)* | Domain + Fabric unit tests & baseline GameTests passed. | **VERIFIED_BASELINE** *(unchanged; do not merge unaccepted changes)* |
| `fix/c4-survival-regressions` | `12d9b8e` | *(C4 survival baseline)* | Clean build, domain & Fabric tests, C4 background/open-screen/sprint GameTests passed. | **VERIFIED_INTEGRATION_TARGET** *(pending physical acceptance)* |
| `dev/integrated-local` | `21dd256` | `d1c132eaa989df3c3fc0bdf55e35e828ee8fa667f41a393d8120b0d61bfcba76` | Clean domain (189 tests: 0 failed, 1 skipped) + Fabric (115 tests: 0 failed) + all 10/10 Client GameTests passed on Dec 10. | **AUTOMATED_VERIFIED_LOCAL_INTEGRATION** |
| `develop` (`fix/hydrogen-natural-survival`) | `dc29e3b` *(+ docs sync)* | `d449f7e89f6749dcdb2b0ff9001f2295f3df6253ecbf7dad70d2252ca8dba297` | Fabric `build` + focused Fabric unit tests (`FoodSurvivalTest`, `NativeBaritoneNavTest`, `AutonomyCapabilitiesTest`, `AiCoreConfigAndGuiTest` — 40 tests) passed after `dc29e3b`; earlier controlled GameTests (`UniversalGoalRecoveryGameTest`, `BuriedResourceReturnGameTest`) passed on `4c926d6`. Natural-world `diamond_pickaxe` + `HOME` return remains **unaccepted**. | **EXPERIMENTAL_PUBLIC_DEVELOP** *(published to `origin/develop`; `main` unchanged)* |

## 2. Installed Modrinth Profile State

- **Profile:** `Minecraft AI Core - C4 Baritone`
- **Installed Mods:**
  - `mcaicore-0.4.0-dev.jar` — SHA-256 `d449f7e89f6749dcdb2b0ff9001f2295f3df6253ecbf7dad70d2252ca8dba297` (built from `dc29e3b` on `fix/hydrogen-natural-survival`)
  - `baritone-api-fabric-1.20.0-3-g5bb372ef.jar`
  - `fabric-api-0.166.2+26.3.jar`
  - `mcpfabric-0.10.0+26.3.jar`
- **Rule:** Do not overwrite this profile without explicit owner authorization.

## 3. Verification Scope Summary

### Controlled & Automated Verification Completed
- **Integration Baseline (`dev/integrated-local` `21dd256`):**
  - Java 21 domain suite (189 tests: 0 failed, 1 skipped) + Java 25 Fabric unit suite (115 tests: 0 failed) + 10/10 Client GameTests (`AutonomyCapabilitiesGameTest`, `AiCoreGuiGameTest`, and all 8 baseline C3/C4/Human GameTests).
- **Natural-Survival & Food Branch (`4c926d6` → `dc29e3b`):**
  - On `4c926d6`: `AutonomyCapabilitiesTest` + `NativeBaritoneNavTest` (24 Fabric unit tests), `StageC2SurvivalGuardTest` (8 domain tests), and focused live GameTests (`UniversalGoalRecoveryGameTest`, `BuriedResourceReturnGameTest`) passed.
  - On `dc29e3b`: Fabric `build` (full Fabric unit test suite) and 40 targeted unit tests (`FoodSurvivalTest`, `NativeBaritoneNavTest`, `AutonomyCapabilitiesTest`, `AiCoreConfigAndGuiTest`) passed, covering food HUD summary, `UniversalGoalMission` suspension/resume persistence, and `HUMAN_MANUAL_INPUT` → explicit goal release without weakening `F8` emergency stop.

### Natural-World Observations & Unresolved / Open Items
1. **Natural-World `diamond_pickaxe` → `HOME` Return (Unaccepted):** One earlier automated natural-world run crafted a `diamond_pickaxe` from empty inventory but failed to exit the final mining pocket (`RETURN_HOME_ROUTE_FAILED:CALC_FAILED`). Later natural-world runs hit exploration exhaustion or `HUMAN_MANUAL_INPUT`. Manual natural-world testing on `dc29e3b` (following fixes for food HUD, `GoalFollowEntity` animal hunting, post-manual-input goal submission, and target/route oscillation) has not yet been re-run.
2. **Physical Human Priority & Rebinds:** Physical keyboard/mouse Attack, Use, and Sneak (including rebound keys) revoking active `AGENT` and `GUARD` control.
3. **Physical Shield Block Across F8 & OS Focus / Alt-Tab:** Real-device shield blocking across `F8` and genuine OS window focus transitions.
4. **Physical GUI Acceptance:** Real mouse/keyboard interaction with `AiCoreGuiScreen` (`K` / `/mcaicore gui`) during an active mission.
5. **Live Paper Multiplayer Verification:** Testing client-only mode, paced crafting, structure protection, and SurvivalGuard against an actual Paper 26.3 server.

## 4. Merge & Release Authorization Policy

- No branch merges into `fix/c4-survival-regressions` or `main` and no remote `git push` occur without explicit owner approval.
- Acceptance of future features is determined by deterministic automated test + GameTest evidence plus targeted risk-based review (and hands-on physical verification only when input/focus/UI ergonomics are affected).
