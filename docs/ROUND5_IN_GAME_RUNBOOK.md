# Round 5 — reproducible build & game runbook

Status: **NOT RUN IN GAME**. Stage B unaccepted. Preserve and complete the
original `docs/ROUND4_IN_GAME_CHECKLIST.md`; don't tick an item by inference.

## 1 — Windows JDK 25 / Gradle 9 build (preferred machine)

Use a FULL JDK 25 (Java runtime + javac); Minecraft's bundled JRE alone will
not compile the mod. Install Gradle 9.x and ensure `gradle --version` works in
PowerShell. Never substitute Java 21 for the Fabric client. From the extracted
repository directory, in PowerShell:

```powershell
# Adapt the directory to your actual JDK installation.
$env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-25*' |
    Sort-Object Name -Descending | Select-Object -First 1).FullName
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& "$env:JAVA_HOME\bin\javac.exe" -version
gradle --version
powershell -NoProfile -ExecutionPolicy Bypass -File .\fabric\build-windows.ps1
```

JDK auto-selection above applies only to a machine with Temurin JDK 25 in
that default directory; otherwise set `JAVA_HOME` to your actual JDK path.
The script checks SHA-256 of the official Baritone API jar, downloads it only
if absent, invokes **real Gradle** `clean compileJava compileClientJava build`
and writes `checks/fabric-gradle-windows.log` even on preflight errors.
If successful, inspect `fabric/build/libs/mcaicore-0.3.0-dev.jar` (name
from the current Gradle `archivesName` and `mod_version`). Not yet produced
in this environment.

On Linux/macOS with the same dependencies and JDK25:

```sh
bash fabric/build-locally.sh
```

Produces `checks/fabric-gradle-local.log` even when blocked. A log containing
only `BLOCKED` or `MCAICORE_BUILD_EXIT=3` is **NOT** a build result.

## 2 — disposable local world (after genuine build success)

Copy the built mod, Fabric API matching 26.3 and the official
`baritone-api-fabric-1.20.0.jar` to the launcher instance's `mods` folder.
Verify Fabric Loader 0.20.1 and Java 25 in the launcher. First launch an
expendable singleplayer test world with cheats; optional
`/gamerule keepInventory true`. Use a flat lit test area (no survival valuables).
Capture the game's `logs/latest.log` and look for `MCAICORE` lines.

1. **Smoke:** Open world, confirm no entrypoint crash/classloading error.
   F6 starts target-accounting for 10 diamonds/2400 ticks, **not mining**.
   A manual Baritone `#goto x y z` can supply a temporary navigation route.
   Enter safe coordinates from your own test world, not random server terrain.
2. **Safe anchor/return:** On safe flat ground, press F7, walk away, then F10;
   expect RETURN_HOME. Repeat F7 near a hostile mob within 8 blocks or an
   unsafe 3-block ledge within 2 horizontal blocks; expect rejection.
3. **SOFT_PAUSE/re-pause:** While an existing manual Baritone path is moving,
   introduce adjacent lava WITHOUT entering it. Confirm physical stop,
   `GUARD_PAUSED` and frozen elapsed ticks. Remove lava, allow two safe checks,
   confirm physical continuation, reintroduce lava and confirm second stop.
4. **F8/F9 regression:** While danger still exists press F8 then F9. F8 must
   physically stop Baritone and lock new tasks; F9 must re-evaluate the SAME
   danger, re-apply the matching Guard action (not silently treat it as SAFE),
   and must not auto-resume old tasks.
5. **HARD_HANDOFF:** Stage a survivable lava retreat with F7 recorded first;
   watch for path cancellation and an attempted route to a revalidated anchor.
   Under a solid ceiling build a flooded 2-block-high horizontal tunnel ending
   in a dry 2-block-high cavity; verify SEEK_AIR can find the lateral exit.
   With no reachable cavity, only `guard_unresolved` is acceptable, never a
   fabricated successful rescue. Guard is not guaranteed to survive.
6. **Food/invalid tool:** Run F6 with a usable pickaxe, lower hunger to <=12,
   put edible food in the hotbar, confirm use key eventually releases. Removing
   all usable pickaxes must become `BLOCKED`, never `COMPLETED`.
7. **Reconnect:** Disconnect/reconnect, ensure no old home/anchor, no orphan
   Baritone action and no spending offline task ticks. New start must be local.
8. **Accounting:** Chest +5, craft/drop and unknown inventory changes must
   yield zero mining credit. Legitimate mined +1 and block/drop identity cases
   are **BLOCKED** until the server companion and authoritative chain are
   implemented; mark these as blocked, not passing.
9. **Route recovery:** After HARD_HANDOFF confirm Guard-owned route is canceled
   on release. Actual task route restoration is **BLOCKED** until Stage C.

## 3 — evidence handoff

Save `checks/fabric-gradle-windows.log` (or Linux log), `logs/latest.log`,
`checks/round5-offline-results.txt`, completed checklist observations, and
Minecraft instance mod list. Never mark A, B, or complete Stage B green until
actual Gradle, authenticated provenance, and world tests prove them.
