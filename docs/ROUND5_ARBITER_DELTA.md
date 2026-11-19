# Minecraft AI Core — Round 5 arbiter fixes (2026-11-16)

Status: **Stage B NOT ACCEPTED**. Frozen 26.3 / Fabric Loader 0.20.1 / Loom 1.19-SNAPSHOT / Baritone 1.20.0 / client Java 25 / domain Java 21. No Codex/MCP. Do not call this a Fabric compile or world test.

## Applied to EXISTING Round 5 (not a new engine)

1. **Disconnect continuity**: `MinecraftAiCoreClient` retains its `CoreEngine`, `GuardV1`, mutable `FabricWorldPort` and attribution baseline when client loses its world. New `SessionContinuity` forces physical Baritone cancellation, HARD_HANDOFF and disconnected Guard ticks without spending task budget. Reconnection to the same endpoint/world-name + dimension reuses the same task and counters; resets level-scoped anchor/home and requires Stage C replan. If world key is unknown or changes, session is aborted with an explicit log. This heuristic identity key is **not authenticated server identity**. Process restart remains out of scope.
2. **Partial pickups / merged drops**: `DropProvenanceLedger` holds `remainingByEntity` and multiple per-break traces for each surviving UUID, supports `confirmPickup` 1+2 for 3, and `mergeDropEntities(UUID survivingEntityId, UUID absorbedEntityId)` moving remaining origin allocations. Same-item merged stacks from distinct break IDs preserve distinct loot caps. Unknown / partially transferred merges are quarantined; no guessed attribution or silent clipping. Successful credits are atomic per `confirmPickup` call.
3. **Integrated-server-first provenance (uncompiled integration)**: added real code targeting `PlayerBlockBreakEvents.AFTER`, server `ServerPlayerGameMode.destroyBlock` scope, `Block.popResource` spawn of actual loot ItemEntity UUID, `ItemEntity.tryToMerge`, `ItemEntity.playerTouch`, and a bounded local in-process pickup-evidence queue. Rather than rerolling random loot tables (which cannot reproduce exact Fortune outcomes), the oracle caps at the **actual server-generated resources emitted by the game's loot pipeline**. Only an armed local task while Baritone's mine process is active can produce receipts. Client verifies task token + control epoch + player ID + inventory delta before forwarding to existing `InventoryProvenanceGate`. Unknown client deltas never count as mined. Full game proof and precise Baritone task ownership are **NOT established**; `@Redirect(require=0)` fails closed if the 26.3 bytecode target differs, and actual mixin application must be logged in game.
4. **Small fixes**: Baritone mod dependency `~1.20.0`, solid floors/nearby ledges use collision shapes rather than `isSolidRender`, restored two assertions on preserved `confirmedTargetCount`/`elapsedTicks` after F8/F9 clear, documented reconcile-only-RUNNING behavior.
5. **Wrapper**: the official Gradle wrapper binary is NOT available in the sandbox. Added `fabric/generate-wrapper.sh` and `.ps1`, which run Gradle's actual `wrapper` task in a temporary empty project, pin 9.2.1, and copy `gradlew`, `gradlew.bat`, JAR and properties into `fabric/`. Until run, do NOT call this an installed wrapper.

## Evidence in this archive

- `checks/round5-arbiter-offline-results.log`: **46 PASS / 0 FAIL / 1 DISABLED** using local javac/java 21 and JUnit assertion shims. 35 Round 4 + 6 earlier Round 5 + 5 new `Round5AttackTest` checks.
- `checks/fabric-gradle-local.log`: **exit=3**; JDK 25 prerequisite missing. No Fabric class compiled; no Gradle resolution attempted.
- `bash -n` validation for the shell scripts and `python -m json.tool` on Fabric/mixin JSON passed.

## Important blockers / rejection conditions

- All new Minecraft-facing classes/mixins are **uncompiled and not observed** in game. JDK 25, Gradle 9.x and dependency download are mandatory to resolve API/mixin errors.
- The actual `Block.popResource` injection has `require=0` on purpose: if bytecode changes, expected authoritative spawn evidence is missing and NOTHING is credited. Validate by observing `integrated_block_spawn` logs after a test break.
- A prior pickup occurring during GUARD_HANDOFF intentionally remains uncredited. Unknown merge, missed drop callback, deferred client inventory synchronization, concurrent unrelated item receipts => anomaly/undercount rather than invented `COMPLETED`.
- Original Gemini `Round3AttackTest` source still unavailable. Round 5 arbiter reproductions are our own, not attributed to Gemini.
- Stage C executable route restoration, owner-verified multiplayer provenance, actual Baritone-owned mining attribution, game tests, and real Fabric build still block acceptance.

## Build / test

```bash
./run-offline-checks.sh
cd fabric
bash generate-wrapper.sh    # requires local Gradle 9.x; generates official wrapper files
bash libs/install-baritone-api.sh
bash build-locally.sh       # requires JDK 25 and network; stores ../checks/fabric-gradle-local.log
```

On Windows: `powershell -ExecutionPolicy Bypass -File .\fabric\generate-wrapper.ps1`, then `powershell -ExecutionPolicy Bypass -File .\fabric\build-windows.ps1`.

See `docs/ROUND5_IN_GAME_RUNBOOK.md` for pre-existing manual tests and `docs/ROUND5_ARBITER_IN_GAME_ADDENDUM.md` for new server-proof checks.
