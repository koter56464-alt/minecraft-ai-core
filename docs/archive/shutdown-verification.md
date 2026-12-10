# Packaged client shutdown on Windows

Minecraft 26.3, Loader 0.20.1, Fabric API 0.166.2+26.3, JDK 25.0.5.1. Each row used a fresh game directory and a disposable integrated world. The world-cycle fixture created a world, waited for chunks and 60 client ticks, then closed it. GameTest requested application shutdown. Elapsed time starts when the observer saw the client log `Stopping!` (250 ms polling). The watchdog belongs to Minecraft.

| Scenario | Gameplay evidence | Seconds after stop | JVM exit |
|---|---|---:|---:|
| Packaged core + released Baritone | Human-control assertions passed | 15.328 | −8 |
| World cycle + released Baritone, core absent | World cycle completed | 15.156 | −8 |
| Identical world cycle, Baritone and core absent | World cycle completed | 0.094 | 0 |
| Identical world cycle + upstream 26.3 CI Baritone, core absent | World cycle completed | 0.172 | 0 |
| Packaged core + released Baritone + MCP Fabric 0.10.0 | Extended human-control assertions passed | 15.343 | −8 |

The core JAR in both gameplay rows has SHA-256 `4282a2bd028296e2a254a9365f8d6b95f086c5f889f69776eef6f6ee26242689`. The control fixture has SHA-256 `efe40909ae984f2ee88656c6048d824becd1092a6b2c9694e8bfe22aba426ee0`. Core and MCP are unnecessary to reproduce the pinned dependency failure.

The final core JAR after the chunk residency fix has SHA-256 `8174a33b3aa22a0c9ded23d782c264a4af4bf53b4d7f529e3acb4a6b220a84b9`. Its three registered GameTests each logged their pass marker in both the packaged MCP profile and the Loom development profile. The packaged JVM exited −8 after 15.266 seconds from the observed stop. JFR attributed all seven residual pool workers in that multi-world run to Baritone. IDs 119, 120, 150, 159 and 160 started in the cache constructor. IDs 141 and 142 started in path-related code. The regular Loom task also returned 1 after the client exited −8.

## Worker identity on the original release dependency

For baseline JVM PID 13072, Flight Recorder captured these thread start events. Each stack contains `ThreadPoolExecutor.execute` and the indicated Baritone caller. The same Java IDs appear in the post-main thread dump and the game's own crash report.

| Java ID | Pool worker | Baritone evidence | Post-main state |
|---:|---|---|---|
| 116 | pool-4-thread-1 | `baritone.o$a.run` on worker | Waiting on the cache work queue |
| 117 | pool-4-thread-2 | `baritone.o.b` on worker | Sleeping in cache maintenance |
| 137 | pool-4-thread-3 | `baritone.em.onTick` at thread creation | Waiting in the executor's transfer queue |
| 138 | pool-4-thread-4 | `baritone.i.a` at thread creation | Waiting on the same transfer queue |

