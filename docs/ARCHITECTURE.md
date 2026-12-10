# Architecture & Development Roadmap

Minecraft AI Core separates pure deterministic domain logic (Java 21) from Fabric/Minecraft 26.3 client adapters (Java 25), keeping safety, ownership, and planning testable offline while executing against real vanilla client APIs and Baritone.

> **Architectural Evolution Policy:** Internal abstractions are no longer frozen for legacy stage compatibility. Contributors may extend, simplify, or replace obsolete internal components as long as the mandatory safety invariants in [`AGENTS.md`](../AGENTS.md) remain intact and verified.

## 1. Current System Boundaries

| Layer / Module | Location | Responsibility |
| --- | --- | --- |
| **Java 21 Core Domain** | `src/main/java/dev/mcaicore` | `CoreEngine` (task lifecycle, leases, timeouts, terminal outcomes), `ControlManager` (exclusive `HUMAN > GUARD > AGENT > BARITONE` ownership & monotonic `controlEpoch`), `SurvivalGuard` (tick-driven hazard evaluation independent of any LLM), `C4OakMission` / `C4Sequence` / `DropProvenanceLedger`. |
| **Fabric Client Runtime** | `fabric/src/client/java/dev/mcaicore/fabric` | `MinecraftAiCoreClient` tick orchestration, `FabricWorldPort` (input/focus/screen/survival sensing and Guard actuation), `FabricBaritonePort` & `NativeBaritoneNavigator` (Baritone `CustomGoalProcess`/`MineProcess` delegation + arrival verification), `BaritoneSettingsScope` (scoped safe-navigation settings & user sprint preferences), `C4FabricExecution`, `C3DevCommands` / `C4Commands`. |
| **Integrated Server Provenance** | `fabric/src/main/java/dev/mcaicore/fabric/server` | Optional single-player mixins tracking block destruction, item spawn, merge, pickup, and consumption proofs reconciled on the client. Client-only/Paper mode degrades cleanly without relying on server mixins. |
| **In-Game GUI & Config** *(branch `feat/gui-neon`)* | `fabric/src/client/java/dev/mcaicore/fabric` | `AiCoreConfig` (versioned properties persistence, validation, legacy migration, corrupt-file backup/recovery), `AiCoreGuiController` (cached live snapshot & safe live-apply bridge), `AiCoreGuiScreen` (non-pausing Simple/Advanced native screen), `AiCoreHudOverlay`. |
| **Autonomous Capabilities** *(experimental branch `feat/autonomous-capabilities`)* | `src/main/java/dev/mcaicore/autonomy` & `fabric/src/client/...` | `RecipeCatalog` & `ResourceDependencyPlanner` (recursive item/tool DAG planner with surplus accounting), `UniversalGoalMission`, `ProtectionPolicy` + `ClientWorldProtection`, `FoodPolicy` + main-inventory `ContainerInput.SWAP`, `HostileThreatPolicy`, `ClientCraftingExecutor` (Paper-safe paced 2×2/3×3 vanilla crafting), `WorldKnowledgeStore` (per-world persistent workstations & protected zones). |
| **Optional MCP Bridge** | `fabric/src/client/...` & `tools/Invoke-C4OakPlanner.ps1` | Authenticated loopback mailbox for external sequence commands, bridge emergency stop (`backgroundAutonomy`), and bounded one-shot local LLM planning tickets. Never runs per-tick. |

## 2. Baritone Execution Boundary

