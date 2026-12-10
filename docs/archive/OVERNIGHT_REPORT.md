# Minecraft AI Core overnight report

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](docs/ACCEPTANCE_STATUS.md) for current branch and verification status.

## Release-prep continuation, December 3, 2026

**Release acceptance remains open.** The candidate now exits normally after gameplay and vanilla GUI Quit. C4 correctly rejected a known oak in an unloaded client chunk. Two integrated handoffs establish which ordinary and already-tagged pickups earn credit. The remaining release decisions concern late untagged destruction, final-world Baritone cache durability and physical human control.

Work continued locally on `overnight/release-prep` from the requested clean commit `3dbe2b6e30fe1b5ee280c714509eef7c36a02bf9`. Gameplay source and fixtures were tested through `eb72196`. Build verification through `e6110f9` produced the same production JAR, SHA-256 `ae0b0d4da6d98d272169a9c51783754c74910ac9bb03508d2f75547c2c4e1e68`. The original worktree stayed at `20489d5`. All launches used isolated test profiles or Loom. [Evidence index with hashes, log lines and timings](docs/verification/release-prep-continuation.json)

### Shutdown and dependency recovery

The dependency-only result from the prior mission justified testing the official 26.3 Baritone build `1.20.0-3-g5bb372ef` in the packaged client. Commit `a53fc2f` pins that build for compilation, test and Loader admission. The candidate passed the complete packaged gameplay suite with MCP present and exited 0, 0.297 s after the observer saw shutdown. An ordinary-client fixture invoked the vanilla return and Quit buttons, waited for the integrated server thread to terminate before Quit, and observed the game clear its running flag. Commit `73ea4a5` makes the fixture buildable separately and restricts world modification to a marked disposable save. [Shutdown comparison and fixture instructions](docs/shutdown-verification.md)

| Ordinary-client GUI test | Exit | Seconds after observed stop | Final-world Baritone region files |
|---|---:|---:|---|
| Previous core and released dependency | −8 | 15.250 | 0 |
| Candidate core and pinned dependency | 0 | 0.266 | 0 |
| Candidate with explicit fixture-only cache save | 0 | 0.281 | 4 |

In all three profiles the cache contained the known beacon at (5, −59, 5) before disconnect. A fresh process decoded the saved control region and recovered that exact position. Both ordinary exits left no region to reopen. This isolates an existing final-world write gap, including on the released dependency. Earlier GameTest-driven menu experiments could stop through the runner or reach Title while the server was still alive. The table uses the standalone client. [Readback results](../evidence/cont-cache-readback.jsonl) · [Candidate GUI log](../evidence/candidate-mcp-gui-fixture/console.log) · [Released control](../evidence/candidate-mcp-gui-fixture-released/console.log) · [Explicit save](../evidence/candidate-mcp-gui-fixture-save/console.log)

