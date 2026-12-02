package com.hexvane.snowballs.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server independent rules. Synchronization permits several world threads to share the board. */
public final class SnowballGame {
    public static final long COMBO_TIMEOUT_MS = 4_500;
    public static final long RIVALRY_TIMEOUT_MS = 20_000;
    public static final long RETURN_FIRE_MS = 5_000;
    public static final long SNOWMAN_DURATION_MS = 10_000;
    public static final long SNOW_MELT_MS = 12_000;
    private static final long TOAST_MS = 2_500;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path savePath;
    private final Map<UUID, PersonalBest> bests = new HashMap<>();
    private final Map<UUID, PlayerState> players = new HashMap<>();
    private final Map<Pair, Rivalry> rivalries = new LinkedHashMap<>();
    private boolean dirty;

    /** Pass null to use an in-memory game, useful for tests. */
    public SnowballGame(Path dataDirectory) throws IOException {
        savePath = dataDirectory == null ? null : dataDirectory.resolve("leaderboard.json");
        if (savePath == null || !Files.exists(savePath)) return;
        try (var reader = Files.newBufferedReader(savePath, StandardCharsets.UTF_8)) {
            SavedBoard board = GSON.fromJson(reader, SavedBoard.class);
            if (board != null && board.players != null) {
                for (SavedBest row : board.players) {
                    if (row == null || row.uuid == null) continue;
                    UUID id = UUID.fromString(row.uuid);
                    bests.put(id, new PersonalBest(id, safeName(row.name), Math.max(0, row.highestCombo), Math.max(0, row.highestScore)));
                }
            }
        } catch (RuntimeException ex) {
            throw new IOException("Could not read Snowballs leaderboard: " + savePath, ex);
        }
    }

    public synchronized void register(UUID id, String name) {
        String actualName = safeName(name);
        PersonalBest old = bests.get(id);
        if (old == null || !old.name().equals(actualName)) {
            bests.put(id, new PersonalBest(id, actualName, old == null ? 0 : old.highestCombo(), old == null ? 0 : old.highestScore()));
            dirty = true;
        }
    }

    public synchronized HitResult hit(UUID shooter, UUID target, String shooterName, String targetName,
                                      ShotFacts facts, long now) {
        if (shooter.equals(target)) return new HitResult(0, false, 0, List.of(), false, "");
        register(shooter, shooterName);
        register(target, targetName);
        tick(now);
        PlayerState attacking = state(shooter);
        PlayerState defending = state(target);
        List<TrickShot> tricks = new ArrayList<>();
        if (facts.distance() >= 20.0) tricks.add(TrickShot.LONG_SHOT);
        if (facts.airtimeMillis() >= 2_000) tricks.add(TrickShot.SKYBALL);
        if (facts.shooterAirborne()) tricks.add(TrickShot.AIR_SHOT);
        if (facts.targetAirborne()) tricks.add(TrickShot.AIRBORNE_TARGET);
        if (facts.targetsHitByProjectile() == 2) tricks.add(TrickShot.DOUBLE_HIT);
        if (facts.headshot()) tricks.add(TrickShot.BULLSEYE);

        Pair pair = Pair.of(shooter, target);
        Rivalry rivalry = rivalries.get(pair);
        boolean started = rivalry == null;
        if (started) {
            rivalry = new Rivalry(pair);
            rivalries.put(pair, rivalry);
        }
        Long receivedAt = rivalry.lastHitBy.get(target);
        if (receivedAt != null && now - receivedAt <= RETURN_FIRE_MS) tricks.add(TrickShot.RETURN_FIRE);
        rivalry.lastHitBy.put(shooter, now);
        rivalry.scores.merge(shooter, 1, Integer::sum);
        rivalry.lastHitAt = now;

        attacking.combo++;
        attacking.bonus += tricks.stream().mapToInt(TrickShot::bonus).sum();
        attacking.lastHitAt = now;
        attacking.tricks = List.copyOf(tricks);
        attacking.tricksUntil = now + TOAST_MS;
        attacking.roundUntil = 0;
        PersonalBest best = bests.get(shooter);
        if (attacking.combo > best.highestCombo()) {
            bests.put(shooter, new PersonalBest(shooter, best.name(), attacking.combo, best.highestScore()));
            dirty = true;
        }

        boolean snowman = false;
        if (defending.snowmanUntil <= now) {
            defending.snow++;
            defending.snowMeltAt = now + SNOW_MELT_MS;
            if (defending.snow >= 4) {
                defending.snow = 0;
                defending.snowmanUntil = now + SNOWMAN_DURATION_MS;
                snowman = true;
            }
        }
        return new HitResult(attacking.combo, snowman, defending.snowmanUntil, List.copyOf(tricks), started,
            started ? safeName(shooterName) + " started a snowball fight with " + safeName(targetName) + "!" : "");
    }

