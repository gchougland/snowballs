package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.SnowballAssets;
import com.hexvane.snowballs.throwing.ThrowMath.Vec;
import com.hexvane.snowballs.util.Players;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.collision.CollisionModule;
import com.hypixel.hytale.server.core.modules.collision.CollisionResult;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Read-only prediction; no projectiles, damage, block interactions, or other-player particles. */
final class SnowballTrajectoryPreview {
    // The guide stops after 42 markers 1.5 blocks apart (about 66 blocks of path), so players beyond
    // this reach can never be hit. Leaving them out keeps each swept step cheap on a full server.
    private static final double PLAYER_REACH_SQUARED = 72 * 72;
    // Markers closer than this to the thrower would sit in their hand or crosshair.
    private static final double MIN_MARKER_DISTANCE_SQUARED = 2 * 2;

    private SnowballTrajectoryPreview() {}

    static void show(Ref<EntityStore> shooter, Vector3d origin, Vector3d velocity, ProjectileConfig config,
                     CommandBuffer<EntityStore> cb) {
        var physics = config.getPhysicsConfig().toPacket();
        Box bounds = config.getModel().getBoundingBox();
        if (bounds == null || physics.terminalVelocityAir <= 0) return;
        var world = cb.getExternalData().getWorld();
        double tickSeconds = cb.getResource(TimeResource.getResourceType()).getTimeDilationModifier()
            / (double) Math.max(1, world.getTps());
        if (tickSeconds <= 0) return;
        List<Ref<EntityStore>> nearby = new ArrayList<>();
        Players.forEachIn(cb.getStore(), (player, ref) -> {
            if (ref.equals(shooter)) return;
            var transform = cb.getComponent(ref, TransformComponent.getComponentType());
            if (transform != null && transform.getPosition().distanceSquared(origin) <= PLAYER_REACH_SQUARED) nearby.add(ref);
        });
        var collision = new CollisionResult(false, true);
        collision.setCollisionEntities(nearby);
        var path = TrajectoryMath.trace(Vec.of(origin), Vec.of(velocity), physics.gravity, physics.terminalVelocityAir,
            new Vec(bounds.width(), bounds.height(), bounds.depth()), tickSeconds, (from, to) -> {
                var start = from.toJoml();
                var move = to.sub(from).toJoml();
                // Native swept block hitboxes include slabs, stairs, and the snowball's own radius.
                // Always sweep: the general helper's short-move path labels new contacts as overlaps.
                collision.reset();
                if (move.lengthSquared() > 1e-12) {
                    CollisionModule.findBlockCollisionsIterative(world, bounds, start, move, false, collision);
                    CollisionModule.findCharacterCollisions(bounds, start, move, collision, cb);
                    collision.process();
                }
                double fraction = Double.POSITIVE_INFINITY;
                for (int i = 0; i < collision.getBlockCollisionCount(); i++) {
                    var hit = collision.getBlockCollision(i);
                    if (!hit.overlapping && hit.collisionStart >= 0) fraction = Math.min(fraction, hit.collisionStart);
                }
                for (int i = 0; i < collision.getCharacterCollisionCount(); i++) {
                    var hit = collision.getCharacterCollision(i);
                    if (hit.collisionStart >= 0) fraction = Math.min(fraction, hit.collisionStart);
                }
                return fraction <= 1 ? from.add(to.sub(from).scale(fraction)) : null;
            });
        List<Ref<EntityStore>> viewer = List.of(shooter);
        for (int i = 0; i < path.points().size(); i++) {
            var point = path.points().get(i).toJoml();
            if (point.distanceSquared(origin) < MIN_MARKER_DISTANCE_SQUARED) continue;
            boolean endpoint = path.impact() && i == path.points().size() - 1;
            ParticleUtil.spawnParticleEffect(
                endpoint ? SnowballAssets.AIM_TARGET_PARTICLES : SnowballAssets.AIM_POINT_PARTICLES, point, viewer, cb);
        }
    }
}
