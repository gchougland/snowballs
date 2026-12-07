package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.SnowballAssets;
import com.hexvane.snowballs.cosmetics.SantaHatService;
import com.hexvane.snowballs.cosmetics.SnowmanCostume;
import com.hexvane.snowballs.game.ShotFacts;
import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.ui.SnowballHudService;
import com.hexvane.snowballs.util.Players;
import com.hexvane.snowballs.world.SnowballBlocks;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.InteractionSimulationHandler;
import com.hypixel.hytale.server.core.modules.interaction.components.CarriedBlock;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Throws, flights and hits. Uses the game's swept projectile physics; all ECS work stays on its world thread. */
public final class SnowballCombat {
    private static final int MAX_ACTIVE_PER_PLAYER = 16;
    private static final long THROW_COOLDOWN_MS = 220;
    private static final long PROJECTILE_LIFETIME_MS = 8_000;
    private static final long UI_INTERVAL_MS = 50;
    private static final double BIG_PUFF_RADIUS_SQUARED = 4 * 4;
    // Hits above this share of the target's height count as headshots.
    private static final double HEADSHOT_HEIGHT = 0.77;
    private static final double DEFAULT_PLAYER_HEIGHT = 1.8;
    private static final double DEFAULT_EYE_HEIGHT = 1.6;
    private static final String RIVALRY_COLOR = "#d4f5ff";

    private final SnowballGame game;
    private final SnowballWorldService worldFeatures;
    private final SnowballHudService hud;
    private final SantaHatService santaHats;
    private final SnowmanCostume costume;
    private final boolean arcPreviewEnabled;
    // One registry per world. Its contents are touched only on that world's thread; the outer map lets
    // world removal drop a whole registry without walking other worlds' projectiles every tick.
    private final Map<Store<EntityStore>, WorldShots> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastThrow = new ConcurrentHashMap<>();

    public SnowballCombat(SnowballGame game, SnowballWorldService worldFeatures, SnowballHudService hud,
                          SantaHatService santaHats, SnowmanCostume costume, boolean arcPreviewEnabled) {
        this.game = game;
        this.worldFeatures = worldFeatures;
        this.hud = hud;
        this.santaHats = santaHats;
        this.costume = costume;
        this.arcPreviewEnabled = arcPreviewEnabled;
    }

    /** Throws the held snowball, or the carried packed snowball for a big throw. False if nothing was thrown. */
    public boolean launch(InteractionContext context, double charge, boolean big) {
        var cb = context.getCommandBuffer();
        if (cb == null) return false;
        var shooter = context.getEntity();
        var player = cb.getComponent(shooter, PlayerRef.getComponentType());
        Aim aim = aim(context, charge, big);
        if (player == null || aim == null) return false;
        long now = System.currentTimeMillis();
        if (now - lastThrow.getOrDefault(player.getUuid(), 0L) < THROW_COOLDOWN_MS) return false;
        WorldShots world = worlds.computeIfAbsent(cb.getStore(), ignored -> new WorldShots());
        if (world.activeFor(player.getUuid()) >= MAX_ACTIVE_PER_PLAYER) return false;
        var config = ProjectileConfig.getAssetMap().getAsset(SnowballAssets.projectileConfig(big));
        if (config == null) return false;
        CarriedBlock carried = carriedPackedSnowball(context, big);
        if (carried == null) {
            if (!holdsSnowball(context, big)) return false;
            var held = context.getHeldItem();
            var removed = context.getHeldItemContainer().removeItemStackFromSlot(context.getHeldItemSlot(), held, 1);
            if (!removed.succeeded()) return false;
            context.setHeldItem(removed.getSlotAfter());
        }
        Vector3d velocity = aim.velocity();
        double speed = velocity.length();
        var projectile = ProjectileModule.get().spawnProjectile(null, null, shooter, cb, config,
            new Vector3d(aim.origin()), velocity.normalize(), 1f, (float) (speed / config.getLaunchForce()),
            PROJECTILE_LIFETIME_MS);
        cb.addComponent(projectile, InteractionModule.get().getInteractionManagerComponent(),
            new InteractionManager(null, new InteractionSimulationHandler()));
        world.add(projectile, new Shot(world, player.getUuid(), player.getUsername(), aim.origin(), now, big));
        lastThrow.put(player.getUuid(), now);
        if (carried != null) {
            carried.clearItemContainer();
            cb.tryRemoveComponent(shooter, CarriedBlock.getComponentType());
        }
        return true;
    }