    /** Deliberately no miss handler: only time since the last successful hit ends a combo. */
    public synchronized void tick(long now) {
        for (var entry : players.entrySet()) {
            PlayerState state = entry.getValue();
            if (state.combo > 0 && now - state.lastHitAt >= COMBO_TIMEOUT_MS) finishRound(entry.getKey(), state, now);
            if (state.snow > 0 && now >= state.snowMeltAt) {
                state.snow--;
                state.snowMeltAt = now + 2_000;
            }
            if (state.snowmanUntil != 0 && now >= state.snowmanUntil) state.snowmanUntil = 0;
        }
        rivalries.values().removeIf(rivalry -> now - rivalry.lastHitAt >= RIVALRY_TIMEOUT_MS);
    }

    private void finishRound(UUID id, PlayerState state, long now) {
        int score = calculateScore(state.combo, state.bonus);
        state.lastRoundCombo = state.combo;
        state.lastRoundScore = score;
        state.roundUntil = now + 4_000;
        state.combo = 0;
        state.bonus = 0;
        PersonalBest best = bests.get(id);
        if (best != null && score > best.highestScore()) {
            bests.put(id, new PersonalBest(id, best.name(), best.highestCombo(), score));
            dirty = true;
        }
    }

    /** Every hit is worth 100, tricks add bonus points, each extra combo hit adds 15% to the round. */
    public static int calculateScore(int combo, int bonus) {
        if (combo <= 0) return 0;
        return (int) Math.min(Integer.MAX_VALUE, Math.round((100.0 * combo + bonus) * (1 + (combo - 1) * 0.15)));
    }

    public synchronized void collectionProgress(UUID player, int found, int total, long now) {
        PlayerState state = state(player);
        state.snowflakesFound = Math.max(0, found);
        state.snowflakesTotal = Math.max(state.snowflakesFound, total);
        state.snowflakesUntil = now + TOAST_MS;
    }

    public synchronized Snapshot snapshot(UUID player, long now) {
        PlayerState state = state(player);
        List<RivalryView> rivals = rivalries.values().stream()
            .filter(rivalry -> rivalry.pair.contains(player) && now - rivalry.lastHitAt < RIVALRY_TIMEOUT_MS)
            .sorted(Comparator.comparingLong((Rivalry r) -> r.lastHitAt).reversed())
            .limit(3)
            .map(rivalry -> {
                UUID other = rivalry.pair.other(player);
                return new RivalryView(name(player), rivalry.scores.getOrDefault(player, 0),
                    name(other), rivalry.scores.getOrDefault(other, 0));
            }).toList();
        return new Snapshot(state.combo, calculateScore(state.combo, state.bonus),
            state.combo == 0 ? 0 : Math.max(0, COMBO_TIMEOUT_MS - (now - state.lastHitAt)),
            now < state.tricksUntil ? state.tricks : List.of(), state.snow,
            Math.max(0, state.snowmanUntil - now), rivals,
            now < state.roundUntil ? state.lastRoundCombo : 0, now < state.roundUntil ? state.lastRoundScore : 0,
            now < state.snowflakesUntil, state.snowflakesFound, state.snowflakesTotal);
    }

    public synchronized PersonalBest personalBest(UUID player) {
        return bests.getOrDefault(player, new PersonalBest(player, "Snowballer", 0, 0));
    }

    public synchronized List<PersonalBest> leaderboard() {
        return bests.values().stream().filter(best -> best.highestCombo() > 0)
            .sorted(Comparator.comparingInt(PersonalBest::highestScore).reversed()
                .thenComparing(Comparator.comparingInt(PersonalBest::highestCombo).reversed())
                .thenComparing(PersonalBest::name)).toList();
    }

