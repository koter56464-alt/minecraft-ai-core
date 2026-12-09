# C4 oak mission

Use the C4 Fabric JAR in an isolated Minecraft 26.3 single-player profile with Fabric Loader 0.20.1, Fabric API 0.166.2 and the Baritone API Fabric build pinned in the root README.

- `/mcaicore-c4 oak [radius]` starts the local mission. The initial radius is 1–16 and defaults to 8. A local start at radius 8 tries 12 and then 16 when no eligible candidates remain at the current radius. This includes continuing after a tree is harvested or excluded as unreachable, while the existing replan budget permits another target. Other initial radii are fixed. The radius is independent of the 16-log quota.
- `/mcaicore-c4 oak llm [radius]` optionally waits for one MCP planner decision. The decision cannot extend the requested search radius. Local segment replans issue no model calls. Use `tools/Invoke-C4OakPlanner.ps1` with the existing authenticated loopback MCP Fabric 0.10.0 bridge and local llama.cpp.
- `/mcaicore-c4 status` displays the current state. Read it through `mcaicore-c4-bridge status` via MCP while walking, since opening chat changes input readiness. Esc freezes active world timers.

The cycle is SELECTING_TARGET → ROUTE → MINING → RETURNING_HOME → terminal. C4 scans loaded positions in the requested sphere relative to START, using at most 8192 block probes per tick. A connected oak component contains 3–64 candidate logs and has nearby leaves. The agent logs the anchor and fixed log positions before approach. It can exclude an unreachable component for 1200 active world ticks and select another from the captured scan. A vanilla mining action requires a reachable, still intact fixed log. C4 never starts Baritone MineProcess for target discovery or mining.

By default C4 uses its own bounded walk planner with Baritone input overrides. It verifies loaded walking edges and stops before handing over control. It supports flat terrain and one-block steps. It does not place blocks, dig walking routes or force-load chunks. Each segment has at most 32 walking edges, with at most eight segments per navigation route. It verifies again before moving down each edge. Segment planning, stall recovery and total replan budgets are measured on active world ticks and run under the same renewable external lease. Safety and manual priority remain under the existing ControlManager and Guard.

HOME is recorded at the exact START position and dimension. If the original cell becomes unsupported or its route fails, the adapter can select safe nearby ground as a fallback settlement target. Settlement requires 10 consecutive active ticks within a 2-block sphere and a 1-block vertical band, with no pending/active Baritone route or active mining. The existing Stage B gate must confirm 16 new oak logs and the inventory must retain an increase of at least 16. SB-RISK-03 remains OPEN_UNPROVEN. A failed or cancelled mission is terminal and needs an explicit new START.

## Background execution and native sprinting

In a dedicated profile, set `backgroundAutonomy=true` in `config/mcaicore.properties` and restart the client. Keep vanilla pause-on-lost-focus disabled. Background C4 requires a running, authenticated MCP Fabric command listener on loopback in an integrated world. The [bridge emergency-stop command](BRIDGE.md) works while Minecraft is unfocused. Refocus Minecraft to use local F8. A GUI screen or overlay continues to block autonomous input.

C4's native route uses Baritone's `allowSprint` preference. Baritone checks the route and food level before sprinting. C4 scopes out sprint ascents, sprint jumping and sprint swimming, and restores prior settings when it releases navigation.

The same oak mission is available through the [C4 sequential execution bridge](C4_SEQUENTIAL_EXECUTION.md).
The original single-mission commands retain their baseline behavior.

## Scoped development evidence

S1–S4 and S6 passed on `6eed8ab` in the isolated Minecraft profile. S3 traversed two approach segments of 32 and 12 edges to reach oak 14 blocks above HOME. S6 returned `HOME_RETURN_FAILED` with the player's position outside tolerance. S7 remains `BLOCKED_HUMAN_INPUT`.

The S5 rerun on `9a38bae` used the corrected client cache lookup. The radius-64 scan saw 1,097,917 loaded positions, zero unloaded positions and zero candidates. It reported `NO_TARGET_IN_RADIUS`, leaving the unloaded-chunk runtime case open. The cache lookup resolves to `getChunk(..., FULL, false)`, which returns null for an absent chunk.

In-world V2 evidence identifies the MCP HTTP dispatcher and daemon workers, and Baritone workers 1 and 2. The two unnamed pool workers from A6 were absent from these runs and remain `UNKNOWN_OWNER`. The shutdown verdict remains `NOT VERIFIED`.

On the December 3 release candidate, HOME at (8, −60, 8) remained safe after
the server withdrew the client chunk containing the planted tree at (17, −60, 8).
The radius-16 production scan observed 14,718 loaded and 2,359 absent positions.
It ended with `NO_LOADED_TARGET`, zero credit, an intact server-side tree and
no issued route. This supplies the missing S5 development observation.
