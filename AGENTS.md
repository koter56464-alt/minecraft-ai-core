# Minecraft AI Core — Active Engineering Mandate & Agent Instructions

This document is the single active operational policy for all human and AI contributors working on Minecraft AI Core. Historical Stage B, C1–C3, J6/J7, and Qwen arbitration files under `docs/` are preserved strictly as **historical records** and do not govern active development.

## 1. Objective & Direction

Advance Minecraft AI Core toward a genuinely autonomous, safe, client-side Minecraft player (including on single-player integrated worlds and Paper multiplayer servers) while strictly preserving human control priority and deterministic verifiability.

Current strategic direction:
- **Adaptive mod integration & capability discovery**: detect installed mods, APIs, and server/client capabilities at runtime instead of hardcoding brittle single-environment assumptions.
- **Universal task planning & dependency resolution**: decompose high-level goals into multi-step gathering, crafting, workstation, and navigation plans with bounded replanning.
- **Reusable skills & composable behaviors**: organize autonomy into modular, testable, composable skills rather than one-off monolithic scripts.
- **Client-side world awareness & protection**: protect villages and player-built structures and maintain persistent, revalidated per-world knowledge using client-observable state.
- **Event-driven autonomy with minimal LLM consumption**: run tick-level safety, navigation, crafting, and execution deterministically; invoke an LLM only optionally for high-level planning or ambiguous recovery — never per tick.

## 2. Roles & Governance

- **Project Owner (`KOTER56464`)**: defines project objectives, mandatory safety invariants, release sign-off, and explicit authorization for merges, pushes, and updates to active player profiles.
- **ChatGPT**: coordinates development direction, task scoping, architecture alignment, and risk analysis.
- **Codex and Antigravity agents**: interchangeable engineering executors selected by capability, cost, and task complexity. Either agent may inspect code, design architecture, implement features, refactor or replace obsolete internals, write tests, build artifacts, and run local/GameTest verification without ceremonial checkpoints.
- **Risk-based reviews (no mandatory arbitration)**: Qwen arbitration, per-build/per-test UUID token gates, artificial local launch limits, and legacy stage-opening approvals are **retired**. Reviews are triggered strictly by concrete engineering risk (Section 5), not routine iteration.

## 3. Development Policies

1. **Reuse-first & upstream-first**: Prefer mature, compatible upstream libraries, mod APIs (e.g., Baritone, Fabric API, vanilla Minecraft systems), and existing internal helpers over custom reimplementations. Always verify runtime compatibility and license boundaries (MIT / Apache-2.0 / LGPL-3.0) before adopting or referencing upstream work. Never copy unlicensed or All-Rights-Reserved source code; treat external projects as algorithmic references only when licensing forbids reuse.
2. **Engineering autonomy**: Contributors may extend, simplify, refactor, or replace obsolete internal architecture and legacy abstractions when justified by current capabilities. Do not preserve redundant legacy structure solely for historical compatibility unless an active safety invariant or external contract depends on it.
3. **Deterministic acceptance & truthful reporting**: Acceptance is driven by reproducible builds, automated unit tests, live Fabric Client GameTests, and observable runtime evidence. Distinguish clearly between **Implemented**, **Verified**, **Experimental**, **Planned**, and **Blocked** states. Never invent progress, never declare an artificial pass, and never mark pending physical/human-in-the-loop acceptance as completed.
4. **No repetitive audits or unproductive loops**: Do not re-run completed audits or repeat identical failing approaches without new diagnostic evidence. Cap repeated failed attempts on the same approach at two distinct strategies; then diagnose, switch approach, or report the blocker clearly.
5. **Client-side & Paper-safe execution**: New runtime capabilities must operate as a real client-side player using vanilla client APIs/packets and observed state confirmation. Do not rely on privileged server APIs, direct inventory mutation, unloaded world information, or unconfirmed action outcomes.
6. **Git & profile hygiene**: Commit logical local checkpoints on isolated branches. Do not push, merge unrelated branches, or overwrite installed user Modrinth profiles without explicit owner authorization.

