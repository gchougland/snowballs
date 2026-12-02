package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.game.ShotFacts;
import com.hexvane.snowballs.cosmetics.SantaHatService;
import com.hexvane.snowballs.ui.SnowballHudService;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.PlayerSkinUpdate;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.*;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.modules.interaction.components.CarriedBlock;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.InteractionSimulationHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Uses the game's swept projectile physics for blocks and entity hits. All ECS work stays on its world thread. */
public final class SnowballCombat {
    // The asset's base eye height/hitbox compensate for this scale, keeping player-sized physics.
    private static final float SNOWMAN_SCALE = 2f;
    private final SnowballGame game;
    private final SnowballWorldService worldFeatures;
    private final SnowballHudService hud;
    private final SantaHatService santaHats;
    private final boolean arcPreviewEnabled;
    private final Map<Ref<EntityStore>, Shot> shots = new ConcurrentHashMap<>();
    private final Map<UUID, Morph> morphs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastThrow = new ConcurrentHashMap<>();
    private final Map<Store<EntityStore>, Long> nextUiUpdate = new ConcurrentHashMap<>();

    public SnowballCombat(SnowballGame game, SnowballWorldService worldFeatures, SnowballHudService hud,
                          SantaHatService santaHats, boolean arcPreviewEnabled) {
        this.game = game; this.worldFeatures = worldFeatures; this.hud = hud;
        this.santaHats = santaHats;
        this.arcPreviewEnabled = arcPreviewEnabled;
    }

    public boolean launch(InteractionContext context, double charge, boolean big) {
        var cb = context.getCommandBuffer();
        if (cb == null) return false;
        var shooter = context.getEntity();
        var player = cb.getComponent(shooter, PlayerRef.getComponentType());
        Aim aim = aim(context, charge, big);
        if (player == null || aim == null) return false;
        long now = System.currentTimeMillis();
        if (now - lastThrow.getOrDefault(player.getUuid(), 0L) < 220) return false;
        if (shots.values().stream().filter(s -> s.owner.equals(player.getUuid()) && !s.done).count() >= 16) return false;
        var config = ProjectileConfig.getAssetMap().getAsset(big ? "Snowballs_Big_Projectile_Config" : "Snowballs_Projectile_Config");
        if (config == null) return false;
        var carried = cb.getComponent(shooter, CarriedBlock.getComponentType());
        boolean nativeCarry = big && carried != null && "Snowballs_Packed_Snowball".equals(carried.getBlockTypeKey());
        if (!nativeCarry) {
            var held = context.getHeldItem();
            String expected = big ? "Snowballs_Big_Snowball" : "Snowballs_Snowball";
            if (held == null || !expected.equals(held.getItemId()) || context.getHeldItemContainer() == null) return false;
            var tx = context.getHeldItemContainer().removeItemStackFromSlot(context.getHeldItemSlot(), held, 1);
            if (!tx.succeeded()) return false;
            context.setHeldItem(tx.getSlotAfter());
        }
        Vector3d launchVelocity = aim.velocity();
        Vector3d origin = aim.origin();
        double speed = launchVelocity.length();
        var projectile = ProjectileModule.get().spawnProjectile(null, null, shooter, cb, config,
            new Vector3d(origin), launchVelocity.normalize(), 1f, (float)(speed / config.getLaunchForce()), 8_000);
        cb.addComponent(projectile, InteractionModule.get().getInteractionManagerComponent(),
            new InteractionManager(null, new InteractionSimulationHandler()));
        shots.put(projectile, new Shot(cb.getStore(), player.getUuid(), player.getUsername(), origin, now, aim.airborne(), big));
        lastThrow.put(player.getUuid(), now);
        if (nativeCarry) {
            carried.clearItemContainer();
            cb.tryRemoveComponent(shooter, CarriedBlock.getComponentType());
        }
        return true;
    }

