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
}