    /** Shows the thrower where the snowball would land, if the arc preview is enabled. */
    public void previewCharge(InteractionContext context, double charge, boolean big) {
        if (!arcPreviewEnabled) return;
        var cb = context.getCommandBuffer();
        if (cb == null || (carriedPackedSnowball(context, big) == null && !holdsSnowball(context, big))) return;
        var config = ProjectileConfig.getAssetMap().getAsset(SnowballAssets.projectileConfig(big));
        Aim aim = aim(context, charge, big);
        if (aim != null && config != null) {
            SnowballTrajectoryPreview.show(context.getEntity(), aim.origin(), aim.velocity(), config, cb);
        }
    }

    /** The packed snowball a big throw would use, when the player carries one. */
    @Nullable
    private static CarriedBlock carriedPackedSnowball(InteractionContext context, boolean big) {
        if (!big) return null;
        var carried = context.getCommandBuffer().getComponent(context.getEntity(), CarriedBlock.getComponentType());
        return carried != null && SnowballAssets.PACKED_SNOWBALL.equals(carried.getBlockTypeKey()) ? carried : null;
    }

    private static boolean holdsSnowball(InteractionContext context, boolean big) {
        var held = context.getHeldItem();
        return held != null && SnowballAssets.snowballItem(big).equals(held.getItemId())
            && context.getHeldItemContainer() != null;
    }

