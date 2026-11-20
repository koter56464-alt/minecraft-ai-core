# Frozen or excluded zones

- Stage B attribution path: `DropProvenanceLedger`, `InventoryProvenanceGate`, `IntegratedServerProvenance`, associated provenance mixins, frozen Stage B evidence, B-09 and Watchdog harness. Read through existing boundaries. Sources `AGENTS.md:26–37,121–133`, `docs/STAGE_B_CLOSURE.md:21–59`, C3-1 and C3-2 owner work orders §1.
- During the post-07058f4 audit, production code, test code, dependency pins, build configuration and async work are out of scope. No new Thread/Executor, and no push. A different task must resolve its own allowable paths; GATE_C1 general executor policy does not authorize one here. Sources owner audit mandate §§1,7 and `AGENTS.md:116–133,198–212`.
- Do not use reflection or forced state for gameplay proof except where specifically authorized by the governing gate. Use the public dev commands and normal world mechanics for C3 manual checks. Sources `AGENTS.md:26–32`, current owner mandate §4 and `docs/STAGE_C3_CONTRACT_MAP.md:50–58`.
