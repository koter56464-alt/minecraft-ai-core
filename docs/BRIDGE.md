# Optional Local MCP Bridge & Event-Driven LLM Planner

Minecraft AI Core runs **100% locally without an LLM**. For users who want bounded external task sequencing, unfocused background emergency stop (`backgroundAutonomy=true`), or optional one-shot local LLM planning, the mod integrates with an authenticated loopback **MCP Fabric (`0.10.0+26.3`)** instance.

> **Safety Boundary:** Bridge commands never bypass `ControlManager`, monotonic `controlEpoch`, or `SurvivalGuard`. Taking manual control, triggering `F8`, or a Guard intervention immediately invalidates active bridge sequences.

## Loopback Bridge Commands

Send commands through the authenticated loopback MCP Fabric console using `command.run`. Read the current `SESSION` and `EPOCH` first via `mcaicore-c4-bridge sequence-status`.

| Command (`mcaicore-c4-bridge ...`) | Action |
| --- | --- |
| `sequence-status` | Read active session ID, current `controlEpoch`, queue state, and last command outcome |
| `sequence open SESSION EPOCH COMMAND_ID SEQUENCE_ID` | Acquire a sequence lease (advances `controlEpoch`; re-read status before enqueueing) |
| `sequence enqueue SESSION EPOCH COMMAND_ID TASK_ID RADIUS` | Queue a bounded oak mission (`RADIUS` 1–16; up to 16 queued missions) |
| `sequence run SESSION EPOCH COMMAND_ID SEQUENCE_ID` | Seal and start the prepared queue |
| `sequence stop SESSION EPOCH COMMAND_ID SEQUENCE_ID` | Cancel active work, clear the queue, and release the lease |
| `sequence-history INDEX` | Inspect a completed/terminal entry by zero-based index |
| `emergency-stop SESSION EPOCH COMMAND_ID` | Trigger a bridge emergency stop (works while Minecraft is unfocused); inspect `emergency-stop-status` for the result |

Always use unique `COMMAND_ID` values. A queued response confirms mailbox receipt; inspect `sequence-status` to verify execution outcome on the client tick.

## Optional Local LLM Planning (`llama.cpp`)

To test bounded one-shot local LLM planning for `/mcaicore-c4 oak llm`:
1. Configure MCP Fabric for authenticated loopback access (keep bridge credentials and config outside Git).
2. Run `tools/Invoke-C4OakPlanner.ps1` with `-BridgeConfig`, `-LlamaCompletion`, and `-Model` pointing to your local `llama.cpp` binary and GGUF model while a planning ticket is pending.
3. The model contributes only a single bounded decision; routine navigation, obstacle replanning, and survival safety remain deterministic and issue zero LLM calls.
