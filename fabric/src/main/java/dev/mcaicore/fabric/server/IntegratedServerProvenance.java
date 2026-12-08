package dev.mcaicore.fabric.server;

import dev.mcaicore.CoreEngine;
import dev.mcaicore.DropProvenanceLedger;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Integrated-server-only proof transport. All break/spawn/merge/pickup callbacks
 * run on the LOGICAL SERVER thread; client reads immutable receipts via a queue.
 * No client item sighting is treated as authoritative.
 *
 * Important: this is UNCOMPILED 26.3 adapter code. A missing mixin injection
 * produces ZERO credits (never inferred provenance). The captured loot quantities
 * are actual server-spawned results of the loot pipeline, not a guessed reroll.
 */
public final class IntegratedServerProvenance implements ModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("MinecraftAICore");
    private static final ScopedValue<BreakSpan> BREAK = ScopedValue.newInstance();
    private static DropProvenanceLedger LEDGER = new DropProvenanceLedger();
    private static final ConcurrentLinkedQueue<PickupProof> RECEIPTS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<ConsumptionProof> CONSUMPTIONS = new ConcurrentLinkedQueue<>();
    private static final Map<UUID, CoreEngine.Token> ENTITY_TASK = new HashMap<>();
    private static volatile CoreEngine.Token armedTask;
    public static CoreEngine.Token armedToken() { return armedTask; }
    private static volatile UUID localPlayerId;
    // The break window and receipt acceptance window differ: vanilla drops
    // cannot be picked up immediately (pickupDelay). Closing MineProcess must
    // not discard a proof for a drop that was already linked to the same task.
    private static volatile CoreEngine.Token activeTask;
    private static volatile UUID activePlayerId;
    private static final AtomicInteger receiptCount = new AtomicInteger();
    private static long sessionGeneration = 1L;
    private static LinkedOakBreak latestOakBreak;
    private static final List<LinkedOakBreak> ACTIVE_OAK_BREAKS = new ArrayList<>();

    public record PickupProof(CoreEngine.Token taskToken, UUID playerId, UUID entityId,
                              String itemId, int quantity, int serverInventoryBefore,
                              int serverInventoryAfter) { }
    public record ConsumptionProof(UUID proofId, CoreEngine.Token taskToken, UUID playerId, int slot,
                                   String itemId, int slotBefore, int slotAfter,
                                   int serverInventoryBefore, int serverInventoryAfter,
                                   String returnItemId, int returnDelta, int returnSlot,
                                   long generation, long serverTick) { }
    record Spawn(UUID entityId, String itemId, int quantity) { }
    public record OakDropLink(UUID breakId, BlockPos block, List<UUID> entities) { }
    private record LinkedOakBreak(CoreEngine.Token token, OakDropLink drop) { }
    private static final class BreakSpan {
        final Thread serverThread = Thread.currentThread();
        final UUID breakId = UUID.randomUUID();
        final long generation;
        final ServerPlayer player;
        final BlockPos pos;
        final CoreEngine.Token token;
        final String toolFingerprint;
        final List<Spawn> drops = new ArrayList<>();
        BlockState brokenState;
        boolean afterEvent;
        boolean invalidated;
        BreakSpan(ServerPlayer player, BlockPos pos, CoreEngine.Token token) {
            this.generation = sessionGeneration;
            this.player = player;
            this.pos = pos.immutable();
            this.token = token;
            this.toolFingerprint = "server-tool:" + player.getMainHandItem().getComponents();
        }
    }

    @Override public void onInitialize() {
        // AFTER confirms actual server-side destruction; spawning during destroyBlock
        // is correlated through an explicit synchronous call-stack scope below.
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            BreakSpan span = currentBreak();
            if (span != null && span.player == player && span.pos.equals(pos)) {
                span.afterEvent = true;
                span.brokenState = state;
            }
        });
        LOG.info("MCAICORE integrated_provenance_hooks_registered proof=false_until_in_game_validation");
    }

    /**
     * Invalidate every server-origin proof from the previous client world/session.
     * All ledger and ENTITY_TASK access is synchronized on this class so that a
     * client-thread reset cannot race a logical-server pickup or block break.
     * In-flight server BreakSpan instances are discarded by generation check.
     */
    public static synchronized void resetSession() {
        sessionGeneration++;
        LEDGER = new DropProvenanceLedger();
        ENTITY_TASK.clear();
        latestOakBreak = null;
        ACTIVE_OAK_BREAKS.clear();
        RECEIPTS.clear();
        CONSUMPTIONS.clear();
        receiptCount.set(0);
        armedTask = null;
        localPlayerId = null;
        activeTask = null;
        activePlayerId = null;
        invalidateCurrentBreak();
    }

    /** Clears pending server proofs on disconnect without erasing CoreEngine task budget. */
    public static synchronized void clearPendingProofsOnDisconnect() {
        RECEIPTS.clear();
        CONSUMPTIONS.clear();
        receiptCount.set(0);
        ENTITY_TASK.clear();
        latestOakBreak = null;
        ACTIVE_OAK_BREAKS.clear();
        armedTask = null;
        localPlayerId = null;
        activeTask = null;
        activePlayerId = null;
        invalidateCurrentBreak();
    }

    /** Only the local ClientModInitializer is allowed to arm a task token. */
    public static synchronized void arm(CoreEngine.Token token, UUID playerId) {
        armedTask = token;
        localPlayerId = token == null ? null : playerId;
    }

    /** RUNNING/NONE task token, independent of whether Baritone is still mining. */
    public static synchronized void setActiveTask(CoreEngine.Token token, UUID playerId) {
        if (!Objects.equals(activeTask, token)) {
            latestOakBreak = null;
            ACTIVE_OAK_BREAKS.clear();
        }
        activeTask = token;
        activePlayerId = token == null ? null : playerId;
    }

    /** Navigation hint only. No snapshot exists until commit. A published empty list is terminal for that break. */
    public static synchronized Optional<OakDropLink> latestOakDrop(CoreEngine.Token token) {
        var latest = latestOakBreak;
        if (token == null || latest == null || !token.equals(activeTask)
                || !token.equals(latest.token())) return Optional.empty();
        var drop = latest.drop();
        return Optional.of(new OakDropLink(drop.breakId(), drop.block(), drop.entities().stream()
                .filter(entity -> token.equals(ENTITY_TASK.get(entity))).toList()));
    }

    /** Navigation hint only: returns all committed task-owned oak breaks that still have live linked drop entities. */
    public static synchronized List<OakDropLink> activeOakDrops(CoreEngine.Token token) {
        if (token == null || !token.equals(activeTask) || ACTIVE_OAK_BREAKS.isEmpty()) return List.of();
        List<OakDropLink> live = new ArrayList<>();
        var it = ACTIVE_OAK_BREAKS.iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!token.equals(entry.token())) {
                it.remove();
                continue;
            }
            var drop = entry.drop();
            var remaining = drop.entities().stream()
                    .filter(entity -> token.equals(ENTITY_TASK.get(entity)))
                    .toList();
            if (remaining.isEmpty()) {
                it.remove();
            } else {
                live.add(new OakDropLink(drop.breakId(), drop.block(), remaining));
            }
        }
        return List.copyOf(live);
    }

    private static BreakSpan currentBreak() {
        BreakSpan span = BREAK.isBound() ? BREAK.get() : null;
        return span == null || span.serverThread != Thread.currentThread() || span.invalidated ? null : span;
    }

    private static void invalidateCurrentBreak() {
        BreakSpan span = currentBreak();
        if (span != null) span.invalidated = true;
    }

    private static synchronized BreakSpan openBreak(ServerPlayer player, BlockPos pos) {
        if (BREAK.isBound() || player == null || player.level().isClientSide()
                || armedTask == null || !player.getUUID().equals(localPlayerId)) return null;
        if (!BreakOrigin.permits(pos, armedTask)) return null;
        return new BreakSpan(player, pos, armedTask);
    }

    public static boolean duringBreak(ServerPlayer player, BlockPos pos, java.util.function.BooleanSupplier destroy) {
        BreakSpan span = openBreak(player, pos);
        // A nested invocation shadows its parent, including when either call is unarmed.
        // Leaving call() restores the caller's binding on both return and throw.
        boolean succeeded = ScopedValue.where(BREAK, span).call(destroy::getAsBoolean);
        if (span != null && succeeded) finishBreak(span);
        return succeeded;
    }

    /** Called ONLY for ItemEntity created by Block.popResource inside the break scope. */
    public static synchronized void onBlockDropSpawn(Level level, Entity entity) {
        if (level == null || level.isClientSide()) return;
        BreakSpan span = currentBreak();
        if (span == null || level != span.player.level() || !(entity instanceof ItemEntity itemEntity)) return;
        ItemStack stack = itemEntity.getItem();
        if (stack.isEmpty()) return;
        Spawn drop = new Spawn(itemEntity.getUUID(),
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount());
        LOG.info("MCAICORE integrated_block_spawn stage=spawn_observed entityId={} breakId={} itemId={} count={} taskId={} controlEpoch={} trusted_scope=true",
                drop.entityId(), span.breakId, drop.itemId(), drop.quantity(),
                span.token.taskId(), span.token.controlEpoch());
        span.drops.add(drop);
    }

    private static synchronized void finishBreak(BreakSpan span) {
        if (span.invalidated || !span.afterEvent
                || span.brokenState == null || span.generation != sessionGeneration
                || !Objects.equals(span.token, armedTask)) return;
        if (span.drops.isEmpty()) {
            String blockId = BuiltInRegistries.BLOCK.getKey(span.brokenState.getBlock()).toString();
            LOG.warn("MCAICORE integrated_break_empty_drops blockId={} breakId={}", blockId, span.breakId);
            return; // no loot or origin injection not present: no credit
        }
        var record = new DropProvenanceLedger.BreakRecord(span.breakId,
                span.player.level().dimension().identifier().toString(),
                BuiltInRegistries.BLOCK.getKey(span.brokenState.getBlock()).toString(),
                span.toolFingerprint,
                span.player.level().getGameTime());
        commitObservedBreak(record, span.token, span.brokenState.is(Blocks.OAK_LOG) ? span.pos : null, span.drops);
    }

    /** All link changes and publication take place under the same monitor as latestOakDrop. */
    static synchronized void commitObservedBreak(DropProvenanceLedger.BreakRecord record, CoreEngine.Token token,
                                                 BlockPos oakBlock, List<Spawn> drops) {
        Map<String,Integer> emitted = new HashMap<>();
        for (Spawn drop : drops) emitted.merge(drop.itemId(), drop.quantity(), Integer::sum);
        // Bounds come from the real loot evaluation, including Fortune/Silk and server loot modifications.
        Map<String,DropProvenanceLedger.Range> bounds = new HashMap<>();
        emitted.forEach((item,count) -> bounds.put(item,new DropProvenanceLedger.Range(0,count)));
        LEDGER.beginStagedBreak(record, ignored -> bounds);
        var breakId = record.breakId();
        List<Spawn> linkedDrops = new ArrayList<>(drops.size());
        boolean committed = false;
        try {
            for (Spawn drop : drops) {
                if (LEDGER.linkDropFromAuthoritativeEvent(drop.entityId(), breakId, drop.itemId(), drop.quantity())) {
                    linkedDrops.add(drop);
                    ENTITY_TASK.put(drop.entityId(), token);
                }
            }
            committed = LEDGER.commitBreak(breakId);
        } finally {
            if (!committed) {
                for (Spawn drop : linkedDrops) {
                    ENTITY_TASK.remove(drop.entityId());
                }
            }
        }
        if (committed) {
            if (oakBlock != null) {
                var oakEntities = linkedDrops.stream().filter(drop -> drop.itemId().equals("minecraft:oak_log"))
                        .map(Spawn::entityId).toList();
                var linked = new LinkedOakBreak(token, new OakDropLink(breakId, oakBlock, oakEntities));
                latestOakBreak = linked;
                if (!oakEntities.isEmpty()) ACTIVE_OAK_BREAKS.add(linked);
            }
            for (Spawn drop : linkedDrops) {
                LOG.info("MCAICORE integrated_block_ledger_linked entityId={} breakId={} itemId={} count={} taskId={} controlEpoch={}",
                        drop.entityId(), breakId, drop.itemId(), drop.quantity(),
                        token.taskId(), token.controlEpoch());
            }
        }
    }

    /** Called ONLY when the server's ItemEntity.tryToMerge has finished a FULL merge. */
    public static synchronized void merged(UUID survivor, UUID absorbed) {
        CoreEngine.Token a = ENTITY_TASK.get(survivor), b = ENTITY_TASK.get(absorbed);
        if (a == null && b == null) return; // unrelated vanilla ItemEntities
        if (!Objects.equals(a,b) || a == null) {
            LEDGER.quarantineEntity(survivor);
            LEDGER.quarantineEntity(absorbed);
            ENTITY_TASK.remove(survivor);
            ENTITY_TASK.remove(absorbed);
            return;
        }
        if (LEDGER.mergeDropEntities(survivor,absorbed)) {
            ENTITY_TASK.remove(absorbed);
            var latest = latestOakBreak;
            if (latest != null && latest.token().equals(a) && latest.drop().entities().contains(absorbed)) {
                var drop = latest.drop();
                latestOakBreak = new LinkedOakBreak(a, new OakDropLink(drop.breakId(), drop.block(), drop.entities().stream()
                        .map(entity -> entity.equals(absorbed) ? survivor : entity).distinct().toList()));
            }
            for (int i = 0; i < ACTIVE_OAK_BREAKS.size(); i++) {
                var entry = ACTIVE_OAK_BREAKS.get(i);
                if (entry.token().equals(a) && entry.drop().entities().contains(absorbed)) {
                    var drop = entry.drop();
                    ACTIVE_OAK_BREAKS.set(i, new LinkedOakBreak(a, new OakDropLink(drop.breakId(), drop.block(),
                            drop.entities().stream().map(entity -> entity.equals(absorbed) ? survivor : entity)
                                    .distinct().toList())));
                }
            }
        } else {
            ENTITY_TASK.remove(survivor);
            ENTITY_TASK.remove(absorbed);
        }
    }

    /** An authoritative removal without pickup closes, but NEVER credits, its trace. */
    public static synchronized void despawned(UUID entityId) {
        if (LEDGER.noteDespawn(entityId)) ENTITY_TASK.remove(entityId);
    }

    /** Partial or otherwise unexplained server-side stack merge is NOT trusted. */
    public static synchronized void unsupportedMerge(UUID first, UUID second) {
        if (!ENTITY_TASK.containsKey(first) && !ENTITY_TASK.containsKey(second)) return;
        LEDGER.quarantineEntity(first);
        LEDGER.quarantineEntity(second);
        ENTITY_TASK.remove(first);
        ENTITY_TASK.remove(second);
    }

    /** Authoritative exact playerTouch pickup evidence; no client visibility heuristics. */
    public static synchronized void pickedUp(ServerPlayer player, UUID entityId, Item item,
                                int quantity, int countBefore, int countAfter) {
        CoreEngine.Token token = ENTITY_TASK.get(entityId);
        if (token == null || !token.equals(activeTask) || !player.getUUID().equals(activePlayerId)) return;
        if (quantity <= 0 || countAfter - countBefore != quantity) {
            LEDGER.flagInventoryMismatch(); return;
        }
        String itemId = BuiltInRegistries.ITEM.getKey(item).toString();
        if (LEDGER.confirmPickup(entityId,itemId,quantity,true) != DropProvenanceLedger.Receipt.VERIFIED_MINING) return;
        if (LEDGER.remaining(entityId) == 0) ENTITY_TASK.remove(entityId);
        // Bound queue to avoid unlimited growth when client is paused/unresponsive.
        if (receiptCount.get() >= 4096) {
            RECEIPTS.clear();
            receiptCount.set(0);
            LOG.warn("MCAICORE proof_queue_overflow dropped_all=true");
            return;
        }
        RECEIPTS.add(new PickupProof(token,player.getUUID(),entityId,itemId,quantity,countBefore,countAfter));
        receiptCount.incrementAndGet();
    }

    /** Called on CLIENT thread for integrated server only. */
    public static synchronized PickupProof poll() {
        PickupProof result = RECEIPTS.poll();
        if (result != null) receiptCount.updateAndGet(current -> Math.max(0, current - 1));
        return result;
    }

    /** Authoritative server-side finish-using-item consumption proof via full per-slot delta-set. */
    public static synchronized void recordConsumptionDeltaSet(
            ServerPlayer player, int activeSlot, String consumedItemId, String expectedRemainderItemId,
            Map<Integer, dev.mcaicore.FabricAdapterPolicy.SlotStack> beforeSlots,
            Map<Integer, dev.mcaicore.FabricAdapterPolicy.SlotStack> afterSlots) {
        if (player == null || player.level().isClientSide()) return;
        UUID expectedPlayer = activePlayerId != null ? activePlayerId : localPlayerId;
        if (expectedPlayer != null && !player.getUUID().equals(expectedPlayer)) return;
        var res = dev.mcaicore.FabricAdapterPolicy.validateServerConsumptionDeltaSet(
                beforeSlots, afterSlots, activeSlot, consumedItemId, expectedRemainderItemId);
        if (!res.valid()) {
            LOG.warn("MCAICORE consumption_delta_rejected slot={} item={}", activeSlot, consumedItemId);
            return;
        }
        if (CONSUMPTIONS.size() >= 256) CONSUMPTIONS.poll();
        long serverTick = player.level().getServer() != null
                ? player.level().getServer().getTickCount() : 0L;
        CONSUMPTIONS.add(new ConsumptionProof(
                UUID.randomUUID(), activeTask, player.getUUID(), activeSlot, consumedItemId,
                res.slotBefore(), res.slotAfter(), res.totalBefore(), res.totalAfter(),
                res.returnItemId(), res.returnDelta(), res.returnSlot(),
                sessionGeneration, serverTick));
    }

    public static synchronized ConsumptionProof pollConsumption() {
        return CONSUMPTIONS.poll();
    }

    public static synchronized long currentSessionGeneration() {
        return sessionGeneration;
    }
}
