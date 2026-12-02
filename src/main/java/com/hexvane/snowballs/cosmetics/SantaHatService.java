package com.hexvane.snowballs.cosmetics;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.PlayerSkin;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Applies the collection reward to the live entity without changing its account skin or saved model. */
public final class SantaHatService {
    // Aetherhaven's SantaHat cosmetic points at these same base-game assets:
    // Cosmetics/Head/SantaHat.blockymodel and SantaHat_Texture/SantaHat_Greyscale_Texture.png.
    // The pre-release registry already provides the native half-covering SantaHat entry and red tint.
    // Using it preserves the client's hair/hat rules and needs no Aetherhaven dependency or duplicate assets.
    static final String SANTA_HAT = "SantaHat.Red";
    private final ConcurrentHashMap<UUID, Session> sessions = new ConcurrentHashMap<>();

    /** Call on the entity's world thread after any snowman expiration/model restoration. */
    public void refresh(Ref<EntityStore> ref, PlayerRef player, ComponentAccessor<EntityStore> accessor, boolean earned) {
        var model = accessor.getComponent(ref, ModelComponent.getComponentType());
        // Sending a skin update during the costume could replace its rendered model. Leave all appearance
        // components alone until the snowman wears off, even if collection progress is reset meanwhile.
        if (model != null && "Snowballs_Snowman".equals(model.getModel().getModelAssetId())) return;
        var current = accessor.getComponent(ref, PlayerSkinComponent.getComponentType());
        if (current == null) return;
        Session session = sessions.get(player.getUuid());
        if (session != null && session.player != player) {
            sessions.remove(player.getUuid(), session);
            session = null;
        }
        if (!earned && session == null) return;
        if (session == null) {
            session = new Session(player, new Overlay());
            sessions.put(player.getUuid(), session);
        }
        PlayerSkin next = session.overlay.update(current.getPlayerSkin(), earned);
        if (next != current.getPlayerSkin())
            accessor.putComponent(ref, PlayerSkinComponent.getComponentType(), new PlayerSkinComponent(next));
        if (!earned) sessions.remove(player.getUuid(), session);
    }

    /** Run after restoring a temporary snowman and before the departing holder is saved. */
    public void restoreHolder(Holder<EntityStore> holder, UUID playerId) {
        Session session = sessions.get(playerId);
        PlayerRef player = holder.getComponent(PlayerRef.getComponentType());
        if (session == null || session.player != player) return;
        var current = holder.getComponent(PlayerSkinComponent.getComponentType());
        if (current != null) {
            PlayerSkin restored = session.overlay.update(current.getPlayerSkin(), false);
            if (restored != current.getPlayerSkin())
                holder.putComponent(PlayerSkinComponent.getComponentType(), new PlayerSkinComponent(restored));
        }
        sessions.remove(playerId, session);
    }

    /** Run on the world thread after combat.restoreWorld during plugin shutdown. */
    public void restoreWorld(Store<EntityStore> store) {
        for (PlayerRef player : store.getExternalData().getWorld().getPlayerRefs()) {
            Ref<EntityStore> ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) refresh(ref, player, store, false);
        }
    }

    private record Session(PlayerRef player, Overlay overlay) {}

    /** Only owns the head slot; other skin changes made while the reward is worn must survive restoration. */
    static final class Overlay {
        private boolean applied;
        private String originalHead;

        PlayerSkin update(PlayerSkin current, boolean earned) {
            if (earned) {
                if (SANTA_HAT.equals(current.headAccessory)) return current;
                originalHead = current.headAccessory;
                applied = true;
                PlayerSkin next = new PlayerSkin(current);
                next.headAccessory = SANTA_HAT;
                return next;
            }
            if (!applied) return current;
            applied = false;
            if (!SANTA_HAT.equals(current.headAccessory) || Objects.equals(originalHead, current.headAccessory)) return current;
            PlayerSkin next = new PlayerSkin(current);
            next.headAccessory = originalHead;
            return next;
        }
    }
}
