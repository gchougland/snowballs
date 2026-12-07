package com.hexvane.snowballs.world;

import com.hexvane.snowballs.SnowballAssets;
import com.hexvane.snowballs.util.Players;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3ic;

/** World-thread gameplay with persistent collectible identities and guarded temporary block edits. */
public final class SnowballWorldService implements AutoCloseable {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final long PILE_RESPAWN_MILLIS = 20_000L;
    private static final int MAX_SPLATS = 256;
    private static final long MAINTENANCE_INTERVAL_MS = 250;
    private static final long SECRET_REFRESH_MS = 250;
    private static final long SAVE_INTERVAL_MS = 5_000;
    // A secret is shown within 50 blocks and hidden beyond 55, so it does not flicker at the edge.
    private static final double SECRET_SHOW_RANGE_SQUARED = 50 * 50;
    private static final double SECRET_HIDE_RANGE_SQUARED = 55 * 55;
    // Snowflake hits use a generous 0.9 block radius around the block's centre.
    private static final double COLLECT_RADIUS_SQUARED = 0.81;

    @FunctionalInterface
    public interface CollectionListener {
        void collected(UUID player, int found, int total, long nowMillis);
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
    }

    private SnowballWorldData data(World world) {
        return progress.data(world.getWorldConfig().getUuid());
    }

    /** Server-wide earned reward, including progress from worlds that are currently unloaded. */
    public boolean hasSantaHat(UUID player) {
        return progress.hasSantaHat(player);
    }

    /** Clears only this player's finds and earned hat, while leaving placed flakes intact. */
    public CompletableFuture<Integer> resetSnowflakeProgress(UUID player) {
        return progress.resetSnowflakeProgressAsync(player);
    }

    /** Moves snowflake progress to shared storage, importing what this server's files hold. Call once at startup. */
    public void useShared(SharedProgress shared) throws IOException {
        progress.useShared(shared);
    }

    /** Starts loading a joining player's shared progress. Their Santa hat appears once it has loaded. */
    public void playerJoined(UUID player) {
        progress.playerJoined(player);
    }

    public void playerLeft(UUID player) {
        progress.playerLeft(player);
    }

    /** Safe from an ECS tick: actual block writes run after store processing through the world queue. */
    public void tick(Store<EntityStore> store, long nowMillis) {
        if (closed) return;
        World world = store.getExternalData().getWorld();
        SnowballWorldData data = data(world);
        synchronized (data) {
            if (nowMillis < data.nextMaintenance) return;
            data.nextMaintenance = nowMillis + MAINTENANCE_INTERVAL_MS;
        }
        world.execute(() -> {
            if (closed) return;
            synchronized (data) {
                maintain(world, data, nowMillis);
                if (nowMillis >= data.nextParticles) {
                    data.nextParticles = nowMillis + SECRET_REFRESH_MS;
                    showSecrets(store, data);
                }
                if (data.writeFailed) {
                    data.writeFailed = false;
                    data.dirty = true;
                }
                if (data.dirty && nowMillis >= data.nextSave) {
                    data.nextSave = nowMillis + SAVE_INTERVAL_MS;
                    // Splats keep the file dirty all through a fight: write it off the world thread.
                    progress.saveAsync(world.getWorldConfig().getUuid(), data);
                }
            }
        });
    }

