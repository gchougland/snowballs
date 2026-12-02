package com.hexvane.snowballs.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3ic;

/** World-thread gameplay with persistent collectible identities and guarded temporary block edits. */
public final class SnowballWorldService implements AutoCloseable {
    public static final long PILE_RESPAWN_MILLIS = 20_000L;
    private static final int MAX_SPLATS = 256;
    private static final System.Logger LOG = System.getLogger(SnowballWorldService.class.getName());
    private static volatile SnowballWorldService instance;

    @FunctionalInterface
    public interface CollectionListener {
        void collected(UUID player, String snowflakeKey, int found, int total, long nowMillis);
    }

    private final SnowballWorldStore progress;
    private final CollectionListener listener;
    private final Map<UUID, SnowballWorldData> worlds;
    private final int snowballsPerPile;
    // Accessed under the corresponding world's data lock; never persisted as player progress.
    private final Map<UUID, Map<UUID, SecretView>> secretViews = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public SnowballWorldService(Path dataDirectory, CollectionListener listener, int snowballsPerPile) throws IOException {
        if (snowballsPerPile < 1 || snowballsPerPile > 100)
            throw new IllegalArgumentException("Snowballs per pile must be between 1 and 100");
        this.progress = new SnowballWorldStore(dataDirectory.resolve("worlds"));
        this.worlds = progress.worlds();
        this.listener = listener;
        this.snowballsPerPile = snowballsPerPile;
        instance = this;
    }

    public static SnowballWorldService get() { return instance; }

    private SnowballWorldData data(World world) {
        return progress.data(world.getWorldConfig().getUuid());
    }

    /** Server-wide earned reward, including progress from worlds that are currently unloaded. */
    public boolean hasSantaHat(UUID player) { return progress.hasSantaHat(player); }

    /** Clears only this player's finds and earned hat, while leaving placed flakes intact. */
    public int resetSnowflakeProgress(UUID player) throws IOException { return progress.resetSnowflakeProgress(player); }

    /** Safe from an ECS tick: actual block writes run after store processing through the world queue. */
    public void tick(Store<EntityStore> store, long nowMillis) {
        if (closed) return;
        World world = store.getExternalData().getWorld();
        SnowballWorldData data = data(world);
        synchronized (data) {
            if (nowMillis < data.nextMaintenance) return;
            data.nextMaintenance = nowMillis + 250;
        }
        world.execute(() -> {
            if (closed) return;
            synchronized (data) {
                maintain(world, data, nowMillis);
                if (nowMillis >= data.nextParticles) {
                    data.nextParticles = nowMillis + 250;
                    showSecrets(store, data);
                }
                if (data.dirty && nowMillis >= data.nextSave) {
                    data.nextSave = nowMillis + 5_000;
                    save(world.getWorldConfig().getUuid(), data);
                }
            }
        });
    }

    private void maintain(World world, SnowballWorldData data, long now) {
        for (var entry : new HashMap<>(data.piles).entrySet()) {
            if (entry.getValue().respawnAt() > now) continue;
            String actual = SnowballBlocks.id(world, entry.getKey());
            if (actual == null) continue; // Preserve timers across unloaded chunks.
            if ("Empty".equals(actual)) {
                if (!SnowballBlocks.set(world, entry.getKey(), SnowballBlocks.PILE, entry.getValue().rotation())) continue;
            }
            // A player's replacement block always wins over a scheduled respawn.
            data.piles.remove(entry.getKey());
            data.dirty = true;
        }
        for (var entry : new HashMap<>(data.splats).entrySet()) {
            String actual = SnowballBlocks.id(world, entry.getKey());
            if (actual == null) continue;
            boolean owned = SnowballBlocks.splatId(entry.getValue().stage()).equals(actual);
            if (owned && now < entry.getValue().expiresAt()) continue;
            if (owned && !SnowballBlocks.set(world, entry.getKey(), "Empty", 0)) continue;
            // CarryBlock, a normal break, or a builder replacing it retires this splat permanently.
            data.splats.remove(entry.getKey());
            data.dirty = true;
        }
        for (SnowballWorldData.Cell cell : new ArrayList<>(data.snowflakes.keySet())) {
            String actual = SnowballBlocks.id(world, cell);
            if (actual != null && !SnowballBlocks.SECRET.equals(actual)) data.remove(cell);
        }
    }

