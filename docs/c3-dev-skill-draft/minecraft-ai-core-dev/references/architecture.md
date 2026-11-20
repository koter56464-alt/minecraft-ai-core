# Current C3 architecture

| Boundary | What to preserve and where to check |
| --- | --- |
| ControlManager → CoreEngine | Existing monitor serializes Fabric connected tick, Guard and command handling. HUMAN outranks GUARD and AGENT. Command identity and epoch fence terminals and retries. Sources `AGENTS.md:101–114`, `MinecraftAiCoreClient.java:248–321`, `CoreEngine.java:139–219,344–396`. |
| SurvivalGuard | Local tick sensors, independent of network/LLM. Revokes the previous task and requires explicit reentry after release. Source `docs/STAGE_C2_SURVIVAL_GUARD.md:3–32`. |
| Baritone | START uses `BaritonePort`; terminal transition captures confirmation/history before route cancellation. Fabric cancellation covers mining process, custom goal, path and forced keys. Source `CoreEngine.java:139–167,344–371`, `FabricBaritonePort.java:45–69`, `AGENTS.md:121–133`. |
| Drop provenance | During FINALIZING_DROPS the old token stays live for confirmation. Completion follows confirmed delta or the documented early/timeout criteria. Capture inventory and receipts separately. Source `CoreEngine.java:294–339`, `docs/STAGE_C3_CONTRACT_MAP.md`, Fabric and finalization. |
| C4 | Transport steps 1–2 are deferred; use existing domain ordering and establish versioned schema and lifetime under approved C4 constraints. Sources `docs/STAGE_C3_CONTRACT_MAP.md`, coverage matrix, and `AGENTS.md:144–172`. |

Implementation sources are cited by filename and lines at C3-2. Find the current canonical files with `rg --files` and re-check line numbers at the active HEAD.
