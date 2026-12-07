package com.hexvane.snowballs;

/** IDs of the assets in this mod's asset pack that the code refers to by name. */
public final class SnowballAssets {
    private SnowballAssets() {}

    /** Every block, item and effect this mod adds starts with this. */
    public static final String PREFIX = "Snowballs_";

    public static final String EMPTY_BLOCK = "Empty";
    public static final String SNOWBALL = "Snowballs_Snowball";
    public static final String BIG_SNOWBALL = "Snowballs_Big_Snowball";
    public static final String PILE = "Snowballs_Pile";
    public static final String SECRET_SNOWFLAKE = "Snowballs_Secret_Snowflake";
    public static final String PACKED_SNOWBALL = "Snowballs_Packed_Snowball";
    public static final int MAX_SPLAT_STAGE = 8;

    public static final String PROJECTILE_CONFIG = "Snowballs_Projectile_Config";
    public static final String BIG_PROJECTILE_CONFIG = "Snowballs_Big_Projectile_Config";
    public static final String SNOWMAN_MODEL = "Snowballs_Snowman";

    public static final String SPLAT_PARTICLES = "Snowballs_Splat";
    public static final String SECRET_PARTICLES = "Snowballs_Secret";
    public static final String SECRET_COLLECT_PARTICLES = "Snowballs_Secret_Collect";
    public static final String AIM_POINT_PARTICLES = "Snowballs_Aim_Point";
    public static final String AIM_TARGET_PARTICLES = "Snowballs_Aim_Target";
    public static final String PILE_PICKUP_PARTICLES = "Snowballs_Impact";
    public static final String COLLECT_SOUND = "Snowballs_Collect";

    public static final String HUD_UI = "Snowballs/PlayHud.ui";
    public static final String RIVAL_ROW_UI = "Snowballs/RivalRow.ui";
    public static final String LEADERBOARD_UI = "Snowballs/Leaderboard.ui";
    public static final String LEADERBOARD_ROW_UI = "Snowballs/LeaderboardRow.ui";

    /** The block a mound of snow becomes at each stage; the last stage is a packed snowball players can carry. */
    public static String splat(int stage) {
        return stage >= MAX_SPLAT_STAGE ? PACKED_SNOWBALL : "Snowballs_Splat_" + stage;
    }

    public static String snowballItem(boolean big) {
        return big ? BIG_SNOWBALL : SNOWBALL;
    }

    public static String projectileConfig(boolean big) {
        return big ? BIG_PROJECTILE_CONFIG : PROJECTILE_CONFIG;
    }

    /** Particle and sound played together where a snowball bursts. */
    public enum Burst {
        IMPACT("Snowballs_Impact", "Snowballs_Impact"),
        BIG_IMPACT("Snowballs_Big_Impact", "Snowballs_Big_Impact"),
        HEADSHOT("Snowballs_Headshot", "Snowballs_Headshot"),
        CLASH("Snowballs_Clash", "Snowballs_Impact");

        public final String particles;
        public final String sound;

        Burst(String particles, String sound) {
            this.particles = particles;
            this.sound = sound;
        }
    }
}
