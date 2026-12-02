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
        .build();

    private boolean enableArcPreview = false;
    private int snowballsPerPile = 8;

    public boolean isArcPreviewEnabled() { return enableArcPreview; }
    public int getSnowballsPerPile() { return snowballsPerPile; }
}
