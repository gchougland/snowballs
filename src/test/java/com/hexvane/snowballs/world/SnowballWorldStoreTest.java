package com.hexvane.snowballs.world;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnowballWorldStoreTest {
    @TempDir Path directory;

    @Test void resetIncludesUnloadedWorldsAndPreservesOtherPlayersAndPlacedMarkers() throws IOException {
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID firstWorld = UUID.randomUUID();
        UUID secondWorld = UUID.randomUUID();
        for (UUID world : Set.of(firstWorld, secondWorld)) {
            SnowballWorldData data = new SnowballWorldData();
            UUID flake = data.register(new SnowballWorldData.Cell(10, 70, 20));
            data.collect(player, flake);
            data.collect(other, flake);
            data.save(directory.resolve(world + ".properties"));
        }

        // The service has not requested either game world: startup discovers their saved data.
        SnowballWorldStore store = new SnowballWorldStore(directory);
        assertTrue(store.hasSantaHat(player));
        assertTrue(store.hasSantaHat(other));
        assertEquals(2, store.resetSnowflakeProgress(player));
        assertFalse(store.hasSantaHat(player));
        assertTrue(store.hasSantaHat(other));

        SnowballWorldStore restarted = new SnowballWorldStore(directory);
        assertFalse(restarted.hasSantaHat(player));
        assertTrue(restarted.hasSantaHat(other));
        for (UUID world : Set.of(firstWorld, secondWorld)) {
            SnowballWorldData data = restarted.data(world);
            assertEquals(1, data.snowflakes.size());
            assertEquals(0, data.found(player));
            assertEquals(1, data.found(other));
            assertTrue(data.collect(player, data.snowflakes.values().iterator().next()));
        }
        assertTrue(restarted.hasSantaHat(player));
    }

    @Test void resetRevokesRewardEvenWhenAllFormerMarkersWereRemoved() throws IOException {
        UUID world = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        SnowballWorldData data = new SnowballWorldData();
        var cell = new SnowballWorldData.Cell(0, 70, 0);
        data.collect(player, data.register(cell));
        data.remove(cell);
        data.save(directory.resolve(world + ".properties"));
        SnowballWorldStore store = new SnowballWorldStore(directory);
        assertTrue(store.hasSantaHat(player));
        assertEquals(0, store.resetSnowflakeProgress(player));
        assertFalse(new SnowballWorldStore(directory).hasSantaHat(player));
    }

    @Test void legacyMigrationIsPersistedForUnloadedWorlds() throws IOException {
        UUID world = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID flake = UUID.randomUUID();
        Path path = directory.resolve(world + ".properties");
        Files.writeString(path, "flake.1,2,3=" + flake + "\nfound." + player + "=" + flake + "\n");
        SnowballWorldStore store = new SnowballWorldStore(directory);
        assertTrue(store.hasSantaHat(player));
        assertTrue(Files.readString(path).contains("format=2"));
        assertTrue(new SnowballWorldStore(directory).hasSantaHat(player));
    }

    @Test void failedResetPreservesProgressAndRewardSoRetryMustPersist(@TempDir Path directory) throws IOException {
        UUID world = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        SnowballWorldStore store = new SnowballWorldStore(directory);
        SnowballWorldData data = store.data(world);
        UUID first = data.register(new SnowballWorldData.Cell(0, 70, 0));
        data.collect(player, first);
        data.collect(other, first);
        store.save(world, data);
        // Unrelated, unsaved edits must stay dirty even when the reset write fails.
        UUID second = data.register(new SnowballWorldData.Cell(1, 70, 0));
        data.collect(other, second);
        Path blockedTemporary = directory.resolve(world + ".properties.tmp");
        Files.createDirectory(blockedTemporary);

        assertThrows(IOException.class, () -> store.resetSnowflakeProgress(player));
        assertEquals(1, data.found(player));
        assertTrue(store.hasSantaHat(player));
        assertEquals(2, data.found(other));
        assertTrue(data.dirty);
        assertTrue(new SnowballWorldStore(directory).hasSantaHat(player));
        // A repeated attempt must fail again instead of silently skipping the unsaved reset.
        assertThrows(IOException.class, () -> store.resetSnowflakeProgress(player));

        Files.delete(blockedTemporary);
        assertEquals(1, store.resetSnowflakeProgress(player));
        assertFalse(data.dirty);
        SnowballWorldStore restarted = new SnowballWorldStore(directory);
        assertFalse(restarted.hasSantaHat(player));
        assertEquals(0, restarted.data(world).found(player));
        assertEquals(2, restarted.data(world).found(other));
        assertEquals(2, restarted.data(world).snowflakes.size());
    }
}
