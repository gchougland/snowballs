package com.hexvane.snowballs.config;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.validation.Validators;

/** Server-wide settings loaded from the plugin data directory's config.json at startup. */
public final class SnowballsConfig {
    public static final BuilderCodec<SnowballsConfig> CODEC = BuilderCodec.builder(SnowballsConfig.class, SnowballsConfig::new)
        .append(new KeyedCodec<>("EnableArcPreview", Codec.BOOLEAN),
            (config, value) -> config.enableArcPreview = value, config -> config.enableArcPreview)
        .documentation("Show aiming arc particles while charging small or big snowballs. Does not affect thrown snowball trails. Restart required.")
        .add()
        .append(new KeyedCodec<>("SnowballsPerPile", Codec.INTEGER),
            (config, value) -> config.snowballsPerPile = value, config -> config.snowballsPerPile)
        .addValidator(Validators.range(1, 100))
        .documentation("Snowballs awarded when a pile is used, from 1 to 100. Default 8. Restart required.")
        .add()
        .append(new KeyedCodec<>("Storage", Codec.STRING),
            (config, value) -> config.storage = value, config -> config.storage)
        .documentation("Where the leaderboard and snowflake progress are kept: File (this server only) or Postgres (shared by every server using the same database). Restart required.")
        .add()
        .append(new KeyedCodec<>("PostgresUrl", Codec.STRING),
            (config, value) -> config.postgresUrl = value, config -> config.postgresUrl)
        .documentation("JDBC URL of the shared database when Storage is Postgres, for example jdbc:postgresql://localhost:5432/hytale.")
        .add()
        .append(new KeyedCodec<>("PostgresUser", Codec.STRING),
            (config, value) -> config.postgresUser = value, config -> config.postgresUser)
        .documentation("Database user when Storage is Postgres.")
        .add()
        .append(new KeyedCodec<>("PostgresPassword", Codec.STRING),
            (config, value) -> config.postgresPassword = value, config -> config.postgresPassword)
        .documentation("Database password when Storage is Postgres. The SNOWBALLS_POSTGRES_PASSWORD environment variable overrides it.")
        .add()
        .append(new KeyedCodec<>("TablePrefix", Codec.STRING),
            (config, value) -> config.tablePrefix = value, config -> config.tablePrefix)
        .documentation("Prefix for this mod's database tables and Redis keys: lowercase letters, digits and underscores. Default hexvane_snowballs_.")
        .add()
        .append(new KeyedCodec<>("RedisUrl", Codec.STRING),
            (config, value) -> config.redisUrl = value, config -> config.redisUrl)
        .documentation("Optional Redis cache for the shared leaderboard, for example redis://:password@localhost:6379/0. Leave empty to read it from Postgres.")
        .add()
        .build();

    private boolean enableArcPreview = false;
    private int snowballsPerPile = 8;
    private String storage = "File";
    private String postgresUrl = "jdbc:postgresql://localhost:5432/hytale";
    private String postgresUser = "";
    private String postgresPassword = "";
    private String tablePrefix = "hexvane_snowballs_";
    private String redisUrl = "";

    public boolean isArcPreviewEnabled() {
        return enableArcPreview;
    }

    public int getSnowballsPerPile() {
        return snowballsPerPile;
    }

    /** True for Postgres storage; throws for anything that is neither File nor Postgres. */
    public boolean usesPostgres() {
        String value = storage == null ? "" : storage.trim();
        if (value.equalsIgnoreCase("Postgres")) return true;
        if (value.equalsIgnoreCase("File")) return false;
        throw new IllegalArgumentException("Storage must be File or Postgres, not \"" + storage + "\"");
    }

    public String getPostgresUrl() {
        return postgresUrl;
    }

    public String getPostgresUser() {
        return postgresUser;
    }

    public String getPostgresPassword() {
        String override = System.getenv("SNOWBALLS_POSTGRES_PASSWORD");
        return override != null && !override.isEmpty() ? override : postgresPassword;
    }
    public String getTablePrefix() {
        return tablePrefix;
    }

    public String getRedisUrl() {
        return redisUrl == null ? "" : redisUrl.trim();
    }
}