The first two IDs also appeared in the in-world jcmd sample. JFR recorded the other two starting later. The watchdog report says `Watchdog (Client shutdown from post-main)`. The fixed core pool has four workers, uses the default non-daemon factory and leaves core timeouts disabled. The 60-second keepalive for excess workers cannot drain these four. Cache maintenance starts when the world opens. Closing a world queues a save. Navigation cancellation releases the route. The published provider API keeps its primary instance and exposes no pool shutdown. [Pinned pool](https://github.com/cabaletta/baritone/blob/v1.20.0/src/main/java/baritone/Baritone.java) · [Cache](https://github.com/cabaletta/baritone/blob/v1.20.0/src/main/java/baritone/cache/CachedWorld.java) · [Provider contract](https://github.com/cabaletta/baritone/blob/v1.20.0/src/api/java/baritone/api/IBaritoneProvider.java)

In the MCP profile, the authenticated loopback configuration used a disposable Java home and an ephemeral port. An in-world health request returned HTTP 200. The active dump contained non-daemon `HTTP-Dispatcher` and daemon `mcpfabric-http-1`. After client stop, the dispatcher and discovery file were gone, the health request timed out, and the worker still present was daemon. MCP Fabric's client stopping callback calls its public `stopBridge()`, which stops the HTTP server, closes auditing and removes discovery. Minecraft AI Core reads the config/router/server holder on the tick thread. Optional navigation telemetry borrows Minecraft's noncritical I/O pool and was disabled in these runs.

## Upstream investigation before the dependency change

The published 26.3 Fabric JAR, SHA-256 `49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6`, predates the 26.3 branch change. The upstream CI archive for commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288` matched GitHub's published SHA-256 `a5917a7e74b712c7d0bf9d22f010a1df9e592676d73fb03659a5fe266b33c980`. Its Fabric API mod SHA-256 is `aaae5211eb31a45752ddc6da8208c05b701b3f3af280161c37871f74d2d6a5b7`. The branch names the shared workers and makes them daemon. Its world-close path still submits cache saving asynchronously. Normal process exit alone establishes no disk durability. [Release](https://github.com/cabaletta/baritone/releases/tag/v1.20.0) · [PR 5123](https://github.com/cabaletta/baritone/pull/5123) · [26.3 code](https://github.com/cabaletta/baritone/blob/5bb372eff0cf0da68f7c29f3917ed8d4828e5288/src/main/java/baritone/cache/WorldData.java) · [Verified upstream build](https://github.com/cabaletta/baritone/actions/runs/45052731239)

Fabric Loader 0.20.1 returned `false` for the core manifest's `~1.20.0` predicate applied to `1.20.0-3-g5bb372ef`. Only the dependency control ran this prerelease. The supported core profile still fails. Evaluate a compatible published build with the complete packaged client and a cache write/reopen comparison. J7 RB-2 and RB-3 retain their release gates, including the GUI path and owner decision. This GameTest evidence identifies the workers on the current candidate.

## December 3 release-prep comparison

The candidate pins the official 26.3 CI Fabric JAR at the digest above for compilation,
tests and Loader admission. The installer accepts a retained, digest-checked CI archive.
The four-world packaged run with MCP completed all assertions and exited 0 in 0.125 s
after observed stop. Its live dump shows named daemon Baritone workers.

A standalone Fabric fixture ran the packaged client on a disposable offline profile.
It opened a copy of the same flat world with Quick Play, packed a beacon at (5, −59, 5),
and found that position through Baritone's cache API. It pressed the vanilla pause
menu's return button, waited for the integrated server thread to terminate, then
pressed the title screen's Quit button and observed the client clear its running flag.
This fixture used the regular Minecraft client without the Fabric GameTest runner.

| GUI scenario | JVM exit | Seconds after observed stop | Cache after exit |
|---|---:|---:|---|
| Prior packaged core and released Baritone | −8 | 15.282 | No region file |
| Candidate core and CI Baritone | 0 | 0.031 | No region file |
| Candidate with explicit cache save in the fixture | 0 | 0.469 | Four region files |

The pin fixes JVM termination in both exercised exit paths. RB-3 remains open for
the last world's dirty cache. The positive control used Baritone's synchronous public
save before leaving the world. The ordinary GUI runs produced no final region save
message. The 26.3 Baritone mixin observes `Minecraft.setLevel`; the normal final
disconnect can clear the world without a subsequent world-open notification. The
positive control does not measure save cost under a large working set. Changing
the core's lifecycle interaction with Baritone requires architecture review.
[Upstream world events](https://github.com/cabaletta/baritone/blob/5bb372eff0cf0da68f7c29f3917ed8d4828e5288/src/launch/java/baritone/launch/mixins/MixinMinecraft.java)

### Repeat the ordinary-client GUI comparison

With JDK 25 run `./fabric/gradlew -p fabric guiCacheProbeJar`. Add
`fabric/build/verification/gui-cache-probe.jar` alongside the normal mods in a
disposable offline profile. Use a copy of a flat, uncached Overworld with spawn
near (0, −60, 0), and create an empty `mcaicore-gui-cache-fixture` file inside
that copy's world save directory. Launch the normal client with
`--quickPlaySingleplayer "New World"` (substitute the copy's folder name).
The verifier places a beacon at (5, −59, 5) and invokes the game's menu buttons.
Record the process exit, the two `GUI_CACHE` markers, and the contents of
`baritone/minecraft/overworld_384/cache` inside the save after exit.

Repeat with a fresh identical copy and the JVM property
`-Dfixture.cache.saveControl=true`. Opening the control's gzip region
`r.0.0.bcr` in a fresh process recovered the beacon at the original position.
Normal Quit left no region to reopen on either dependency. The separately built
fixture repeated the GUI results with the candidate and the released baseline.
The test records cache durability for explicitly packed data in this world.

### Reproducing the candidate dependency

A clean LF checkout at `5bb372eff0cf0da68f7c29f3917ed8d4828e5288` built the
same Fabric JAR as CI, SHA-256
`aaae5211eb31a45752ddc6da8208c05b701b3f3af280161c37871f74d2d6a5b7`.
The upstream Gradle 8.14.4 wrapper ran on JDK 25 with the explicit CI version and
the Fabric loader selected. A Windows checkout with CRLF produced the same
entry names and byte-identical class files. Its one different resource was
`mixins.baritone.json`. Both the installer and the ordinary Gradle compilation
rejected that JAR. This provides a verified installation path after the CI archive
expires. [Source recipe](../fabric/libs/README.txt)
