# Stage B — trusted server provenance contract (Round 5)

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

**Status: Paper/remote bridge SPECIFIED but NOT IMPLEMENTED; integrated-server
prototype WRITTEN but NOT COMPILED/TESTED IN MINECRAFT.** This is an
integration specification for the existing `DropProvenanceLedger`,
`InventoryProvenanceGate`, and `CoreEngine`; it is **not** a second engine API.
No client-only entity detection is accepted as authoritative provenance.

## Trust boundary and prerequisites

- Requires an opt-in Fabric server companion installed by the server owner,
  or an equivalently authenticated, server-authoritative implementation with
  the same guarantees. This document does not assume permission to install it.
- Server events are accepted only from the authenticated game connection to
  the selected server, never chat, MCP, client world scans, or network messages
  claiming to originate from a server. The client must explicitly bind one
  session to one server/world/dimension and reset on disconnect or world swap.
- A server can prove **who destroyed a block**. It cannot infer that Baritone
  rather than a human or another client automation caused the action solely
  from a client-provided `taskId`. Task ownership requires a server-approved
  operation window, bound to the authorized player and allowed mining targets.
  No such mechanism exists in Round 5.
- Local F8 emergency stop always wins. Receipts must not reactivate a task,
  bypass `Token(controlEpoch)`, or credit an emergency-stopped task.

## Required authoritative event chain

1. **Start/task window:** Server registers a short-lived, player-specific mining
   operation authorized by the local user's active task. Include random
   server session ID, player UUID, task UUID, epoch, allowed dimension/targets,
   and expiration. Client task/epoch assertions are correlation values, not
   standalone proof of mining ownership. Reject stale/expired/different-player
   windows. Do not expose local emergency reset to the network.
2. **Block break:** After verifying that the *same server-side player* actually
   broke the permitted block in the approved window, allocate a unique
   server-generated `breakId` and capture dimension, block identity, game tick,
   actual tool/enchantment/component fingerprint, block-entity/loot context and
   break source. No credit for an observed disappearance or client click alone.
3. **Loot oracle:** Server consults the ACTUAL authoritative loot computation
   with its full context (Fortune, Silk Touch, gamerules, modded loot, luck,
   server datapacks, etc.) and preserves the result of that generation; it
   must not reroll or substitute a vanilla heuristic. Supply per-item allowed
   totals as `DropProvenanceLedger.Range`. If those bounds cannot be obtained,
   leave the oracle unavailable and quarantine the break.
4. **Entity origin:** Instrument the server's actual drop-spawn path to link
   an `ItemEntity` UUID with the precise `breakId`, item ID and stack count.
   Merely spawning nearby / in the same tick is insufficient. If entities
   merge, split, despawn, change dimension, or receive items from multiple
   sources, either preserve every unit's verified origin or quarantine the
   ambiguous entity. The existing ledger supports verified partial pickups and multi-origin
   stacks after fully authenticated merges; ambiguous or contaminated merges
   are quarantined and must never earn mining credit.
5. **Pickup:** Instrument actual server-side pickup by the authorized player,
   check successful inventory acceptance, exact entity UUID/item/quantity,
   and atomically prove the before/after inventory delta for that item. For
   partial pickups, mixed origin, hoppers, other players, full inventories,
   or concurrent inventory transactions without a one-to-one reconciliation,
   refuse credit. Entity unload/despawn does not prove player pickup.
6. **Delivery:** Emit receipts on the authenticated game connection with a
   monotonic per-session sequence and the immutable session/player/dimension/
   task/epoch/break/entity identity chain. Reject cross-session, out-of-order,
   duplicate, expired and inconsistent receipts; never permit the client to
   fabricate authoritative break/entity/pickup records. Preserve an audit log
   that joins these IDs without storing unnecessary player secrets.

## Existing domain integration points (no public API changes)

- Server-confirmed break -> `DropProvenanceLedger.noteBreak(record, oracle)`.
  A duplicate exact break is idempotent; conflicting replays quarantine that
  break including any already-linked entity UUID.
- Server-proven origin -> `linkDropFromAuthoritativeEvent(...)`.
- Server-proven complete/partial pickup + trustworthy inventory acceptance ->
  `confirmPickup(...)`; only `VERIFIED_MINING` receipts can proceed.
- On the Minecraft client thread, reconcile authenticated before/after item
  counts with `InventoryProvenanceGate.onVerifiedMiningPickup(itemId,
  countBefore, verifiedQuantity)`. The client's inventory update may arrive
  later than the server receipt; queue it until synchronized or quarantine it,
  **never guess a time window**. Only when gate returns `CREDITED` may
  `CoreEngine`'s existing verified-mining count change. Raw deltas only call
  `reconcileUnattributedChanges`, which never credits mining.
- No credit during `GUARD_HANDOFF` in the current frozen core. Keep the
  receipt auditable, but do not secretly add it to `confirmedMined` after
  Guard releases; doing so would require a separately reviewed contract.

## Required abuse tests before acceptance

- Chest +5 followed by one verified ore pickup; omitted chest receipt;
  crafting, command-given items; two players simultaneously mining nearby.
- Mixed/merged drop UUIDs, partial pickup, multiple loots from one block,
  Fortune/Silk Touch/modded loot, zero drop, full inventory, tool changes.
- Replayed `breakId` with different data; duplicated/late/out-of-order pickup;
  entity unload without pickup; dimension change, reconnect, and server restart.
- Task timeout, stop, emergency F8/F9, GUARD handoff during pickup.
- For all rejected cases, assert no false `COMPLETED`, event-specific anomaly
  and an explainable server/client audit record.

**BLOCKER:** The local integrated-server prototype lacks a real Java 25 Fabric
compile and in-game evidence. The remote Paper-server trusted transport and
plugin are not implemented. The ledger alone cannot satisfy Stage B provenance.
