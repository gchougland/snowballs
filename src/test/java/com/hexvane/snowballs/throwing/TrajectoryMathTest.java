package com.hexvane.snowballs.throwing;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.hexvane.snowballs.throwing.ThrowMath.*;

class TrajectoryMathTest {
    private static final Vec ORIGIN = new Vec(0, 2, 0), CUBE = new Vec(.28, .28, .28);

    @Test void noDragMatchesNativeVelocityFirstIntegration() {
        var state = new TrajectoryMath.State(ORIGIN, new Vec(12, 9, 0));
        for (int i = 0; i < 20; i++) state = TrajectoryMath.step(state, .05, 18, Double.POSITIVE_INFINITY, CUBE);
        assertEquals(12, state.position().x(), 1e-8);
        // Native discrete gravity advances with each NEW velocity: sum(9 - .9*n), n=1..20.
        assertEquals(1.55, state.position().y(), 1e-8);
        assertEquals(-9, state.velocity().y(), 1e-8);
    }

    @Test void nativeAirDragReducesRangeAndConvergesToTerminalSpeed() {
        var state = new TrajectoryMath.State(ORIGIN, new Vec(25, 0, 0));
        for (int i = 0; i < 20; i++) state = TrajectoryMath.step(state, .05, 18, 50, CUBE);
        assertTrue(state.position().x() < 25);
        for (int i = 0; i < 2000; i++) state = TrajectoryMath.step(state, .05, 18, 50, CUBE);
        assertEquals(-50, state.velocity().y(), .01);
    }

    @Test void guideEndsAtFirstContactAndNeverDrawsBeyondIt() {
        var path = TrajectoryMath.trace(ORIGIN, new Vec(20, 5, 0), 18, 50, CUBE, 1.0 / 30,
            (from, to) -> to.x() >= 5 ? from.add(to.sub(from).scale((5 - from.x()) / (to.x() - from.x()))) : null);
        assertTrue(path.impact());
        assertEquals(5, path.points().getLast().x(), 1e-8);
        assertTrue(path.points().stream().allMatch(p -> p.x() <= 5));
    }

    @Test void guideUsesChargeAndMovementAndRemainsBoundedWithoutContact() {
        var click = launch(new Vec(0, 0, -1), new Vec(0, 0, 0), 0, false, false, false, false);
        var power = launch(new Vec(0, 0, -1), new Vec(4, 5, 0), 1, false, false, true, false);
        var normal = TrajectoryMath.trace(ORIGIN, click.velocity(), 18, 50, CUBE, 1.0 / 30, (a,b) -> null);
        var charged = TrajectoryMath.trace(ORIGIN, power.velocity(), 18, 50, CUBE, 1.0 / 30, (a,b) -> null);
        assertFalse(charged.impact());
        assertTrue(charged.points().size() <= 42);
        assertTrue(charged.points().stream().mapToDouble(Vec::y).max().orElseThrow()
            > normal.points().stream().mapToDouble(Vec::y).max().orElseThrow());
        assertTrue(charged.points().getLast().x() > 0);
    }
}
