package com.hexvane.snowballs.game;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The game rules, independent of the server: combos, trick shots, rivalries, frost and personal records.
 * Every method is synchronized, so several world threads can share one game.
 */
public final class SnowballGame {
    public static final long COMBO_TIMEOUT_MS = 4_500;
    public static final long RIVALRY_TIMEOUT_MS = 20_000;
    public static final long RETURN_FIRE_MS = 5_000;
    public static final long SNOWMAN_DURATION_MS = 10_000;
    public static final long SNOW_MELT_MS = 12_000;
    private static final long SNOW_MELT_STEP_MS = 2_000;
    private static final long TOAST_MS = 2_500;
    private static final long ROUND_SUMMARY_MS = 4_000;
    private static final int HITS_TO_SNOWMAN = 4;
    private static final int RIVALRIES_SHOWN = 3;
    private static final double LONG_SHOT_BLOCKS = 20.0;
    private static final long SKYBALL_AIRTIME_MS = 2_000;

    private final LeaderboardStore store;
    private final Map<UUID, PersonalBest> bests = new HashMap<>();
    private final Map<UUID, PlayerState> players = new HashMap<>();
    private final Map<Pair, Rivalry> rivalries = new LinkedHashMap<>();
    // Each player's live fights, so a HUD snapshot reads only its own rivalries rather than all of them.
    private final Map<UUID, Set<Rivalry>> rivalriesByPlayer = new HashMap<>();
    // Taken before this object's monitor. Serializes store writes so an older snapshot never lands last,
    // while world threads keep playing during the write itself.
    private final Object saveLock = new Object();
    // Players whose record changed since the last save.
    private final Set<UUID> dirty = new HashSet<>();
    // How many times the shared board has been cleared, as last seen. Stays 0 for a file board.
    private long epoch;
    // The network-wide top records; null when the board is this server's own file.
    private LeaderboardStore.Board shared;

    public SnowballGame(LeaderboardStore store) throws IOException {
        this.store = store;
        for (PersonalBest best : store.load()) bests.put(best.uuid(), best);
    }

    public synchronized void register(UUID id, String name) {
        String actualName = PersonalBest.displayName(name);
        PersonalBest old = bests.get(id);
        if (old == null || !old.name().equals(actualName)) {
            bests.put(id, old == null ? PersonalBest.empty(id, actualName) : old.withName(actualName));
            dirty.add(id);
        }
    }

    public synchronized HitResult hit(UUID shooter, UUID target, String shooterName, String targetName,
                                      ShotFacts facts, long now) {
        if (shooter.equals(target)) return HitResult.NONE;
        register(shooter, shooterName);
        register(target, targetName);
        tick(now);
        PlayerState attacking = state(shooter);
        PlayerState defending = state(target);
        List<TrickShot> tricks = new ArrayList<>();
        if (facts.distance() >= LONG_SHOT_BLOCKS) tricks.add(TrickShot.LONG_SHOT);
        if (facts.airtimeMillis() >= SKYBALL_AIRTIME_MS) tricks.add(TrickShot.SKYBALL);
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
            rivalriesByPlayer.computeIfAbsent(shooter, ignored -> new HashSet<>()).add(rivalry);
            rivalriesByPlayer.computeIfAbsent(target, ignored -> new HashSet<>()).add(rivalry);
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
            bests.put(shooter, best.withCombo(attacking.combo));
            dirty.add(shooter);
        }

