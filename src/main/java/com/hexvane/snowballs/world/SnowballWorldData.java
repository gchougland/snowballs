package com.hexvane.snowballs.world;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Persistent, world-local identities. Replacing a snowflake creates a new collectible. */
final class SnowballWorldData {
    record Cell(int x, int y, int z) {
        static Cell parse(String text) {
            String[] parts = text.split(",");
            if (parts.length != 3) throw new IllegalArgumentException("Invalid block coordinate");
            return new Cell(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        }
        @Override public String toString() { return x + "," + y + "," + z; }
    }

    record Pile(long respawnAt, int rotation) {}
    record Splat(int stage, long expiresAt) {}

    final Map<Cell, UUID> snowflakes = new HashMap<>();
    final Map<UUID, Set<UUID>> collected = new HashMap<>();
    // An earned reward survives later changes to the course; only an explicit reset revokes it.
    final Set<UUID> completedPlayers = ConcurrentHashMap.newKeySet();
    final Map<Cell, Pile> piles = new HashMap<>();
    final Map<Cell, Splat> splats = new HashMap<>();
    boolean dirty;
    long nextMaintenance;
    long nextParticles;
    long nextSave;

    UUID register(Cell cell) {
        UUID existing = snowflakes.get(cell);
        if (existing != null) return existing;
        UUID identity = UUID.randomUUID();
        snowflakes.put(cell, identity);
        dirty = true;
        return identity;
    }

    void remove(Cell cell) {
        UUID identity = snowflakes.remove(cell);
        if (identity == null) return;
        collected.values().forEach(found -> found.remove(identity));
        collected.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        dirty = true;
    }

    boolean collect(UUID player, UUID identity) {
        if (!snowflakes.containsValue(identity)) return false;
        if (!collected.computeIfAbsent(player, ignored -> new HashSet<>()).add(identity)) return false;
        if (!snowflakes.isEmpty() && found(player) == snowflakes.size()) completedPlayers.add(player);
        dirty = true;
        return true;
    }

    int reset(UUID player) {
        Set<UUID> previous = collected.remove(player);
        boolean hadReward = completedPlayers.remove(player);
        if (previous != null || hadReward) dirty = true;
        return previous == null ? 0 : previous.size();
    }

    boolean hasCollected(UUID player, UUID identity) {
        return collected.getOrDefault(player, Set.of()).contains(identity);
    }

    int found(UUID player) {
        return (int) collected.getOrDefault(player, Set.of()).stream().filter(snowflakes::containsValue).count();
    }

    static SnowballWorldData load(Path path) throws IOException {
        SnowballWorldData data = new SnowballWorldData();
        if (!Files.exists(path)) return data;
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { properties.load(reader); }
        for (String key : properties.stringPropertyNames()) {
            String value = properties.getProperty(key);
            try {
                if (key.startsWith("flake.")) data.snowflakes.put(Cell.parse(key.substring(6)), UUID.fromString(value));
                else if (key.startsWith("found.")) {
                    Set<UUID> found = new HashSet<>();
                    if (!value.isBlank()) for (String id : value.split(",")) found.add(UUID.fromString(id));
                    data.collected.put(UUID.fromString(key.substring(6)), found);
                } else if (key.startsWith("completed.")) {
                    UUID player = UUID.fromString(key.substring(10));
                    if (!"true".equals(value) && !"false".equals(value)) throw new IllegalArgumentException("Invalid completion flag");
                    if (Boolean.parseBoolean(value)) data.completedPlayers.add(player);
                } else if (key.startsWith("pile.")) {
                    String[] parts = value.split(",");
                    data.piles.put(Cell.parse(key.substring(5)), new Pile(Long.parseLong(parts[0]), Integer.parseInt(parts[1])));
                } else if (key.startsWith("splat.")) {
                    String[] parts = value.split(",");
                    int stage = Integer.parseInt(parts[0]);
                    if (stage >= 1 && stage <= 8) data.splats.put(Cell.parse(key.substring(6)), new Splat(stage, Long.parseLong(parts[1])));
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
                throw new IOException("Invalid Snowballs world entry: " + key, invalid);
            }
        }
        // One-time upgrade for players who finished before rewards existed. A versioned file
        // never infers completion from totals, since a builder might have removed an unhit flake.
        if (!properties.containsKey("format")) {
            if (!data.snowflakes.isEmpty()) {
                data.collected.keySet().stream()
                    .filter(player -> data.found(player) == data.snowflakes.size())
                    .forEach(data.completedPlayers::add);
            }
            data.dirty = true;
        }
        return data;
    }

    void save(Path path) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("format", "2");
        snowflakes.forEach((cell, identity) -> properties.setProperty("flake." + cell, identity.toString()));
        collected.forEach((player, found) -> properties.setProperty("found." + player,
            String.join(",", found.stream().map(UUID::toString).sorted().toList())));
        completedPlayers.forEach(player -> properties.setProperty("completed." + player, "true"));
        piles.forEach((cell, pile) -> properties.setProperty("pile." + cell, pile.respawnAt() + "," + pile.rotation()));
        splats.forEach((cell, splat) -> properties.setProperty("splat." + cell, splat.stage() + "," + splat.expiresAt()));
        Files.createDirectories(path.getParent());
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            properties.store(writer, "Snowballs world progress and temporary blocks");
        }
        try { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
        dirty = false;
    }
}