The runtime targets pinned Baritone API Fabric **`1.20.0-3-g5bb372ef`** (commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288`). The Gradle build verifies the pinned JAR digest. See [`fabric/libs/README.txt`](../fabric/libs/README.txt).

| Operation | Baritone Executes | AI Core Decides & Verifies |
| --- | --- | --- |
| **C3 Mining** | `MineProcess` locates matching blocks, paths, and mines. | Admission, max-radius enforcement, physical takeover, drop finalization, and inventory reconciliation. |
| **C4 & Universal Goal Navigation** | `CustomGoalProcess` paths to `GoalBlock` / `GoalComposite` and drives movement, including terrain steps and descents. | Permitted standable destination cells, loaded chunk residency, protected-cell vetoes, settings scoping (`BaritoneSettingsScope`), ownership/epoch fencing, hard cancellation, and grounded arrival verification. |
| **Block Gathering & Drops** | `BaritonePlayerController` initiates/continues/resets block breaking on authorized targets. | Protected-structure filtering, tool-tier selection, raycast line-of-sight reach, stuck detection, and confirmed inventory increases. |
| **SurvivalGuard & Lifecycle** | Goal/input-override/cache APIs execute emergency movement, release owned keys, and save the active world cache on disconnect. | Hazard evaluation, human priority, Guard revocation, and clean shutdown verification. |

## 3. Client-Side & Paper Server Compatibility Principles

Minecraft AI Core controls a real client-side player, including on Paper multiplayer servers:
- **Vanilla client APIs & packets only**: crafting uses paced `MultiPlayerGameMode.handleContainerInput` and `useItemOn`; hotbar food/tool replenishment uses vanilla `ContainerInput.SWAP`; navigation uses Baritone.
- **No privileged server APIs**: structure/village protection and threat assessment inspect only loaded client chunks (`LevelChunk.getBlockEntities()`), visible client entities, client-synced Creeper swell/ignition state, and client line-of-sight raycasts.
- **Confirmed outcomes only**: every gather, craft, placement, and arrival step verifies real observed client inventory or block state before marking completion; stale remembered coordinates in `WorldKnowledgeStore` are revalidated against loaded chunks and evicted if altered.

## 4. Strategic Direction & Roadmap

### Phase 1 — Stabilize & Integrate Active Branches *(Near-Term)*
1. Complete owner physical acceptance and merge decision for **`feat/gui-neon`** (`bb39dfe`).
2. Complete live Paper validation, physical check, and merge decision for **`feat/autonomous-capabilities`** (`d489197`, 115 unit tests + 10/10 Client GameTests passing).
3. Validate core client behavior against a live Paper 26.3 server (latency, container sync, anti-cheat pacing, client-only attribution mode without integrated-server mixins).

### Phase 2 — Reusable Skills & Composable Execution *(Next)*
1. Extract gathering, 2×2/3×3 crafting, workstation placement, smelting, storage deposit/withdrawal, and safe navigation into a uniform **Skill** interface with explicit preconditions, progress telemetry, interruption cleanup, and deterministic unit tests.
2. Add **smelting & furnace skills** (coal/charcoal/wood fuel selection, `FurnaceMenu` packet pacing, iron/gold/food smelting) and **chest/storage management** (indexing nearby owned chests in `WorldKnowledgeStore`, inventory-full offload/retrieval).
3. Expand `RecipeCatalog` and tool/armor progression (iron/diamond tools, torches, shield, armor crafting, dynamic recipe-book/registry discovery where available).

### Phase 3 — Adaptive Mod Integration & Capability Discovery *(Medium-Term)*
1. Introduce a runtime **Capability Registry** that discovers installed mods, environment mode (integrated single-player vs. multiplayer/Paper), available navigation/bridge providers (Baritone, MCP Fabric, optional future client mods), and active permissions at session start.
2. Allow skills and planners to adapt automatically to discovered capabilities (e.g., graceful fallback when optional bridges or server provenance hooks are absent) rather than hardcoding single-profile assumptions.

### Phase 4 — Event-Driven Autonomy with Minimal LLM Consumption *(Ongoing)*
1. Keep all tick-level execution, safety (`SurvivalGuard`), local navigation, and deterministic dependency resolution 100% local and zero-token.
2. Use optional LLM calls strictly at **event boundaries** — high-level goal decomposition, ambiguous failure recovery when deterministic replans exhaust, or natural-language user intent translation — always validated through `ControlManager`, `controlEpoch`, and local safety gates.

### Phase 5 — Multi-Dimension & Nether Autonomy *(Planned)*
1. Implement bounded Nether shelter survey, hazard-aware routing (lava flows, ghast sightlines, piglin gold-armor admission), and paired-portal transitions as outlined in [`docs/nether-autonomy-architecture.md`](nether-autonomy-architecture.md), using Baritone as the primary navigation engine under strict safety scoping.

## 5. Historical Architecture Notes

Earlier Stage B, C1–C3, and J6/J7 specification documents remain in `docs/` as archived engineering evidence. See [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current verification state and [`KNOWN_ISSUES.md`](../KNOWN_ISSUES.md) for active limitations.
