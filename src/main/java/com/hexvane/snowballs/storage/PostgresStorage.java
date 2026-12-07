package com.hexvane.snowballs.storage;

import com.hexvane.snowballs.game.LeaderboardStore;
import com.hexvane.snowballs.game.PersonalBest;
import com.hexvane.snowballs.world.SharedProgress;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.regex.Pattern;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * The leaderboard and snowflake progress in a Postgres database shared by several servers.
 *
 * <p>Every query runs on one background thread with one connection, so nothing here ever blocks a world
 * thread and writes keep their order. A lost connection is reopened by the next request; failed writes stay
 * queued (finds) or dirty (records) and are retried. Records merge with GREATEST, so servers never overwrite
 * each other's better scores. A leaderboard clear bumps an epoch that writes check under a row lock, so a
 * server that has not seen the clear yet cannot bring old records back.
 */
public final class PostgresStorage implements LeaderboardStore, SharedProgress, AutoCloseable {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Pattern PREFIX = Pattern.compile("[a-z][a-z0-9_]{0,39}");
    static final int TOP = 100;

    public record Settings(String url, String user, String password, String tablePrefix) {}
    /** A stored record and the epoch it was read in. */
    public record StoredBest(PersonalBest best, long epoch) {}
    private record PendingFind(UUID player, Found found, boolean completedWorld) {}
    @FunctionalInterface
    private interface Work<T> { T run(Connection connection) throws SQLException; }

    private final PGSimpleDataSource source = new PGSimpleDataSource();
    private final LeaderboardCache cache;
    private final String meta;
    private final String leaderboard;
    private final String snowflakes;
    private final String completions;
    private final String lockName;
    private final ExecutorService io =
        Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Snowballs-Database").daemon().factory());
    private final ConcurrentLinkedQueue<PendingFind> pending = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean flushQueued = new AtomicBoolean();
    private Connection connection; // only touched on the io thread

    private PostgresStorage(Settings settings, LeaderboardCache cache) {
        String prefix = settings.tablePrefix() == null ? "" : settings.tablePrefix();
        // Table names cannot be bound as parameters, so the prefix is checked before it reaches any SQL.
        if (!PREFIX.matcher(prefix).matches())
            throw new IllegalArgumentException("TablePrefix must be lowercase letters, digits and underscores, starting with a letter");
        source.setURL(settings.url());
        if (settings.user() != null && !settings.user().isEmpty()) source.setUser(settings.user());
        if (settings.password() != null && !settings.password().isEmpty()) source.setPassword(settings.password());
        source.setApplicationName("Snowballs");
        source.setConnectTimeout(10);
        source.setSocketTimeout(30);
        source.setTcpKeepAlive(true);
        this.cache = cache;
        meta = prefix + "meta";
        leaderboard = prefix + "leaderboard";
        snowflakes = prefix + "snowflakes";
        completions = prefix + "completions";
        lockName = prefix + "schema";
    }

    /** Connects and creates the tables if needed. Blocks; throws if the database cannot be reached. */
    public static PostgresStorage connect(Settings settings, LeaderboardCache cache) throws IOException {
        PostgresStorage storage = new PostgresStorage(settings, cache);
        try {
            storage.await(storage::createSchema);
        } catch (IOException failure) {
            storage.close();
            throw failure;
        }
        return storage;
    }

    private Void createSchema(Connection connection) throws SQLException {
        return transaction(connection, tx -> {
            // Several servers may start at once; CREATE TABLE IF NOT EXISTS alone can race on the catalog.
            try (PreparedStatement lock = tx.prepareStatement("SELECT pg_advisory_xact_lock(hashtext(?))")) {
                lock.setString(1, lockName);
                lock.execute();
            }
            try (var statement = tx.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS " + meta + " (key TEXT PRIMARY KEY, value BIGINT NOT NULL)");
                statement.execute("INSERT INTO " + meta + " (key, value) VALUES ('schema_version', 1), ('leaderboard_epoch', 0) ON CONFLICT (key) DO NOTHING");
                statement.execute("CREATE TABLE IF NOT EXISTS " + leaderboard + " (player UUID PRIMARY KEY, name TEXT NOT NULL,"
                    + " highest_combo INTEGER NOT NULL, highest_score INTEGER NOT NULL, updated_at TIMESTAMPTZ NOT NULL DEFAULT now())");
                statement.execute("CREATE INDEX IF NOT EXISTS " + leaderboard + "_rank ON " + leaderboard
                    + " (highest_score DESC, highest_combo DESC, name)");
                statement.execute("CREATE TABLE IF NOT EXISTS " + snowflakes + " (player UUID NOT NULL, world UUID NOT NULL,"
                    + " x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, found_at TIMESTAMPTZ NOT NULL DEFAULT now(),"
                    + " PRIMARY KEY (player, world, x, y, z))");
                statement.execute("CREATE TABLE IF NOT EXISTS " + completions + " (player UUID NOT NULL, world UUID NOT NULL,"
                    + " completed_at TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (player, world))");
            }
            return null;
        });
    }

