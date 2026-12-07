package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.dependency.SystemGroupDependency;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.projectile.system.StandardPhysicsTickSystem;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Set;
import javax.annotation.Nonnull;

/** Drives snowball flight bookkeeping, HUDs and world upkeep once per world tick, after projectile physics. */
public final class SnowballTickSystem extends TickingSystem<EntityStore> {
    private final SnowballCombat combat;
    private final SnowballWorldService features;

    public SnowballTickSystem(SnowballCombat combat, SnowballWorldService features) {
        this.combat = combat;
        this.features = features;
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, StandardPhysicsTickSystem.class),
            new SystemGroupDependency<>(Order.BEFORE, EntityTrackerSystems.QUEUE_UPDATE_GROUP));
    }

    @Override
    public void tick(float dt, int systemIndex, @Nonnull Store<EntityStore> store) {
        long now = System.currentTimeMillis();
        features.tick(store, now);
        // Obtain the store's command buffer once, without structural ECS edits while it is ticking.
        boolean[] ran = {false};
        store.forEachChunk(TransformComponent.getComponentType(), (chunk, cb) -> {
            if (!ran[0]) {
                ran[0] = true;
                combat.tick(store, cb, now);
            }
        });
    }
}
