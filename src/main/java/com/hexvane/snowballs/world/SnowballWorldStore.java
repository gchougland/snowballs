package com.hexvane.snowballs.world;

import com.hypixel.hytale.logger.HytaleLogger;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Keeps saved progress available even while the corresponding game world is unloaded. */
final class SnowballWorldStore {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String EXTENSION = ".properties";
    private final Path directory;
    private final Map<UUID, SnowballWorldData> worlds = new ConcurrentHashMap<>();
    // Set once at startup when progress is shared between servers. Then memory holds only online players'
    // progress, loaded when they join, and world files keep just the course layout and temporary blocks.
    private volatile SharedProgress shared;
    // One token per connection, so progress that finishes loading after the player left is not kept.
    private final Map<UUID, Object> online = new ConcurrentHashMap<>();
    // Worlds whose hunt each online player has completed, including worlds this server does not have, so a hat
    // earned elsewhere still shows here. Updated together with `online` under its lock.
    private final Map<UUID, Set<UUID>> completedAnywhere = new ConcurrentHashMap<>();
    // One thread keeps every world file's writes in the order they were requested.
    private final ExecutorService writer =
        Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Snowballs-WorldSave").daemon().factory());

    SnowballWorldStore(Path directory) throws IOException {
        this.directory = directory;
        if (!Files.isDirectory(directory)) return;
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(EXTENSION)).toList()) {
                String name = file.getFileName().toString();
                UUID world;
                try {
                    world = UUID.fromString(name.substring(0, name.length() - EXTENSION.length()));
                } catch (IllegalArgumentException notAWorldFile) {
                    continue;
                }
                worlds.put(world, SnowballWorldData.load(file));
            }
        }
        // Persist the migration immediately, including worlds that never load during this run.
        for (var entry : worlds.entrySet()) {
            if (entry.getValue().dirty) save(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Switches to shared progress: copies the old files' finds into it, then rewrites those files without them.
     * Importing again after a crash between the two steps only adds rows that are already there.
     */
    void useShared(SharedProgress progress) throws IOException {
        Map<UUID, List<SharedProgress.Found>> found = new HashMap<>();
        Map<UUID, Set<UUID>> completed = new HashMap<>();
        for (var entry : worlds.entrySet()) {
            UUID world = entry.getKey();
            SnowballWorldData data = entry.getValue();
            synchronized (data) {
                Map<UUID, SnowballWorldData.Cell> cells = new HashMap<>();
                data.snowflakes.forEach((cell, identity) -> cells.put(identity, cell));
                data.collected.forEach((player, identities) -> {
                    for (UUID identity : identities) {
                        SnowballWorldData.Cell cell = cells.get(identity);
                        if (cell != null) found.computeIfAbsent(player, ignored -> new ArrayList<>())
                            .add(new SharedProgress.Found(world, cell.x(), cell.y(), cell.z()));
                    }
                });
                for (UUID player : data.completedPlayers) completed.computeIfAbsent(player, ignored -> new HashSet<>()).add(world);
            }
        }
        if (!found.isEmpty() || !completed.isEmpty()) progress.importProgress(found, completed);
        shared = progress;
        for (var entry : worlds.entrySet()) {
            SnowballWorldData data = entry.getValue();
            synchronized (data) {
                if (data.collected.isEmpty() && data.completedPlayers.isEmpty()) continue;
                data.collected.clear();
                data.completedPlayers.clear();
                save(entry.getKey(), data);
            }
        }
    }

    boolean isShared() {
        return shared != null;
    }

    /** Loads a joining player's shared progress in the background. Nothing to do for file progress. */
    void playerJoined(UUID player) {
        SharedProgress progress = shared;
        if (progress == null) return;
        Object token = new Object();
        online.put(player, token);
        progress.load(player).whenComplete((loaded, failure) -> {
            if (failure != null) {
                LOG.at(Level.SEVERE).withCause(failure).log("Could not load snowflake progress for %s", player);
            } else {
                merge(player, token, loaded);
            }
        });
    }

    private void merge(UUID player, Object token, SharedProgress.PlayerProgress loaded) {
        Map<UUID, List<SharedProgress.Found>> byWorld = new HashMap<>();
        for (SharedProgress.Found found : loaded.found()) {
            byWorld.computeIfAbsent(found.world(), ignored -> new ArrayList<>()).add(found);
        }
        synchronized (online) {
            if (online.get(player) != token) return;
            if (!loaded.completedWorlds().isEmpty()) completedAnywhere.put(player, Set.copyOf(loaded.completedWorlds()));
        }
        Set<UUID> touched = new HashSet<>(byWorld.keySet());
        touched.addAll(loaded.completedWorlds());
        for (UUID world : touched) {
            SnowballWorldData data = worlds.get(world);
            if (data == null) continue; // a world this server does not have
            synchronized (data) {
                // Checked under each world's lock, which playerLeft also takes, so a late load never outlives a leave.
                if (online.get(player) != token) return;
                for (SharedProgress.Found found : byWorld.getOrDefault(world, List.of())) {
                    UUID identity = data.snowflakes.get(new SnowballWorldData.Cell(found.x(), found.y(), found.z()));
                    if (identity != null) data.collected.computeIfAbsent(player, ignored -> new HashSet<>()).add(identity);
                }
                if (loaded.completedWorlds().contains(world)) data.completedPlayers.add(player);
                data.nextParticles = 0; // hide flakes this player found elsewhere
            }
        }
    }

    /** Drops a departed player's shared progress from memory; it stays in shared storage. */
    void playerLeft(UUID player) {
        if (shared == null) return;
        synchronized (online) {
            online.remove(player);
            completedAnywhere.remove(player);
        }
        forgetProgress(player);
    }

    /** Drops a player's finds and completions from memory only. */
    private void forgetProgress(UUID player) {
        for (SnowballWorldData data : worlds.values()) {
            synchronized (data) {
                data.collected.remove(player);
                data.completedPlayers.remove(player);
                data.nextParticles = 0; // refresh which flakes the player sees
            }
        }
    }

    /** Called under the data lock right after a successful collect. */
    void collected(UUID world, UUID player, SnowballWorldData.Cell cell, boolean completedWorld) {
        SharedProgress progress = shared;
        if (progress != null) {
            progress.recordFound(player, new SharedProgress.Found(world, cell.x(), cell.y(), cell.z()), completedWorld);
        }
    }

    SnowballWorldData data(UUID world) {
        return worlds.computeIfAbsent(world, ignored -> new SnowballWorldData());
    }

    Map<UUID, SnowballWorldData> worlds() {
        return worlds;
    }

    boolean hasSantaHat(UUID player) {
        if (completedAnywhere.containsKey(player)) return true;
        for (SnowballWorldData data : worlds.values()) {
            // This concurrent set can be read from any world thread without acquiring another
            // world's data lock while the caller might already hold its own world's lock.
            if (data.completedPlayers.contains(player)) return true;
        }
        return false;
    }

    /** Clears a player's finds and reward everywhere. File progress is saved before this returns. */
    CompletableFuture<Integer> resetSnowflakeProgressAsync(UUID player) {
        SharedProgress progress = shared;
        if (progress == null) {
            try {
                return CompletableFuture.completedFuture(resetSnowflakeProgress(player));
            } catch (IOException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }
        return progress.reset(player).thenApply(cleared -> {
            completedAnywhere.remove(player);
            forgetProgress(player);
            return cleared;
        });
    }

    int resetSnowflakeProgress(UUID player) throws IOException {
        int cleared = 0;
        for (var entry : worlds.entrySet()) {
            SnowballWorldData data = entry.getValue();
            synchronized (data) {
                boolean changed = data.collected.containsKey(player) || data.completedPlayers.contains(player);
                if (!changed) continue;
                Set<UUID> previousCollection = data.collected.containsKey(player)
                    ? new HashSet<>(data.collected.get(player)) : null;
                boolean previouslyCompleted = data.completedPlayers.contains(player);
                boolean previouslyDirty = data.dirty;
                int removed = data.reset(player);
                try {
                    save(entry.getKey(), data);
                } catch (IOException failure) {
                    // Keep this world retryable if its write fails. Other worlds may already have
                    // persisted successfully, so the caller reports failure until all are saved.
                    if (previousCollection != null) data.collected.put(player, previousCollection);
                    if (previouslyCompleted) data.completedPlayers.add(player);
                    data.dirty = previouslyDirty;
                    throw failure;
                }
                cleared += removed;
                // The next maintenance pass respawns personal effects hidden by collection.
                data.nextParticles = 0;
            }
        }
        return cleared;
    }

    /** Writes now and waits. The caller holds the data lock; the write is queued behind earlier async ones. */
    void save(UUID world, SnowballWorldData data) throws IOException {
        Path path = path(world);
        Properties snapshot = data.snapshot(shared == null);
        try {
            writer.submit(() -> {
                SnowballWorldData.write(path, snapshot);
                return null;
            }).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while saving Snowballs world progress", interrupted);
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof IOException io) throw io;
            throw new IOException("Could not save Snowballs world progress", failed.getCause());
        } catch (RejectedExecutionException closed) {
            SnowballWorldData.write(path, snapshot); // after close(): write on the caller's thread
        }
        data.dirty = false;
    }

    /**
     * Snapshots under the caller's data lock and writes on the background thread, so routine saves never
     * stall a world thread on disk IO. The writer never takes the data lock, so a sync save can wait on it.
     */
    void saveAsync(UUID world, SnowballWorldData data) {
        Path path = path(world);
        Properties snapshot = data.snapshot(shared == null);
        data.dirty = false;
        try {
            writer.execute(() -> {
                try {
                    SnowballWorldData.write(path, snapshot);
                } catch (IOException | RuntimeException failure) {
                    data.writeFailed = true;
                    LOG.at(Level.SEVERE).withCause(failure).log("Could not save Snowballs world progress; will retry");
                }
            });
        } catch (RejectedExecutionException closed) {
            data.dirty = true;
        }
    }

    /** Finishes queued writes. Later saves run on the caller's thread. */
    void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS))
                LOG.at(Level.WARNING).log("Snowballs world saves did not finish within 10 seconds");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private Path path(UUID world) {
        return directory.resolve(world + EXTENSION);
    }
}
