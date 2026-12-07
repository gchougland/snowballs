package com.hexvane.snowballs.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnowballsConfigFileTest {
    @Test
    void missingSettingsAreAddedWithoutChangingExistingOrUnknownOnes(@TempDir Path directory) throws Exception {
        Path config = directory.resolve("config.json");
        Files.writeString(config, "{ \"SnowballsPerPile\": 3, \"SomethingElse\": \"kept\" }");

        SnowballsConfigFile.appendMissingSettings(config);

        JsonObject json = JsonParser.parseString(Files.readString(config)).getAsJsonObject();
        assertEquals(3, json.get("SnowballsPerPile").getAsInt());
        assertEquals("kept", json.get("SomethingElse").getAsString());
        assertEquals(false, json.get("EnableArcPreview").getAsBoolean());
        assertEquals("File", json.get("Storage").getAsString());
        assertEquals("", json.get("PostgresPassword").getAsString());
        assertEquals("hexvane_snowballs_", json.get("TablePrefix").getAsString());
        assertTrue(json.get("RedisUrl").isJsonPrimitive());
    }

    @Test
    void aCompleteConfigIsLeftUntouched(@TempDir Path directory) throws Exception {
        Path config = directory.resolve("config.json");
        Files.writeString(config, "{\"SnowballsPerPile\":3}");
        SnowballsConfigFile.appendMissingSettings(config);
        String upgraded = Files.readString(config);

        SnowballsConfigFile.appendMissingSettings(config);

        assertEquals(upgraded, Files.readString(config));
    }
}
