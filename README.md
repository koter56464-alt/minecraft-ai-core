# Minecraft AI Core

**KOTER56464** develops this experimental Fabric mod for single-player Minecraft. Its oak mission finds loaded trees, approaches and mines them, checks pickup evidence against inventory changes, and attempts to return to HOME. The local planner works without an LLM. An optional MCP Fabric bridge accepts bounded planning decisions.

Baritone executes C4 tree approaches, pickup routes and HOME return. Core selects eligible targets and verifies arrival. The integrated client binds mining credit to the task that sent the break action and saves the active Baritone cache on disconnect. Physical input and focus transitions still need hands-on verification. [Verification and release gates](docs/C3_J7_RELEASE_GATES.md) · [Architecture and roadmap](docs/ARCHITECTURE.md)

## Build and install

Use Minecraft Java Edition **26.3**, Fabric Loader **0.20.1**, Fabric API **0.166.2+26.3** and Baritone API Fabric **1.20.0-3-g5bb372ef**. The wrapper selects Gradle 9.8.1. Fabric Loom uses the 1.19 snapshot line. The publication build resolved Loom 1.19.4.

1. Clone the repository. Install complete JDKs 21 and 25. Set `JAVA_HOME` to JDK 21 for the domain build and JDK 25 for the Fabric build.
2. Install the named Fabric dependency JARs in `fabric/libs/` and verify their SHA-256 values. Baritone can also be rebuilt from the pinned source revision. [Dependency list and source build instructions](fabric/libs/README.txt)
3. From the repository root run the two builds below. On Windows use `.\fabric\gradlew.bat` for the wrapper. The initial build needs network access for Gradle, Fabric and Mojang dependencies.

   ```sh
   ./fabric/gradlew -p . clean build
   ./fabric/gradlew -p fabric clean build
   ```

4. Create a Minecraft 26.3 single-player profile using the specified loader. Put the regular `mcaicore-*.jar` from `fabric/build/libs/`, Fabric API and Baritone in its `mods/` directory. The `-sources.jar` is for source browsing. Install MCP Fabric 0.10.0+26.3 separately for the planner bridge. [Fabric API](https://modrinth.com/mod/fabric-api) · [Baritone](https://github.com/cabaletta/baritone/actions/runs/45052731239) · [MCP Fabric](https://modrinth.com/mod/mcpfabric/version/7CFkrsmI)
5. Open a single-player world and stand on safe ground. Close menus after entering a start command. Check mission state with `/mcaicore-c4 status`.

## Controls

| Input | Action |
| --- | --- |
| F6 | Request the C3 test mining task for one stone, radius 8 |
| F7 | Record a safe home anchor |
| F8 | Emergency stop and revoke control |
| F9 | Release a human hold locally |
| F10 | Request return to the recorded home |
| `/mcaicore-c4 oak` | Start a 16-log oak mission from the current position |
| `/mcaicore-c4 status` | Show mission state |
| `/mcaicore-c4 oak llm` | Request a bounded decision through the local planner bridge |

C4 uses its start position as mission HOME. F7 sets the separate manual home anchor.

During gameplay, pressing a movement, Attack or Use binding takes control from C3, C4 or SurvivalGuard. The player can continue the action that triggered takeover. Release the stop key and press F9 to clear the hold. Starting another mining task requires a new request. Bindings follow Minecraft Controls, and physical F8 remains available after rebinding.

Supply an initial radius with `/mcaicore-c4 oak RADIUS` (1–16). Radius 8, the local default, can expand to 12 and 16. Other starting radii remain fixed. Manual input or guard intervention can end the mission.

For model-assisted planning, configure MCP Fabric for authenticated loopback command access. Run `tools/Invoke-C4OakPlanner.ps1` with `-BridgeConfig`, `-LlamaCompletion` and `-Model` pointing to local files while a planning ticket is pending. Keep the bridge configuration outside Git. [Sequence commands](docs/BRIDGE.md)

## License

Original project code is © 2026 KOTER56464 under MIT. [License](LICENSE) · [Third-party notices](THIRD_PARTY.md)
