# Minecraft AI Core

**KOTER56464** develops Minecraft AI Core, a client-side Fabric autonomy mod for Minecraft Java Edition **26.3** designed around deterministic safety, human control priority, Baritone navigation, and event-driven execution without per-tick LLM calls.

Current development focuses on **adaptive mod integration**, **capability discovery**, **reusable skills**, **universal task planning**, and **event-driven autonomy with minimal LLM consumption**.

- [Engineering Mandate & Agent Policy](AGENTS.md)
- [Architecture & Roadmap](docs/ARCHITECTURE.md)
- [Acceptance & Branch Status](docs/ACCEPTANCE_STATUS.md)
- [Known Issues & Open Risks](KNOWN_ISSUES.md)
- [Local MCP Sequence Bridge](docs/BRIDGE.md)
- [Third-Party Notices](THIRD_PARTY.md)

## Capability Status Summary

Status reflects the actual local repository branches and verified artifacts as of **2026-12-10**. Pending physical acceptance is explicitly tracked and never counted as complete.

| Capability | Status | Branch / Scope | Notes |
| --- | --- | --- | --- |
| ControlManager (`HUMAN > GUARD > AGENT > BARITONE`), monotonic `controlEpoch`, F8/F9 | **Implemented & Automated-Verified** | `main`, `fix/c4-survival-regressions` | Simulated GameTests pass; physical keyboard/mouse & OS focus acceptance remains pending. |
| Tick-driven `SurvivalGuard` (lava/fire, drowning, low health, hunger, tool durability, Return HOME) | **Implemented & Automated-Verified** | `main`, `fix/c4-survival-regressions` | Fully independent of LLM/network. |
| Baritone-backed C3 mining & C4 oak mission (`NativeBaritoneNavigator`, scoped sprint, HOME settlement, sequential MCP bridge) | **Implemented & Automated-Verified** | `fix/c4-survival-regressions` (`9659bb0`) | Includes open-screen autonomy, authenticated background autonomy, and integrated-server provenance reconciliation. |
| Clean client shutdown & disconnect Baritone cache save | **Implemented & Automated-Verified** | `fix/c4-survival-regressions` (`9659bb0`) | Verified with pinned Baritone `1.20.0-3-g5bb372ef`; large-cache save latency unmeasured. |
| Native In-Game GUI (Simple/Advanced), live HUD overlay, validated `AiCoreConfig` with migration/recovery | **Verified (Pending Physical Acceptance & Merge)** | `feat/gui-neon` (`bb39dfe`) | Accepted with conditions (`ACCEPTED_WITH_CONDITIONS`); installed in local Modrinth profile for owner physical check. |
| Universal Goal planner (`ResourceDependencyPlanner`, `UniversalGoalMission`), Paper-safe 2×2/3×3 crafting, client-side village/structure protection, `WorldKnowledgeStore`, smart food swap, hostile-threat retreat | **Experimental (Automated-Verified, Pending Merge)** | `feat/autonomous-capabilities` (`d489197`) | Clean build, 115 unit tests, and 10/10 live Client GameTests passed; pending live Paper run, physical check & merge approval. |
| Adaptive mod integration, runtime capability discovery, reusable skill library, smelting/storage skills | **Planned** | Roadmap | See [Architecture & Roadmap](docs/ARCHITECTURE.md). |
| Dedicated Paper server live runtime verification & autonomous Nether missions | **Planned / Unverified** | Roadmap | Paper-safe client contracts are designed into new code; live multiplayer & Nether runs not yet executed. |
| Physical human-in-the-loop input & OS focus/Alt-Tab acceptance | **Blocked (Pending Owner Physical Run)** | Release gate | Cannot be satisfied by simulated GameTests alone. |

## Build and Install