    // ---- Leaderboard --------------------------------------------------------------------------------------

    @Override
    public List<PersonalBest> load() {
        return List.of();
    }

    @Override
    public void save(List<PersonalBest> all, List<PersonalBest> changed, long epoch) throws IOException {
        if (changed.isEmpty()) return;
        boolean written = await(connection -> transaction(connection, tx -> {
            // FOR SHARE conflicts with clear()'s UPDATE, so a clear can never slip between this check and the upsert.
            try (PreparedStatement check = tx.prepareStatement("SELECT value FROM " + meta + " WHERE key = 'leaderboard_epoch' FOR SHARE");
                 ResultSet result = check.executeQuery()) {
                if (!result.next() || result.getLong(1) != epoch) return false;
            }
            try (PreparedStatement upsert = tx.prepareStatement("INSERT INTO " + leaderboard + " AS t (player, name, highest_combo, highest_score)"
                + " VALUES (?, ?, ?, ?) ON CONFLICT (player) DO UPDATE SET name = EXCLUDED.name,"
                + " highest_combo = GREATEST(t.highest_combo, EXCLUDED.highest_combo),"
                + " highest_score = GREATEST(t.highest_score, EXCLUDED.highest_score), updated_at = now()")) {
                for (PersonalBest best : changed) {
                    upsert.setObject(1, best.uuid());
                    upsert.setString(2, best.name());
                    upsert.setInt(3, best.highestCombo());
                    upsert.setInt(4, best.highestScore());
                    upsert.addBatch();
                }
                upsert.executeBatch();
            }
            return true;
        }));
        if (!written) LOG.atInfo().log("Skipped saving Snowballs records made before the leaderboard was cleared");
    }

    @Override
    public Cleared clear(int localRecords) throws IOException {
        Cleared cleared = await(connection -> transaction(connection, tx -> {
            long epoch;
            try (PreparedStatement bump = tx.prepareStatement("UPDATE " + meta + " SET value = value + 1 WHERE key = 'leaderboard_epoch' RETURNING value");
                 ResultSet result = bump.executeQuery()) {
                if (!result.next()) throw new SQLException("Snowballs leaderboard epoch row is missing");
                epoch = result.getLong(1);
            }
            try (var statement = tx.createStatement()) {
                return new Cleared(statement.executeUpdate("DELETE FROM " + leaderboard), epoch);
            }
        }));
        cache.invalidate();
        return cleared;
    }

    /** The network's top records, from the cache when it has a copy. Blocks; call off the world threads. */
    public Board board() throws IOException {
        Board cached = cache.get();
        if (cached != null) return cached;
        Board fresh = await(connection -> {
            long epoch;
            try (PreparedStatement query = connection.prepareStatement("SELECT value FROM " + meta + " WHERE key = 'leaderboard_epoch'");
                 ResultSet result = query.executeQuery()) {
                if (!result.next()) throw new SQLException("Snowballs leaderboard epoch row is missing");
                epoch = result.getLong(1);
            }
            List<PersonalBest> top = new ArrayList<>();
            try (PreparedStatement query = connection.prepareStatement("SELECT player, name, highest_combo, highest_score FROM " + leaderboard
                + " WHERE highest_combo > 0 ORDER BY highest_score DESC, highest_combo DESC, name LIMIT " + TOP);
                 ResultSet result = query.executeQuery()) {
                while (result.next()) top.add(best(result));
            }
            return new Board(epoch, List.copyOf(top));
        });
        cache.put(fresh);
        return fresh;
    }