    private void maintain(World world, SnowballWorldData data, long now) {
        for (var entry : new HashMap<>(data.piles).entrySet()) {
            if (entry.getValue().respawnAt() > now) continue;
            String actual = SnowballBlocks.id(world, entry.getKey());
            if (actual == null) continue; // Preserve timers across unloaded chunks.
            if (SnowballAssets.EMPTY_BLOCK.equals(actual)
                && !SnowballBlocks.set(world, entry.getKey(), SnowballAssets.PILE, entry.getValue().rotation())) continue;
            // A player's replacement block always wins over a scheduled respawn.
            data.piles.remove(entry.getKey());
            data.dirty = true;
        }
        for (var entry : new HashMap<>(data.splats).entrySet()) {
            String actual = SnowballBlocks.id(world, entry.getKey());
            if (actual == null) continue;
            boolean owned = SnowballAssets.splat(entry.getValue().stage()).equals(actual);
            if (owned && now < entry.getValue().expiresAt()) continue;
            if (owned && !SnowballBlocks.set(world, entry.getKey(), SnowballAssets.EMPTY_BLOCK, 0)) continue;
            // CarryBlock, a normal break, or a builder replacing it retires this splat permanently.
            data.splats.remove(entry.getKey());
            data.dirty = true;
        }
        for (SnowballWorldData.Cell cell : new ArrayList<>(data.snowflakes.keySet())) {
            String actual = SnowballBlocks.id(world, cell);
            if (actual != null && !SnowballAssets.SECRET_SNOWFLAKE.equals(actual)) data.remove(cell);
        }
    }

