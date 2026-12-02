package com.hexvane.snowballs.game;

/** Facts measured by the projectile simulation at impact, in blocks and milliseconds. */
public record ShotFacts(double distance, long airtimeMillis, boolean shooterAirborne,
                        boolean targetAirborne, boolean headshot, int targetsHitByProjectile) {
    public static final ShotFacts NORMAL = new ShotFacts(0, 0, false, false, false, 1);
}
