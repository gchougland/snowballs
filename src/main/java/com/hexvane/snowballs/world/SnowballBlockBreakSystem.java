package com.hexvane.snowballs.world;

import com.hexvane.snowballs.SnowballAssets;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

/** Forgets piles, splats and secret snowflakes that players break. */
public final class SnowballBlockBreakSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    private final SnowballWorldService service;

    public SnowballBlockBreakSystem(SnowballWorldService service) {
        super(BreakBlockEvent.class);
        this.service = service;
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Override
    public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                       CommandBuffer<EntityStore> buffer, BreakBlockEvent event) {
        String previousId = event.getBlockType().getId();
        if (event.isCancelled() || !previousId.startsWith(SnowballAssets.PREFIX)) return;
        // Positions are local to the event's chunk grid; saved Snowballs blocks use main-grid (world) coordinates.
        if (!event.getChunkGrid().isMainChunkGrid()) return;
        var world = store.getExternalData().getWorld();
        world.execute(() -> {
            if (!event.isCancelled()) service.broken(world, new Vector3i(event.getTargetBlock()), previousId);
        });
    }
}