    /** Called only on the world thread, outside a store's processing pass. */
    public boolean pickPile(Store<EntityStore> store, Ref<EntityStore> playerRef, Vector3ic position, long nowMillis) {
        if (closed || playerRef == null || !playerRef.isValid() || playerRef.getStore() != store) return false;
        World world = store.getExternalData().getWorld();
        SnowballWorldData.Cell cell = cell(position);
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player == null || !SnowballBlocks.PILE.equals(SnowballBlocks.id(world, cell))) return false;
        SnowballWorldData data = data(world);
        synchronized (data) {
            int rotation = SnowballBlocks.rotation(world, cell);
            if (!SnowballBlocks.set(world, cell, "Empty", 0)) return false;
            data.piles.put(cell, new SnowballWorldData.Pile(nowMillis + PILE_RESPAWN_MILLIS, rotation));
            data.dirty = true;
            player.giveItem(new ItemStack("Snowballs_Snowball", snowballsPerPile), playerRef, store);
            ParticleUtil.spawnParticleEffect("Snowballs_Impact", center(cell), store);
            return true;
        }
    }

    /** Called after placement has completed; cancelled or failed placements do not enter the total. */
    public void placed(World world, Vector3ic position) {
        placed(world, position, null);
    }

    void placed(World world, Vector3ic position, String previousBlockId) {
        if (closed) return;
        SnowballWorldData.Cell cell = cell(position);
        String actual = SnowballBlocks.id(world, cell);
        // The cancellable placement event precedes inventory validation and actual block writes.
        // A failed placement in the cooldown hole must not cancel the pile's pending respawn.
        if (actual == null || "Empty".equals(actual)) return;
        SnowballWorldData data = data(world);
        synchronized (data) {
            if (SnowballBlocks.SECRET.equals(actual) && !SnowballBlocks.SECRET.equals(previousBlockId)) {
                // A placed replacement is a new collectible even if break and place shared one tick.
                data.remove(cell);
                data.register(cell);
            }
            if (data.piles.remove(cell) != null) data.dirty = true;
        }
    }

    /** Called after normal breaking completes; interaction pickup uses pickPile instead. */
    public void broken(World world, Vector3ic position, String previousBlockId) {
        if (closed) return;
        SnowballWorldData.Cell cell = cell(position);
        String actual = SnowballBlocks.id(world, cell);
        if (actual == null || previousBlockId.equals(actual)) return;
        SnowballWorldData data = data(world);
        synchronized (data) {
            if (SnowballBlocks.SECRET.equals(previousBlockId)) data.remove(cell);
            if (data.piles.remove(cell) != null) data.dirty = true;
            if (data.splats.remove(cell) != null) data.dirty = true;
        }
    }

    public boolean tryCollectSnowflake(Store<EntityStore> store, Vector3dc position, UUID shooter, long nowMillis) {
        return tryCollectSnowflake(store, position, position, shooter, nowMillis);
    }

    /** Segment test lets fast projectiles collect even a visually empty marker without tunnelling. */
    public boolean tryCollectSnowflake(Store<EntityStore> store, Vector3dc start, Vector3dc end, UUID shooter, long nowMillis) {
        if (closed || shooter == null) return false;
        World world = store.getExternalData().getWorld();
        SnowballWorldData data = data(world);
        synchronized (data) {
            for (var entry : data.snowflakes.entrySet()) {
                if (data.hasCollected(shooter, entry.getValue())) continue;
                Vector3d center = center(entry.getKey());
                if (segmentDistanceSquared(start, end, center) > 0.81) continue;
                if (!SnowballBlocks.SECRET.equals(SnowballBlocks.id(world, entry.getKey()))) continue;
                if (!visibleFromSegment(world, start, end, center)) continue;
                return collect(store, data, shooter, entry.getValue(), center, nowMillis);
            }
        }
        return false;
    }

    private boolean collect(Store<EntityStore> store, SnowballWorldData data, UUID shooter, UUID identity, Vector3d position, long now) {
        boolean alreadyRewarded = data.completedPlayers.contains(shooter);
        if (!data.collect(shooter, identity)) return false;
        World world = store.getExternalData().getWorld();
        // Save the completed course immediately so the earned cosmetic survives a server restart.
        if (!alreadyRewarded && data.completedPlayers.contains(shooter)) save(world.getWorldConfig().getUuid(), data);
        listener.collected(shooter, world.getWorldConfig().getUuid() + ":" + identity,
            data.found(shooter), data.snowflakes.size(), now);
        for (PlayerRef player : world.getPlayerRefs()) {
            if (!shooter.equals(player.getUuid())) continue;
            // Cancel the persistent system only on the collecting player's connection.
            var viewers = secretViews.get(world.getWorldConfig().getUuid());
            SecretView view = viewers == null ? null : viewers.get(shooter);
            if (view != null) {
                view.visible.entrySet().removeIf(entry -> {
                    if (!identity.equals(entry.getValue())) return false;
                    cancelSecret(player, entry.getKey());
                    return true;
                });
            }
            SoundUtil.playSoundEvent2dToPlayer(player, "Snowballs_Collect", SoundCategory.UI);
            Ref<EntityStore> ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store)
                ParticleUtil.spawnParticleEffect("Snowballs_Secret_Collect", position, List.of(ref), store);
            break;
        }
        return true;
    }

    /** Queue a temporary decal and, on the ground, an accumulating snowball block. Never replaces terrain. */
    public void onBlockHit(Store<EntityStore> store, Vector3dc impact, Vector3dc normal, UUID shooter, long nowMillis) {
        if (closed) return;
        Vector3d point = new Vector3d(impact);
        Vector3d face = new Vector3d(normal);
        World world = store.getExternalData().getWorld();
        world.execute(() -> {
            if (closed) return;
            if (tryCollectSnowflake(store, point, shooter, nowMillis)) return;
            SnowballWorldData.Cell target = floor(new Vector3d(point).fma(-0.04, face));
            if (SnowballBlocks.SECRET.equals(SnowballBlocks.id(world, target))) return;
            ParticleUtil.spawnParticleEffect("Snowballs_Splat", new Vector3d(point).fma(0.025, face),
                (float) Math.atan2(face.x, face.z), (float) -Math.asin(Math.max(-1, Math.min(1, face.y))),
                0, 1, 15, store);
            SnowballWorldData data = data(world);
            synchronized (data) {
                // Hit the existing mound first, even if the hit landed on its side.
                SnowballWorldData.Cell existing = nearbySplat(data, point);
                if (existing != null) {
                    SnowballWorldData.Splat splat = data.splats.get(existing);
                    if (SnowballBlocks.splatId(splat.stage()).equals(SnowballBlocks.id(world, existing))) {
                        int next = Math.min(8, splat.stage() + 1);
                        if (next == splat.stage() || SnowballBlocks.set(world, existing, SnowballBlocks.splatId(next), 0)) {
                            data.splats.put(existing, new SnowballWorldData.Splat(next, nowMillis + splatLifetime(next)));
                            data.dirty = true;
                        }
                        return;
                    }
                }
                if (face.y < 0.45 || data.splats.size() >= MAX_SPLATS) return;
                SnowballWorldData.Cell cell = floor(new Vector3d(point).fma(0.08, face));
                if (!"Empty".equals(SnowballBlocks.id(world, cell))) return;
                if (SnowballBlocks.set(world, cell, SnowballBlocks.splatId(1), 0)) {
                    data.splats.put(cell, new SnowballWorldData.Splat(1, nowMillis + splatLifetime(1)));
                    data.dirty = true;
                }
            }
        });
    }

    private static SnowballWorldData.Cell nearbySplat(SnowballWorldData data, Vector3dc point) {
        SnowballWorldData.Cell nearest = null;
        double best = 1.4;
        for (var cell : data.splats.keySet()) {
            double distance = center(cell).distanceSquared(point);
            if (distance < best) { nearest = cell; best = distance; }
        }
        return nearest;
    }

    private void showSecrets(Store<EntityStore> store, SnowballWorldData data) {
        World world = store.getExternalData().getWorld();
        UUID worldId = world.getWorldConfig().getUuid();
        Map<UUID, SecretView> viewers = secretViews.computeIfAbsent(worldId, ignored -> new HashMap<>());
        Map<SnowballWorldData.Cell, UUID> loaded = new HashMap<>();
        for (var entry : data.snowflakes.entrySet()) {
            if (SnowballBlocks.SECRET.equals(SnowballBlocks.id(world, entry.getKey()))) loaded.put(entry.getKey(), entry.getValue());
        }
        var present = new HashSet<UUID>();
        for (PlayerRef player : world.getPlayerRefs()) {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store) continue;
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) continue;
            present.add(player.getUuid());
            SecretView view = viewers.get(player.getUuid());
            if (view == null || view.player != player || view.entity != ref) {
                if (view != null) clearView(view, worldId);
                view = new SecretView(player, ref);
                viewers.put(player.getUuid(), view);
            }
            Map<SnowballWorldData.Cell, UUID> desired = new HashMap<>();
            for (var entry : loaded.entrySet()) {
                if (data.hasCollected(player.getUuid(), entry.getValue())) continue;
                // Hysteresis prevents repeated hide/show at the viewing-distance boundary.
                double rangeSquared = view.visible.containsKey(entry.getKey()) ? 3_025 : 2_500;
                if (transform.getPosition().distanceSquared(center(entry.getKey())) <= rangeSquared)
                    desired.put(entry.getKey(), entry.getValue());
            }
            for (var entry : new HashMap<>(view.visible).entrySet()) {
                if (entry.getValue().equals(desired.get(entry.getKey()))) continue;
                cancelSecret(player, entry.getKey());
                view.visible.remove(entry.getKey());
            }
            for (var entry : desired.entrySet()) {
                if (view.visible.putIfAbsent(entry.getKey(), entry.getValue()) == null)
                    ParticleUtil.spawnParticleEffect("Snowballs_Secret", center(entry.getKey()), List.of(ref), store);
            }
        }
        viewers.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) return false;
            clearView(entry.getValue(), worldId);
            return true;
        });
    }

    /** Called before a player's holder leaves its world, including transfers and disconnects. */
    public void forgetVisuals(PlayerRef player, World world) {
        UUID worldId = world.getWorldConfig().getUuid();
        SnowballWorldData data = worlds.get(worldId);
        if (data == null) return;
        synchronized (data) {
            Map<UUID, SecretView> viewers = secretViews.get(worldId);
            SecretView view = viewers == null ? null : viewers.get(player.getUuid());
            if (view == null || view.player != player) return;
            clearView(view, worldId);
            viewers.remove(player.getUuid());
        }
    }

    private static void cancelSecret(PlayerRef player, SnowballWorldData.Cell cell) {
        if (!player.getPacketHandler().getChannel().isActive()) return;
        // Filtering by type and exact block origin leaves neighboring collectibles/effects alone.
        player.getPacketHandler().writeNoCache(new CancelParticleSystems(
            new Position(cell.x(), cell.y(), cell.z()),
            new Position(cell.x() + 1, cell.y() + 1, cell.z() + 1),
            new String[] { "Snowballs_Secret" }, true));
    }

    private static void clearView(SecretView view, UUID worldId) {
        // A late old-world cleanup must never cancel effects at the same coordinates in a new world.
        if (worldId.equals(view.player.getWorldUuid()))
            view.visible.keySet().forEach(cell -> cancelSecret(view.player, cell));
        view.visible.clear();
    }

    private static final class SecretView {
        final PlayerRef player;
        final Ref<EntityStore> entity;
        final Map<SnowballWorldData.Cell, UUID> visible = new HashMap<>();
        SecretView(PlayerRef player, Ref<EntityStore> entity) { this.player = player; this.entity = entity; }
    }

    public int totalSnowflakes(World world) {
        SnowballWorldData data = data(world);
        synchronized (data) { return data.snowflakes.size(); }
    }

    public int collectedSnowflakes(World world, UUID player) {
        SnowballWorldData data = data(world);
        synchronized (data) { return data.found(player); }
    }

    static long splatLifetime(int stage) { return 15_000L + Math.min(7, Math.max(0, stage - 1)) * 10_000L; }

    static double segmentDistanceSquared(Vector3dc start, Vector3dc end, Vector3dc point) {
        Vector3d delta = new Vector3d(end).sub(start);
        double length = delta.lengthSquared();
        double t = length < 0.000001 ? 0 : Math.max(0, Math.min(1, new Vector3d(point).sub(start).dot(delta) / length));
        return new Vector3d(start).fma(t, delta).distanceSquared(point);
    }

    /** The generous flake hit radius must not reach through a wall beside the projectile. */
    private static boolean visibleFromSegment(World world, Vector3dc start, Vector3dc end, Vector3dc center) {
        Vector3d delta = new Vector3d(end).sub(start);
        double length = delta.lengthSquared();
        double t = length < 0.000001 ? 0 : Math.max(0, Math.min(1, new Vector3d(center).sub(start).dot(delta) / length));
        Vector3d nearest = new Vector3d(start).fma(t, delta);
        int steps = Math.max(1, (int) Math.ceil(nearest.distance(center) * 8));
        for (int i = 0; i < steps; i++) {
            Vector3d sample = new Vector3d(nearest).lerp(center, (double) i / steps);
            if (SnowballBlocks.blocksLineOfSight(world, floor(sample))) return false;
        }
        return true;
    }

    private static Vector3d center(SnowballWorldData.Cell cell) { return new Vector3d(cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5); }
    private static SnowballWorldData.Cell cell(Vector3ic point) { return new SnowballWorldData.Cell(point.x(), point.y(), point.z()); }
    private static SnowballWorldData.Cell floor(Vector3dc point) { return new SnowballWorldData.Cell((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())); }

    private void save(UUID world, SnowballWorldData data) {
        try { progress.save(world, data); }
        catch (IOException e) { LOG.log(System.Logger.Level.ERROR, "Could not save Snowballs world progress", e); }
    }

    @Override public void close() {
        closed = true;
        worlds.forEach((world, data) -> { synchronized (data) {
            var viewers = secretViews.remove(world);
            if (viewers != null) viewers.values().forEach(view -> clearView(view, world));
            if (data.dirty) save(world, data);
        } });
        if (instance == this) instance = null;
    }
}
