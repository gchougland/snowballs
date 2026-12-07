package com.hexvane.snowballs.game;

import java.io.IOException;
import java.util.List;

/** Where personal records live: a local file for one server, or a database shared by a whole network. */
public interface LeaderboardStore {
    /** A shared board as of one moment. The epoch counts leaderboard clears, so stale copies can be told apart. */
    record Board(long epoch, List<PersonalBest> top) {}

    record Cleared(int records, long epoch) {}

    /** Records to hold in memory from the start. A shared store returns none and serves {@link Board}s instead. */
    List<PersonalBest> load() throws IOException;

    /**
     * Persists records. {@code all} is every local record, {@code changed} only those that changed since the
     * last save. A shared store drops the write if the board was cleared after {@code epoch}.
     */
    void save(List<PersonalBest> all, List<PersonalBest> changed, long epoch) throws IOException;

    /** Erases every record. {@code localRecords} is how many this server holds, for stores that only know those. */
    Cleared clear(int localRecords) throws IOException;

    /** Keeps nothing; for tests. */
    LeaderboardStore NONE = new LeaderboardStore() {
        @Override
        public List<PersonalBest> load() {
            return List.of();
        }

        @Override
        public void save(List<PersonalBest> all, List<PersonalBest> changed, long epoch) {}

        @Override
        public Cleared clear(int localRecords) {
            return new Cleared(localRecords, 0);
        }
    };
}
