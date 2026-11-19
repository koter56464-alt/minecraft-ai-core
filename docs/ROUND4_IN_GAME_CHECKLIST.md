# Stage B in-game checklist — Round 4 (NO in-game checks performed)

Target Minecraft 26.3, Fabric 0.20.1, Baritone 1.20.0, Java 25. Perform on an expendable single-player world and then an authorized test multiplayer server. Never use a real survival inventory for destructive tests.

- [ ] **Gradle compile:** `bash fabric/build-locally.sh` => real compileJava(21), compileClientJava(25), build and Gradle output file. Status: BLOCKED (JDK25/Gradle/dependencies unavailable in this sandbox).
- [ ] **Launch:** Fabric client loads, the AI Core entrypoint ticks exactly once per client tick; no NoClassDefFoundError or incompatible Baritone API.
- [ ] **F7/F10:** record safe home and safely route home; F7 must refuse an unsafe position; revalidate on use.
- [ ] **F8:** physically cancel Baritone movement even under GUARD; local F9 unlocks it; AI commands cannot unlock it.
- [ ] **Lava:** enter danger near a prepared safe anchor; observe HARD_HANDOFF, path cancellation and return to verified anchor; verify no path if anchor unsafe.
- [ ] **Air lateral:** underwater tunnel with solid ceiling and horizontal air exit; guard routes to the exit instead of doing nothing. If no exit, `guard_unresolved` must appear in the client log, NOT an invented safe route. This does not guarantee survival.
- [ ] **Anchor validation:** a hostile mob within eight blocks or a three-block drop within two horizontal blocks prevents selecting that anchor. Verify mob placement/removal changes decision.
- [ ] **Food:** hold use key only when safe/appropriate; no endless eating; confirm key release after change of plan and emergency.
- [ ] **Pause cycle:** Baritone path actively moves; request SOFT_PAUSE => physical stop; remove safety condition => resumes; trigger it again => stops again.
- [ ] **Disconnect/reconnect:** time budget does not tick offline; old world anchor never survives new level; no orphan Baritone process continues movement.
- [ ] **Item origin:** chest +5 without event, then confirmed mine +1 => precisely one credited. The current CLIENT-ONLY observer does NOT establish this proof; mark blocked pending server authority.
- [ ] **Break/drop:** record verified break id, dimension, tool/enchants, authoritative loot oracle output, exact drop entity UUID and independently confirmed player pickup. Server component not implemented: BLOCKED.
- [ ] **Craft/drop:** nonmining receipt must update inventory baseline without credit; unknown delta produces anomaly flag, no credit.
- [ ] **HARD_HANDOFF replan:** reconstruct old task route only after revalidation; blocked until Stage C executor exists. Autonomous launch prohibited.
- [ ] **Logs:** attach `latest.log`, client debug logs, Baritone events and real Gradle transcript; compare task statuses/tokens with Java test results.

**Acceptance:** all checkboxes must be actually observed; a Java-only PASS is not a game PASS. Stage B remains NOT ACCEPTED.
