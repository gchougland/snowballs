package com.hexvane.snowballs.game;

/** Bonuses are awarded for each qualifying hit before the round multiplier. */
public enum TrickShot {
    LONG_SHOT("longShot", 75),
    SKYBALL("skyball", 100),
    AIR_SHOT("airShot", 50),
    AIRBORNE_TARGET("airborneTarget", 75),
    DOUBLE_HIT("doubleHit", 150),
    RETURN_FIRE("returnFire", 100),
    BULLSEYE("bullseye", 125);

    private final String translationKey;
    private final int bonus;

    TrickShot(String key, int bonus) {
        this.translationKey = "snowballs.tricks." + key;
        this.bonus = bonus;
    }

    /** The trick's name in Server/Languages/.../snowballs.lang. */
    public String translationKey() {
        return translationKey;
    }

    public int bonus() {
        return bonus;
    }
}
