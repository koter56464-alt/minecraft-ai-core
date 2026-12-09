# Stage B manual integration checklist — disposable Minecraft 26.3 world

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

NOT executed by ChatGPT. Fill the `Observed` column and include `logs/latest.log`
with any failure report. Environment: Fabric for MC 26.3, Baritone v1.20.0,
Java 25, this mod built with Loom. Make a backup and use a disposable test world.

## Prerequisites

1. Check the launcher visually says 26.3 Fabric and that official Baritone
   `baritone-api-fabric-1.20.0.jar` is loaded as a mod.
2. Start a disposable creative/cheats-enabled testing world, then switch to
   survival when required. `/gamerule keepInventory true` may help with failures.
3. Press F6 while holding a working pickaxe to start domain accounting.
4. For route-pause tests, issue a *manual* Baritone `#goto` command. F6 by itself
   does not instruct Baritone to mine, and no invented AI task executor exists yet.
5. For each case, preserve log lines containing `MCAICORE`.

| Case | Stimulus | Expected observable outcome | Observed |
| --- | --- | --- | --- |
| B-01 | F6, manual Baritone movement, adjacent stationary lava | SOFT_PAUSE; `GUARD_PAUSED`; Baritone movement pauses, elapsedTicks frozen | NOT RUN |
| B-02 | Enter lava, when an earlier safe anchor is registered | HARD_HANDOFF; stop task pathing; Guard requests safe-anchor path; no promised survival | NOT RUN |
| B-03 | Underwater until air <=120 | HARD_HANDOFF / SEEK_AIR; if no air waypoint, must NOT invent a route | NOT RUN |
| B-04 | Hunger <=12 with edible hotbar food | SOFT_PAUSE / EAT_FOOD; confirm food consumption accepted by server | NOT RUN |
| B-05 | Clear all pickaxes while task RUNNING | BLOCKED / PICKAXE_BROKEN; never COMPLETED | NOT RUN |
| B-06 | F7 records home, then move away, F10 | HARD_HANDOFF / RETURN_HOME; observe waypoint handling | NOT RUN |
| B-07 | During Guard, press F8; try F6; then F9 | EMERGENCY_STOPPED physically cancels all movement and F6 is ignored until local F9 | NOT RUN |
| B-08 | Chest +5 diamond (without verified mining hook) | No mined credit; adapter quarantines unknown inventory delta | NOT RUN |
| B-09 | Chest +5 then REAL mined +1 diamond | **BLOCKED/PENDING**: verified mining pickup provenance hook missing. Cannot prove 1 credited in game yet | NOT RUN |
| B-10 | Guard safe restore twice; check route and epoch | Fresh token only; route must be replanned after hard handoff (**replan not wired**) | NOT RUN |
| B-10a | **ARB-B10a-v1.0:** (1) Ручной `#goto` без задачи движка (`IDLE`, без F6); (2) `HARD_HANDOFF` и отмена старого маршрута до rescue; (3) инкремент `controlEpoch`; (4) фактическое завершение спасения; (5) два `SAFE`-тика, затем `>= 20` тиков неподвижности без возобновления старой цели; (6) терминальный `IDLE` без `COMPLETED` | Старый `#goto` отменён, `controlEpoch` увеличен, `IDLE` без `COMPLETED` и без возобновления `#goto` за `>= 20` тиков (не запускать в игре до разрешения Qwen) | NOT_RUN |

## Acceptance blockers

B-09 requires a reliable local event source that proves an item pickup came from
Baritone-owned mining. B-10 requires actual task route reconstruction. Until these
exist and real-world tests are green, do NOT mark Stage B complete or enable Codex.
