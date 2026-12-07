package com.hexvane.snowballs.world;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

/** Registers placed secret snowflakes and cancels pile respawns where a player builds. */
public final class SnowballBlockPlaceSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private final SnowballWorldService service;

    public SnowballBlockPlaceSystem(SnowballWorldService service) {
        super(PlaceBlockEvent.class);
        this.service = service;
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Override
    public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                       CommandBuffer<EntityStore> buffer, PlaceBlockEvent event) {
        // Positions are local to the event's chunk grid; saved Snowballs blocks use main-grid (world) coordinates.
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
        var world = store.getExternalData().getWorld();
        Vector3i original = new Vector3i(event.getTargetBlock());
        String previous = SnowballBlocks.id(world, original.x, original.y, original.z);
        // Defer the position read too: another event handler can retarget or cancel placement.
        world.execute(() -> {
            if (event.isCancelled()) return;
            Vector3i target = new Vector3i(event.getTargetBlock());
            service.placed(world, target, target.equals(original) ? previous : null);
        });
    }
}
