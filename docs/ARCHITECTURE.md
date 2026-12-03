# Architecture and development roadmap

| Boundary | Responsibility |
| --- | --- |
| Java 21 domain, `src/main/java/dev/mcaicore` | `CoreEngine` owns task lifecycle. `ControlManager` fences actions by session, task and monotonically increasing control epoch. `SurvivalGuard` evaluates safety readings on game ticks independently of the planner. |
| Fabric client, `fabric/src/client` | Samples player input and loaded terrain, issues actions through the Minecraft client and Baritone ports, and delivers stop or guard revocation. C3 uses MineProcess. C4 selects a fixed oak target and routes to it before attempting reachable vanilla mining actions. |
| Integrated server, `fabric/src/main` | Mixins follow block destruction, item creation, merge and pickup. The client reconciles server receipts with inventory changes. Ambiguous or repeated receipts cannot establish new credit. |
| Oak mission and sequence | A mission requires 16 confirmed new logs and HOME settlement. A sequence runs bounded missions under a control lease with a separate token per arm. Cancellation invalidates pending work. |
| HOME | The mission records a starting position and dimension. If the exact cell loses support or its route fails, the adapter can select a nearby safe standable cell. Settlement still requires the player's position, grounded state, inventory and quiet navigation checks. |
| MCP bridge | The integrated server accepts bounded commands into a mailbox. The client tick validates authority before execution. The optional external PowerShell planner invokes local llama.cpp and returns a response for a pending ticket. |

## Navigation experiments

N1 covers segmented walking and descent steering. N2 delegates a complete navigation leg to native Baritone with task and epoch checks and scoped settings. N2 requires `-Dmcaicore.nativeNav=true`. Optional descent telemetry uses `-Dmcaicore.navTelemetry=true` and writes bounded incident files under the game directory's `logs/mcaicore-nav-telemetry/`. The navigation fixture lives in `fabric/src/dev`. The default mod JAR excludes it.

The `experiment/c4-readiness` branch preserves the earlier control, tree scan, unified diagnostic, start-admission, deep-admission and readiness-evidence work. Its tip predates the later navigation implementation.

## Roadmap

1. Review origin binding for server-side breaks across task changes. Integrated tests now distinguish the normal cancelled attack, a new credited break, and a tagged item collected under a subsequent task.
2. Review final-world cache persistence with upstream. Ordinary GUI Quit exits cleanly on the candidate and loses the observed dirty cache region.
3. Collect the physical takeover, shield and focus-transition evidence for release. The N1 development fixture, opt-in native HOME return and unloaded-target scan have candidate runtime results. [Release-prep evidence](../OVERNIGHT_REPORT.md)

The [Nether autonomy proposal](nether-autonomy-architecture.md) defines a walking-survey MVP, dimension-qualified retreat and the acceptance conditions for later portal and collection work.
