package com.hexvane.snowballs.storage;

import com.hexvane.snowballs.game.LeaderboardStore;

/** A short-lived copy of the shared board, so a network's servers do not each query the database for it. */
public interface LeaderboardCache extends AutoCloseable {
    /** The cached board, or null if there is none or the cache cannot be reached. */
    LeaderboardStore.Board get();

    void put(LeaderboardStore.Board board);

    void invalidate();

    @Override
    void close();

    LeaderboardCache NONE = new LeaderboardCache() {
        @Override
        public LeaderboardStore.Board get() {
            return null;
        }

        @Override
        public void put(LeaderboardStore.Board board) {}

        @Override
        public void invalidate() {}

        @Override
        public void close() {}
    };
}
