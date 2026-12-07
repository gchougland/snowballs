package com.hexvane.snowballs.game;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.snowballs.storage.FileLeaderboardStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnowballGameTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);

    /** A game whose records are saved in leaderboard.json inside {@code directory}. */
    private static SnowballGame fileGame(Path directory) throws IOException {
        return new SnowballGame(new FileLeaderboardStore(directory.resolve("leaderboard.json")));
    }

    private SnowballGame.HitResult hit(SnowballGame game, UUID shooter, UUID target, long now) {
        return game.hit(shooter, target, shooter.equals(A) ? "Gibson" : "Bob", target.equals(A) ? "Gibson" : "Bob", ShotFacts.NORMAL, now);
    }

    @Test void comboSurvivesQuietTimeAndBanksOnlyAfterLastHitTimeout() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        hit(game, A, B, 1_000);
        game.tick(4_000); // Thrown misses do not touch the game rules.
        assertEquals(1, game.snapshot(A, 4_000).combo());
        hit(game, A, B, 5_499);
        game.tick(9_998);
        assertEquals(2, game.snapshot(A, 9_998).combo());
        game.tick(9_999);
        assertEquals(0, game.snapshot(A, 9_999).combo());
        assertEquals(230, game.personalBest(A).highestScore());
        assertEquals(2, game.personalBest(A).highestCombo());
    }

    @Test void exactExpiryStartsAnotherComboWithoutLosingOldScore() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        hit(game, A, B, 0);
        assertEquals(1, hit(game, A, B, 4_500).combo());
        assertEquals(100, game.personalBest(A).highestScore());
    }

    @Test void allTricksAwardAtBoundariesAndReturnFireNeedsTheSameOpponent() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        hit(game, B, A, 1_000);
        var facts = new ShotFacts(20, 2_000, true, true, true, 2);
        var result = game.hit(A, B, "Gibson", "Bob", facts, 6_000);
        assertEquals(Set.of(TrickShot.values()), Set.copyOf(result.tricks()));
        assertEquals(775, game.snapshot(A, 6_000).projectedScore());
        assertFalse(hit(game, A, C, 6_001).tricks().contains(TrickShot.RETURN_FIRE));
        assertFalse(game.hit(A, B, "Gibson", "Bob", facts, 6_002).tricks().contains(TrickShot.RETURN_FIRE));
    }

    @Test void onlySecondTargetAwardsDoubleHitAndBelowThresholdsDoNotAward() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        var result = game.hit(A, B, "Gibson", "Bob", new ShotFacts(19.99, 1_999, false, false, false, 3), 0);
        assertTrue(result.tricks().isEmpty());
    }

    @Test void fourthHitMorphsForTenSecondsAndFurtherHitsDoNotExtendIt() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        for (int i = 0; i < 3; i++) assertFalse(hit(game, A, B, 1_000 + i).snowmanTriggered());
        assertEquals(3, game.snapshot(B, 1_002).snow());
        var fourth = hit(game, A, B, 1_003);
        assertTrue(fourth.snowmanTriggered());
        assertEquals(11_003, fourth.snowmanUntil());
        assertFalse(hit(game, A, B, 8_000).snowmanTriggered());
        assertEquals(3_003, game.snapshot(B, 8_000).snowmanRemainingMillis());
        game.tick(11_003);
        assertEquals(0, game.snapshot(B, 11_003).snowmanRemainingMillis());
        assertFalse(hit(game, A, B, 11_004).snowmanTriggered());
        assertEquals(1, game.snapshot(B, 11_004).snow());
    }

    @Test void snowMeltsWithoutObscuringPlayersForever() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        hit(game, A, B, 0);
        hit(game, A, B, 1);
        game.tick(12_000);
        assertEquals(2, game.snapshot(B, 12_000).snow());
        game.tick(12_001);
        assertEquals(1, game.snapshot(B, 12_001).snow());
        game.tick(14_001);
        assertEquals(0, game.snapshot(B, 14_001).snow());
    }

    @Test void rivalriesAreIndependentAndExpireWithoutEndingActiveOtherPairs() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        assertTrue(hit(game, A, B, 0).rivalryStarted());
        assertFalse(hit(game, B, A, 1_000).rivalryStarted());
        var aView = game.snapshot(A, 1_000).rivalries().getFirst();
        assertEquals("Gibson", aView.ownName());
        assertEquals("Bob", aView.opponentName());
        assertEquals(1, aView.ownScore());
        assertEquals(1, aView.opponentScore());
        assertTrue(hit(game, A, C, 10_000).rivalryStarted());
        assertEquals(2, game.snapshot(A, 10_000).rivalries().size());
        game.tick(21_000);
        assertEquals(1, game.snapshot(A, 21_000).rivalries().size());
        assertTrue(game.snapshot(B, 21_000).rivalries().isEmpty());
        assertTrue(hit(game, A, B, 21_001).rivalryStarted());
    }

    @Test void personalRecordsSurviveRestartButActiveFightsDoNot(@TempDir Path directory) throws Exception {
        SnowballGame original = fileGame(directory);
        hit(original, A, B, 0);
        hit(original, A, B, 1_000);
        original.finishAll(2_000);
        original.save();
        SnowballGame restored = fileGame(directory);
        assertEquals(2, restored.personalBest(A).highestCombo());
        assertEquals(230, restored.personalBest(A).highestScore());
        assertEquals("Gibson", restored.personalBest(A).name());
        assertEquals(0, restored.snapshot(A, 2_001).combo());
        assertTrue(restored.snapshot(A, 2_001).rivalries().isEmpty());
    }

    @Test void leaderboardResetPersistsAndCannotBeRepopulatedByPendingRounds(@TempDir Path directory) throws Exception {
        SnowballGame game = fileGame(directory);
        hit(game, A, B, 0);
        hit(game, A, B, 1_000);
        game.tick(5_500);
        game.save();
        hit(game, B, A, 6_000);
        hit(game, B, A, 6_001);
        game.collectionProgress(A, 4, 7, 6_002);
        var before = game.snapshot(A, 6_002);

        assertEquals(2, game.clearLeaderboard());
        assertTrue(fileGame(directory).leaderboard().isEmpty()); // Reset saved immediately.
        assertEquals("Gibson", game.personalBest(A).name());
        assertEquals(0, game.snapshot(A, 6_003).finishedScore());
        assertEquals(0, game.snapshot(B, 6_003).combo());
        assertEquals(0, game.snapshot(B, 6_003).projectedScore());
        assertTrue(game.snapshot(B, 6_003).tricks().isEmpty());
        assertEquals(before.snow(), game.snapshot(A, 6_003).snow());
        assertEquals(before.rivalries(), game.snapshot(A, 6_003).rivalries());
        assertEquals(4, game.snapshot(A, 6_003).snowflakesFound());

        game.tick(11_000);
        game.finishAll(11_001);
        game.removePlayer(B, 11_002);
        game.save();
        SnowballGame restored = fileGame(directory);
        assertTrue(restored.leaderboard().isEmpty());
        assertEquals(0, restored.personalBest(A).highestCombo());
        assertEquals(0, restored.personalBest(B).highestScore());
    }

    @Test void leaderboardResetStartsFutureScoringFresh(@TempDir Path directory) throws Exception {
        SnowballGame game = fileGame(directory);
        game.hit(A, B, "Gibson", "Bob", new ShotFacts(30, 2_000, true, true, true, 2), 0);
        hit(game, A, B, 1);
        game.clearLeaderboard();
        assertEquals(1, hit(game, A, C, 2).combo());
        game.tick(4_502);
        assertEquals(1, game.personalBest(A).highestCombo());
        assertEquals(100, game.personalBest(A).highestScore());
        game.save();
        assertEquals(100, fileGame(directory).personalBest(A).highestScore());
    }

    @Test void failedLeaderboardResetKeepsRecordsAndActiveRounds(@TempDir Path directory) throws Exception {
        SnowballGame game = fileGame(directory);
        hit(game, A, B, 0);
        game.save();
        hit(game, A, B, 1);
        Files.createDirectory(directory.resolve("leaderboard.json.tmp"));

        assertThrows(IOException.class, game::clearLeaderboard);
        assertEquals(2, game.personalBest(A).highestCombo());
        assertEquals(2, game.snapshot(A, 2).combo());
        assertEquals(1, fileGame(directory).personalBest(A).highestCombo());

        Files.delete(directory.resolve("leaderboard.json.tmp"));
        game.tick(4_501);
        game.save();
        SnowballGame restored = fileGame(directory);
        assertEquals(2, restored.personalBest(A).highestCombo());
        assertEquals(230, restored.personalBest(A).highestScore());
    }

    @Test void selfHitsDoNotScoreOrStartRivalries() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        assertEquals(0, hit(game, A, A, 0).combo());
        assertTrue(game.leaderboard().isEmpty());
        assertTrue(game.snapshot(A, 0).rivalries().isEmpty());
    }

    @Test void disconnectBanksComboAndDropsTransientSnowAndRivalries() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        hit(game, A, B, 0);
        hit(game, B, A, 1_000);
        game.removePlayer(A, 1_001);
        assertEquals(100, game.personalBest(A).highestScore());
        assertEquals(0, game.snapshot(A, 1_002).snow());
        assertEquals(0, game.snapshot(A, 1_002).combo());
        assertTrue(game.snapshot(B, 1_002).rivalries().isEmpty());
    }

    @Test void scoreRewardsLongerCombosAndTricks() {
        assertEquals(0, SnowballGame.calculateScore(0, 900));
        assertEquals(100, SnowballGame.calculateScore(1, 0));
        assertEquals(230, SnowballGame.calculateScore(2, 0));
        assertEquals(375, SnowballGame.calculateScore(1, 275));
        assertTrue(SnowballGame.calculateScore(10, 0) > 10 * SnowballGame.calculateScore(1, 0));
    }

    @Test void collectionToastShowsAuthoritativeWorldCountBriefly() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        game.collectionProgress(A, 3, 8, 1_000);
        assertTrue(game.snapshot(A, 3_499).showSnowflakes());
        assertEquals(3, game.snapshot(A, 3_499).snowflakesFound());
        assertEquals(8, game.snapshot(A, 3_499).snowflakesTotal());
        assertFalse(game.snapshot(A, 3_500).showSnowflakes());
    }

    @Test void rivalriesLeaveEachPlayersViewWhenTheyExpireOrThePlayerLeaves() throws Exception {
        SnowballGame game = new SnowballGame(LeaderboardStore.NONE);
        hit(game, A, B, 0);
        hit(game, C, A, 100);
        assertEquals(2, game.snapshot(A, 200).rivalries().size());
        assertEquals(1, game.snapshot(B, 200).rivalries().size());
        game.removePlayer(C, 300);
        assertEquals(1, game.snapshot(A, 400).rivalries().size());
        assertTrue(game.snapshot(C, 400).rivalries().isEmpty());
        game.tick(SnowballGame.RIVALRY_TIMEOUT_MS);
        assertTrue(game.snapshot(A, SnowballGame.RIVALRY_TIMEOUT_MS).rivalries().isEmpty());
        assertTrue(game.snapshot(B, SnowballGame.RIVALRY_TIMEOUT_MS).rivalries().isEmpty());
        // A new fight after expiry is announced again and shows up for both sides.
        assertTrue(hit(game, B, A, SnowballGame.RIVALRY_TIMEOUT_MS + 1).rivalryStarted());
        assertEquals(1, game.snapshot(A, SnowballGame.RIVALRY_TIMEOUT_MS + 2).rivalries().size());
    }

    @Test void savedBoardKeepsOnlyPlayersWithRecords(@TempDir Path directory) throws Exception {
        SnowballGame game = fileGame(directory);
        game.register(C, "Watcher");
        hit(game, A, B, 0);
        game.finishAll(10);
        game.save();
        String saved = Files.readString(directory.resolve("leaderboard.json"));
        assertTrue(saved.contains(A.toString()));
        assertFalse(saved.contains(B.toString()));
        assertFalse(saved.contains(C.toString()));
        SnowballGame restarted = fileGame(directory);
        assertEquals(100, restarted.personalBest(A).highestScore());
        assertEquals(1, restarted.leaderboard().size());
    }
}