The dependency can be recovered after the Actions archive expires. A clean LF checkout at upstream commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288` reproduced the CI JAR byte for byte. Of 495 entries, the Windows CRLF build differed only in `mixins.baritone.json`. The archive and clean source build both passed the installer. Both the installer and direct Gradle compilation rejected the other same-version JAR. Commits `15d9689` and `e6110f9` supply the source recipe and enforce the pin through the build scripts and direct Gradle entry point. The archived and source routes were exercised locally. The live authenticated CLI download remains unverified. [Source recipe](fabric/libs/README.txt) · [Upstream CI](https://github.com/cabaletta/baritone/actions/runs/45052731239) · [Installation controls](../evidence/cont-dependency-install.json)

### Pickup attribution

| Integrated-server observation | Result |
|---|---|
| Ordinary F6 stone mining, natural cobblestone pickup, commit `288b3ec` | Server-linked drop, inventory +1 and confirmed +1. An earlier overhead fixture reached `NO_PENDING_DROPS` with inventory and credit both zero. The underfoot fixture isolates actual pickup. |
| Interrupted attack A followed by same-item task B, commit `901ed99` | Client and server observed A attacking stone. F8 cancelled A, F9 released control and the settle interval elapsed. Only B's distinct cobblestone block broke. A received 0 and B received 1. |
| A's tagged drop collected during B, commit `eb72196` | Vanilla generated the drop under A. The fixture held and released pickup delay on that exact entity. The original UUID was linked before A settled. During B the entity disappeared into inventory (+1), B's own target remained intact and B finished with 0 credit. |

The trace uses Fabric attack and break callbacks. Polling the transient client mining flag missed an attack that Baritone clears between samples. These tests run against the normal integrated-server hooks in the production JAR. The overhead case documents a bounded finalization limitation. It recorded no later pickup and gives no basis for awarding credit. [Packaged trace](../evidence/candidate-mcp-release-verified/console.log) · [Overhead observation](../evidence/candidate-mcp-pickup-control/console.log)

**RB-1 remains open.** The model admits an action from A first entering server destruction after B arms. No runtime trial established that ordering or showed wrong-task credit. The installed server passes a sequence into block-break action handling. Vanilla also has a deferred-destruction path whose later tick calls `destroyBlock(pos)`. The production hook samples the armed task at destruction. A tagged drop can be correctly rejected later while this earlier attribution boundary remains unresolved. [Server action dispatch](../evidence/cont-server-action.txt) · [Deferred destruction bytecode](../evidence/cont-server-game-mode.txt) · [J7 gate register](docs/C3_J7_RELEASE_GATES.md)

### Chunk residency and navigation

- **C4 S5 verified on this candidate** in `67c8cd1`. HOME at (8, −60, 8) retained its full support window. A normal unload packet withdrew the client's neighboring chunk containing the server oak at (17, −60, 8). The radius-16 production scan examined 14,718 loaded positions, skipped 2,359 absent positions and found zero candidates. The command ended with `NO_LOADED_TARGET`, zero credit, no issued or pathing route and the server tree intact.
- **Native N2 HOME verified in survival** in `04f20e5`. The opt-in navigator harvested four four-log trees, gained 16 logs in inventory, confirmed 16 and returned to the original HOME. The arrival record showed 10 stable ticks, quiet navigation and no fallback.
- **Five N1 fixture lanes reached their endpoints** in the development derivative. Commit `6639a12` replaces a constant success flag with a measurement of Baritone's actual forced inputs. Terminal, corner and collinear descent, flat and ascent controls recorded 24, 30, 30, 22 and 29 frames respectively. Every exit had inputs clear. [Trial files](../evidence/candidate-mcp-lanes/logs/mcaicore-nav-test/)

### Verification and remaining decisions

The Java 21 domain build passed 192 tests with one existing disabled replay test. The Java 25 Fabric build passed 106. The overlapping offline subset passed 121 with one disabled. The evidence-tool checks passed. The clean Fabric build included all six GameTest classes and the standalone GUI probe. The production JAR excludes the fixture classes, development harness and dependency JARs. The packaged and Loom runs passed eight gameplay assertion groups and exited 0. The evidence index identifies the current binaries and preserves the distinction between the release candidate and the navigation development derivative. [Final build](../evidence/cont-verified-build.log) · [Preserved JUnit XML](../evidence/cont-verified-junit/) · [Loom suite](../evidence/cont-pin-verified-loom/console.log)

The builds used Gradle 9.8.1 and Loom 1.19.7. From the worktree root, run `./fabric/gradlew -p . clean build` on JDK 21, then `./fabric/gradlew -p fabric clean build gametestClasses guiCacheProbeJar` and `./fabric/gradlew -p fabric runClientGameTest` on JDK 25. For the packaged comparison, the local command from the parent directory was `python run-continuation.py candidate-mcp-release-verified` in a fresh evidence directory. Local drivers bounded game processes to 300 s with 60 s for observed shutdown. The complete Fabric build took 11.516 s against a 220 s limit. [Packaged driver](../run-continuation.py) · [Loom driver](../run-continuation-loom.py)

1. **RB-1 needs an architectural decision on origin at dispatch.** Preserve an independently observed originating task through any deferred server destruction, or establish a server-side boundary proving the prior action cannot still complete. Unknown and stale origins should fail closed. Receipt of a packet alone does not establish completion of deferred work. Changing the frozen provenance contract requires arbitration under the project policy.
2. **RB-3 needs a final-cache lifecycle decision.** Review an upstream final-world close/flush path, or authorize a bounded adapter at an appropriate disconnect boundary. Verify it by ordinary Quit and independent disk readback with dirty data, then measure save latency with a representative cache. The existing public synchronous save was exercised only by the fixture. The pinned build resolves JVM termination in the exercised profiles. Historical J7 elapsed-time and owner sign-off requirements retain their original scope.
3. **RB-4 through RB-6 and C4 S7 need physical verification on the candidate.** The isolated two-window experiment observed a moving route, then native Win32 focus on the helper while Minecraft still reported active. The route subsequently timed out and cancelled. It yielded no in-game focus-loss transition or first five return ticks. Physical rebound Attack/Use/Sneak, GUARD takeover, shield-through-F8, F9 sequencing, C4 interruption and real Alt-Tab with W held/released remain pending. [Focus trace](../evidence/candidate-mcp-focus-win32/console.log) · [Project policy](AGENTS.md)

The final process check covered 29 recorded runtime PIDs and 26 observed MCP ports. It found zero mission runtimes and zero listeners on those ports. The authenticated packaged MCP health check had returned HTTP 200 in-world. The release worktree and report commits are local. Automatic command review blocked recursive removal of the temporary source-rebuild-lf checkout outside the release worktree. That scratch directory remains beside the source-build evidence. [Process and socket check](../evidence/cont-cleanup.json)

## Historical overnight run ending at `3dbe2b6`

The following records describe the earlier dependency, binaries and observations.

**2026-12-02 to 2026-12-03, Europe/Moscow. Release acceptance remains open.** The final packaged client completed all three gameplay assertion groups and subsequently exited −8. JUnit reported 298 passed and one existing disabled test. Two production calls now check actual client chunk residency before HOME and mining decisions.

| Priority | Status | Outcome |
|---|---|---|
| P0, JVM shutdown | PARTIAL | Reproduced on the pinned build. Matched residual worker IDs to Baritone using JFR, jcmd and the watchdog report. The dependency-only upstream CI control exited 0. Its version fails the supported mod's declared dependency predicate. |
| P1, release blockers | PARTIAL | Reconciled the J7 register and closure records. Verified simulated input, a server-credited shield block, moving native route cancellation and MCP lifecycle. Fixed HOME/C3 chunk residency. Physical gates, untagged cross-credit reachability and shutdown approval remain open. |
| P2, regressions | PARTIAL | Both full builds, the offline subset and evidence-tool checks passed. All registered GameTests reached their pass markers on the final packaged JAR and through Loom. The complete Loom task failed on client exit. The attempted C4 S5 scan remains unverified. |
| P3, Nether design | DONE | Documented threats, equipment admission, ownership, anchors, portals, budgets, transition and recovery rules, upstream reuse and acceptance tests. [Architecture proposal](docs/nether-autonomy-architecture.md) |

## Git and scope

The supplied mission directory was empty and outside Git. The source checkout was `C:/Users/user/Documents/Codex/2026-12-02/minecraft-ai-core-autonomous-principal-engineer`, clean on `fix/human-control-priority` at `20489d5c78888d7151f775499d7dd5b0504bf0e4`. Its local main and origin/main refs pointed to `942b072`. The mission branched from the human-control fix to retain its previously verified behavior.

The separate worktree is `C:/Users/user/Documents/Codex/2026-12-02/autonomous-overnight-engineering-mission-minecraft-ai/repo`, branch `overnight/release-prep`. It began clean at the same full hash. Final production source is `d1ddd2c950fe245e42578c3565d29d830ef8ec05`. The pre-report HEAD was `4ceaa941a2532b63b6c55f11d8459c78a80f83e2`. The report commit is the final HEAD. Git computes its object ID from the report itself. The following commands resolve that exact ID and read the post-commit record of both worktree states. The companion note is local.

```powershell
$final = git log --diff-filter=A -1 --format=%H -- OVERNIGHT_REPORT.md
git notes --ref=overnight-release-prep show $final
```

| Commit | Verified change |
|---|---|
| `cb6e5dd` | Exercised default mouse and rebound keyboard Attack during C3, plus an actual server shield-block statistic increase across F8. |
| `2ce23e7` | Documented the shutdown controls, worker attribution and current release gates. |
| `f88fc16` | Added the design-only Nether architecture. |
| `14cdf01` | Observed the in-game character move during a native C4 route, then verified simulated rebound mouse Sneak takeover, route cancellation, restored break/place settings and cleared forced inputs. |
| `d1ddd2c` | Reused the chunk-cache residency query for HOME/Guard and C3. Added a packaged regression for missing HOME ground and interrupted mining. |
| `4ceaa94` | Updated navigation and shutdown records and bound the final evidence to the tested artifacts. |
| Report commit, resolved above | Recorded results, limits and remaining release decisions. |

All work stayed local. The normal Minecraft profile and production server configuration were outside the mission. The installed libraries and assets supplied read-only inputs. Test worlds, options, game logs and MCP configuration were isolated. The final source checkout remained at its initial HEAD.

## Builds and tests

The table gives executable commands as run from the mission directory, the parent of the worktree. `bounded.py` selected the indicated JDK and ran from the worktree, except for the separate upstream build. Its JSON files record the expanded command, working directory, wall time and exit code. The local runner paths are linked below.

```powershell
$py = 'C:/Users/user/AppData/Roaming/uv/python/cpython-3.12.16-windows-x86_64-none/python.exe'
$pwsh = (Get-Process -Id $PID).Path
```

For `gradle` commands, the runner expanded the executable and common arguments to `$JAVA_HOME/bin/java.exe -classpath fabric/gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain --offline --no-daemon --console=plain`. The selected JDK directories were `C:/Users/user/Documents/Codex/2026-11-19/v/work/c3-jdk21/jdk-21.0.13.1+2` and `C:/dev/tools/jdk-25.0.5.1+2`. Project Gradle was 9.8.1 and this worktree resolved Loom 1.19.7. [Bounded runner](../bounded.py) · [Run evidence](../evidence/)

| Command | Exit | Seconds | Result |
|---|---:|---:|---|
| `& $py bounded.py domain 600 21 gradle -p . clean build` | 0 | 26.532 | Full Java 21 domain suite |
| `& $py bounded.py fabric 600 25 gradle -p fabric clean build gametestClasses` | 0 | 19.078 | Initial full Fabric build and input fixture |
| `& $py bounded.py evidence-tools 120 25 $pwsh -NoProfile -File tools/Test-C3-Evidence.ps1` | 0 | 0.609 | Case IDs, log markers, incomplete-session aggregation and hash-mismatch rejection |
| `& $py bounded.py offline 120 21 'C:/Program Files/Git/bin/bash.exe' ./run-offline-checks.sh` | 0 | 2.422 | Offline subset, 121 passed, 0 failed, 1 disabled |
| `& $py bounded.py c4-test-classes 120 25 gradle -p fabric gametestClasses` | 1 | 6.625 | Experimental fixture failed to compile because a checked Brigadier exception escaped its callback |
| `& $py bounded.py c4-test-classes-fix 120 25 gradle -p fabric gametestClasses` | 0 | 5.797 | Fixture compiled with explicit exception reporting. Its runtime result appears below. |
| `& $py bounded.py native-test-classes 120 25 gradle -p fabric gametestClasses` | 0 | 5.609 | Independent loaded-world native navigation regression compiled |
| `& $py bounded.py final-fabric 600 25 gradle -p fabric clean build gametestClasses` | 0 | 11.156 | Clean final build after the production chunk fix, including all Fabric JUnit tests and three GameTest classes |
| `& $py bounded.py upstream-source 600 25 C:/dev/tools/jdk-25.0.5.1+2/bin/java.exe -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain --no-daemon --console=plain '-Pavailable_loaders=fabric' :fabric:build` | 0 | 437.641 | Separate official 26.3 source checkout, upstream Gradle 8.14.4. The runtime control used the digest-verified upstream CI artifact. |
| `& $py run-loom.py` | 1 | 48.328 | Standard project wrapper task `--offline --no-daemon --console=plain -p fabric runClientGameTest`. Three gameplay groups passed, then the child JVM exited −8. |

| Final JUnit suite | Discovered | Passed | Failed | Errors | XML skipped | Disabled within skipped | Other skipped |
|---|---:|---:|---:|---:|---:|---:|---:|
| Domain, 17 XML files | 193 | 192 | 0 | 0 | 1 | 1 | 0 |
| Fabric, 17 XML files | 106 | 106 | 0 | 0 | 0 | 0 | 0 |
| Total | 299 | 298 | 0 | 0 | 1 | 1 | 0 |

The disabled case is `StageDPendingTest.replayedCommandIdMustReturnCurrentStateWithoutResettingCounters()`, a pre-existing Stage D replay test. The offline runner overlaps JUnit. The PowerShell harness reports one aggregate PASS. Neither contributes to the total of 298. Existing suites cover bootstrap, planning/stuck/lease timeouts, pause and recovery, Guard interruption, F8/F9 arbitration, simulated focus, tagged settlement, native cancellation and settings restoration. The current XML manifest is separate from the historical J7 manifest. [Verification manifest with hashes](docs/verification/overnight-verification.json) · [Preserved XML](../evidence/junit/)

## Runtime ledger

Each packaged command was `& $py run-game.py CASE`, using the case name in the first column. The launcher reused the existing isolated Windows desktop and packaged-client recipe, installed the listed mods into a fresh profile and observed the game process directly. Scenarios had a 300-second ceiling and a 60-second shutdown ceiling. The post-main watchdog fired before either ceiling on the failing shutdown runs. In the Loom row, the first number is the Gradle wrapper exit and the child JVM exit appears alongside it. [Packaged launcher](../run-game.py) · [Loom launcher](../run-loom.py) · [Dependency-only control fixture](../evidence/WorldCycle.java)

| Case / evidence folder | Seconds total | Exit | Observed outcome |
|---|---:|---:|---|
| [baseline](../evidence/baseline/) | 34.719 | −8 | Original packaged input assertions passed. Four residual pool workers. |
| [baritone-control](../evidence/baritone-control/) | 43.406 | −8 | A create/wait/close world cycle reproduced without core or MCP. |
| [fabric-control](../evidence/fabric-control/) | 19.579 | 0 | Same world-cycle test, Baritone absent. Normal exit. |
| [upstream-control](../evidence/upstream-control/) | 19.656 | 0 | Same world-cycle test with the upstream CI artifact verified against GitHub's SHA-256. Normal exit. |
| [candidate-mcp](../evidence/candidate-mcp/) | 34.109 | −8 | Extended Attack, Use, shield and F9 assertions passed with MCP installed. |
| [candidate-mcp-worlds](../evidence/candidate-mcp-worlds/) | 31.234 | 1 | Input test passed. Experimental scan fixture failed at HOME admission before the oak scan. |
| [candidate-mcp-native](../evidence/candidate-mcp-native/) | 37.141 | −8 | Input and independent native-route takeover assertions passed. |
| [candidate-mcp-residency](../evidence/candidate-mcp-residency/) | 39.469 | −8 | All three final gameplay groups passed on the packaged JAR with MCP. |
| [loom](../evidence/loom/) | 48.328 | 1 / −8 | The same three final groups passed through the standard development entry point. |

The dependency-only fixture was built from the worktree directory with the following commands. The single-entrypoint Fabric descriptor is preserved alongside its source. [Control descriptor](../evidence/fabric.mod.json)

```powershell
$jdk = 'C:/dev/tools/jdk-25.0.5.1+2/bin'
$lib = Get-ChildItem ../evidence/baseline/mods/fabric-client-gametest*.jar
& "$jdk/javac.exe" -encoding UTF-8 -cp $lib.FullName ../evidence/WorldCycle.java
& "$jdk/jar.exe" --create --file ../evidence/world-cycle.jar -C ../evidence WorldCycle.class -C ../evidence fabric.mod.json
```

The final production JAR SHA-256 is `8174a33b3aa22a0c9ded23d782c264a4af4bf53b4d7f529e3acb4a6b220a84b9`. The final packaged test mod SHA-256 is `362761003a6d45b4898d02156574e8a70c76f4ee7870e51a9593f5e506744f0c`. The manifest identifies the packaged mods and selected evidence files. The three pass markers in the final packaged log are at lines 299, 392 and 478. Loom logged the same markers at lines 285, 377 and 465. [Final packaged log](../evidence/candidate-mcp-residency/console.log) · [Loom log](../evidence/loom/console.log)

## Investigation outcomes and remaining work

**Shutdown, RB-2 and RB-3.** The hypothesis that Minecraft AI Core or MCP was necessary for the hang failed the dependency-only comparison. The released Baritone pool uses non-daemon workers and its cache schedules long-lived work. The baseline JFR identifies all four workers, including the two parked without Baritone frames. In the final three-world profile JFR attributed all seven surviving pool workers to Baritone. MCP's non-daemon HTTP dispatcher had disappeared, and its remaining HTTP worker was daemon. The health endpoint answered HTTP 200 in-world, the discovery file disappeared on stop, and the post-stop HTTP probe timed out. The timeout alone cannot identify the listener. All four disposable MCP ports were separately observed with no listening socket after process exit. The project telemetry writer borrows Minecraft's I/O pool and was disabled in these runs.

The game reported `Watchdog (Client shutdown from post-main)`. The final packaged JVM took 15.266 seconds from observed stop to exit. JFR, jcmd and the watchdog report refer to the same process. No mission timeout or forced cleanup was needed. [Final in-world dump](../evidence/candidate-mcp-residency/active.threads.txt) · [Post-main dump](../evidence/candidate-mcp-residency/post-main.threads.txt) · [Thread starts](../evidence/candidate-mcp-residency/thread-starts.txt) · [Watchdog report](../evidence/candidate-mcp-residency/crash-reports/crash-2026-12-03_00.12.00-client.txt)

Upstream's 26.3 CI archive matched GitHub's published digest. The official Fabric mod `1.20.0-3-g5bb372ef` exited normally in the isolated control. A query against the installed Fabric Loader 0.20.1 API returned `false` for the core's `~1.20.0` constraint. The upstream source build from a shallow checkout labeled itself `1.20.0`; that filename cannot identify the tagged release. No dependency or lifecycle patch entered the branch. The supported API cannot destroy the primary instance or drain its shared pool. The next step is a reviewed dependency decision, a compatible packaged build, a GUI quit, and a cache write/reopen durability check. J7's elapsed-time and owner sign-off gates remain open. [Upstream CI run](https://github.com/cabaletta/baritone/actions/runs/45052731239) · [Upstream investigation and API references](docs/shutdown-verification.md) · [Loader predicate probe](../evidence/CheckVersion.java)

**C4 S5 and client residency.** The S5 hypothesis was that withdrawing the neighboring target chunk would produce `NO_LOADED_TARGET` while the home position still qualified. Attempt one failed on `unreported exception CommandSyntaxException`. Attempt two compiled, but the withdrawn chunk also intersected the HOME safety window. The log recorded `check=HOME reason=UNSAFE_LEDGE home=(0, -60, 0)` and the assertion timed out. The S5 fixture, registration and associated build change were reverted at the two-attempt limit. The compiled fixture and log survive in local evidence. No S5 scan or successful S5 terminal was observed. A future fixture needs an independently verified loaded HOME safety window and a distinct absent chunk inside the target sphere. [Failed source](../evidence/C4WorldGameTest-abandoned.java) · [Compiler log](../evidence/c4-test-classes.log) · [Failed runtime](../evidence/candidate-mcp-worlds/console.log)

Separately, installed Minecraft bytecode showed that `ClientLevel.hasChunk(int,int)` returns constant true. Both the HOME/Guard and C3 adapters used it. The C4 scanner already used the client chunk cache, whose lookup requests FULL status with creation disabled. The two-line production change reused that lookup. A distinct regression checked loaded ground and a naturally absent remote cell. It then withdrew the active C3 player's chunk through a normal server packet and observed `CHUNK_UNLOADED`, zero credit, no active task and no issued/pathing route. The packaged and Loom suites verified the fix on its first implementation attempt.

**Pickup, RB-1.** Tagged cancellation, settlement and the existing model have automated coverage. An old untagged action first entering server `openBreak` after task B arms can credit B in the model. Production reachability, a production positive control and an independent trigger-time link remain unverified. Historical N6 stopped before launch because its proposed target was not equivalent to the integrated client. The current mod still declares a client environment and depends on an integrated-server ledger. Preserve the existing gate. The next experiment needs an integrated-source witness of the old action's identity and ordering on both sides of arm B. No provenance changes were made. [Release register](docs/C3_J7_RELEASE_GATES.md) · [Historical topology decision](<../../../2026-11-21/minecraft-ai-core-j7-2-case/outputs/J7-N6/N6-equivalence.md>)

**Human release gates, RB-4 through RB-6, and C4 S7.** All gameplay input in these runs was simulated. The following checks require observations on the exact candidate.

- Physical mouse-bound Sneak during AGENT movement, separate rebound Attack and Use, and physical movement taking over an active GUARD. Verify epoch, released AI inputs, continued player action and no automatic restart.
- Physically hold Use with the shield raised through F8. Record a server-credited block after the stop. Exercise overlapping and repeated F9, release F8 and require a fresh valid F9.
- Genuine Alt-Tab with an active route. Release W outside focus, observe the first five world ticks after return, then repeat holding W through return. Check epoch, ownership, cancellation and absence of stale movement.
- Physical interruption of the C4 mission for S7. Separately observe GUI Quit on the exact release candidate for CASE_15. The GameTest stop path supplies independent development evidence.

**Manifest, RB-7 and RB-8.** The historical closure record marks both gates mechanically closed on J7 `4ce7caff`, with 17 XML files, 160 passed and one skipped. Those artifact identities and results retain their original scope. The current register links the newer findings and the new manifest covers 34 final XML files. [Historical closure record](<../../../2026-11-21/minecraft-ai-core-j7-2-case/outputs/J7-N6/closure-record.json>) · [Current verification manifest](docs/verification/overnight-verification.json)

**Development acceptance.** Builds, the listed deterministic tests, and the three scoped gameplay behaviors are verified. Existing village, building, ownership and provenance policies received no relaxation. Full N1 descent, native N2 HOME completion, C4 S5, cache durability and equivalence to earlier runtime binaries remain outside the verified results. The historical J7 and sequential C4 development decisions retain their original scope.

**Release acceptance.** Not accepted. Required human evidence, the untagged provenance boundary and supported-profile clean shutdown remain outstanding. No release, merge, push, deployment or server configuration change occurred. No mission JVM, diagnostic process or temporary server was left running.