Target environment:
- **Minecraft Java Edition**: `26.3`
- **Fabric Loader**: `0.20.1`
- **Fabric API**: `0.166.2+26.3`
- **Baritone API Fabric**: `1.20.0-3-g5bb372ef` (pinned commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288`)
- **MCP Fabric (optional)**: `0.10.0+26.3`
- **Toolchains**: JDK 21 (domain build), JDK 25 (Fabric build), Gradle `9.8.1`, Fabric Loom `1.19.x` (resolved `1.19.7`)

1. Install JDK 21 and JDK 25. Point `JAVA_HOME` to JDK 21 for the root domain build and JDK 25 for the `fabric/` build.
2. Place the pinned Fabric dependency JARs in `fabric/libs/` and verify their SHA-256 checksums. See [`fabric/libs/README.txt`](fabric/libs/README.txt).
3. Run the builds from the repository root (on Windows PowerShell use `.\fabric\gradlew.bat`):
   ```sh
   ./fabric/gradlew -p . clean build
   ./fabric/gradlew -p fabric clean build gametestClasses
   ```
4. To execute the live Minecraft 26.3 Fabric Client GameTest suite (JDK 25):
   ```sh
   ./fabric/gradlew -p fabric runClientGameTest
   ```
5. Install `fabric/build/libs/mcaicore-*.jar` (not `-sources.jar`) alongside Fabric API, pinned Baritone, and optional MCP Fabric into a Minecraft 26.3 Fabric 0.20.1 profile.

## Controls & Commands

### Baseline (`fix/c4-survival-regressions`)

| Input / Command | Action |
| --- | --- |
| `F6` | Request a bounded C3 test mining task (`minecraft:stone`, count 1, radius 8) |
| `F7` | Validate and record a safe manual HOME anchor |
| `F8` | Unconditional emergency stop (halts autonomy & Guard, latches HUMAN hold; works even when screens are open) |
| `F9` | Explicitly release a human hold or awaiting-command state (never auto-resumes cancelled work) |
| `F10` | Request safe navigation back to the verified HOME anchor |
| `/mcaicore-c4 oak [radius]` | Start a 16-log oak mission (`radius` 1–16; default 8 auto-expands to 12 and 16) |
| `/mcaicore-c4 status` | Show current C4 mission state |
| `/mcaicore-c4 oak llm [radius]` | Request one bounded planning decision via the optional local MCP Fabric bridge |
| `/mcaicore status` | Show core engine, control ownership, epoch, and Baritone status |

### Feature Branches (Pending Merge)

| Input / Command | Branch | Action |
| --- | --- | --- |
| `K` or `/mcaicore gui` | `feat/gui-neon` | Open the non-pausing native AI Core GUI (Simple & Advanced modes, HUD settings, live Guard/Baritone/Autonomy controls, diagnostics) |
| `/mcaicore goal <item> [count] [radius]` | `feat/autonomous-capabilities` *(experimental)* | Plan and execute a multi-step autonomous item/tool goal (e.g., `stone_pickaxe`) |
| `/mcaicore plan <item> [count]` | `feat/autonomous-capabilities` *(experimental)* | Preview the recursive dependency plan without starting execution |
| `/mcaicore protect [add <radius> [label] \| clear]` | `feat/autonomous-capabilities` *(experimental)* | Inspect client-side structure protection or manage persistent user protected zones |
| `/mcaicore knowledge` | `feat/autonomous-capabilities` *(experimental)* | Inspect persisted per-world workstation, storage, and protected-zone knowledge |

During gameplay, pressing movement, Attack, Use, or Sneak bindings immediately revokes autonomous control (`HUMAN_OVERRIDE`). Releasing `F8` and pressing `F9` clears the hold; starting a new task always requires an explicit request.

For optional local LLM-assisted C4 planning, configure MCP Fabric on authenticated loopback and run `tools/Invoke-C4OakPlanner.ps1` with `-BridgeConfig`, `-LlamaCompletion`, and `-Model` pointing to local files outside Git. See [`docs/BRIDGE.md`](docs/BRIDGE.md).

## License

Original project code is © 2026 KOTER56464 under the [MIT License](LICENSE). See [THIRD_PARTY.md](THIRD_PARTY.md) for upstream dependency notices.
