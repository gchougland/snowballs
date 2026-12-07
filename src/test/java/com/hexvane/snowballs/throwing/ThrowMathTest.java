package com.hexvane.snowballs.throwing;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.hexvane.snowballs.throwing.ThrowMath.*;

class ThrowMathTest {
    private static final Vec LOOK = new Vec(0,0,-1), STILL = new Vec(0,0,0);
    @Test void chargeAddsSpeedAndAnArc() {
        var click = launch(LOOK, STILL, 0, false,false,false,false);
        var power = launch(LOOK, STILL, 1, false,false,false,false);
        assertTrue(click.velocity().y() > 0);
        assertTrue(power.velocity().y() > click.velocity().y());
        assertTrue(power.velocity().length() > click.velocity().length());
    }
    @Test void inputPrioritiesAndMomentum() {
        assertEquals(Style.UNDERHAND, launch(LOOK,STILL,1,true,true,true,false).style());
        assertEquals(Style.SLAM, launch(new Vec(0,-1,0),STILL,1,true,true,true,false).style());
        var jump = launch(LOOK,new Vec(4,5,0),0,false,false,true,false).velocity();
        assertTrue(jump.x()>0); assertTrue(jump.y()>7);
        assertTrue(launch(LOOK,new Vec(100000,0,0),0,false,false,false,false).velocity().x()<8);
    }
    @Test void crossingSnowballsCollideWithoutFalseSweptBoxPositives() {
        assertTrue(collide(new Vec(-2,0,0),new Vec(2,0,0),new Vec(2,0,0),new Vec(-2,0,0),0.2));
        assertFalse(collide(new Vec(-2,0,0),new Vec(2,0,0),new Vec(-1,0,0),new Vec(3,0,0),0.2));
        assertFalse(collide(new Vec(-2,0,0),new Vec(2,0,0),new Vec(2,1,0),new Vec(-2,1,0),0.2));
    }

    @Test void sweepAndPruneFindsExactlyTheAllPairsCollisions() {
        var random = new java.util.Random(7);
        for (int round = 0; round < 200; round++) {
            int n = 2 + random.nextInt(60);
            var starts = new java.util.ArrayList<Vec>(); var ends = new java.util.ArrayList<Vec>();
            double[] radii = new double[n];
            // A small arena and tick-sized moves give many near misses in every axis.
            for (int i = 0; i < n; i++) {
                Vec start = new Vec(random.nextDouble() * 12, random.nextDouble() * 4, random.nextDouble() * 12);
                starts.add(start);
                ends.add(start.add(new Vec(random.nextGaussian(), random.nextGaussian() * 0.5, random.nextGaussian())));
                radii[i] = random.nextBoolean() ? 0.14 : 0.45;
            }
            var expected = new java.util.TreeSet<String>();
            for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++)
                if (collide(starts.get(i), ends.get(i), starts.get(j), ends.get(j), radii[i] + radii[j])) expected.add(i + ":" + j);
            var found = new java.util.TreeSet<String>();
            for (int[] pair : collidingPairs(starts, ends, radii)) assertTrue(found.add(pair[0] + ":" + pair[1]), "duplicate pair");
            assertEquals(expected, found, "round " + round);
        }
    }
}
