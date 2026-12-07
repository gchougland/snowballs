package com.hexvane.snowballs.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.snowballs.util.AtomicFiles;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.util.BsonUtil;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Adds settings introduced in newer versions to an existing config, keeping its values and unknown keys. */
public final class SnowballsConfigFile {
    private SnowballsConfigFile() {}

    public static void appendMissingSettings(Path path) throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject defaults = BsonUtil.translateBsonToJson(SnowballsConfig.CODEC.encode(new SnowballsConfig(), new ExtraInfo()).asDocument())
            .getAsJsonObject();
        boolean changed = false;
        for (var entry : defaults.entrySet()) {
            if (json.has(entry.getKey())) continue;
            json.add(entry.getKey(), entry.getValue());
            changed = true;
        }
        if (changed) AtomicFiles.write(path, new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n");
    }
}
