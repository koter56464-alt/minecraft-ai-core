# Round 4 delta (one page)

- Frozen API `CoreEngine.tryStartMining`, `StartOutcome`, `currentToken`, `GuardV1.tick`, `GuardPort`, `WorldPort` preserved.
- `AirEscapePlanner`: BFS 6-connected through safe traversable cells, lateral corridors under ceilings. If no known safe route, adapter calls `alertNoSafeRoute` => logs `guard_unresolved`, clears Baritone movement, remains in GUARD; never silently treats null as safe.
- `SafeAnchorPolicy`: checks terrain, headroom, liquids, Enemy entities and steep ledges; `FabricWorldPort` revalidates saved positions, prioritizes safe home, refuses unsafe F7 position.
- `DropProvenanceLedger`: ID-based block-break/drop/pickup ledger and loot-oracle contract, explicit anomaly flags; never trusts proximity. `ClientDropObserver` wired into `ClientEntityEvents`; records candidate entity UUIDs only; **server-authenticated break and pickup provenance is not implemented**.
- Offline runner explicitly excludes `fabric/`. 4+7+15+9 = 35 actual Java 21 checks; 1 disabled until D. Original Gemini Round3AttackTest wasn't supplied: 9 new locally-authored reproductions cover its specified gaps.
- Fabric client build: NOT performed. See `checks/round4-fabric-build-attempt.txt`: JDK25 + Gradle + dependencies unavailable. Real source/API compatibility remains unconfirmed.
- HARD_HANDOFF route restoration: intentionally blocked by missing Stage C executor. No autonomous play.
- In-game test matrix: `docs/ROUND4_IN_GAME_CHECKLIST.md`, all boxes unchecked.
