package com.hexvane.snowballs.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.snowballs.game.LeaderboardStore;
import com.hexvane.snowballs.game.PersonalBest;
import com.hexvane.snowballs.util.Throttle;
import com.hypixel.hytale.logger.HytaleLogger;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.params.SetParams;

/**
 * Keeps the shared board in Redis for a few seconds. Postgres stays the source of truth: when Redis is down
 * or the copy has expired, servers read the database, so the cache can never change what the board says.
 */
public final class RedisLeaderboardCache implements LeaderboardCache {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final long TTL_SECONDS = 5;
    private final RedisClient redis;
    private final String key;
    // A cache outage is not worth a log line every few seconds.
    private final Throttle warnings = new Throttle(60_000);

    public RedisLeaderboardCache(String url, String keyPrefix) {
        this.redis = RedisClient.create(URI.create(url));
        this.key = keyPrefix.replace('_', ':') + "leaderboard";
    }

    @Override
    public LeaderboardStore.Board get() {
        try {
            String json = redis.get(key);
            return json == null ? null : decode(json);
        } catch (RuntimeException | LinkageError failure) {
            warn(failure);
            return null;
        }
    }

    @Override
    public void put(LeaderboardStore.Board board) {
        quietly(() -> redis.set(key, encode(board), SetParams.setParams().ex(TTL_SECONDS)));
    }

    @Override
    public void invalidate() {
        quietly(() -> redis.del(key));
    }

    @Override
    public void close() {
        quietly(redis::close);
    }

    // A missing or broken Redis must never affect play: the board is then read from Postgres.
    private void quietly(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | LinkageError failure) {
            warn(failure);
        }
    }

    static String encode(LeaderboardStore.Board board) {
        JsonObject json = new JsonObject();
        json.addProperty("epoch", board.epoch());
        JsonArray rows = new JsonArray();
        for (PersonalBest best : board.top()) {
            JsonObject row = new JsonObject();
            row.addProperty("uuid", best.uuid().toString());
            row.addProperty("name", best.name());
            row.addProperty("combo", best.highestCombo());
            row.addProperty("score", best.highestScore());
            rows.add(row);
        }
        json.add("top", rows);
        return json.toString();
    }

    static LeaderboardStore.Board decode(String text) {
        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        List<PersonalBest> top = new ArrayList<>();
        for (var element : json.getAsJsonArray("top")) {
            JsonObject row = element.getAsJsonObject();
            top.add(new PersonalBest(UUID.fromString(row.get("uuid").getAsString()), row.get("name").getAsString(),
                row.get("combo").getAsInt(), row.get("score").getAsInt()));
        }
        return new LeaderboardStore.Board(json.get("epoch").getAsLong(), List.copyOf(top));
    }

    private void warn(Throwable failure) {
        if (warnings.tryAcquire()) {
            LOG.at(Level.WARNING).log("Snowballs leaderboard cache (Redis) is unavailable; reading Postgres instead: %s", failure);
        }
    }
}
