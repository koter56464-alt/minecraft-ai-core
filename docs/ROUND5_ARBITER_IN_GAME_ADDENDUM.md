# Round 5 arbiter: additional in-game gates (ALL NOT RUN)

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

Use only a disposable Minecraft 26.3 test world, Fabric Loader 0.20.1, Baritone v1.20.0. No Codex/MCP. Preserve full `latest.log`, especially any Mixin apply errors. Compilation success alone is not evidence of these runtime interactions.

- [ ] **Build with Java 25**: actually compile `compileJava` + `compileClientJava`, `build`; attach full Gradle log. Verify `mcaicore.mixins.json` accepted and ALL three mixins applied. A mixin with `require=0` can silently miss its target, so absence of error alone is NOT proof.
- [ ] **Disconnect freeze+continue**: F6 while working pickaxe equipped, let task spend >10 ticks, disconnect to menu, stay 500 client ticks, reconnect to the SAME named singleplayer world/dimension. Verify retained `taskId`, `confirmedTargetCount` and `elapsedTicks` (no offline consumption), no old anchor, Guard holds HANDOFF until safe twice, no pre-disconnect Baritone route silently resumes.
- [ ] **Different world**: after F6 start, leave and load another world or dimension. Verify `world_changed_or_unverified`, no task/provenance/anchor carried into the new world.
- [ ] **Authoritative resource source**: in integrated singleplayer start F6 and a manual Baritone `#mine` task (Stage B harness only); break ore. Check `integrated_block_spawn` log and task-token/epoch matching. Without this exact log the mixin is NOT producing proven UUIDs; do not count.
- [ ] **Chest +5 / mined +1**: inject five diamond items from a chest with no mining proof (0 credit), then perform one Baritone-mine-process block break and confirmed player pickup (exactly 1 credit). A manual player break without Baritone mining active MUST NOT arm proof.
- [ ] **Partial pickup**: instrument server-authoritative pickup with quantity 1 followed by 2 from same 3-quantity entity; require two `VERIFIED_MINING` ledger receipts and final remaining=0. Must not count if inventory before/after mismatches.
- [ ] **Two-block merge**: two separately verified breaks, one entity each, observe in-game full merge and pickup. If `tryToMerge` binding misses, source MUST quarantine, not misattribute all 2 to one break. Partial native merges currently quarantine (no verified quantity transfer implementation).
- [ ] **Guard handoff / emergency**: server pickup during GUARD_HANDOFF never counted. F8 clears armed token immediately on next client tick; F9 never resurrects task. No pickup from prior task ID/control epoch may credit a new one.
- [ ] **Disconnected server thread**: ensure `integrated_provenance_hooks_registered` does not imply success of `Block.popResource` injection. Confirm `@Redirect` observed in logs, and server-side `playerTouch` delta; never infer proof from `ClientDropObserver` entity unload.
- [ ] **Server owner**: for authorized multiplayer, this client-only integrated implementation does NOT install on their server. Require explicit owner approval and a separate authenticated server protocol; never claim multiplayer proof from this build.
- [ ] **ARB-B10a-v1.0 (B-10a — 6 нормативных шагов, НЕ запускать в игре до разрешения Qwen)**:
  1. Ручной `#goto`, без задачи движка (`IDLE`, без F6).
  2. `HARD_HANDOFF` и отмена старого маршрута до rescue.
  3. Инкремент `controlEpoch`.
  4. Фактическое завершение спасения.
  5. Два `SAFE`-тика, затем `>= 20` тиков неподвижности без возобновления старой цели.
  6. Терминальный `IDLE`, без `COMPLETED`.

Pending full Stage B checklists remain at `docs/ROUND4_IN_GAME_CHECKLIST.md` and `docs/ROUND5_IN_GAME_RUNBOOK.md`.