    /** Called only on the world thread, outside a store's processing pass. */
    public boolean pickPile(Store<EntityStore> store, Ref<EntityStore> playerRef, Vector3ic position, long nowMillis) {
        if (closed || playerRef == null || !playerRef.isValid() || playerRef.getStore() != store) return false;
        World world = store.getExternalData().getWorld();
        SnowballWorldData.Cell cell = cell(position);
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player == null || !SnowballAssets.PILE.equals(SnowballBlocks.id(world, cell))) return false;
        SnowballWorldData data = data(world);
        synchronized (data) {
            int rotation = SnowballBlocks.rotation(world, cell);
            if (!SnowballBlocks.set(world, cell, SnowballAssets.EMPTY_BLOCK, 0)) return false;
            data.piles.put(cell, new SnowballWorldData.Pile(nowMillis + PILE_RESPAWN_MILLIS, rotation));
            data.dirty = true;
            player.giveItem(new ItemStack(SnowballAssets.SNOWBALL, snowballsPerPile), playerRef, store);
            ParticleUtil.spawnParticleEffect(SnowballAssets.PILE_PICKUP_PARTICLES, center(cell), store);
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
        if (actual == null || SnowballAssets.EMPTY_BLOCK.equals(actual)) return;
        SnowballWorldData data = data(world);
        synchronized (data) {
            if (SnowballAssets.SECRET_SNOWFLAKE.equals(actual) && !SnowballAssets.SECRET_SNOWFLAKE.equals(previousBlockId)) {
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
            if (SnowballAssets.SECRET_SNOWFLAKE.equals(previousBlockId)) data.remove(cell);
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
        // This runs for every flying snowball every tick: reject far flakes with plain arithmetic first.
        double minX = Math.min(start.x(), end.x()) - 1.4, maxX = Math.max(start.x(), end.x()) + 0.4;
        double minY = Math.min(start.y(), end.y()) - 1.4, maxY = Math.max(start.y(), end.y()) + 0.4;
        double minZ = Math.min(start.z(), end.z()) - 1.4, maxZ = Math.max(start.z(), end.z()) + 0.4;
        synchronized (data) {
            if (data.snowflakes.isEmpty()) return false;
            for (var entry : data.snowflakes.entrySet()) {
                var c = entry.getKey(); // block origin; its centre is +0.5 and the hit radius is 0.9
                if (c.x() < minX || c.x() > maxX || c.y() < minY || c.y() > maxY || c.z() < minZ || c.z() > maxZ) continue;
                if (data.hasCollected(shooter, entry.getValue())) continue;
                Vector3d center = center(entry.getKey());
                if (nearestOnSegment(start, end, center).distanceSquared(center) > COLLECT_RADIUS_SQUARED) continue;
                if (!SnowballAssets.SECRET_SNOWFLAKE.equals(SnowballBlocks.id(world, entry.getKey()))) continue;
                if (!visibleFromSegment(world, start, end, center)) continue;
                return collect(store, data, shooter, entry.getKey(), entry.getValue(), center, nowMillis);
            }
        }
        return false;
    }

    private boolean collect(Store<EntityStore> store, SnowballWorldData data, UUID shooter, SnowballWorldData.Cell cell,
                            UUID identity, Vector3d position, long now) {
        boolean alreadyRewarded = data.completedPlayers.contains(shooter);
        if (!data.collect(shooter, identity)) return false;
        World world = store.getExternalData().getWorld();
        boolean completedNow = !alreadyRewarded && data.completedPlayers.contains(shooter);
        if (progress.isShared()) progress.collected(world.getWorldConfig().getUuid(), shooter, cell, completedNow);
        // Save the completed course immediately so the earned cosmetic survives a server restart.
        else if (completedNow) save(world.getWorldConfig().getUuid(), data);
        listener.collected(shooter, data.found(shooter), data.snowflakes.size(), now);
        PlayerRef player = world.getPlayerRefs().stream().filter(ref -> shooter.equals(ref.getUuid())).findFirst().orElse(null);
        if (player == null) return true;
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
        SoundUtil.playSoundEvent2dToPlayer(player, SnowballAssets.COLLECT_SOUND, SoundCategory.UI);
        Ref<EntityStore> ref = Players.entityIn(player, store);
        if (ref != null) ParticleUtil.spawnParticleEffect(SnowballAssets.SECRET_COLLECT_PARTICLES, position, List.of(ref), store);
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
            if (SnowballAssets.SECRET_SNOWFLAKE.equals(SnowballBlocks.id(world, target))) return;
            ParticleUtil.spawnParticleEffect(SnowballAssets.SPLAT_PARTICLES, new Vector3d(point).fma(0.025, face),
                (float) Math.atan2(face.x, face.z), (float) -Math.asin(Math.max(-1, Math.min(1, face.y))),
                0, 1, 15, store);
            SnowballWorldData data = data(world);
            synchronized (data) {
                // Hit the existing mound first, even if the hit landed on its side.
                SnowballWorldData.Cell existing = nearbySplat(data, point);
                if (existing != null) {
                    SnowballWorldData.Splat splat = data.splats.get(existing);
                    if (SnowballAssets.splat(splat.stage()).equals(SnowballBlocks.id(world, existing))) {
                        int next = Math.min(SnowballAssets.MAX_SPLAT_STAGE, splat.stage() + 1);
                        if (next == splat.stage() || SnowballBlocks.set(world, existing, SnowballAssets.splat(next), 0)) {
                            data.splats.put(existing, new SnowballWorldData.Splat(next, nowMillis + splatLifetime(next)));
                            data.dirty = true;
                        }
                        return;
                    }
                }
                if (face.y < 0.45 || data.splats.size() >= MAX_SPLATS) return;
                SnowballWorldData.Cell cell = floor(new Vector3d(point).fma(0.08, face));
                if (!SnowballAssets.EMPTY_BLOCK.equals(SnowballBlocks.id(world, cell))) return;
                if (SnowballBlocks.set(world, cell, SnowballAssets.splat(1), 0)) {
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
            if (distance < best) {
                nearest = cell;
                best = distance;
            }
        }
        return nearest;
    }

    private void showSecrets(Store<EntityStore> store, SnowballWorldData data) {
        World world = store.getExternalData().getWorld();
        UUID worldId = world.getWorldConfig().getUuid();
        Map<UUID, SecretView> viewers = secretViews.computeIfAbsent(worldId, ignored -> new HashMap<>());
        Map<SnowballWorldData.Cell, UUID> loaded = new HashMap<>();
        for (var entry : data.snowflakes.entrySet()) {
            if (SnowballAssets.SECRET_SNOWFLAKE.equals(SnowballBlocks.id(world, entry.getKey()))) {
                loaded.put(entry.getKey(), entry.getValue());
            }
        }
        var present = new HashSet<UUID>();
        Players.forEachIn(store, (player, ref) -> {
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) return;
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
                double rangeSquared = view.visible.containsKey(entry.getKey()) ? SECRET_HIDE_RANGE_SQUARED : SECRET_SHOW_RANGE_SQUARED;
                if (transform.getPosition().distanceSquared(center(entry.getKey())) <= rangeSquared)
                    desired.put(entry.getKey(), entry.getValue());
            }
            for (var entry : new HashMap<>(view.visible).entrySet()) {
                if (entry.getValue().equals(desired.get(entry.getKey()))) continue;
                cancelSecret(player, entry.getKey());
                view.visible.remove(entry.getKey());
            }
            for (var entry : desired.entrySet()) {
                if (view.visible.putIfAbsent(entry.getKey(), entry.getValue()) == null) {
                    ParticleUtil.spawnParticleEffect(SnowballAssets.SECRET_PARTICLES, center(entry.getKey()), List.of(ref), store);
                }
            }
        });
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
            new String[] {SnowballAssets.SECRET_PARTICLES}, true));
    }

    private static void clearView(SecretView view, UUID worldId) {
        // A late old-world cleanup must never cancel effects at the same coordinates in a new world.
        if (worldId.equals(view.player.getWorldUuid())) {
            view.visible.keySet().forEach(cell -> cancelSecret(view.player, cell));
        }
        view.visible.clear();
    }

    private static final class SecretView {
        final PlayerRef player;
        final Ref<EntityStore> entity;
        final Map<SnowballWorldData.Cell, UUID> visible = new HashMap<>();

        SecretView(PlayerRef player, Ref<EntityStore> entity) {
            this.player = player;
            this.entity = entity;
        }
    }

    /** Forgets per-viewer particle bookkeeping of worlds that are no longer loaded. Saved progress stays. */
    public void pruneVisuals(Set<UUID> loadedWorlds) {
        secretViews.keySet().removeIf(world -> !loadedWorlds.contains(world));
    }

    public int totalSnowflakes(World world) {
        SnowballWorldData data = data(world);
        synchronized (data) {
            return data.snowflakes.size();
        }
    }

    /** Mounds last 15 seconds, and 10 more for every stage they have grown. */
    static long splatLifetime(int stage) {
        return 15_000L + Math.clamp(stage - 1, 0, SnowballAssets.MAX_SPLAT_STAGE - 1) * 10_000L;
    }

    /** The point of the segment from {@code start} to {@code end} closest to {@code point}. */
    static Vector3d nearestOnSegment(Vector3dc start, Vector3dc end, Vector3dc point) {
        Vector3d delta = new Vector3d(end).sub(start);
        double length = delta.lengthSquared();
        double t = length < 1e-6 ? 0 : Math.clamp(new Vector3d(point).sub(start).dot(delta) / length, 0, 1);
        return new Vector3d(start).fma(t, delta);
    }

    /** The generous flake hit radius must not reach through a wall beside the projectile. */
    private static boolean visibleFromSegment(World world, Vector3dc start, Vector3dc end, Vector3dc center) {
        Vector3d nearest = nearestOnSegment(start, end, center);
        int steps = Math.max(1, (int) Math.ceil(nearest.distance(center) * 8));
        for (int i = 0; i < steps; i++) {
            Vector3d sample = new Vector3d(nearest).lerp(center, (double) i / steps);
            if (SnowballBlocks.blocksLineOfSight(world, floor(sample))) return false;
        }
        return true;
    }

    private static Vector3d center(SnowballWorldData.Cell cell) {
        return new Vector3d(cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5);
    }

    private static SnowballWorldData.Cell cell(Vector3ic point) {
        return new SnowballWorldData.Cell(point.x(), point.y(), point.z());
    }

    private static SnowballWorldData.Cell floor(Vector3dc point) {
        return new SnowballWorldData.Cell((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z()));
    }

    private void save(UUID world, SnowballWorldData data) {
        try {
            progress.save(world, data);
        } catch (IOException failure) {
            LOG.at(Level.SEVERE).withCause(failure).log("Could not save Snowballs world progress");
        }
    }

    @Override
    public void close() {
        closed = true;
        worlds.forEach((world, data) -> {
            synchronized (data) {
                var viewers = secretViews.remove(world);
                if (viewers != null) viewers.values().forEach(view -> clearView(view, world));
                if (data.dirty || data.writeFailed) save(world, data);
            }
        });
        progress.close();
    }
}