    public void previewCharge(InteractionContext context, double charge, boolean big) {
        if (!arcPreviewEnabled) return;
        var cb = context.getCommandBuffer();
        if (cb == null) return;
        var carried = cb.getComponent(context.getEntity(), CarriedBlock.getComponentType());
        boolean nativeCarry = big && carried != null && "Snowballs_Packed_Snowball".equals(carried.getBlockTypeKey());
        var held = context.getHeldItem();
        if (!nativeCarry && (held == null || !(big ? "Snowballs_Big_Snowball" : "Snowballs_Snowball").equals(held.getItemId()))) return;
        var config = ProjectileConfig.getAssetMap().getAsset(big ? "Snowballs_Big_Projectile_Config" : "Snowballs_Projectile_Config");
        Aim aim = aim(context, charge, big);
        if (aim != null && config != null)
            SnowballTrajectoryPreview.show(context.getEntity(), aim.origin(), aim.velocity(), config, cb);
    }

    /** Preview and release share every input, including launch height and bounded player momentum. */
    private static Aim aim(InteractionContext context, double charge, boolean big) {
        var cb = context.getCommandBuffer();
        if (cb == null) return null;
        var shooter = context.getEntity();
        var transform = cb.getComponent(shooter, TransformComponent.getComponentType());
        var head = cb.getComponent(shooter, HeadRotation.getComponentType());
        if (transform == null || head == null) return null;
        var movement = cb.getComponent(shooter, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        boolean airborne = airborne(cb, shooter);
        var velocity = cb.getComponent(shooter, Velocity.getComponentType());
        Vector3d momentum = velocity == null ? new Vector3d() : new Vector3d(velocity.getClientVelocity());
        var launch = ThrowMath.launch(vec(head.getDirection()), vec(momentum), charge,
            states != null && states.crouching, states != null && states.sprinting, airborne, big);
        var model = cb.getComponent(shooter, ModelComponent.getComponentType());
        double eyeHeight = model == null ? 1.6 : model.getModel().getEyeHeight(shooter, cb);
        Vector3d origin = new Vector3d(transform.getPosition()).add(0, eyeHeight - (states != null && states.crouching ? 0.1 : 0.15), 0);
        return new Aim(origin, joml(launch.velocity()), airborne);
    }

    private record Aim(Vector3d origin, Vector3d velocity, boolean airborne) {}

    public void impact(InteractionContext context) {
        var cb = context.getCommandBuffer();
        if (cb == null) return;
        var projectile = context.getEntity();
        Shot shot = shots.get(projectile);
        if (shot == null || shot.done || !projectile.isValid()) return;
        var location = context.getMetaStore().getIfPresentMetaObject(Interaction.HIT_LOCATION);
        var transform = cb.getComponent(projectile, TransformComponent.getComponentType());
        if (transform == null) return;
        Vector3d at = location == null ? new Vector3d(transform.getPosition()) : new Vector3d(location.x, location.y, location.z);
        var victim = context.getTargetEntity();
        Shot other = victim == null ? null : shots.get(victim);
        if (other != null && !other.done) {
            burst("Snowballs_Clash", "Snowballs_Impact", at, cb);
            remove(projectile, shot, cb); remove(victim, other, cb); return;
        }
        long now = System.currentTimeMillis();
        if (worldFeatures.tryCollectSnowflake(cb.getStore(), at, shot.owner, now)) {
            remove(projectile, shot, cb); return;
        }
        if (shot.big) {
            burst("Snowballs_Big_Impact", "Snowballs_Big_Impact", at, cb);
            int hits = 0;
            for (var candidate : cb.getExternalData().getWorld().getPlayerRefs()) {
                var ref = candidate.getReference();
                if (ref == null || !ref.isValid() || ref.getStore() != cb.getStore() || shot.owner.equals(candidate.getUuid())) continue;
                var pos = cb.getComponent(ref, TransformComponent.getComponentType());
                if (pos == null || pos.getPosition().distanceSquared(at) > 16) continue;
                // Solid cover shields players from the puff.
                if (!clearPath(cb.getStore(), at, new Vector3d(pos.getPosition()).add(0, 1, 0))) continue;
                score(shot, ref, at, false, ++hits, now, cb);
            }
        } else if (victim != null && victim.isValid() && cb.getComponent(victim, PlayerRef.getComponentType()) != null) {
            var pos = cb.getComponent(victim, TransformComponent.getComponentType());
            var bounds = cb.getComponent(victim, BoundingBox.getComponentType());
            double height = bounds == null ? 1.8 : bounds.getBoundingBox().height();
            boolean headshot = pos != null && at.y >= pos.getPosition().y + height * 0.77;
            burst(headshot ? "Snowballs_Headshot" : "Snowballs_Impact",
                headshot ? "Snowballs_Headshot" : "Snowballs_Impact", at, cb);
            score(shot, victim, at, headshot, 1, now, cb);
        } else {
            burst("Snowballs_Impact", "Snowballs_Impact", at, cb);
            var physics = cb.getComponent(projectile, ProjectileModule.get().getStandardPhysicsProviderComponentType());
            if (victim == null && physics != null && physics.getContactBlock() != null) {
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
        var targetTransform = cb.getComponent(victim, TransformComponent.getComponentType());
        if (targetTransform != null) {
            var away = new Vector3d(targetTransform.getPosition()).sub(shot.big ? impact : shot.origin);
            away.y = 0;
            if (away.lengthSquared() < 0.0001) away.set(0, 0, 1);
            away.normalize().mul(shot.big ? 6.0 : 1.15).add(0, shot.big ? 3.0 : 0.55, 0);
            var velocity = cb.getComponent(victim, Velocity.getComponentType());
            if (velocity != null) velocity.addInstruction(away, null, ChangeVelocityType.Add);
        }
        if (result.rivalryStarted()) {
            // Announce locally to this pair, without global spam or matchmaking.
            target.sendMessage(Message.raw(result.rivalryAnnouncement()).color("#d4f5ff"));
            var sender = cb.getComponent(owner, PlayerRef.getComponentType());
            if (sender != null) sender.sendMessage(Message.raw(result.rivalryAnnouncement()).color("#d4f5ff"));
        }
        if (result.snowmanTriggered()) morph(victim, target.getUuid(), result.snowmanUntil(), cb);
    }

    public void tick(Store<EntityStore> store, CommandBuffer<EntityStore> cb, long now) {
        List<Map.Entry<Ref<EntityStore>, Shot>> active = shots.entrySet().stream()
            .filter(e -> e.getValue().store == store && !e.getValue().done).toList();
        for (int i=0; i<active.size(); i++) {
            var entry = active.get(i); var ref = entry.getKey(); Shot shot = entry.getValue();
            if (!ref.isValid()) { shots.remove(ref); continue; }
            var transform = cb.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null || shot.done) continue;
            Vector3d end = new Vector3d(transform.getPosition());
            if (now - shot.born > 8_000) { remove(ref, shot, cb); continue; }
            if (worldFeatures.tryCollectSnowflake(store, shot.previous, end, shot.owner, now)) {
                remove(ref, shot, cb); continue;
            }
            for (int j=i+1; j<active.size() && !shot.done; j++) {
                var second = active.get(j); Shot other = second.getValue();
                if (other.done || !second.getKey().isValid()) continue;
                var otherTransform = cb.getComponent(second.getKey(), TransformComponent.getComponentType());
                if (otherTransform == null) continue;
                double radius = (shot.big ? 0.45 : 0.14) + (other.big ? 0.45 : 0.14);
                if (ThrowMath.collide(vec(shot.previous), vec(end), vec(other.previous), vec(otherTransform.getPosition()), radius)) {
                    burst("Snowballs_Clash", "Snowballs_Impact", new Vector3d(end).lerp(otherTransform.getPosition(), 0.5), cb);
                    remove(ref, shot, cb); remove(second.getKey(), other, cb);
                }
            }
        }
        // Advance snapshots together, so comparison order cannot change collision outcomes.
        for (var entry : active) if (!entry.getValue().done && entry.getKey().isValid()) {
            var transform = cb.getComponent(entry.getKey(), TransformComponent.getComponentType());
            if (transform != null) entry.getValue().previous.set(transform.getPosition());
        }
        if (now >= nextUiUpdate.getOrDefault(store, 0L)) {
            nextUiUpdate.put(store, now + 50);
            game.tick(now);
            for (var playerRef : store.getExternalData().getWorld().getPlayerRefs()) {
                var ref = playerRef.getReference();
                if (ref == null || !ref.isValid() || ref.getStore() != store) continue;
                var player = cb.getComponent(ref, Player.getComponentType());
                if (player == null) continue;
                Morph morph = morphs.get(playerRef.getUuid());
                if (morph != null && now >= morph.until) restore(ref, playerRef.getUuid(), morph, cb);
                santaHats.refresh(ref, playerRef, cb, worldFeatures.hasSantaHat(playerRef.getUuid()));
                game.register(playerRef.getUuid(), playerRef.getUsername());
                hud.update(player, playerRef, now);
            }
        }
    }

    private void morph(Ref<EntityStore> ref, UUID id, long until, CommandBuffer<EntityStore> cb) {
        var original = cb.getComponent(ref, ModelComponent.getComponentType());
        var asset = ModelAsset.getAssetMap().getAsset("Snowballs_Snowman");
        if (asset == null || original == null) return;
        Morph previous = morphs.get(id);
        Model restoreTo = previous != null && "Snowballs_Snowman".equals(original.getModel().getModelAssetId())
            ? previous.original : original.getModel();
        var persistent = cb.getComponent(ref, PersistentModel.getComponentType());
        var savedPersistent = persistent == null ? null : new PersistentModel(persistent.getModelReference());
        var skin = cb.getComponent(ref, PlayerSkinComponent.getComponentType());
        var restoreSkin = skin != null ? skin : previous == null ? null : previous.skin;
        morphs.put(id, new Morph(restoreTo, until, restoreSkin));
        // Skin and model packets are tracked independently. Suppress the skin component for the
        // whole costume so neither a pending hat update nor a new viewer can render it on top.
        if (skin != null) cb.tryRemoveComponent(ref, PlayerSkinComponent.getComponentType());
        var visible = cb.getComponent(ref, EntityTrackerSystems.Visible.getComponentType());
        if (visible != null) for (var viewer : visible.visibleTo.values()) {
            if (viewer.visible.contains(ref)) viewer.queueUpdate(ref, new PlayerSkinUpdate());
        }
        cb.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(Model.createScaledModel(asset, SNOWMAN_SCALE)));
        // ModelChange normally persists every model swap. Keep autosaves/crashes from saving the temporary costume.
        if (savedPersistent != null) cb.putComponent(ref, PersistentModel.getComponentType(), savedPersistent);
    }

    private void restore(Ref<EntityStore> ref, UUID id, Morph morph, ComponentAccessor<EntityStore> accessor) {
        var current = accessor.getComponent(ref, ModelComponent.getComponentType());
        if (current != null && "Snowballs_Snowman".equals(current.getModel().getModelAssetId())) {
            accessor.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(morph.original));
        }
        var skin = accessor.getComponent(ref, PlayerSkinComponent.getComponentType());
        if (skin == null && morph.skin != null) {
            skin = morph.skin;
            accessor.putComponent(ref, PlayerSkinComponent.getComponentType(), skin);
        }
        if (skin != null) skin.setNetworkOutdated();
        morphs.remove(id, morph);
    }