    /** Preview and release share every input, including launch height and bounded player momentum. */
    @Nullable
    private static Aim aim(InteractionContext context, double charge, boolean big) {
        var cb = context.getCommandBuffer();
        if (cb == null) return null;
        var shooter = context.getEntity();
        var transform = cb.getComponent(shooter, TransformComponent.getComponentType());
        var head = cb.getComponent(shooter, HeadRotation.getComponentType());
        if (transform == null || head == null) return null;
        var movement = cb.getComponent(shooter, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        boolean crouching = states != null && states.crouching;
        boolean airborne = airborne(cb, shooter);
        var velocity = cb.getComponent(shooter, Velocity.getComponentType());
        var momentum = velocity == null ? ThrowMath.Vec.ZERO : ThrowMath.Vec.of(velocity.getClientVelocity());
        var launch = ThrowMath.launch(ThrowMath.Vec.of(head.getDirection()), momentum, charge,
            crouching, states != null && states.sprinting, airborne, big);
        var model = cb.getComponent(shooter, ModelComponent.getComponentType());
        double eyeHeight = model == null ? DEFAULT_EYE_HEIGHT : model.getModel().getEyeHeight(shooter, cb);
        Vector3d origin = new Vector3d(transform.getPosition()).add(0, eyeHeight - (crouching ? 0.1 : 0.15), 0);
        return new Aim(origin, launch.velocity().toJoml());
    }

    private record Aim(Vector3d origin, Vector3d velocity) {}

    /** Runs when a snowball touches something: another snowball, a snowflake, a player or a block. */
    public void impact(InteractionContext context) {
        var cb = context.getCommandBuffer();
        if (cb == null) return;
        var projectile = context.getEntity();
        WorldShots world = worlds.get(cb.getStore());
        if (world == null) return;
        Shot shot = world.shots.get(projectile);
        if (shot == null || shot.done || !projectile.isValid()) return;
        var location = context.getMetaStore().getIfPresentMetaObject(Interaction.HIT_LOCATION);
        var transform = cb.getComponent(projectile, TransformComponent.getComponentType());
        if (transform == null) return;
        Vector3d at = location == null ? new Vector3d(transform.getPosition()) : new Vector3d(location.x, location.y, location.z);
        var victim = context.getTargetEntity();
        Shot other = victim == null ? null : world.shots.get(victim);
        if (other != null && !other.done) {
            burst(SnowballAssets.Burst.CLASH, at, cb);
            remove(projectile, shot, cb);
            remove(victim, other, cb);
            return;
        }
        long now = System.currentTimeMillis();
        if (worldFeatures.tryCollectSnowflake(cb.getStore(), at, shot.owner, now)) {
            remove(projectile, shot, cb);
            return;
        }
        if (shot.big) {
            burst(SnowballAssets.Burst.BIG_IMPACT, at, cb);
            int[] hits = {0};
            Players.forEachIn(cb.getStore(), (candidate, ref) -> {
                if (shot.owner.equals(candidate.getUuid())) return;
                var position = cb.getComponent(ref, TransformComponent.getComponentType());
                if (position == null || position.getPosition().distanceSquared(at) > BIG_PUFF_RADIUS_SQUARED) return;
                // Solid cover shields players from the puff.
                if (!clearPath(cb.getStore(), at, new Vector3d(position.getPosition()).add(0, 1, 0))) return;
                score(shot, ref, at, false, ++hits[0], now, cb);
            });
        } else if (victim != null && victim.isValid() && cb.getComponent(victim, PlayerRef.getComponentType()) != null) {
            var position = cb.getComponent(victim, TransformComponent.getComponentType());
            var bounds = cb.getComponent(victim, BoundingBox.getComponentType());
            double height = bounds == null ? DEFAULT_PLAYER_HEIGHT : bounds.getBoundingBox().height();
            boolean headshot = position != null && at.y >= position.getPosition().y + height * HEADSHOT_HEIGHT;
            burst(headshot ? SnowballAssets.Burst.HEADSHOT : SnowballAssets.Burst.IMPACT, at, cb);
            score(shot, victim, at, headshot, 1, now, cb);
        } else {
            burst(SnowballAssets.Burst.IMPACT, at, cb);
            var physics = cb.getComponent(projectile, ProjectileModule.get().getStandardPhysicsProviderComponentType());
            // Splats and mounds are saved in main-grid (world) coordinates; leave other grids untouched.
            var grid = context.getMetaStore().getIfPresentMetaObject(Interaction.TARGET_CHUNK_GRID);
            boolean mainGrid = grid == null || grid.isMainChunkGrid();
            if (victim == null && mainGrid && physics != null && physics.getContactBlock() != null) {
                worldFeatures.onBlockHit(cb.getStore(), at, new Vector3d(physics.getContactNormal()), shot.owner, now);
            }
        }
        remove(projectile, shot, cb);
    }

    private void score(Shot shot, Ref<EntityStore> victim, Vector3d impact, boolean headshot, int hitCount,
                       long now, CommandBuffer<EntityStore> cb) {
        var target = cb.getComponent(victim, PlayerRef.getComponentType());
        if (target == null || target.getUuid().equals(shot.owner)) return;
        var owner = cb.getExternalData().getRefFromUUID(shot.owner);
        if (owner == null || !owner.isValid() || cb.getComponent(owner, Player.getComponentType()) == null) return;
        var result = game.hit(shot.owner, target.getUuid(), shot.ownerName, target.getUsername(),
            new ShotFacts(shot.origin.distance(impact), now - shot.born, airborne(cb, owner),
                airborne(cb, victim), headshot, hitCount), now);
        knockBack(shot, victim, impact, cb);
        if (result.rivalryStarted()) {
            // Announce only to this pair, without global spam or matchmaking.
            Message announcement = Message.translation("snowballs.chat.rivalryStarted")
                .param("shooter", shot.ownerName).param("target", target.getUsername()).color(RIVALRY_COLOR);
            target.sendMessage(announcement);
            var sender = cb.getComponent(owner, PlayerRef.getComponentType());
            if (sender != null) sender.sendMessage(announcement);
        }
        if (result.snowmanTriggered()) costume.apply(victim, target.getUuid(), result.snowmanUntil(), cb);
    }

    /** Small snowballs nudge the target away from the thrower; a big one throws everyone away from the burst. */
    private static void knockBack(Shot shot, Ref<EntityStore> victim, Vector3d impact, CommandBuffer<EntityStore> cb) {
        var transform = cb.getComponent(victim, TransformComponent.getComponentType());
        var velocity = cb.getComponent(victim, Velocity.getComponentType());
        if (transform == null || velocity == null) return;
        var away = new Vector3d(transform.getPosition()).sub(shot.big ? impact : shot.origin);
        away.y = 0;
        if (away.lengthSquared() < 0.0001) away.set(0, 0, 1);
        away.normalize().mul(shot.big ? 6.0 : 1.15).add(0, shot.big ? 3.0 : 0.55, 0);
        velocity.addInstruction(away, null, ChangeVelocityType.Add);
    }

    /** Called once per world tick: moves bookkeeping for flying snowballs and refreshes player HUDs. */
    public void tick(Store<EntityStore> store, CommandBuffer<EntityStore> cb, long now) {
        WorldShots world = worlds.computeIfAbsent(store, ignored -> new WorldShots());
        if (!world.shots.isEmpty()) tickShots(world, store, cb, now);
        if (now < world.nextUiUpdate) return;
        world.nextUiUpdate = now + UI_INTERVAL_MS;
        game.tick(now);
        Players.forEachIn(store, (playerRef, ref) -> {
            var player = cb.getComponent(ref, Player.getComponentType());
            if (player == null) return;
            costume.expire(ref, playerRef.getUuid(), now, cb);
            santaHats.refresh(ref, playerRef, cb, worldFeatures.hasSantaHat(playerRef.getUuid()));
            hud.update(player, playerRef, now); // also registers the player's current name
        });
    }

    private void tickShots(WorldShots world, Store<EntityStore> store, CommandBuffer<EntityStore> cb, long now) {
        int capacity = world.shots.size();
        List<Ref<EntityStore>> refs = new ArrayList<>(capacity);
        List<Shot> active = new ArrayList<>(capacity);
        List<Vector3d> ends = new ArrayList<>(capacity);
        for (var iterator = world.shots.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            Ref<EntityStore> ref = entry.getKey();
            Shot shot = entry.getValue();
            if (!ref.isValid()) {
                iterator.remove();
                world.released(shot);
                continue;
            }
            var transform = cb.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null || shot.done) continue;
            refs.add(ref);
            active.add(shot);
            ends.add(new Vector3d(transform.getPosition()));
        }
        int count = active.size();
        for (int i = 0; i < count; i++) {
            Shot shot = active.get(i);
            if (now - shot.born > PROJECTILE_LIFETIME_MS
                || worldFeatures.tryCollectSnowflake(store, shot.previous, ends.get(i), shot.owner, now)) {
                remove(refs.get(i), shot, cb);
            }
        }
        // Snowball-on-snowball: sweep and prune over the ones still flying (ThrowMath.collidingPairs).
        List<Integer> live = new ArrayList<>(count);
        List<ThrowMath.Vec> starts = new ArrayList<>(count);
        List<ThrowMath.Vec> stops = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (active.get(i).done) continue;
            live.add(i);
            starts.add(ThrowMath.Vec.of(active.get(i).previous));
            stops.add(ThrowMath.Vec.of(ends.get(i)));
        }
        double[] radii = live.stream().mapToDouble(i -> active.get(i).radius()).toArray();
        for (int[] pair : ThrowMath.collidingPairs(starts, stops, radii)) {
            int i = live.get(pair[0]);
            int j = live.get(pair[1]);
            Shot shot = active.get(i);
            Shot other = active.get(j);
            if (shot.done || other.done) continue; // each snowball pops at most once
            burst(SnowballAssets.Burst.CLASH, new Vector3d(ends.get(i)).lerp(ends.get(j), 0.5), cb);
            remove(refs.get(i), shot, cb);
            remove(refs.get(j), other, cb);
        }
        // Advance snapshots together, so comparison order cannot change collision outcomes.
        for (int i = 0; i < count; i++) {
            if (!active.get(i).done) active.get(i).previous.set(ends.get(i));
        }
    }

    /** Takes off costumes and drops the world's snowballs, for plugin shutdown. Call on the world thread. */
    public void restoreWorld(Store<EntityStore> store) {
        costume.restoreWorld(store);
        worlds.remove(store);
    }

    /** Drops bookkeeping for a world that is going away. Touches no ECS state, so any thread may call it. */
    public void forgetWorld(Store<EntityStore> store) {
        worlds.remove(store);
    }

    /** Drops registries of worlds no longer loaded, in case a removal event fired before the last tick. */
    public void pruneWorlds(Set<World> loaded) {
        worlds.keySet().removeIf(store -> !loaded.contains(store.getExternalData().getWorld()));
    }

    public void forgetPlayer(UUID id) {
        costume.forget(id);
        lastThrow.remove(id);
    }

    private static boolean airborne(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        var movement = accessor.getComponent(ref, MovementStatesComponent.getComponentType());
        if (movement == null) return false;
        var states = movement.getMovementStates();
        return !states.onGround && !states.flying && !states.swimming && !states.climbing
            && (states.jumping || states.falling || states.fallingFar);
    }

    /** True if no block other than air or this mod's own blocks lies between the two points. */
    private static boolean clearPath(Store<EntityStore> store, Vector3d from, Vector3d to) {
        var world = store.getExternalData().getWorld();
        int steps = Math.max(1, (int) Math.ceil(from.distance(to) * 5));
        Vector3d point = new Vector3d();
        for (int i = 1; i < steps; i++) {
            from.lerp(to, (double) i / steps, point);
            String id = SnowballBlocks.id(world, (int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
            if (id == null) return false;
            if (!id.equals(SnowballAssets.EMPTY_BLOCK) && !id.startsWith(SnowballAssets.PREFIX)) return false;
        }
        return true;
    }

    private static void remove(Ref<EntityStore> ref, Shot shot, CommandBuffer<EntityStore> cb) {
        if (shot.done) return;
        shot.done = true;
        if (shot.world.shots.remove(ref, shot)) shot.world.released(shot);
        if (ref.isValid()) cb.removeEntity(ref, RemoveReason.REMOVE);
    }

    private static void burst(SnowballAssets.Burst burst, Vector3d at, ComponentAccessor<EntityStore> accessor) {
        ParticleUtil.spawnParticleEffect(burst.particles, at, accessor);
        int index = SoundEvent.getAssetMap().getIndex(burst.sound);
        if (index > 0) SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, at.x, at.y, at.z, 1f, 1f, accessor);
    }

    /** Projectiles of one world; used only on that world's thread. */
    private static final class WorldShots {
        final Map<Ref<EntityStore>, Shot> shots = new HashMap<>();
        final Map<UUID, Integer> perOwner = new HashMap<>();
        long nextUiUpdate;

        int activeFor(UUID owner) {
            return perOwner.getOrDefault(owner, 0);
        }

        void add(Ref<EntityStore> ref, Shot shot) {
            shots.put(ref, shot);
            perOwner.merge(shot.owner, 1, Integer::sum);
        }

        void released(Shot shot) {
            perOwner.computeIfPresent(shot.owner, (id, count) -> count > 1 ? count - 1 : null);
        }
    }

    private static final class Shot {
        final WorldShots world;
        final UUID owner;
        final String ownerName;
        final Vector3d origin;
        final Vector3d previous;
        final long born;
        final boolean big;
        boolean done;

        Shot(WorldShots world, UUID owner, String ownerName, Vector3d origin, long born, boolean big) {
            this.world = world;
            this.owner = owner;
            this.ownerName = ownerName;
            this.origin = new Vector3d(origin);
            this.previous = new Vector3d(origin);
            this.born = born;
            this.big = big;
        }

        double radius() {
            return big ? 0.45 : 0.14;
        }
    }
}
