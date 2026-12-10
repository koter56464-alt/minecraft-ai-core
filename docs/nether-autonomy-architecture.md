# Nether autonomy architecture

> **Status:** **Planned** (architecture proposal; not yet implemented or runtime-verified).

The proposed first milestone is an out-and-back walk inside an already loaded Nether shelter. A player chooses the destination and authorizes one trip. Resource collection and portal transit have separate acceptance milestones.

## Contracts to reuse

| Existing component | Responsibility in the proposal |
|---|---|
| `CoreEngine` and `ControlManager` | Bind actions, planner replies and path results to the current session, task ID and control epoch. Validate authority again when applying a result. Terminal cleanup invalidates pending work. |
| `SurvivalGuard`, `GuardPort` and `SurvivalGuard.Reading` | Preserve the control lock and existing tick order. The current reader reports health, burning, lava, air, hunger and tool condition (and hostile threats on the experimental autonomy branch). Collect additional Nether observations in an adapter and extend `SurvivalGuard.Reading` cleanly when needed. Missing data denies admission. |
| `C4OakMission.Game`, `C4SegmentedRoute` and `C4HomeArrival` | Reuse the bounded leg and settlement policies. Oak's item ID, 16-log quota and tree classifier stay specific to oak. A walking survey records observations without claiming mining credit. |
| `FabricWorldPort`, `NativeBaritoneNavigator`, `FabricBaritonePort` and `BaritoneSettingsScope` | Reuse loaded-cell queries, path validation, scoped settings and cancellation. The native leg tracks task, epoch, goal and leg ID. Verify dimension, arrival and route safety independently. |
| `IntegratedServerProvenance` and `DropProvenanceLedger` | Future collection needs the server break, spawn, merge and pickup chain plus inventory reconciliation. Bind receipts to the originating token and scope consumption to the dimension. The untagged late-action case remains a release gate. |
| MCP mailbox | Optionally choose one admitted survey macro before departure. Keep execution deterministic. A planner reply cannot expand budgets, acquire HUMAN ownership or resume a stopped task. |

## Threats and admission

| Observation | Admission or interruption policy |
|---|---|
| Lava, flowing fluid, burning or exposed fire | Inspect floor, body, head, adjacent flow and visible approach. Reject edges beside open lava or a potential flow from above. Immersion or burning interrupts the mission and yields to existing Guard policy. Normal water placement evaporates in the Nether. Exclude water-bucket landings and extinguishing plans. |
| Falls, ledges, magma, soul sand and gravel | Require loaded full support and head clearance on each step, a safe landing and a checked reverse edge. Reject exposed bridges, unstable floors, blind descents and hazardous contact blocks. Account for slow terrain on the return trip. |
| Ghast or incoming fireball | Require a sheltered corridor and an occluded retreat anchor. Invalidate exposed routes on a hostile sightline, a projectile near the corridor or a destroyed cover block. Recheck the return leg before retreating. |
| Piglins, brutes, hoglins, fortresses and bastions | Require an equipped gold armor piece. It reduces ordinary piglin risk. Brutes, active aggression and hostile groups still block admission. Exclude containers, gold-bearing targets and bartering. A blind corner or incomplete entity sample counts as unknown. |
| Construction or uncertain protection | Admit only a player-approved corridor. Preserve protected cells on outbound and retreat legs. Oak log/leaf proximity and the current portal-cell veto cannot certify that a build belongs to nobody. |
| Equipment or environmental change | Require a live, grounded player, armor, food for the return, usable shield and identified shelter. Proposed trial thresholds are health ≥18/20, hunger ≥16/20 and two food items. In exposed heat require fire resistance covering the full return allowance plus reserve, or reject. Recheck before each leg. |