    public void restoreWorld(Store<EntityStore> store) {
        for (var player : store.getExternalData().getWorld().getPlayerRefs()) {
            var ref = player.getReference(); var morph = morphs.get(player.getUuid());
            if (ref != null && ref.isValid() && ref.getStore() == store && morph != null) restore(ref, player.getUuid(), morph, store);
        }
        shots.entrySet().removeIf(e -> e.getValue().store == store);
        nextUiUpdate.remove(store);
    }

    /** Runs on the world thread before the engine serializes/removes a player holder. */
    public void restoreHolder(Holder<EntityStore> holder, UUID id, boolean forgetMorph) {
        Morph morph = morphs.get(id);
        var current = holder.getComponent(ModelComponent.getComponentType());
        if (morph != null && current != null && "Snowballs_Snowman".equals(current.getModel().getModelAssetId())) {
            holder.putComponent(ModelComponent.getComponentType(), new ModelComponent(morph.original));
            if (holder.getComponent(PersistentModel.getComponentType()) != null)
                holder.putComponent(PersistentModel.getComponentType(), new PersistentModel(morph.original.toReference()));
        }
        if (morph != null) {
            var skin = holder.getComponent(PlayerSkinComponent.getComponentType());
            if (skin == null && morph.skin != null) {
                skin = morph.skin;
                holder.putComponent(PlayerSkinComponent.getComponentType(), skin);
            }
            if (skin != null) skin.setNetworkOutdated();
        }
        if (forgetMorph) forgetPlayer(id);
    }

