package com.hexvane.snowballs.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps saved progress available even while the corresponding game world is unloaded. */
final class SnowballWorldStore {
    private final Path directory;
    private final Map<UUID, SnowballWorldData> worlds = new ConcurrentHashMap<>();

    SnowballWorldStore(Path directory) throws IOException {
        this.directory = directory;
        if (!Files.isDirectory(directory)) return;
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".properties")).toList()) {
                String name = file.getFileName().toString();
                UUID world;
                try { world = UUID.fromString(name.substring(0, name.length() - ".properties".length())); }
                catch (IllegalArgumentException ignored) { continue; }
                worlds.put(world, SnowballWorldData.load(file));
            }
        }
        // Persist the migration immediately, including worlds that never load during this run.
        for (var entry : worlds.entrySet()) {
            if (entry.getValue().dirty) save(entry.getKey(), entry.getValue());
        }
    }

    SnowballWorldData data(UUID world) {
        return worlds.computeIfAbsent(world, ignored -> new SnowballWorldData());
    }

    Map<UUID, SnowballWorldData> worlds() { return worlds; }

    boolean hasSantaHat(UUID player) {
        for (SnowballWorldData data : worlds.values()) {
            // This concurrent set can be read from any world thread without acquiring another
            // world's data lock while the caller might already hold its own world's lock.
            if (data.completedPlayers.contains(player)) return true;
        }
        return false;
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

    void save(UUID world, SnowballWorldData data) throws IOException {
        data.save(directory.resolve(world + ".properties"));
    }
}
