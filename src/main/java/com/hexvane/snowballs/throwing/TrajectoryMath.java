package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.throwing.ThrowMath.Vec;
import java.util.ArrayList;
import java.util.List;

/** Airborne prediction with the native Standard physics gravity and projected-box quadratic drag. */
public final class TrajectoryMath {
    private static final double MARKER_SPACING = 1.5;
    private static final int MAX_MARKERS = 42;
    private static final double FIRST_MARKER_DISTANCE = 2.25;
    private static final double MAX_SECONDS = 6;
    private static final int MAX_STEPS = 1200;

    private TrajectoryMath() {}

    public record State(Vec position, Vec velocity) {}

    public record Path(List<Vec> points, boolean impact) {}

    @FunctionalInterface
    public interface Collision {
        /** First contact along this segment, or null when unobstructed. */
        Vec contact(Vec from, Vec to);
    }

    private static Vec acceleration(Vec velocity, double gravity, double terminalSpeed, Vec size) {
        // PhysicsMath.computeDragCoefficient uses width*depth as the reference area.
        // ForceProviderEntity uses the box's projected area in the current direction.
        double projectedSpeed = Math.abs(velocity.x()) * size.y() / size.x()
            + Math.abs(velocity.y()) + Math.abs(velocity.z()) * size.y() / size.z();
        double drag = gravity / (terminalSpeed * terminalSpeed) * projectedSpeed;
        return velocity.scale(-drag).add(new Vec(0, -gravity, 0));
    }

    public static State step(State state, double dt, double gravity, double terminalSpeed, Vec size) {
        // StandardPhysicsProvider uses symplectic Euler, advancing velocity before position.
        Vec velocity = state.velocity().add(acceleration(state.velocity(), gravity, terminalSpeed, size).scale(dt));
        return new State(state.position().add(velocity.scale(dt)), velocity);
    }

    /** Bounded six-second guide: sparse dashes, ending at the first swept contact. */
    public static Path trace(Vec origin, Vec velocity, double gravity, double terminalSpeed, Vec size,
                             double tickSeconds, Collision collision) {
        var points = new ArrayList<Vec>();
        State state = new State(origin, velocity);
        double untilPoint = FIRST_MARKER_DISTANCE;
        int maxSteps = Math.min(MAX_STEPS, (int) Math.ceil(MAX_SECONDS / tickSeconds));
        for (int step = 0; step < maxSteps && points.size() < MAX_MARKERS; step++) {
            // The new native provider initializes gravity/drag at the END of its first tick.
            State next = step == 0 ? new State(origin.add(velocity.scale(tickSeconds)), velocity)
                : step(state, tickSeconds, gravity, terminalSpeed, size);
            Vec contact = collision.contact(state.position(), next.position());
            Vec end = contact == null ? next.position() : contact;
            Vec movement = end.sub(state.position());
            double length = movement.length();
            double offset = untilPoint;
            while (offset <= length && points.size() < MAX_MARKERS) {
                points.add(state.position().add(movement.scale(offset / length)));
                offset += MARKER_SPACING;
            }
            untilPoint = offset - length;
            if (contact != null) {
                if (points.isEmpty() || points.getLast().sub(contact).length() > 0.05) points.add(contact);
                return new Path(List.copyOf(points), true);
            }
            state = next;
        }
        return new Path(List.copyOf(points), false);
    }
}