    /** World changes keep the remaining costume duration while saved player data keeps the original model. */
    public void resumeHolder(Holder<EntityStore> holder, UUID id, long now) {
        Morph morph = morphs.get(id);
        if (morph == null) return;
        if (now >= morph.until) { morphs.remove(id, morph); return; }
        var asset = ModelAsset.getAssetMap().getAsset("Snowballs_Snowman");
        if (asset != null) {
            var skin = holder.getComponent(PlayerSkinComponent.getComponentType());
            morphs.put(id, new Morph(morph.original, morph.until, skin != null ? skin : morph.skin));
            if (skin != null) holder.tryRemoveComponent(PlayerSkinComponent.getComponentType());
            holder.putComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createScaledModel(asset, SNOWMAN_SCALE)));
        }
    }

    public void forgetPlayer(UUID id) {
        morphs.remove(id);
        lastThrow.remove(id);
    }

    private static boolean airborne(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        var movement = accessor.getComponent(ref, MovementStatesComponent.getComponentType());
        if (movement == null) return false;
        var s = movement.getMovementStates();
        return !s.onGround && !s.flying && !s.swimming && !s.climbing && (s.jumping || s.falling || s.fallingFar);
    }

    private static boolean clearPath(Store<EntityStore> store, Vector3d from, Vector3d to) {
        var world = store.getExternalData().getWorld();
        double distance = from.distance(to);
        int steps = Math.max(1, (int)Math.ceil(distance * 5));
        for (int i=1;i<steps;i++) {
            Vector3d p = new Vector3d(from).lerp(to, (double)i/steps);
            int x = (int)Math.floor(p.x), y = (int)Math.floor(p.y), z = (int)Math.floor(p.z);
            var sectionRef = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            if (sectionRef == null || !sectionRef.isValid()) return false;
            var section = world.getChunkStore().getStore().getComponent(sectionRef,
                com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection.getComponentType());
            if (section == null) return false;
            var block = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(section.get(x, y, z));
            if (block != null && block.getId() != null && !block.getId().equals("Empty")
                && !block.getId().startsWith("Snowballs_")) return false;
        }
        return true;
    }

    private void remove(Ref<EntityStore> ref, Shot shot, CommandBuffer<EntityStore> cb) {
        if (shot.done) return;
        shot.done = true; shots.remove(ref);
        if (ref.isValid()) cb.removeEntity(ref, RemoveReason.REMOVE);
    }
    private static void burst(String particle, String sound, Vector3d at, ComponentAccessor<EntityStore> accessor) {
        ParticleUtil.spawnParticleEffect(particle, at, accessor);
        int index = SoundEvent.getAssetMap().getIndex(sound);
        if (index > 0) SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, at.x, at.y, at.z, 1f, 1f, accessor);
    }
    private static ThrowMath.Vec vec(Vector3dc v) { return new ThrowMath.Vec(v.x(),v.y(),v.z()); }
    private static Vector3d joml(ThrowMath.Vec v) { return new Vector3d(v.x(),v.y(),v.z()); }
    private record Morph(Model original, long until, PlayerSkinComponent skin) {}
    private static final class Shot {
        final Store<EntityStore> store;
        final UUID owner;
        final String ownerName;
        final Vector3d origin, previous;
        final long born;
        final boolean airborne, big;
        boolean done;
        Shot(Store<EntityStore> store, UUID owner, String name, Vector3d origin, long born, boolean airborne, boolean big) {
            this.store=store; this.owner=owner; ownerName=name; this.origin=new Vector3d(origin);
            previous=new Vector3d(origin); this.born=born; this.airborne=airborne; this.big=big;
        }
    }
}
