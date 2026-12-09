# Architecture and development roadmap

| Boundary | Responsibility |
| --- | --- |
| Java 21 domain, `src/main/java/dev/mcaicore` | `CoreEngine` owns task lifecycle. `ControlManager` fences actions by session, task and monotonically increasing control epoch. `SurvivalGuard` evaluates safety readings on game ticks independently of the planner. |
| Fabric client, `fabric/src/client` | Samples player input and loaded terrain, issues actions through the Minecraft client and Baritone ports, and delivers stop or guard revocation. C3 uses MineProcess. C4 selects a fixed oak target and routes to it before attempting reachable vanilla mining actions. |
| Integrated server, `fabric/src/main` | Mixins follow block destruction, item creation, merge and pickup. The client reconciles server receipts with inventory changes. Ambiguous or repeated receipts cannot establish new credit. |
| Oak mission and sequence | A mission requires 16 confirmed new logs and HOME settlement. A sequence runs bounded missions under a control lease with a separate token per arm. Cancellation invalidates pending work. |
| HOME | The mission records a starting position and dimension. If the exact cell loses support or its route fails, the adapter can select a nearby safe standable cell. Settlement still requires the player's position, grounded state, inventory and quiet navigation checks. |
| MCP bridge | The integrated server accepts bounded commands into a mailbox. The client tick validates authority before execution. The optional external PowerShell planner invokes local llama.cpp and returns a response for a pending ticket. |

## Baritone execution boundary

The adapter targets Baritone commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288`. The build verifies the pinned binary checksum. [Dependency and reproduction instructions](../fabric/libs/README.txt)

| Operation | Baritone executes | Core decides or verifies |
| --- | --- | --- |
| C3 mining | MineProcess finds matching blocks, paths and mines. | Task admission, resource limits, physical takeover and which server-confirmed pickups count. |
| C4 movement and HOME | CustomGoalProcess paths to one GoalBlock or a GoalComposite and drives movement, including descents. | Permitted destination cells, loaded terrain, path bounds, protected cells, ownership, cancellation and grounded arrival. |
| C4 tree discovery and harvest | The player controller starts, continues and resets destruction of the chosen block. | A tick budget bounds discovery inside the mission sphere. Connected logs and nearby leaves identify eligible trees. The mission authorizes specific reachable logs and linked drops. |
| SurvivalGuard and lifecycle | The goal, input override and cache APIs execute requested movement, release owned input and save the current world cache. | Core evaluates hazards, prioritizes physical controls, revokes task authority and schedules the final save while the world is available. |

MineProcess can retarget matching blocks and dropped items. WorldScanner returns block matches by chunk. Neither contract expresses the fixed-tree or task-specific pickup rules. [MineProcess](https://github.com/cabaletta/baritone/blob/5bb372eff0cf0da68f7c29f3917ed8d4828e5288/src/main/java/baritone/process/MineProcess.java) · [IWorldScanner](https://github.com/cabaletta/baritone/blob/5bb372eff0cf0da68f7c29f3917ed8d4828e5288/src/api/java/baritone/api/cache/IWorldScanner.java)

C4 delegates each route to Baritone. Optional telemetry observes the native path and inputs with `-Dmcaicore.navTelemetry=true`. The separate development fixture exercises the same navigation adapter. [CustomGoalProcess](https://github.com/cabaletta/baritone/blob/5bb372eff0cf0da68f7c29f3917ed8d4828e5288/src/main/java/baritone/process/CustomGoalProcess.java) · [BaritonePlayerController](https://github.com/cabaletta/baritone/blob/5bb372eff0cf0da68f7c29f3917ed8d4828e5288/src/main/java/baritone/utils/player/BaritonePlayerController.java)

Real-device takeover and focus transitions remain the next hands-on checks. [Known limitations](../KNOWN_ISSUES.md)
