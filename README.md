# Minecraft AI Core – readiness experiment

**KOTER56464**. This branch preserves six diagnostic source snapshots covering input readiness, tree scans and start admission. Its tip records readiness changes at task termination. It predates the pickup, navigation and HOME changes on main. It has no release acceptance.

## Build and install

Use Minecraft Java Edition **26.3**, Fabric Loader **0.20.1**, Fabric API **0.166.2+26.3** and Baritone API Fabric **1.20.0**. The wrapper selects Gradle 9.8.1. Fabric Loom uses the 1.19 snapshot line. The publication build resolved Loom 1.19.4.

1. Clone the repository. Install complete JDKs 21 and 25. Set `JAVA_HOME` to JDK 21 for the domain build and JDK 25 for the Fabric build.
2. Download the named Fabric dependency JARs into `fabric/libs/` and compare their SHA-256 values with the [dependency list](fabric/libs/README.txt).
3. From the repository root run the two builds below. On Windows use `.\fabric\gradlew.bat` for the wrapper. The initial build needs network access for Gradle, Fabric and Mojang dependencies.

   ```sh
   ./fabric/gradlew -p . clean build
   ./fabric/gradlew -p fabric clean build
   ```

4. Create a Minecraft 26.3 single-player profile using the specified loader. Put the regular `mcaicore-*.jar` from `fabric/build/libs/`, Fabric API and Baritone in its `mods/` directory. The `-sources.jar` is for source browsing. Install MCP Fabric 0.10.0+26.3 separately for the planner bridge. [Fabric API](https://modrinth.com/mod/fabric-api) · [Baritone](https://github.com/cabaletta/baritone/releases/tag/v1.20.0) · [MCP Fabric](https://modrinth.com/mod/mcpfabric/version/7CFkrsmI)
5. Open a single-player world and stand on safe ground. Close menus after entering a start command. Check mission state with `/mcaicore-c4 status`.

## Controls

| Input | Action |
| --- | --- |
| F6 | Request the C3 test mining task for one stone, radius 8 |
| F7 | Record a safe home anchor |
| F8 | Emergency stop and revoke control |
| F9 | Clear the emergency locally |
| F10 | Request return to the recorded home |
| `/mcaicore-c4 oak` | Start a 16-log oak mission from the current position |
| `/mcaicore-c4 status` | Show mission state |
| `/mcaicore-c4 oak llm` | Request a bounded decision through the local planner bridge |

C4 uses its start position as mission HOME. F7 sets the separate manual home anchor. Configure ordinary key bindings in Minecraft Controls. The client also recognizes physical F8 as an emergency fallback.

## License

Original project code is © 2026 KOTER56464 under MIT. [License](LICENSE) · [Third-party notices](THIRD_PARTY.md)
