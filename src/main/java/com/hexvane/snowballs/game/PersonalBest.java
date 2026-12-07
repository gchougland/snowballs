package com.hexvane.snowballs.game;

import java.util.UUID;

/** A player's best combo and best round score. */
public record PersonalBest(UUID uuid, String name, int highestCombo, int highestScore) {
    public static final String DEFAULT_NAME = "Snowballer";

    public PersonalBest {
        name = displayName(name);
        highestCombo = Math.max(0, highestCombo);
        highestScore = Math.max(0, highestScore);
    }

    public static PersonalBest empty(UUID uuid, String name) {
        return new PersonalBest(uuid, name, 0, 0);
    }

    public static String displayName(String name) {
        return name == null || name.isBlank() ? DEFAULT_NAME : name;
    }

    /** Only players with a record are saved or ranked. */
    public boolean hasRecord() {
        return highestCombo > 0 || highestScore > 0;
    }

    /** The better of both records, keeping this one's name. */
    public PersonalBest merge(PersonalBest other) {
        return new PersonalBest(uuid, name, Math.max(highestCombo, other.highestCombo),
            Math.max(highestScore, other.highestScore));
    }

    public PersonalBest withName(String newName) {
        return new PersonalBest(uuid, newName, highestCombo, highestScore);
    }

    public PersonalBest withCombo(int combo) {
        return new PersonalBest(uuid, name, combo, highestScore);
    }

    public PersonalBest withScore(int score) {
        return new PersonalBest(uuid, name, highestCombo, score);
    }
}
