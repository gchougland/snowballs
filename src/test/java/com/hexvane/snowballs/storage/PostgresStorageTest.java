package com.hexvane.snowballs.storage;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.snowballs.game.LeaderboardStore;
import com.hexvane.snowballs.game.PersonalBest;
import com.hexvane.snowballs.game.ShotFacts;
import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.world.SharedProgress;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Two storage instances on one database stand in for two servers of a network. */
class PostgresStorageTest {
    private static EmbeddedPostgres postgres;
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final ShotFacts PLAIN = ShotFacts.NORMAL;
    private final List<PostgresStorage> opened = new ArrayList<>();
    private String prefix;

    @BeforeAll static void startDatabase() throws IOException { postgres = EmbeddedPostgres.start(); }
    @AfterAll static void stopDatabase() throws IOException { postgres.close(); }

    @BeforeEach void freshTables() { prefix = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_"; }
    @AfterEach void closeServers() { opened.forEach(PostgresStorage::close); }

    private PostgresStorage server() throws IOException { return server(LeaderboardCache.NONE); }

    private PostgresStorage server(LeaderboardCache cache) throws IOException {
        var storage = PostgresStorage.connect(new PostgresStorage.Settings(postgres.getJdbcUrl("postgres", "postgres"), null, null, prefix), cache);
        opened.add(storage);
        return storage;
    }

    private static PersonalBest best(UUID id, String name, int combo, int score) {
        return new PersonalBest(id, name, combo, score);
    }

    @Test void serversStartingTogetherShareOneSchema() throws Exception {
        var starts = List.of(CompletableFuture.supplyAsync(this::quietServer), CompletableFuture.supplyAsync(this::quietServer),
            CompletableFuture.supplyAsync(this::quietServer));
        for (var start : starts) assertNotNull(start.get());
        assertEquals(0, server().board().epoch());
    }

    private PostgresStorage quietServer() {
        try { return server(); } catch (IOException failure) { throw new RuntimeException(failure); }
    }

    @Test void recordsMergeByBestValueAcrossServers() throws Exception {
        var one = server();
        var two = server();
        one.save(List.of(), List.of(best(A, "Ava", 5, 900)), 0);
        two.save(List.of(), List.of(best(A, "Ava", 3, 1200)), 0); // a lower combo never lowers the stored one
        two.save(List.of(), List.of(best(B, "Bo", 2, 300)), 0);
        var top = one.board().top();
        assertEquals(List.of(best(A, "Ava", 5, 1200), best(B, "Bo", 2, 300)), top);
        var stored = two.loadBest(A).get().orElseThrow();
        assertEquals(best(A, "Ava", 5, 1200), stored.best());
        assertTrue(two.loadBest(UUID.randomUUID()).get().isEmpty());
    }

    @Test void clearOnOneServerCannotBeUndoneByAnotherServersPendingRecords() throws Exception {
        var one = server();
        var two = server();
        SnowballGame first = new SnowballGame(one), second = new SnowballGame(two);
        first.applyShared(one.board());
        second.applyShared(two.board());
        second.hit(A, B, "Ava", "Bo", PLAIN, 1_000);
        second.hit(A, B, "Ava", "Bo", PLAIN, 1_500);
        second.save(); // Ava's combo of 2 reaches the database
        second.hit(A, B, "Ava", "Bo", PLAIN, 2_000); // combo 3, not yet saved, and a round still running

        assertEquals(1, first.clearLeaderboard());
        assertEquals(1, one.board().epoch());

        second.save(); // written for epoch 0, so the database refuses it
        assertTrue(one.board().top().isEmpty());
        second.tick(10_000); // the old round ends, but it must not count either
        second.applyShared(two.board());
        assertEquals(0, second.personalBest(A).highestCombo());
        second.save();
        assertTrue(one.board().top().isEmpty());

        second.hit(A, B, "Ava", "Bo", PLAIN, 20_000); // new records after the clear are kept
        second.save();
        assertEquals(1, one.board().top().getFirst().highestCombo());
        second.applyShared(new LeaderboardStore.Board(0, List.of(best(B, "Bo", 9, 9_999)))); // a stale cached copy
        assertEquals(1, second.leaderboard().size());
    }

    @Test void recordsReadBeforeAClearAreNotMergedAfterIt() throws Exception {
        var one = server();
        SnowballGame game = new SnowballGame(one);
        game.applyShared(one.board());
        one.save(List.of(), List.of(best(A, "Ava", 4, 500)), 0);
        var stored = one.loadBest(A).get().orElseThrow();
        game.clearLeaderboard();
        game.mergeStored(stored.best(), stored.epoch());
        assertEquals(0, game.personalBest(A).highestCombo());
    }

    @Test void leaderboardShowsNetworkTopUpdatedWithFresherLocalRecords() throws Exception {
        var one = server();
        var two = server();
        one.save(List.of(), List.of(best(B, "Bo", 6, 2_000)), 0);
        SnowballGame game = new SnowballGame(two);
        game.applyShared(two.board());
        game.hit(A, B, "Ava", "Bo", PLAIN, 1_000);
        game.tick(10_000);
        var rows = game.leaderboard();
        assertEquals(List.of(B, A), rows.stream().map(PersonalBest::uuid).toList());
    }

    @Test void findsAndRewardsFollowThePlayerToAnotherServer() throws Exception {
        var one = server();
        var two = server();
        one.recordFound(A, new SharedProgress.Found(WORLD, 1, 2, 3), false);
        one.recordFound(A, new SharedProgress.Found(WORLD, 4, 5, 6), true);
        one.recordFound(A, new SharedProgress.Found(WORLD, 4, 5, 6), true); // duplicates are harmless
        one.load(A).get(); // queued after the flush on the same thread, so the finds are written by now
        var progress = two.load(A).get();
        assertEquals(Set.of(new SharedProgress.Found(WORLD, 1, 2, 3), new SharedProgress.Found(WORLD, 4, 5, 6)), Set.copyOf(progress.found()));
        assertEquals(Set.of(WORLD), progress.completedWorlds());
        assertTrue(two.load(B).get().found().isEmpty());

        assertEquals(2, two.reset(A).get());
        var cleared = one.load(A).get();
        assertTrue(cleared.found().isEmpty());
        assertTrue(cleared.completedWorlds().isEmpty());
    }

    @Test void resetAlsoRemovesFindsStillWaitingToBeWritten() throws Exception {
        var one = server();
        one.recordFound(A, new SharedProgress.Found(WORLD, 1, 1, 1), false);
        assertEquals(1, one.reset(A).get());
        assertTrue(one.load(A).get().found().isEmpty());
    }

    @Test void importingTheSameFilesTwiceAddsNothing() throws Exception {
        var one = server();
        var found = Map.of(A, List.of(new SharedProgress.Found(WORLD, 1, 1, 1)));
        var completed = Map.of(A, Set.of(WORLD));
        one.importProgress(found, completed);
        one.importProgress(found, completed);
        assertEquals(1, one.load(A).get().found().size());
        assertEquals(Set.of(WORLD), one.load(A).get().completedWorlds());
    }

    @Test void findsQueuedWhenTheServerStopsAreWrittenOnClose() throws Exception {
        var one = server();
        one.recordFound(B, new SharedProgress.Found(WORLD, 7, 7, 7), false);
        one.close();
        assertEquals(1, server().load(B).get().found().size());
    }

    @Test void cachedBoardIsServedWithoutTheDatabaseAndDroppedOnClear() throws Exception {
        var cache = new MemoryCache();
        var one = server(cache);
        one.save(List.of(), List.of(best(A, "Ava", 2, 200)), 0);
        assertEquals(1, one.board().top().size());
        assertNotNull(cache.board);
        cache.board = new LeaderboardStore.Board(0, List.of()); // what the cache says is what is served
        assertTrue(one.board().top().isEmpty());
        one.clear(0);
        assertNull(cache.board);
        assertEquals(1, one.board().epoch());
    }

    @Test void cacheEncodingRoundTrips() {
        var board = new LeaderboardStore.Board(3, List.of(best(A, "Ava \"the\" ace", 4, 1_000), best(B, "Bo", 1, 100)));
        assertEquals(board, RedisLeaderboardCache.decode(RedisLeaderboardCache.encode(board)));
    }

    @Test void unreachableRedisNeverFailsTheCaller() throws Exception {
        try (var socket = new java.net.ServerSocket(0)) { // find a free port, then close it so nothing listens
            int port = socket.getLocalPort();
            socket.close();
            var cache = new RedisLeaderboardCache("redis://127.0.0.1:" + port + "/0", "hexvane_snowballs_");
            assertNull(cache.get());
            cache.put(new LeaderboardStore.Board(0, List.of()));
            cache.invalidate();
            var storage = server(cache); // the board still comes from Postgres
            storage.save(List.of(), List.of(best(A, "Ava", 1, 100)), 0);
            assertEquals(1, storage.board().top().size());
        }
    }

    @Test void unsafeTablePrefixesAreRejected() {
        for (String bad : List.of("", "Snow_", "a;drop table x;--", "1abc_", "a-b_"))
            assertThrows(IllegalArgumentException.class, () -> PostgresStorage.connect(
                new PostgresStorage.Settings(postgres.getJdbcUrl("postgres", "postgres"), null, null, bad), LeaderboardCache.NONE), bad);
    }

    @Test void unreachableDatabaseFailsStartupClearly() {
        var failure = assertThrows(IOException.class, () -> PostgresStorage.connect(
            new PostgresStorage.Settings("jdbc:postgresql://127.0.0.1:1/none", "u", "secret-password", "snow_"), LeaderboardCache.NONE));
        assertFalse(String.valueOf(failure.getMessage()).contains("secret-password"));
    }

    private static final class MemoryCache implements LeaderboardCache {
        LeaderboardStore.Board board;
        @Override public LeaderboardStore.Board get() { return board; }
        @Override public void put(LeaderboardStore.Board value) { board = value; }
        @Override public void invalidate() { board = null; }
        @Override public void close() {}
    }
}
