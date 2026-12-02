package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.cosmetics.SantaHatService;
import com.hexvane.snowballs.ui.SnowballHudService;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.HolderSystem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSavingSystems;
import com.hypixel.hytale.server.core.modules.entity.system.ModelSystems;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

/** Restores the original model before the game serializes a departing player. */
public final class SnowballPlayerLifecycleSystem extends HolderSystem<EntityStore> {
    private final SnowballCombat combat;
    private final SantaHatService santaHats;
    // PlayerRef identity distinguishes a new connection from a late event for an old connection.
    // Weak keys also cover disconnects that arrive after a world has already torn down.
    private final Map<PlayerRef, ConnectionState> connections = new WeakHashMap<>();

    private SnowballPlayerLifecycleSystem(SnowballCombat combat, SantaHatService santaHats) {
        this.combat = combat;
        this.santaHats = santaHats;
    }

    public static void attach(JavaPlugin plugin, SnowballCombat combat, SnowballGame game, SnowballHudService hud,
                              SantaHatService santaHats) {
        var system = new SnowballPlayerLifecycleSystem(combat, santaHats);
        plugin.getEntityStoreRegistry().registerSystem(system);
        plugin.getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, event -> {
            PlayerRef playerRef = event.getPlayerRef();
            PlayerRef current = Universe.get().getPlayer(playerRef.getUuid());
            if (current != null && current != playerRef) return; // Ignore a late event for a replaced connection.
            // This event may run outside the world thread, so only touch synchronized rules and
            // bookkeeping. Holder restoration itself is always done in the ECS callback below.
            game.removePlayer(playerRef.getUuid(), System.currentTimeMillis());
            synchronized (system.connections) {
                ConnectionState state = system.connections.computeIfAbsent(playerRef, ignored -> new ConnectionState());
                state.disconnected = true;
                // A disconnect can arrive during a world transfer, after the old world restored
                // the holder. In that case no second removal callback is guaranteed.
                if (state.detached) combat.forgetPlayer(playerRef.getUuid());
            }
        });
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(PlayerRef.getComponentType(), Player.getComponentType());
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(
            new SystemDependency<>(Order.BEFORE, PlayerSavingSystems.EntityRemovedSystem.class),
            new SystemDependency<>(Order.AFTER, ModelSystems.PlayerConnect.class),
            new SystemDependency<>(Order.AFTER, ModelSystems.SetRenderedModel.class),
            new SystemDependency<>(Order.BEFORE, ModelSystems.ModelSpawned.class));
    }

    @Override
    public void onEntityAdd(@Nonnull Holder<EntityStore> holder, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store) {
        PlayerRef playerRef = holder.getComponent(PlayerRef.getComponentType());
        if (playerRef == null) return;
        synchronized (connections) {
            ConnectionState state = connections.computeIfAbsent(playerRef, ignored -> new ConnectionState());
            if (!state.disconnected) combat.resumeHolder(holder, playerRef.getUuid(), System.currentTimeMillis());
            state.detached = false;
        }
    }

    @Override
    public void onEntityRemoved(@Nonnull Holder<EntityStore> holder, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store) {
        PlayerRef playerRef = holder.getComponent(PlayerRef.getComponentType());
        if (playerRef == null) return;
        SnowballWorldService worldFeatures = SnowballWorldService.get();
        if (worldFeatures != null) worldFeatures.forgetVisuals(playerRef, store.getExternalData().getWorld());
        synchronized (connections) {
            ConnectionState state = connections.computeIfAbsent(playerRef, ignored -> new ConnectionState());
            boolean disconnected = state.disconnected || !playerRef.getPacketHandler().getChannel().isActive();
            // UNLOAD is used for both disconnects and world transfers. The event/channel state,
            // rather than RemoveReason, decides whether to retain the remaining snowman time.
            combat.restoreHolder(holder, playerRef.getUuid(), disconnected);
            santaHats.restoreHolder(holder, playerRef.getUuid());
            state.detached = true;
            if (disconnected) combat.forgetPlayer(playerRef.getUuid());
        }
    }

    private static final class ConnectionState {
        boolean disconnected;
        boolean detached;
    }
}
