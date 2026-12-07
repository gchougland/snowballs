package com.hexvane.snowballs.world;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The world store with progress kept elsewhere: memory holds only online players, files only the course. */
class SharedWorldProgressTest {
    @TempDir Path directory;
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final SnowballWorldData.Cell FIRST = new SnowballWorldData.Cell(1, 70, 1);
    private static final SnowballWorldData.Cell SECOND = new SnowballWorldData.Cell(2, 70, 2);

    @Test void switchingImportsFileProgressAndRewritesFilesWithoutIt() throws IOException {
        UUID player = UUID.randomUUID();
        SnowballWorldData data = new SnowballWorldData();
        UUID flake = data.register(FIRST);
        data.collect(player, flake); // the only flake, so the reward is earned too
        data.save(directory.resolve(WORLD + ".properties"));

        var store = new SnowballWorldStore(directory);
        var shared = new FakeShared();
        store.useShared(shared);
        assertEquals(Map.of(player, List.of(new SharedProgress.Found(WORLD, 1, 70, 1))), shared.imported);
        assertEquals(Map.of(player, Set.of(WORLD)), shared.importedCompletions);
        assertFalse(store.hasSantaHat(player)); // not online yet

        String file = Files.readString(directory.resolve(WORLD + ".properties"));
        assertTrue(file.contains("flake."));
        assertFalse(file.contains("found."));
        assertFalse(file.contains("completed."));
        store.close();
    }

    @Test void joiningLoadsProgressAndLeavingDropsIt() throws IOException {
        UUID player = UUID.randomUUID();
        var store = course();
        var shared = new FakeShared();
        store.useShared(shared);
        shared.stored.put(player, new SharedProgress.PlayerProgress(
            List.of(new SharedProgress.Found(WORLD, 1, 70, 1), new SharedProgress.Found(UUID.randomUUID(), 9, 9, 9)), Set.of(WORLD)));

        store.playerJoined(player);
        shared.finishLoads();
        SnowballWorldData data = store.data(WORLD);
        assertEquals(1, data.found(player)); // the find in a world this server lacks is ignored
        assertTrue(store.hasSantaHat(player));

        store.playerLeft(player);
        assertEquals(0, data.found(player));
        assertFalse(store.hasSantaHat(player));
        store.close();
    }

    @Test void hatEarnedInAWorldThisServerLacksStillShows() throws Exception {
        UUID player = UUID.randomUUID();
        UUID elsewhere = UUID.randomUUID();
        var store = course();
        var shared = new FakeShared();
        store.useShared(shared);
        shared.stored.put(player, new SharedProgress.PlayerProgress(List.of(new SharedProgress.Found(elsewhere, 5, 5, 5)), Set.of(elsewhere)));
        store.playerJoined(player);
        shared.finishLoads();
        assertTrue(store.hasSantaHat(player));
        assertEquals(0, store.data(WORLD).found(player));

        store.playerLeft(player);
        assertFalse(store.hasSantaHat(player));
        store.playerJoined(player);
        shared.finishLoads();
        store.resetSnowflakeProgressAsync(player).get();
        assertFalse(store.hasSantaHat(player));
        store.close();
    }

    @Test void progressThatLoadsAfterThePlayerLeftIsNotKept() throws IOException {
        UUID player = UUID.randomUUID();
        var store = course();
        var shared = new FakeShared();
        store.useShared(shared);
        shared.stored.put(player, new SharedProgress.PlayerProgress(List.of(new SharedProgress.Found(WORLD, 1, 70, 1)), Set.of()));
        store.playerJoined(player);
        store.playerLeft(player);
        shared.finishLoads();
        assertEquals(0, store.data(WORLD).found(player));

        store.playerJoined(player); // a later connection loads normally
        shared.finishLoads();
        assertEquals(1, store.data(WORLD).found(player));
        store.close();
    }

    @Test void findsAreRecordedByPositionWithTheCompletion() throws IOException {
        UUID player = UUID.randomUUID();
        var store = course();
        var shared = new FakeShared();
        store.useShared(shared);
        SnowballWorldData data = store.data(WORLD);
        synchronized (data) {
            assertTrue(data.collect(player, data.snowflakes.get(FIRST)));
            store.collected(WORLD, player, FIRST, false);
            assertTrue(data.collect(player, data.snowflakes.get(SECOND)));
            store.collected(WORLD, player, SECOND, data.completedPlayers.contains(player));
        }
        assertEquals(List.of("1,70,1 false", "2,70,2 true"), shared.recorded);
        store.close();
    }

    @Test void resetClearsSharedAndLoadedProgress() throws Exception {
        UUID player = UUID.randomUUID();
        var store = course();
        var shared = new FakeShared();
        store.useShared(shared);
        shared.stored.put(player, new SharedProgress.PlayerProgress(List.of(new SharedProgress.Found(WORLD, 1, 70, 1)), Set.of()));
        store.playerJoined(player);
        shared.finishLoads();
        assertEquals(1, store.resetSnowflakeProgressAsync(player).get());
        assertEquals(0, store.data(WORLD).found(player));
        assertEquals(List.of(player), shared.resets);
        store.close();
    }

    private SnowballWorldStore course() throws IOException {
        SnowballWorldData data = new SnowballWorldData();
        data.register(FIRST);
        data.register(SECOND);
        data.save(directory.resolve(WORLD + ".properties"));
        return new SnowballWorldStore(directory);
    }

    /** Loads finish only when the test says so, to control the order against joins and leaves. */
    private static final class FakeShared implements SharedProgress {
        final Map<UUID, PlayerProgress> stored = new HashMap<>();
        final List<Runnable> loads = new ArrayList<>();
        final List<String> recorded = new ArrayList<>();
        final List<UUID> resets = new ArrayList<>();
        Map<UUID, List<Found>> imported = Map.of();
        Map<UUID, Set<UUID>> importedCompletions = Map.of();

        @Override public void recordFound(UUID player, Found found, boolean completedWorld) {
            recorded.add(found.x() + "," + found.y() + "," + found.z() + " " + completedWorld);
        }
        @Override public CompletableFuture<PlayerProgress> load(UUID player) {
            var result = new CompletableFuture<PlayerProgress>();
            loads.add(() -> result.complete(stored.getOrDefault(player, new PlayerProgress(List.of(), Set.of()))));
            return result;
        }
        void finishLoads() { var pending = List.copyOf(loads); loads.clear(); pending.forEach(Runnable::run); }
        @Override public CompletableFuture<Integer> reset(UUID player) {
            resets.add(player);
            var removed = stored.remove(player);
            return CompletableFuture.completedFuture(removed == null ? 0 : removed.found().size());
        }
        @Override public void importProgress(Map<UUID, List<Found>> found, Map<UUID, Set<UUID>> completedWorlds) {
            imported = found;
            importedCompletions = completedWorlds;
        }
    }
}