        boolean snowman = false;
        if (defending.snowmanUntil <= now) {
            defending.snow++;
            defending.snowMeltAt = now + SNOW_MELT_MS;
            if (defending.snow >= HITS_TO_SNOWMAN) {
                defending.snow = 0;
                defending.snowmanUntil = now + SNOWMAN_DURATION_MS;
                snowman = true;
            }
        }
        return new HitResult(attacking.combo, snowman, defending.snowmanUntil, attacking.tricks, started);
    }

    /** Deliberately no miss handler: only time since the last successful hit ends a combo. */
    public synchronized void tick(long now) {
        for (var entry : players.entrySet()) {
            PlayerState state = entry.getValue();
            if (state.combo > 0 && now - state.lastHitAt >= COMBO_TIMEOUT_MS) finishRound(entry.getKey(), state, now);
            if (state.snow > 0 && now >= state.snowMeltAt) {
                state.snow--;
                state.snowMeltAt = now + SNOW_MELT_STEP_MS;
            }
            if (state.snowmanUntil != 0 && now >= state.snowmanUntil) state.snowmanUntil = 0;
        }
        rivalries.values().removeIf(rivalry -> {
            if (now - rivalry.lastHitAt < RIVALRY_TIMEOUT_MS) return false;
            unindex(rivalry);
            return true;
        });
    }

    private void unindex(Rivalry rivalry) {
        for (UUID id : List.of(rivalry.pair.first(), rivalry.pair.second())) {
            Set<Rivalry> own = rivalriesByPlayer.get(id);
            if (own != null && own.remove(rivalry) && own.isEmpty()) rivalriesByPlayer.remove(id);
        }
    }

    private void finishRound(UUID id, PlayerState state, long now) {
        int score = calculateScore(state.combo, state.bonus);
        state.lastRoundCombo = state.combo;
        state.lastRoundScore = score;
        state.roundUntil = now + ROUND_SUMMARY_MS;
        state.combo = 0;
        state.bonus = 0;
        PersonalBest best = bests.get(id);
        if (best != null && score > best.highestScore()) {
            bests.put(id, best.withScore(score));
            dirty.add(id);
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
        List<RivalryView> rivals = rivalriesByPlayer.getOrDefault(player, Set.of()).stream()
            .filter(rivalry -> now - rivalry.lastHitAt < RIVALRY_TIMEOUT_MS)
            .sorted(Comparator.comparingLong((Rivalry rivalry) -> rivalry.lastHitAt).reversed())
            .limit(RIVALRIES_SHOWN)
            .map(rivalry -> {
                UUID other = rivalry.pair.other(player);
                return new RivalryView(name(player), rivalry.scores.getOrDefault(player, 0),
                    name(other), rivalry.scores.getOrDefault(other, 0));
            })
            .toList();
        boolean showRound = now < state.roundUntil;
        return new Snapshot(state.combo, calculateScore(state.combo, state.bonus),
            state.combo == 0 ? 0 : Math.max(0, COMBO_TIMEOUT_MS - (now - state.lastHitAt)),
            now < state.tricksUntil ? state.tricks : List.of(), state.snow,
            Math.max(0, state.snowmanUntil - now), rivals,
            showRound ? state.lastRoundCombo : 0, showRound ? state.lastRoundScore : 0,
            now < state.snowflakesUntil, state.snowflakesFound, state.snowflakesTotal);
    }

    public synchronized PersonalBest personalBest(UUID player) {
        PersonalBest best = bests.get(player);
        return best != null ? best : PersonalBest.empty(player, null);
    }

    /** This server's records, or with a shared board the network's top records updated with fresher local ones. */
    public synchronized List<PersonalBest> leaderboard() {
        Map<UUID, PersonalBest> rows = new HashMap<>();
        if (shared != null) for (PersonalBest row : shared.top()) rows.put(row.uuid(), row);
        for (PersonalBest best : bests.values()) rows.merge(best.uuid(), best, (remote, local) -> local.merge(remote));
        return rows.values().stream()
            .filter(best -> best.highestCombo() > 0)
            .sorted(Comparator.comparingInt(PersonalBest::highestScore).reversed()
                .thenComparing(Comparator.comparingInt(PersonalBest::highestCombo).reversed())
                .thenComparing(PersonalBest::name))
            .toList();
    }

    /**
     * Clears saved records and pending rounds together, without changing fights or snowflake progress. The
     * store is cleared first, so a failure leaves every record and round as it was. Other servers sharing the
     * board follow when they next see its new epoch.
     */
    public int clearLeaderboard() throws IOException {
        synchronized (saveLock) {
            int local;
            synchronized (this) {
                local = (int) bests.values().stream().filter(PersonalBest::hasRecord).count();
            }
            LeaderboardStore.Cleared cleared = store.clear(local);
            synchronized (this) {
                epoch = Math.max(epoch, cleared.epoch());
                resetRecords();
                if (shared != null) shared = new LeaderboardStore.Board(epoch, List.of());
            }
            return cleared.records();
        }
    }

    /** A pre-reset combo must never restore erased records on timeout, disconnect, or shutdown. */
    private void resetRecords() {
        bests.replaceAll((id, best) -> PersonalBest.empty(id, best.name()));
        dirty.clear();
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
    }

    /**
     * Adopts a shared board read from the store. A newer epoch means another server cleared the board, so local
     * records and rounds are reset to match; an older one is a stale cached copy and is ignored.
     */
    public synchronized void applyShared(LeaderboardStore.Board board) {
        if (board.epoch() < epoch) return;
        if (board.epoch() > epoch) {
            resetRecords();
            epoch = board.epoch();
        }
        shared = board;
    }

    /** True when records are shared with other servers through a database. */
    public synchronized boolean isShared() {
        return shared != null;
    }

    /** The last shared-board epoch this server has seen. */
    public synchronized long epoch() {
        return epoch;
    }

    /** Merges a joining player's stored record, read during {@code readEpoch}. Records from before a clear are dropped. */
    public synchronized void mergeStored(PersonalBest stored, long readEpoch) {
        if (readEpoch != epoch) return;
        bests.merge(stored.uuid(), stored, (local, remote) -> local.merge(remote));
    }

    /** Finalizes active rounds on orderly shutdown, before {@link #save()}. */
    public synchronized void finishAll(long now) {
        players.forEach((id, state) -> {
            if (state.combo > 0) finishRound(id, state, now);
        });
    }

    /** Banks an unfinished combo on disconnect and discards transient state and pair scores. */
    public synchronized void removePlayer(UUID player, long now) {
        PlayerState state = players.remove(player);
        if (state != null && state.combo > 0) finishRound(player, state, now);
        Set<Rivalry> own = rivalriesByPlayer.get(player);
        if (own == null) return;
        for (Rivalry rivalry : List.copyOf(own)) {
            rivalries.remove(rivalry.pair);
            unindex(rivalry);
        }
    }

    /** Persists only records. Live rivalries and snow melt when the server stops. */
    public void save() throws IOException {
        synchronized (saveLock) {
            Set<UUID> ids;
            List<PersonalBest> all;
            List<PersonalBest> changed;
            long savedEpoch;
            synchronized (this) {
                if (dirty.isEmpty()) return;
                ids = Set.copyOf(dirty);
                dirty.clear();
                all = bests.values().stream().filter(PersonalBest::hasRecord).toList();
                changed = ids.stream().map(bests::get).filter(best -> best != null && best.hasRecord()).toList();
                savedEpoch = epoch;
            }
            // The write happens outside the game lock, so world threads are never stalled by IO.
            try {
                store.save(all, changed, savedEpoch);
            } catch (IOException | RuntimeException failure) {
                // Records changed before a clear that arrived meanwhile must not come back.
                synchronized (this) {
                    if (epoch == savedEpoch) dirty.addAll(ids);
                }
                throw failure;
            }
        }
    }

    private PlayerState state(UUID id) {
        return players.computeIfAbsent(id, ignored -> new PlayerState());
    }

    private String name(UUID id) {
        return personalBest(id).name();
    }

    public record HitResult(int combo, boolean snowmanTriggered, long snowmanUntil, List<TrickShot> tricks,
                            boolean rivalryStarted) {
        static final HitResult NONE = new HitResult(0, false, 0, List.of(), false);
    }

    public record RivalryView(String ownName, int ownScore, String opponentName, int opponentScore) {}

    public record Snapshot(int combo, int projectedScore, long comboRemainingMillis, List<TrickShot> tricks,
                           int snow, long snowmanRemainingMillis, List<RivalryView> rivalries,
                           int finishedCombo, int finishedScore, boolean showSnowflakes, int snowflakesFound,
                           int snowflakesTotal) {}

    private static final class PlayerState {
        int combo;
        int bonus;
        int snow;
        int lastRoundCombo;
        int lastRoundScore;
        int snowflakesFound;
        int snowflakesTotal;
        long lastHitAt;
        long snowMeltAt;
        long snowmanUntil;
        long tricksUntil;
        long roundUntil;
        long snowflakesUntil;
        List<TrickShot> tricks = List.of();
    }

    private record Pair(UUID first, UUID second) {
        static Pair of(UUID first, UUID second) {
            return first.compareTo(second) <= 0 ? new Pair(first, second) : new Pair(second, first);
        }

        UUID other(UUID id) {
            return first.equals(id) ? second : first;
        }
    }

    private static final class Rivalry {
        final Pair pair;
        final Map<UUID, Integer> scores = new HashMap<>();
        final Map<UUID, Long> lastHitBy = new HashMap<>();
        long lastHitAt;

        Rivalry(Pair pair) {
            this.pair = pair;
        }
    }
}
