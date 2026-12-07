package com.hexvane.snowballs.cosmetics;

import com.hexvane.snowballs.SnowballAssets;
import com.hexvane.snowballs.util.Players;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.PlayerSkinUpdate;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Turns a player hit by enough snowballs into a snowman for a while. The costume is never saved: departing
 * players get their own model back before the game serializes them, and world changes keep the time left.
 */
public final class SnowmanCostume {
    // The asset's base eye height and hitbox compensate for this scale, keeping player-sized physics.
    private static final float SCALE = 2f;
    private final Map<UUID, Worn> worn = new ConcurrentHashMap<>();

    public static boolean isWorn(ModelComponent model) {
        return model != null && SnowballAssets.SNOWMAN_MODEL.equals(model.getModel().getModelAssetId());
    }

    /** Dresses the player until {@code until}. A player already in costume has the time extended. */
    public void apply(Ref<EntityStore> ref, UUID id, long until, CommandBuffer<EntityStore> cb) {
        var original = cb.getComponent(ref, ModelComponent.getComponentType());
        var asset = ModelAsset.getAssetMap().getAsset(SnowballAssets.SNOWMAN_MODEL);
        if (asset == null || original == null) return;
        Worn previous = worn.get(id);
        Model restoreTo = previous != null && isWorn(original) ? previous.original : original.getModel();
        var persistent = cb.getComponent(ref, PersistentModel.getComponentType());
        var savedPersistent = persistent == null ? null : new PersistentModel(persistent.getModelReference());
        var skin = cb.getComponent(ref, PlayerSkinComponent.getComponentType());
        var restoreSkin = skin != null ? skin : previous == null ? null : previous.skin;
        worn.put(id, new Worn(restoreTo, until, restoreSkin));
        // Skin and model packets are tracked independently. Suppress the skin component for the
        // whole costume so neither a pending hat update nor a new viewer can render it on top.
        if (skin != null) cb.tryRemoveComponent(ref, PlayerSkinComponent.getComponentType());
        var visible = cb.getComponent(ref, EntityTrackerSystems.Visible.getComponentType());
        if (visible != null) {
            for (var viewer : visible.visibleTo.values()) {
                if (viewer.visible.contains(ref)) viewer.queueUpdate(ref, new PlayerSkinUpdate());
            }
        }
        cb.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(Model.createScaledModel(asset, SCALE)));
        // ModelChange normally persists every model swap. Keep autosaves and crashes from saving the costume.
        if (savedPersistent != null) cb.putComponent(ref, PersistentModel.getComponentType(), savedPersistent);
    }

    /** Takes the costume off once its time is up. Call on the entity's world thread. */
    public void expire(Ref<EntityStore> ref, UUID id, long now, ComponentAccessor<EntityStore> accessor) {
        Worn costume = worn.get(id);
        if (costume != null && now >= costume.until) restore(ref, id, costume, accessor);
    }

    /** Takes every costume in the world off, for plugin shutdown. Call on the world thread. */
    public void restoreWorld(Store<EntityStore> store) {
        Players.forEachIn(store, (player, ref) -> {
            Worn costume = worn.get(player.getUuid());
            if (costume != null) restore(ref, player.getUuid(), costume, store);
        });
    }

    /** Puts the player's own model back on a holder about to be saved or moved to another world. */
    public void restoreHolder(Holder<EntityStore> holder, UUID id) {
        Worn costume = worn.get(id);
        if (costume == null) return;
        if (isWorn(holder.getComponent(ModelComponent.getComponentType()))) {
            holder.putComponent(ModelComponent.getComponentType(), new ModelComponent(costume.original));
            if (holder.getComponent(PersistentModel.getComponentType()) != null) {
                holder.putComponent(PersistentModel.getComponentType(), new PersistentModel(costume.original.toReference()));
            }
        }
        restoreSkin(holder.getComponent(PlayerSkinComponent.getComponentType()), costume,
            skin -> holder.putComponent(PlayerSkinComponent.getComponentType(), skin));
    }

    /** Dresses a player arriving from another world again for the time they had left. */
    public void resumeHolder(Holder<EntityStore> holder, UUID id, long now) {
        Worn costume = worn.get(id);
        if (costume == null) return;
        if (now >= costume.until) {
            worn.remove(id, costume);
            return;
        }
        var asset = ModelAsset.getAssetMap().getAsset(SnowballAssets.SNOWMAN_MODEL);
        if (asset == null) return;
        var skin = holder.getComponent(PlayerSkinComponent.getComponentType());
        worn.put(id, new Worn(costume.original, costume.until, skin != null ? skin : costume.skin));
        if (skin != null) holder.tryRemoveComponent(PlayerSkinComponent.getComponentType());
        holder.putComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createScaledModel(asset, SCALE)));
    }

    public void forget(UUID id) {
        worn.remove(id);
    }

    private void restore(Ref<EntityStore> ref, UUID id, Worn costume, ComponentAccessor<EntityStore> accessor) {
        if (isWorn(accessor.getComponent(ref, ModelComponent.getComponentType()))) {
            accessor.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(costume.original));
        }
        restoreSkin(accessor.getComponent(ref, PlayerSkinComponent.getComponentType()), costume,
            skin -> accessor.putComponent(ref, PlayerSkinComponent.getComponentType(), skin));
        worn.remove(id, costume);
    }

    /** Gives back the skin hidden during the costume and has it resent, so viewers draw it again. */
    private static void restoreSkin(PlayerSkinComponent current, Worn costume,
                                    Consumer<PlayerSkinComponent> put) {
        PlayerSkinComponent skin = current;
        if (skin == null && costume.skin != null) {
            skin = costume.skin;
            put.accept(skin);
        }
        if (skin != null) skin.setNetworkOutdated();
    }

    private record Worn(Model original, long until, PlayerSkinComponent skin) {}
}