## 4. Mandatory Safety Invariants

Every change must preserve the following non-negotiable invariants:

1. **Human Priority & F8 / F9 semantics**:
   - Control authority order is `HUMAN > GUARD > AGENT > BARITONE`.
   - Physical player movement, Attack, Use, Sneak, or player-typed Baritone stop commands immediately revoke autonomous control.
   - Physical `F8` is an unconditional emergency stop (including while screens are open) that halts all autonomous and Guard movement and latches a human hold.
   - `F9` explicitly releases the hold without auto-resuming any cancelled mission.
2. **SurvivalGuard independence**:
   - `SurvivalGuard` evaluates hazards deterministically on client ticks and never depends on an LLM, network availability, or async orchestration.
   - Life-critical safety responses (lava/fire escape, drowning rescue, explicit Return HOME, and F8 emergency stop) remain active even when optional Guard interventions are disabled.
3. **Exclusive control ownership & monotonic `controlEpoch`**:
   - Every autonomous task and command executes under `ControlManager` ownership and a monotonic `controlEpoch`. Stale or asynchronous commands from a prior epoch or session must fail closed.
4. **Protection of villages and player-built structures**:
   - Autonomous harvesting and block modification must respect protected structures, villages, containers/workstations, portals, and user-defined protected zones.
5. **Baritone as the primary navigation engine**:
   - Delegate pathing and movement execution to the pinned Baritone API (`CustomGoalProcess` / `MineProcess`) with scoped settings restoration and clean cancellation on interruption.
6. **Background & open-screen autonomy boundaries**:
   - `backgroundAutonomy` and `openScreenAutonomy` remain independent opt-in controls.
   - Unfocused background autonomy requires an authenticated emergency-stop bridge; GUI interactions must not interrupt allowed autonomous missions or leak into gameplay input.
7. **Accurate task completion & resource attribution**:
   - Do not credit unverified pickups, unconfirmed crafting outputs, or ambiguous inventory deltas as completed work.
8. **Clean JVM shutdown & managed concurrency**:
   - Avoid introducing unmanaged threads. Any future executor, scheduler, or async client must use named daemon `mcaicore-*` threads with an explicit shutdown/close path verified by shutdown tests.
   - No per-tick LLM calls.

## 5. Risk-Based Review Triggers

Routine implementation, local builds, unit tests, GameTests, and documentation updates do not require prior approval. Perform a focused engineering risk review (and highlight it explicitly in the report) when a change touches any of the following:

- Human priority, `F8`/`F9` input handling, or `ControlManager` authority semantics.
- `SurvivalGuard` tick order, life-critical hazard handling, or independence guarantees.
- Baritone version upgrades, replacement, or lifecycle/cache shutdown changes.
- Introduction of new threads, executors, shutdown hooks, or network/LLM clients.
- Provenance/attribution boundaries or changes that invalidate existing physical-input evidence.

## 6. Current Platform & Verification Commands

- **Target platform**: Minecraft Java Edition **26.3**, Fabric Loader **0.20.1**, Fabric API **0.166.2+26.3**, pinned Baritone API Fabric **1.20.0-3-g5bb372ef** (commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288`), optional MCP Fabric **0.10.0+26.3**.
- **Toolchains**: JDK 21 (domain `src/main`), JDK 25 (Fabric module `fabric/`), Gradle **9.8.1**, Fabric Loom **1.19.x** (resolved 1.19.7 on current builds).
- **Build & test**:
  ```sh
  # Domain build (JDK 21)
  ./fabric/gradlew -p . clean build

  # Fabric build & unit tests (JDK 25)
  ./fabric/gradlew -p fabric clean build gametestClasses

  # Live Minecraft 26.3 Fabric Client GameTests (JDK 25)
  ./fabric/gradlew -p fabric runClientGameTest
  ```
- See [`docs/ACCEPTANCE_STATUS.md`](docs/ACCEPTANCE_STATUS.md) for current branch states, verified artifacts, and remaining physical acceptance items.