    /** A player's stored record, with the epoch it was read in so a record from before a clear can be ignored. */
    public CompletableFuture<Optional<StoredBest>> loadBest(UUID player) {
        return async(connection -> transaction(connection, tx -> {
            long epoch;
            try (PreparedStatement query = tx.prepareStatement("SELECT value FROM " + meta + " WHERE key = 'leaderboard_epoch' FOR SHARE");
                 ResultSet result = query.executeQuery()) {
                if (!result.next()) throw new SQLException("Snowballs leaderboard epoch row is missing");
                epoch = result.getLong(1);
            }
            try (PreparedStatement query = tx.prepareStatement("SELECT player, name, highest_combo, highest_score FROM " + leaderboard + " WHERE player = ?")) {
                query.setObject(1, player);
                try (ResultSet result = query.executeQuery()) {
                    return result.next() ? Optional.of(new StoredBest(best(result), epoch)) : Optional.<StoredBest>empty();
                }
            }
        }));
    }

    private static PersonalBest best(ResultSet row) throws SQLException {
        return new PersonalBest(row.getObject(1, UUID.class), row.getString(2), row.getInt(3), row.getInt(4));
    }

    // ---- Snowflake progress -------------------------------------------------------------------------------

    @Override
    public void recordFound(UUID player, Found found, boolean completedWorld) {
        pending.add(new PendingFind(player, found, completedWorld));
        flushSoon();
    }

    /** Writes queued finds in the background. Also called periodically to retry after a failure. */
    public void flushSoon() {
        if (pending.isEmpty() || !flushQueued.compareAndSet(false, true)) return;
        try {
            io.execute(() -> {
                flushQueued.set(false);
                try {
                    onConnection(this::flush);
                } catch (SQLException failure) {
                    LOG.at(Level.WARNING).log("Could not save %d snowflake find(s); will retry: %s", pending.size(), failure.getMessage());
                }
            });
        } catch (RejectedExecutionException closed) {
            flushQueued.set(false);
        }
    }

    // Runs on the io thread, the only one that removes from the queue, so the first n entries are the batch.
    private Void flush(Connection connection) throws SQLException {
        List<PendingFind> batch = new ArrayList<>(pending);
        if (batch.isEmpty()) return null;
        List<Found> found = new ArrayList<>();
        List<UUID> players = new ArrayList<>();
        List<UUID> completedPlayers = new ArrayList<>();
        List<UUID> completedWorlds = new ArrayList<>();
        for (PendingFind find : batch) {
            players.add(find.player());
            found.add(find.found());
            if (find.completedWorld()) {
                completedPlayers.add(find.player());
                completedWorlds.add(find.found().world());
            }
        }
        transaction(connection, tx -> {
            insert(tx, players, found, completedPlayers, completedWorlds);
            return null;
        });
        for (int i = 0; i < batch.size(); i++) pending.poll();
        return null;
    }

    private void insert(Connection tx, List<UUID> players, List<Found> found, List<UUID> completedPlayers, List<UUID> completedWorlds) throws SQLException {
        if (!found.isEmpty()) {
            try (PreparedStatement statement = tx.prepareStatement("INSERT INTO " + snowflakes
                + " (player, world, x, y, z) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")) {
                for (int i = 0; i < found.size(); i++) {
                    Found find = found.get(i);
                    statement.setObject(1, players.get(i));
                    statement.setObject(2, find.world());
                    statement.setInt(3, find.x());
                    statement.setInt(4, find.y());
                    statement.setInt(5, find.z());
                    statement.addBatch();
                }
                statement.executeBatch();
            }
        }
        if (!completedPlayers.isEmpty()) {
            try (PreparedStatement statement = tx.prepareStatement("INSERT INTO " + completions
                + " (player, world) VALUES (?, ?) ON CONFLICT DO NOTHING")) {
                for (int i = 0; i < completedPlayers.size(); i++) {
                    statement.setObject(1, completedPlayers.get(i));
                    statement.setObject(2, completedWorlds.get(i));
                    statement.addBatch();
                }
                statement.executeBatch();
            }
        }
    }

