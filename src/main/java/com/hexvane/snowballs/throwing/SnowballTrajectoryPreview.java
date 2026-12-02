package com.hexvane.snowballs.throwing;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.collision.CollisionModule;
import com.hypixel.hytale.server.core.modules.collision.CollisionResult;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import org.joml.Vector3d;
import static com.hexvane.snowballs.throwing.ThrowMath.Vec;

/** Read-only prediction; no projectiles, damage, block interactions, or other-player particles. */
final class SnowballTrajectoryPreview {
    private SnowballTrajectoryPreview() {}

    static void show(Ref<EntityStore> shooter, Vector3d origin, Vector3d velocity, ProjectileConfig config,
                     CommandBuffer<EntityStore> cb) {
        var physics = config.getPhysicsConfig().toPacket();
        Box bounds = config.getModel().getBoundingBox();
        if (bounds == null || physics.terminalVelocityAir <= 0) return;
        var world = cb.getExternalData().getWorld();
        double tickSeconds = cb.getResource(TimeResource.getResourceType()).getTimeDilationModifier()
            / (double)Math.max(1, world.getTps());
        if (tickSeconds <= 0) return;
        var collision = new CollisionResult(false, true);
        collision.setCollisionEntities(cb.getExternalData().getWorld().getPlayerRefs().stream()
            .map(player -> player.getReference())
            .filter(ref -> ref != null && ref.isValid() && ref.getStore() == cb.getStore() && !ref.equals(shooter)).toList());
        var path = TrajectoryMath.trace(vec(origin), vec(velocity), physics.gravity, physics.terminalVelocityAir,
            new Vec(bounds.width(), bounds.height(), bounds.depth()),
            tickSeconds, (from, to) -> {
                var start = joml(from);
                var move = joml(to.sub(from));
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
            var point = joml(path.points().get(i));
            // Keep near-camera markers out of the player's hand/crosshair, even beside a wall.
            if (point.distanceSquared(origin) < 4) continue;
            boolean endpoint = path.impact() && i == path.points().size() - 1;
            ParticleUtil.spawnParticleEffect(endpoint ? "Snowballs_Aim_Target" : "Snowballs_Aim_Point",
                point, viewer, cb);
        }
    }

    private static Vec vec(Vector3d v) { return new Vec(v.x, v.y, v.z); }
    private static Vector3d joml(Vec v) { return new Vector3d(v.x(), v.y(), v.z()); }
}
