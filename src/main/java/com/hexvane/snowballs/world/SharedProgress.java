package com.hexvane.snowballs.world;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Snowflake progress kept outside this server, so players carry their finds and Santa hat between servers.
 * A find is stored by world and block position: servers running copies of the same map share one hunt.
 */
public interface SharedProgress {
    record Found(UUID world, int x, int y, int z) {}
    record PlayerProgress(List<Found> found, Set<UUID> completedWorlds) {}

    /** Queues a find (and, if it finished the world's hunt, the completion) for writing. Never blocks. */
    void recordFound(UUID player, Found found, boolean completedWorld);

    CompletableFuture<PlayerProgress> load(UUID player);

    /** Deletes the player's finds and completions in every world. Completes with the number of finds removed. */
    CompletableFuture<Integer> reset(UUID player);

    /** Copies progress from this server's old files. Adding the same rows again changes nothing. Blocks. */
    void importProgress(Map<UUID, List<Found>> found, Map<UUID, Set<UUID>> completedWorlds) throws IOException;
}