    @Override
    public CompletableFuture<PlayerProgress> load(UUID player) {
        return async(connection -> {
            List<Found> found = new ArrayList<>();
            try (PreparedStatement query = connection.prepareStatement("SELECT world, x, y, z FROM " + snowflakes + " WHERE player = ?")) {
                query.setObject(1, player);
                try (ResultSet result = query.executeQuery()) {
                    while (result.next()) found.add(new Found(result.getObject(1, UUID.class), result.getInt(2), result.getInt(3), result.getInt(4)));
                }
            }
            Set<UUID> completed = new HashSet<>();
            try (PreparedStatement query = connection.prepareStatement("SELECT world FROM " + completions + " WHERE player = ?")) {
                query.setObject(1, player);
                try (ResultSet result = query.executeQuery()) {
                    while (result.next()) completed.add(result.getObject(1, UUID.class));
                }
            }
            return new PlayerProgress(List.copyOf(found), Set.copyOf(completed));
        });
    }

    @Override
    public CompletableFuture<Integer> reset(UUID player) {
        return async(connection -> {
            flush(connection); // a queued find must not reappear after the reset
            return transaction(connection, tx -> {
                int removed;
                try (PreparedStatement delete = tx.prepareStatement("DELETE FROM " + snowflakes + " WHERE player = ?")) {
                    delete.setObject(1, player);
                    removed = delete.executeUpdate();
                }
                try (PreparedStatement delete = tx.prepareStatement("DELETE FROM " + completions + " WHERE player = ?")) {
                    delete.setObject(1, player);
                    delete.executeUpdate();
                }
                return removed;
            });
        });
    }

    @Override
    public void importProgress(Map<UUID, List<Found>> found, Map<UUID, Set<UUID>> completedWorlds) throws IOException {
        List<UUID> players = new ArrayList<>();
        List<UUID> completedPlayers = new ArrayList<>();
        List<UUID> worlds = new ArrayList<>();
        List<Found> rows = new ArrayList<>();
        found.forEach((player, finds) -> finds.forEach(find -> {
            players.add(player);
            rows.add(find);
        }));
        completedWorlds.forEach((player, set) -> set.forEach(world -> {
            completedPlayers.add(player);
            worlds.add(world);
        }));
        await(connection -> transaction(connection, tx -> {
            insert(tx, players, rows, completedPlayers, worlds);
            return null;
        }));
    }

    // ---- Plumbing -----------------------------------------------------------------------------------------

    /** Writes queued finds, then closes the connection. Later requests fail. */
    @Override
    public void close() {
        if (!io.isShutdown()) {
            try {
                io.execute(() -> {
                    try {
                        onConnection(this::flush);
                    } catch (SQLException failure) {
                        LOG.at(Level.SEVERE).log("Lost %d unsaved snowflake find(s) at shutdown: %s", pending.size(), failure.getMessage());
                    }
                    closeConnection();
                });
            } catch (RejectedExecutionException ignored) {
                // already shutting down
            }
            io.shutdown();
            try {
                if (!io.awaitTermination(15, TimeUnit.SECONDS))
                    LOG.at(Level.WARNING).log("Snowballs database work did not finish within 15 seconds");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        cache.close();
    }

    private <T> T onConnection(Work<T> work) throws SQLException {
        if (connection == null || connection.isClosed()) connection = source.getConnection();
        try {
            return work.run(connection);
        } catch (SQLException failure) {
            // The connection may be broken; open a fresh one next time.
            closeConnection();
            throw failure;
        }
    }

    private void closeConnection() {
        if (connection == null) return;
        try {
            connection.close();
        } catch (SQLException ignored) {
            // already unusable
        }
        connection = null;
    }

    private <T> CompletableFuture<T> async(Work<T> work) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try {
                    result.complete(onConnection(work));
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException closed) {
            result.completeExceptionally(new IOException("Snowballs database storage is closed"));
        }
        return result;
    }

    private <T> T await(Work<T> work) throws IOException {
        try {
            return async(work).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for the Snowballs database", interrupted);
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof IOException io) throw io;
            throw new IOException("Snowballs database request failed: " + failed.getCause().getMessage(), failed.getCause());
        }
    }

    private static <T> T transaction(Connection connection, Work<T> work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            T result = work.run(connection);
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.rollback();
            } catch (SQLException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        } finally {
            try {
                connection.setAutoCommit(true);
            } catch (SQLException ignored) {
                // the connection is closed after a failure
            }
        }
    }
}
