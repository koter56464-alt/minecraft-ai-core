Install the official Minecraft 26.3 Baritone Fabric API build from upstream CI run
https://github.com/cabaletta/baritone/actions/runs/45052731239 (commit 5bb372eff0cf0da68f7c29f3917ed8d4828e5288).
Download the Artifacts ZIP, then run ./install-baritone-api.sh /path/to/Artifacts.zip
or extract the named JAR here and verify both SHA-256 values.

Artifacts ZIP: a5917a7e74b712c7d0bf9d22f010a1df9e592676d73fb03659a5fe266b33c980
baritone-api-fabric-1.20.0-3-g5bb372ef.jar: aaae5211eb31a45752ddc6da8208c05b701b3f3af280161c37871f74d2d6a5b7

Install the same JAR separately under the Minecraft 26.3 instance's mods/.
Replace the older Baritone JAR when upgrading. GitHub CI archives expire.
Retain the verified ZIP for offline builds.

For MCP bridge compilation and tests, also download mcpfabric-0.10.0+26.3.jar
from https://modrinth.com/mod/mcpfabric/version/7CFkrsmI into this directory.
SHA-256 18f5a058013103f10d7734944dc8816ba485462356712adc2c1c54fef8707015
Install it separately under mods/ to use the authenticated bridge.
