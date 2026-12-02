package com.hexvane.snowballs.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Makes new settings visible in existing configs while retaining their values and unknown keys. */
public final class SnowballsConfigFile {
    private SnowballsConfigFile() {}

    public static void appendMissingSettings(Path path, SnowballsConfig defaults) throws IOException {
        var json = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        boolean changed = false;
        if (!json.has("EnableArcPreview")) {
            json.addProperty("EnableArcPreview", defaults.isArcPreviewEnabled());
            changed = true;
        }
        if (!json.has("SnowballsPerPile")) {
            json.addProperty("SnowballsPerPile", defaults.getSnowballsPerPile());
            changed = true;
        }
        if (!changed) return;
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n", StandardCharsets.UTF_8);
        try { Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING); }
    }
}
