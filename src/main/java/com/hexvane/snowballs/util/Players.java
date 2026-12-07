package com.hexvane.snowballs.util;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;

/** Finds the live entities of a world's connected players. */
public final class Players {
    private Players() {}

    /** The player's entity when it is valid and belongs to {@code store}, otherwise null. */
    @Nullable
    public static Ref<EntityStore> entityIn(PlayerRef player, Store<EntityStore> store) {
        Ref<EntityStore> ref = player.getReference();
        return ref != null && ref.isValid() && ref.getStore() == store ? ref : null;
    }

    /** Runs {@code action} for each player of the store's world whose entity is in that store. */
    public static void forEachIn(Store<EntityStore> store, BiConsumer<PlayerRef, Ref<EntityStore>> action) {
        for (PlayerRef player : store.getExternalData().getWorld().getPlayerRefs()) {
            Ref<EntityStore> ref = entityIn(player, store);
            if (ref != null) action.accept(player, ref);
        }
    }
}
