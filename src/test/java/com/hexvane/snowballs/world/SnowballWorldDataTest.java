package com.hexvane.snowballs.world;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnowballWorldDataTest {
    @TempDir Path directory;

    @Test void collectionIsOncePerPlayerAndSurvivesRestart() throws IOException {
        SnowballWorldData data = new SnowballWorldData();
        var spot = new SnowballWorldData.Cell(-27, 91, 320);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID identity = data.register(spot);
        assertTrue(data.collect(first, identity));
        assertFalse(data.collect(first, identity));
        assertFalse(data.hasCollected(second, identity));
        Path path = directory.resolve("world.properties");
        data.save(path);

        SnowballWorldData loaded = SnowballWorldData.load(path);
        assertEquals(identity, loaded.register(spot));
        assertFalse(loaded.collect(first, identity));
        assertTrue(loaded.collect(second, identity));
        assertEquals(1, loaded.found(first));
        assertEquals(1, loaded.found(second));
    }

    @Test void removalChangesTotalAndReplacementHasNewIdentity() {
        SnowballWorldData data = new SnowballWorldData();
        var spot = new SnowballWorldData.Cell(1, 2, 3);
        UUID player = UUID.randomUUID();
        UUID old = data.register(spot);
        data.collect(player, old);
        data.remove(spot);
        assertEquals(0, data.snowflakes.size());
        assertEquals(0, data.found(player));
        assertFalse(data.collect(player, old));
        UUID replacement = data.register(spot);
        assertNotEquals(old, replacement);
        assertTrue(data.collect(player, replacement));
        assertEquals(1, data.found(player));
    }

    @Test void temporaryBlockTimersAndPileRotationSurviveRestart() throws IOException {
        SnowballWorldData data = new SnowballWorldData();
        var pile = new SnowballWorldData.Cell(-12, 65, 87);
        var splat = new SnowballWorldData.Cell(-13, 64, 87);
        data.piles.put(pile, new SnowballWorldData.Pile(100_000, 3));
        data.splats.put(splat, new SnowballWorldData.Splat(8, 150_000));
        Path path = directory.resolve("world.properties");
        data.save(path);
        var loaded = SnowballWorldData.load(path);
        assertEquals(data.piles, loaded.piles);
        assertEquals(data.splats, loaded.splats);
        assertFalse(Files.exists(directory.resolve("world.properties.tmp")));
    }

    @Test void malformedSaveDoesNotSilentlyEraseProgress() throws IOException {
        Path path = directory.resolve("world.properties");
        Files.writeString(path, "flake.1,2,3=not-a-uuid\n");
        assertThrows(IOException.class, () -> SnowballWorldData.load(path));
        assertEquals("flake.1,2,3=not-a-uuid\n", Files.readString(path));
    }

    @Test void rewardRequiresSuccessfulLastCollectionAndSurvivesCourseChanges() throws IOException {
        SnowballWorldData data = new SnowballWorldData();
        UUID player = UUID.randomUUID();
        var firstSpot = new SnowballWorldData.Cell(1, 2, 3);
        var secondSpot = new SnowballWorldData.Cell(4, 5, 6);
        UUID first = data.register(firstSpot);
        UUID second = data.register(secondSpot);
        assertFalse(data.completedPlayers.contains(player));
        data.collect(player, first);
        assertFalse(data.completedPlayers.contains(player));
        data.collect(player, second);
        assertTrue(data.completedPlayers.contains(player));
        data.register(new SnowballWorldData.Cell(7, 8, 9));
        data.remove(firstSpot);
        Path path = directory.resolve("world.properties");
        data.save(path);
        assertTrue(SnowballWorldData.load(path).completedPlayers.contains(player));
    }

    @Test void removingAnUncollectedMarkerCannotEarnRewardEvenAfterRestart() throws IOException {
        SnowballWorldData data = new SnowballWorldData();
        UUID player = UUID.randomUUID();
        UUID first = data.register(new SnowballWorldData.Cell(1, 2, 3));
        var removedSpot = new SnowballWorldData.Cell(4, 5, 6);
        data.register(removedSpot);
        data.collect(player, first);
        data.remove(removedSpot);
        assertEquals(1, data.found(player));
        assertEquals(1, data.snowflakes.size());
        assertFalse(data.completedPlayers.contains(player));
        Path path = directory.resolve("world.properties");
        data.save(path);
        assertFalse(SnowballWorldData.load(path).completedPlayers.contains(player));
    }

    @Test void legacyCompletedCourseEarnsRewardButEmptyAndIncompleteCoursesDoNot() throws IOException {
        UUID completed = UUID.randomUUID();
        UUID incomplete = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Path path = directory.resolve("legacy.properties");
        Files.writeString(path, "flake.1,2,3=" + first + "\nflake.4,5,6=" + second
            + "\nfound." + completed + "=" + first + "," + second
            + "\nfound." + incomplete + "=" + first + "\n");
        SnowballWorldData loaded = SnowballWorldData.load(path);
        assertTrue(loaded.completedPlayers.contains(completed));
        assertFalse(loaded.completedPlayers.contains(incomplete));
        assertTrue(loaded.dirty);
        Path empty = directory.resolve("empty.properties");
        Files.writeString(empty, "found." + completed + "=\n");
        assertFalse(SnowballWorldData.load(empty).completedPlayers.contains(completed));
    }
}
