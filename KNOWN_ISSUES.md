# Known Issues, Active Limitations & Historical Findings

For current branch verification, built JAR digests, and open physical acceptance items, see [`docs/ACCEPTANCE_STATUS.md`](docs/ACCEPTANCE_STATUS.md).

## 1. Active Known Issues & Open Limitations

* **Physical Human Priority & Focus Acceptance (Pending — NOT Closed).** Automated Fabric Client GameTests verify simulated mouse/keyboard Attack/Use takeover, shield blocking across `F8`, fresh `F9` release, and open-screen/GUI behavior in an integrated world. Real physical-device checks (rebound Attack/Use/Sneak against active `AGENT` and `GUARD`, held keys across genuine OS Alt-Tab/focus changes, and physical GUI interactions on `feat/gui-neon`) remain open for owner hands-on verification.
* **Paper / Dedicated Multiplayer Runtime (Unverified Live).** Current automated tests run on Minecraft 26.3's integrated server. While newer capabilities on `feat/autonomous-capabilities` are designed strictly around client-side vanilla packets and loaded client chunks (no privileged server APIs), live testing on a dedicated Paper 26.3 server (real network RTT, anti-cheat container pacing, and client-only provenance mode) has not yet been executed.
* **Experimental Autonomy Branch Pending Live Paper & Merge Review.** `feat/autonomous-capabilities` (`d489197`, JAR `00a20563...`) passes a clean build, 115 Fabric unit tests, and all 10 live Minecraft 26.3 Client GameTests (including empty-inventory `stone_pickaxe` progression, structure protection, smart food main-inventory swap, and F8/F9 cancellation), and awaits live Paper server validation, physical check, and owner merge authorization.
* **Provenance Edge Cases & Correlation Queue Bound.** Integrated-server break-to-drop correlation binds outgoing break actions to task tokens and rejects cross-task credit on delayed break delivery. Rare missing break-to-drop links and quarantined inventory deltas can still occur in field runs. If 4,096 outstanding mining actions fill the correlation queue, further mining receives no provenance credit until reconnect.
* **Baritone Cache Save Latency & CI Artifact Pin.** The pinned Baritone CI build (`1.20.0-3-g5bb372ef`) resolved the observed post-main watchdog exit on GUI Quit, and the client invokes public Baritone cache save on integrated disconnect while the world is available. Save latency on very large world caches remains unmeasured. Upstream CI archives expire over time, though the pinned source revision reproduces the exact binary (`fabric/libs/README.txt`).
* **Unimplemented Autonomous Domains (Planned).** Smelting/furnace automation, chest/storage indexing and offloading, dynamic runtime mod capability discovery, and autonomous Nether execution are planned and not yet implemented.
* **Disabled Legacy Test.** One legacy Stage D replay unit test remains disabled in the domain test suite.

## 2. Risk-Based Review Triggers

Routine development, builds, tests, and internal refactors do not require formal arbitration. Perform a focused engineering risk review whenever a change involves:

- Updating, patching, or replacing Baritone (`1.20.0-3-g5bb372ef`), or modifying client disconnect/shutdown behavior.
- Introducing any `mcaicore` thread, executor, scheduler, shutdown hook, or network/LLM client (must use named daemon `mcaicore-*` threads with explicit close paths and shutdown tests).
- Changing Human Priority (`HUMAN > GUARD > AGENT > BARITONE`), `F8`/`F9` semantics, or `SurvivalGuard` life-critical safety behavior.
- Modifying input sensing, key clearing, or focus handling (invalidates prior physical input evidence).

---

## 3. Historical Findings Archive

> **Historical Record:** The findings below document earlier Stage B, J7, and December 2026 release-prep investigations. They are preserved as factual engineering history, not active legacy freeze policies or Qwen arbitration gates.

### Historical Shutdown Finding — `SB-RISK-02` (Baritone 1.20.0 Release JAR)

With the original released `baritone-api-fabric-1.20.0` JAR (prior to pinning commit `5bb372eff0cf0da68f7c29f3917ed8d4828e5288` / `1.20.0-3-g5bb372ef`), quitting to title through the standard GUI path could leave Baritone's static non-daemon `ThreadPoolExecutor` workers (`pool-4-thread-1..3`, frames `baritone.o$a.run` / `baritone.o.b`) alive after Minecraft post-main completed. In Minecraft 26.3, `ClientShutdownWatchdog` then terminated the JVM after ~15 seconds with `EXIT_CODE=-8` and wrote a `crash-*-client.txt` report.

Static bytecode inspection of `mcaicore` confirmed zero direct thread creation (`new Thread`, `Executors`, `ThreadPoolExecutor`, `ScheduledThreadPoolExecutor`, `ForkJoinPool`, `CompletableFuture`, `Timer`, `ThreadFactory`, `ExecutorService`, `addShutdownHook`). Pinning the upstream 26.3 CI build (`1.20.0-3-g5bb372ef`, which switches Baritone worker threads to daemon `Baritone-*` threads) plus invoking public cache save on disconnect resolved the observed GUI Quit watchdog exit in automated Loom and standalone GUI probes. See [`docs/shutdown-verification.md`](docs/shutdown-verification.md).

### Historical Provenance Analysis — `SB-RISK-03` (Rapid Restart / Untagged Late Action)

During historical Stage B / J7 C3 testing, `C3` added a 20-active-tick post-cancellation settle barrier (quarantined at tick 100) and `proof_excluded_at_terminal` draining to narrow drop-attribution mixing across rapid restarts. A model-only untagged counterexample (`CASE_25` / `MODEL_PROVEN`) showed that if an untagged action entered server-side destruction after a subsequent task armed, credit could be misattributed in the model. On the December 9 build (`337bbdb` / `2c2eb12`), outgoing break actions were bound directly to the originating task token, and `DelayedBreakGameTest` verified zero cross-credit on delayed break delivery in integrated tests. Historical J7 artifact logs retain their original recorded scope in [`docs/C3_J7_RELEASE_GATES.md`](docs/C3_J7_RELEASE_GATES.md).
