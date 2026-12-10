# Historical Engineering Archive

This directory preserves earlier engineering records, runbooks, verification logs, and retired governance documents from the initial prototyping phases of Minecraft AI Core.

> **Not Active Policy:** Legacy stage labels (`Stage B`, `C1`–`C4`, `J6`/`J7`), Qwen arbitration rules, per-run token gates, and frozen-contract restrictions in these files are **retired**. For active policies and current status, see:
> - [`AGENTS.md`](../../AGENTS.md) — Active engineering mandate & policies
> - [`README.md`](../../README.md) — Current project overview & capabilities
> - [`docs/ARCHITECTURE.md`](../ARCHITECTURE.md) — Current architecture & roadmap
> - [`docs/ACCEPTANCE_STATUS.md`](../ACCEPTANCE_STATUS.md) — Current branch & verification status

## Archived Records

| File | Historical Scope |
| --- | --- |
| [`OVERNIGHT_REPORT.md`](OVERNIGHT_REPORT.md) | December 2026 release-prep continuation report |
| [`shutdown-verification.md`](shutdown-verification.md) | Windows client shutdown comparison (released vs. pinned Baritone 26.3 CI build) |
| [`C4_OAK_PROTOTYPE.md`](C4_OAK_PROTOTYPE.md) | Early oak-harvesting prototype specification and scoped runs |
| [`C4_SEQUENTIAL_EXECUTION.md`](C4_SEQUENTIAL_EXECUTION.md) | Early sequential MCP queue contract and historical run register |
| [`C3_J7_RELEASE_GATES.md`](C3_J7_RELEASE_GATES.md) | Historical J7 release-gate register and December 8 integration snapshot |
| [`C3_FINAL_ACCEPTANCE_READINESS.md`](C3_FINAL_ACCEPTANCE_READINESS.md) | Historical C3 readiness checklist |
| [`C3_J6_RUNTIME_RUNBOOK.md`](C3_J6_RUNTIME_RUNBOOK.md) / [`C3_J7_RUNTIME_RUNBOOK.md`](C3_J7_RUNTIME_RUNBOOK.md) | Historical J6/J7 manual runtime runbooks |
| [`C3_MAX_RADIUS_AUDIT.md`](C3_MAX_RADIUS_AUDIT.md) | Historical radius-enforcement audit |
| [`STAGE_B_CLOSURE.md`](STAGE_B_CLOSURE.md) / [`STAGE_B_SERVER_PROVENANCE_CONTRACT.md`](STAGE_B_SERVER_PROVENANCE_CONTRACT.md) | Historical provenance baseline records |
| [`STAGE_C1_CONTROL_MANAGER.md`](STAGE_C1_CONTROL_MANAGER.md) / [`STAGE_C2_SURVIVAL_GUARD.md`](STAGE_C2_SURVIVAL_GUARD.md) / [`STAGE_C2_ACCEPTANCE.md`](STAGE_C2_ACCEPTANCE.md) / [`STAGE_C3_CONTRACT_MAP.md`](STAGE_C3_CONTRACT_MAP.md) | Early control, guard, and mining contract notes |
| [`MCAICORE_EVENT_CATALOG.md`](MCAICORE_EVENT_CATALOG.md) | Early diagnostic log marker reference |

### Test-Pinned Historical Files Kept in `docs/`
Two historical checklist files remain at their original `docs/` paths because an automated regression test (`StageBStabilityTest`) reads them by path:
- [`docs/STAGE_B_IN_GAME_CHECKLIST.md`](../STAGE_B_IN_GAME_CHECKLIST.md)
- [`docs/ROUND5_ARBITER_IN_GAME_ADDENDUM.md`](../ROUND5_ARBITER_IN_GAME_ADDENDUM.md)
