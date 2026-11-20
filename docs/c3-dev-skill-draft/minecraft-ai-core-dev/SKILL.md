---
name: minecraft-ai-core-dev
description: Work on Minecraft AI Core Stage C when implementing or auditing control, Guard, mining, or the C4 command boundary. Use the current Git branch, local gate and arbiter sources to scope changes and bind evidence to the tested commit.
---

# Minecraft AI Core development · draft

1. From the repository root, read `AGENTS.md`, applicable nested manifests, active gate, substage specification and available original Qwen decisions. Record branch, HEAD, full porcelain status and authorized paths before edits. Resolve conflicts with the owner and Qwen within their respective authority.
2. Use [gates](references/gates.md) and [forbidden zones](references/forbidden-zones.md) to check scope and STOP conditions. Use [architecture](references/architecture.md) to trace lifecycle and ownership at the active HEAD.
3. For command changes, walk [validation steps 3–9](references/validation-workflow.md) and check applicable cases in [ADV draft](tests/adversarial-cases.json). An UNKNOWN case calls for the original source before claiming normative coverage.
4. Use [evidence policy](references/evidence-policy.md) for builds, JUnit, game results, and Git checks. Preserve the exact tested HEAD and route formal acceptance to Qwen.
5. Apply the active local controls and actual Git/build checks. This skill drafts instructions for an AI developer. Authority comes from the local gates and the owner's scope.

Pending arbitration: consult `docs/STAGE_C3_CONTRACT_MAP.md` and the C3 radius audit for observed `maxRadius` behavior. Resolve the governing semantics with Qwen before making a normative edit.
