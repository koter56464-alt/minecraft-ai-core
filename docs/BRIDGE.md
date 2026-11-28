# Local MCP sequence bridge

Use an authenticated MCP Fabric instance on loopback in a single-player world. Send these commands through its integrated-server console using `command.run`. Read the session and epoch from `mcaicore-c4-bridge sequence-status`.

| Suffix after `mcaicore-c4-bridge` | Action |
| --- | --- |
| `sequence open SESSION EPOCH COMMAND_ID SEQUENCE_ID` | Request a lease. Read the new epoch after acceptance. |
| `sequence enqueue SESSION EPOCH COMMAND_ID TASK_ID RADIUS` | Add an oak mission with a fixed radius from 1 to 16. |
| `sequence run SESSION EPOCH COMMAND_ID SEQUENCE_ID` | Seal and start the queue. |
| `sequence stop SESSION EPOCH COMMAND_ID SEQUENCE_ID` | Cancel and release the lease. |
| `sequence-history INDEX` | Inspect a terminal entry by its zero-based index. |
| `emergency-stop SESSION EPOCH COMMAND_ID` | Request a bridge emergency stop. Read `emergency-stop-status` for its outcome. |

Use distinct command IDs. A queued acknowledgement means the mailbox received the request. Check its validated result and current owner before sending a dependent command. The queue holds up to 16 missions. Taking manual control, guard intervention or invalidation of the lease can terminate the sequence.
