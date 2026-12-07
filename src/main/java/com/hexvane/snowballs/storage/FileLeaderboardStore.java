package com.hexvane.snowballs.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hexvane.snowballs.game.LeaderboardStore;
import com.hexvane.snowballs.game.PersonalBest;
import com.hexvane.snowballs.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The single-server board: leaderboard.json in the plugin's data folder, rewritten atomically. */
public final class FileLeaderboardStore implements LeaderboardStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path path;

    public FileLeaderboardStore(Path path) {
        this.path = path;
    }

    public Path path() {
        return path;
    }

    @Override
    public List<PersonalBest> load() throws IOException {
        if (!Files.exists(path)) return List.of();
        List<PersonalBest> rows = new ArrayList<>();
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            SavedBoard board = GSON.fromJson(reader, SavedBoard.class);
            if (board == null || board.players == null) return List.of();
            for (SavedBest row : board.players) {
                if (row == null || row.uuid == null) continue;
                rows.add(new PersonalBest(UUID.fromString(row.uuid), row.name, row.highestCombo, row.highestScore));
            }
        } catch (RuntimeException invalid) {
            throw new IOException("Could not read Snowballs leaderboard: " + path, invalid);
        }
        return rows;
    }

    @Override
    public void save(List<PersonalBest> all, List<PersonalBest> changed, long epoch) throws IOException {
        write(all);
    }

    @Override
    public Cleared clear(int localRecords) throws IOException {
        write(List.of());
        return new Cleared(localRecords, 0);
    }

    private void write(List<PersonalBest> rows) throws IOException {
        SavedBoard board = new SavedBoard();
        board.players = rows.stream()
            .map(best -> new SavedBest(best.uuid().toString(), best.name(), best.highestCombo(), best.highestScore()))
            .toList();
        AtomicFiles.write(path, GSON.toJson(board));
    }

    private static final class SavedBoard {
        int version = 1;
        List<SavedBest> players;
    }

    private record SavedBest(String uuid, String name, int highestCombo, int highestScore) {}
}
