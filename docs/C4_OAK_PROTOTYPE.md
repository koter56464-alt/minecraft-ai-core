# C4 oak mission

Use the C4 Fabric JAR in a separate Minecraft 26.3 single-player profile with Fabric Loader 0.20.1, Fabric API 0.166.2 and Baritone API Fabric 1.20.0. Start on safe ground near oak and leave space in the inventory. An axe speeds up the demo.

- Run `/mcaicore-c4 oak` for the offline planner.
- For the model planner, install the existing MCP Fabric 0.10.0 bridge in that profile. Configure it for `127.0.0.1`, bearer authentication and `enableCommands: true`. Start the PowerShell 7.2+ runner below with a local llama.cpp completion binary and a local GGUF model, then run `/mcaicore-c4 oak llm` in Minecraft.

```powershell
./tools/Invoke-C4OakPlanner.ps1 -BridgeConfig <profile-config> -LlamaCompletion <exe> -Model <gguf>
```

The mission captures HOME at the player's starting block. The planner can choose a 32-block or 64-block working radius, or abort. The MCP runner receives one initial plan ticket and at most two replacement tickets after retryable mining failures. Responses are valid only for the current ticket. A failed HOME leg can use a remaining attempt slot for a local, lease-checked restart with the same destination. C3 monitors the radius during mining. Baritone can select a candidate outside it, which can terminate that attempt. Following a radius failure, the model runner offers the 64-block plan and abort.

Completion requires both 16 new oak logs credited by integrated-server receipts and an inventory increase of at least 16 over the start count. While waiting for receipts, a C4 mining leg can break up to eight extra oak blocks to keep the MineProcess collecting. It stops at the receipt quota or the bounded break limit. A separate route lease covers the trip to HOME. The arrival check uses a three-dimensional sphere of radius 3 centered on the starting block's horizontal center at feet height. HOME belongs to the current mission and its world session.

Watch `MCAICORE C4` in `latest.log`, or use `mcaicore-c4-bridge status` via MCP during movement. The client command `/mcaicore-c4 status` is suitable before or after a run. Opening chat during movement can cancel the mission when input is unavailable. F8, physical movement takeover and Guard revocation cancel active work and invalidate pending plans. F9 retains its existing local reset behavior. Starting over requires a new explicit command.

The `C4 mining_envelope` log records the first outside point and the actor or path that triggered the legacy mining limit. The [A6 proposal](C4_A6_QWEN.md) describes the prototype segment coordinator and the pending route policy.
