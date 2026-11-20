# START, RENEW and STOP validation

Source: `CoreEngine.java:139–219`, `docs/STAGE_C3_CONTRACT_MAP.md` section «Валидация и жизненный цикл» and supplied C3-1 work order §4 (lines 58–115), numbered validation steps. Steps 1–2 are attributed to C4 by the work order (SOURCE: REPORTED).

| Step | Check at C3-2 |
| --- | --- |
| 3 | Session, then epoch. Reject SESSION_MISMATCH, then STALE_EPOCH, ahead of replay lookup. |
| 4 | Require nonblank commandId. Same-epoch replay cache applies to RENEW only. Successful RENEW writes it; epoch advance clears it. |
| 5 | START requires NONE. RENEW and STOP require AGENT. WRONG_OWNER is non-retryable. |
| 6 | START requires IDLE or AWAITING_EXPLICIT_COMMAND. RENEW and STOP require PLANNING, RUNNING or FINALIZING_DROPS. Wrong status is NOT_READY, retryable for START/RENEW. |
| 7 | START and RENEW require world, nonpause and inputReady (including living player/game mode, world, Baritone, focused input and ≥20 active ticks). STOP skips this. |
| 8 | START and RENEW reject HUMAN_INPUT_ACTIVE (retryable only on START). STOP skips this. |
| 9 START | Check threat, task ID nonblank, accepted task-ID ring (64), targetCount and maxRadius in 1…64, valid breakable nonair target. Accept by acquiring a new token, setting lease and PLANNING, incrementing epoch and calling startMine. A later terminal PATH_FAILED is independently observable. |
| 9 RENEW | Check matching active ID, then lease. At expiry close with TASK_LEASE_EXPIRED and reject the renew. On success cache the command and extend to now+600 without changing owner or epoch. |
| 9 STOP | Check matching active ID; close with CANCELLED_BY_STOP. Take the confirmed delta before releasing the token and preserve lastTask history until later completion or session reset. |

Use `StageC3ExternalTaskTest.java:12–109,145–216,384–414` for ordering and state, and `StageC3FinalizingDropsTest.java:12–101` for finalization and RENEW/STOP. Validate C2→C3 reentry differences using `ControlManager.java:230–255` and `docs/STAGE_C2_ACCEPTANCE.md:36–44`; an approved consolidated contract requires the original Qwen record.