    /** Clear saved records and pending rounds together, without changing fights or snowflake progress. */
    public synchronized int clearLeaderboard() throws IOException {
        int cleared = (int) bests.values().stream()
            .filter(best -> best.highestCombo() > 0 || best.highestScore() > 0).count();
        Map<UUID, PersonalBest> previous = new HashMap<>(bests);
        boolean previouslyDirty = dirty;
        bests.replaceAll((id, best) -> new PersonalBest(id, best.name(), 0, 0));
        dirty = true;
        try {
            save();
        } catch (IOException failure) {
            bests.clear();
            bests.putAll(previous);
            dirty = previouslyDirty;
            throw failure;
        }
        // A pre-reset combo must never restore erased records on timeout, disconnect, or shutdown.
        for (PlayerState state : players.values()) {
            state.combo = 0;
            state.bonus = 0;
            state.lastHitAt = 0;
            state.tricks = List.of();
            state.tricksUntil = 0;
            state.lastRoundCombo = 0;
            state.lastRoundScore = 0;
            state.roundUntil = 0;
        }
        return cleared;
    }

    /** Finalize active rounds on orderly shutdown before calling save(). */
    public synchronized void finishAll(long now) {
        for (var entry : players.entrySet()) if (entry.getValue().combo > 0) finishRound(entry.getKey(), entry.getValue(), now);
    }

    /** Bank an unfinished combo on disconnect and discard transient state and pair scores. */
    public synchronized void removePlayer(UUID player, long now) {
        PlayerState state = players.remove(player);
        if (state != null && state.combo > 0) finishRound(player, state, now);
        rivalries.keySet().removeIf(pair -> pair.contains(player));
    }

    /** Atomically persists only records. Live rivalries and snow melt when the server stops. */
    public synchronized void save() throws IOException {
        if (!dirty || savePath == null) return;
        Files.createDirectories(savePath.getParent());
        SavedBoard board = new SavedBoard();
        board.players = bests.values().stream().map(best -> new SavedBest(best.uuid().toString(), best.name(), best.highestCombo(), best.highestScore())).toList();
        Path temporary = savePath.resolveSibling(savePath.getFileName() + ".tmp");
        Files.writeString(temporary, GSON.toJson(board), StandardCharsets.UTF_8);
        try {
            Files.move(temporary, savePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temporary, savePath, StandardCopyOption.REPLACE_EXISTING);
        }
        dirty = false;
    }

    private PlayerState state(UUID id) { return players.computeIfAbsent(id, ignored -> new PlayerState()); }
    private String name(UUID id) { return personalBest(id).name(); }
    private static String safeName(String name) { return name == null || name.isBlank() ? "Snowballer" : name; }

    public record HitResult(int combo, boolean snowmanTriggered, long snowmanUntil, List<TrickShot> tricks,
                            boolean rivalryStarted, String rivalryAnnouncement) {}
    public record PersonalBest(UUID uuid, String name, int highestCombo, int highestScore) {}
    public record RivalryView(String ownName, int ownScore, String opponentName, int opponentScore) {}
    public record Snapshot(int combo, int projectedScore, long comboRemainingMillis, List<TrickShot> tricks,
                           int snow, long snowmanRemainingMillis, List<RivalryView> rivalries,
                           int finishedCombo, int finishedScore, boolean showSnowflakes, int snowflakesFound, int snowflakesTotal) {}

    private static final class PlayerState {
        int combo, bonus, snow, lastRoundCombo, lastRoundScore, snowflakesFound, snowflakesTotal;
        long lastHitAt, snowMeltAt, snowmanUntil, tricksUntil, roundUntil, snowflakesUntil;
        List<TrickShot> tricks = List.of();
    }
    private record Pair(UUID first, UUID second) {
        static Pair of(UUID first, UUID second) { return first.compareTo(second) <= 0 ? new Pair(first, second) : new Pair(second, first); }
        boolean contains(UUID id) { return first.equals(id) || second.equals(id); }
        UUID other(UUID id) { return first.equals(id) ? second : first; }
    }
    private static final class Rivalry {
        final Pair pair;
        final Map<UUID, Integer> scores = new HashMap<>();
        final Map<UUID, Long> lastHitBy = new HashMap<>();
        long lastHitAt;
        Rivalry(Pair pair) { this.pair = pair; }
    }
    private static final class SavedBoard { int version = 1; List<SavedBest> players; }
    private record SavedBest(String uuid, String name, int highestCombo, int highestScore) {}
}
