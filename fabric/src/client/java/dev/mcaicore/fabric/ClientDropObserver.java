package dev.mcaicore.fabric;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side item-entity lifecycle journal. Entity ID + stack are observations,
 * NOT proof of which block (if any) produced the drop. Despawn != pickup.
 * Server-authoritative origin and loot hooks are an explicit integration blocker.
 */
public final class ClientDropObserver {
    private static final Logger LOG = LoggerFactory.getLogger("MinecraftAICore");
    public record Sighting(UUID entityId, String itemId, int count) { }
    private final Map<UUID, Sighting> visible = new HashMap<>();
    private int unverifiedUnloads;

    public void onEntityLoaded(Entity entity) {
        if (!(entity instanceof ItemEntity drop)) return;
        var stack = drop.getItem();
        if (stack.isEmpty()) return;
        Sighting sighting = new Sighting(drop.getUUID(),
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount());
        visible.put(sighting.entityId(), sighting);
        LOG.debug("MCAICORE drop_seen entity={} item={} count={} trusted=false",
                sighting.entityId(), sighting.itemId(), sighting.count());
    }
    public void onEntityUnloaded(Entity entity) {
        if (!(entity instanceof ItemEntity)) return;
        Sighting removed = visible.remove(entity.getUUID());
        if (removed != null) {
            unverifiedUnloads++;
            LOG.debug("MCAICORE drop_unloaded entity={} verified_pickup=false", removed.entityId());
        }
    }
    public int unverifiedUnloads() { return unverifiedUnloads; }
    public Map<UUID, Sighting> visibleSnapshot() { return Map.copyOf(visible); }
}
