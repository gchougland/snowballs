package com.hexvane.snowballs.game;

/** Bonuses are awarded for each qualifying hit before the round multiplier. */
public enum TrickShot {
    LONG_SHOT("Long Shot", 75),
    SKYBALL("Skyball", 100),
    AIR_SHOT("Air Shot", 50),
    AIRBORNE_TARGET("Airborne Target", 75),
    DOUBLE_HIT("Double Hit", 150),
    RETURN_FIRE("Return Fire", 100),
    BULLSEYE("Bullseye", 125);

    private final String label;
    private final int bonus;

    TrickShot(String label, int bonus) { this.label = label; this.bonus = bonus; }
    public String label() { return label; }
    public int bonus() { return bonus; }
}