Check HUMAN ownership before any response to a threat. Fire resistance and a shield confer no authority to enter lava, fight or break blocks. [Nether terrain](https://www.minecraft.net/en-us/article/around-block--nether-wastes) · [Piglin behavior](https://www.minecraft.net/en-us/article/nether-update-java) · [Ghasts](https://www.minecraft.net/en-us/article/ghast)

## Anchors, navigation and HOME

Record a shelter only after the player has stood on safe ground. Store session, dimension key, position, support, cover and last verified return corridor. Keep mission HOME distinct from manual F7 HOME. Prefer the current shelter, then the most recent reachable anchor with verified cover. Revalidate floor, fluid, hostile sightlines, protection and reverse path at use time. Discard anchors on disconnect, life change, missing chunks or changed support. If no safe retreat exists, halt and alert.

Use pinned Baritone (`CustomGoalProcess`) via `NativeBaritoneNavigator` and `BaritoneSettingsScope` as the primary navigation engine on surveyed loaded cells. Inspect both current and next path before movement. A valid goal or path event alone cannot establish entity safety, chunk residency, ownership or arrival. Keep breaking, placing, digging down, water-bucket falls, parkour, automatic portal entry and assumed lava walking disabled. Restore the exact settings acquired for the leg and clear owned input on cancellation, exceptions and lease expiry. [Pinned APIs](https://github.com/cabaletta/baritone/tree/v1.20.0/src/api/java/baritone/api) · [Pinned settings](https://github.com/cabaletta/baritone/blob/v1.20.0/src/api/java/baritone/api/Settings.java)

Compare HOME coordinates only after matching the dimension. Retain the two-block sphere and one-block vertical band, with ten consecutive active world ticks on safe ground, quiet navigation and no mining. Any fallback cell requires the same checks and an explicit record of the resulting anchor.

Initially the player traverses portals. A later transit macro requires verified entry and exit portal identities, destination shelter and explicit authority for one crossing. Save the departure record, terminate the source leg, cancel controls, seal receipts and restore settings. The current dimension-change callback invalidates the mission and rotates its session. Witness the actual destination and exit position before fresh local admission. Scaled coordinates are lookup hints. An unexpected exit, relink, missing return portal, disconnect or timeout ends the transfer.

## State machine

| State | Accepted event and action | Next state |
|---|---|---|
| Idle | Fresh command for dimension, destination and budgets | Admit |
| Admit | Ownership, gear, shelter, sensors and return allowance valid. Capture HOME and token | Plan outward |
| Admit | Missing observation, unsupported terrain or unsafe equipment | Rejected, record reason |
| Plan outward | Permitted loaded corridor and reverse path found within planning budget | Walk outward |
| Plan outward or walk outward | New obstacle, safe return still possible, replan available | Plan outward once |
| Walk outward | Reached verified destination and stopped | Observe |
| Observe | Record one result and reserve the return allowance | Return |
| Return | Reached revalidated shelter | Settle |
| Settle | Ten valid ticks, no outstanding motion, mining or receipts | Completed |
| Settle | Drift or changed support | Return if an eligible fallback and budget remain, otherwise Failed |
| Any active state | Manual takeover, F8, accepted bridge stop, session loss, death or unexpected dimension change | Cancelled. Clear owned input, seal credit and invalidate pending work. |
| Any active state | Guard intervention | Cancel mission and yield to Guard. Guard may perform a bounded retreat or halt. |
| Any active state | Deadline, unsafe route, unknown observation or exhausted reserve | Failed. Release owned resources and report the last safe position. |
| Portal departure | Explicit transit, sealed source and witnessed transition within deadline | Await fresh admission in destination dimension |
| Terminal | F9 may release an eligible hold. A fresh command and fresh checks start work | Idle or Admit |

Process F8 before release and ordinary actions. Overlapping or repeated F9 is insufficient. While HUMAN owns control, Guard can report hazards but cannot actuate. Discard route completions that arrive after revocation or session rotation.

## Proposed trial budgets

Allow one mission and one current leg, HOME and at most two fallback anchors. Limit the corridor to a 16-block horizontal radius and a one-block step. Use 64 live cell checks per tick, 2,048 checks per plan, one outward replan and one retreat attempt. Set zero portal and collection attempts. Allow up to 120 active ticks to plan and 600 for the round trip, including 240 reserved for return. Require sufficient reverse cost and settlement allowance before departure. Retries debit the same budget. A separate 90-second monotonic limit expires during pause and is checked before the next action. The existing renewable 600-tick lease cannot extend that deadline.

Resample relevant observations on block changes, entity appearance, damage, equipment changes, route replacement or dimension events. Run existing cheap ownership and Guard checks on each tick. Record state transitions, first rejection and terminal outcome with dimension and consumed budgets. No per-tick model calls are needed.

## Implementation and acceptance sequence

1. **Read-only admission.** Replay gear, shelter, threat and missing-sensor fixtures. Identical event sequences must yield identical decisions and counters. Observe admission on a disposable Nether shelter without acquiring inputs.
2. **Single-dimension walking.** Add only a bounded survey, return and settlement. Inject a lava flow, projectile, removed floor, unloaded next chunk, unsafe fallback and stale path result in deterministic tests. Assert refusal before movement, exact setting restoration and a terminal outcome. Run a packaged round trip on safe terrain and compare actual HOME and inventory.
3. **Interruption.** Test HUMAN and Guard handoff, held Use across F8, stale F9, lease expiry, disconnect and interrupted return. Check task ID, epoch, cleared inputs, sealed receipts and no auto-resume. Exercise interruption in an integrated shelter. Verify physical rebound keyboard/mouse actions and real Alt-Tab separately.
4. **Paired portals.** Test colliding coordinates in two dimensions, relinked exits, expired transfer, death during transit and stale source receipts. Live acceptance requires witnessing both actual endpoints, a new destination session and explicit return admission.
5. **Optional resource macro.** Start with one allowlisted natural block outside protected areas. Reserve return time before mining. Require server-linked pickup and inventory reconciliation, then settle at dimension-correct HOME. Exercise delayed A/B receipts before release.

Use an isolated packaged profile and disposable worlds, with a 300-second external limit per scenario and 60 seconds for JVM shutdown diagnostics. Record artifact hashes, session, epoch, actions, outcomes and process exit. Cache persistence after reopen and physical input remain separate release checks.

## Compatibility and licensing

The project domain and adapters are MIT. Minecraft 26.3 supplies collision, world keys, entity queries, damage and inventory APIs under Mojang's terms. Fabric Loader 0.20.1 and Fabric API 0.166.2+26.3 provide lifecycle events and the integrated test harness under Apache-2.0. Baritone API Fabric 1.20.0 is a separately installed LGPL-3.0 dependency. Its 26.3 CI shutdown comparison uses a different mod version. MCP Fabric 0.10.0+26.3 is optional and MIT. Keep its authenticated loopback transport outside the game loop and let its client lifecycle own shutdown. [Project dependency notices](../THIRD_PARTY.md) · [Shutdown evidence](archive/shutdown-verification.md) · [Fabric API](https://github.com/FabricMC/fabric/tree/26.3) · [MCP Fabric](https://github.com/denfry/mcpfabric)
