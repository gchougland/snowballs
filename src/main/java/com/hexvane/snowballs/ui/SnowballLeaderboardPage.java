package com.hexvane.snowballs.ui;

import com.hexvane.snowballs.game.SnowballGame;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.entity.entities.player.pages.BasicCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.Locale;
import javax.annotation.Nonnull;

public final class SnowballLeaderboardPage extends BasicCustomUIPage {
    private final SnowballGame game;

    public SnowballLeaderboardPage(PlayerRef playerRef, SnowballGame game) {
        super(playerRef, CustomPageLifetime.CanDismiss);
        this.game = game;
    }

    @Override
    public void build(@Nonnull UICommandBuilder builder) {
        builder.append("Snowballs/Leaderboard.ui");
        SnowballGame.PersonalBest own = game.personalBest(playerRef.getUuid());
        builder.set("#PersonalCombo.Text", number(own.highestCombo()) + "x");
        builder.set("#PersonalScore.Text", number(own.highestScore()));
        var rows = game.leaderboard();
        builder.set("#Empty.Visible", rows.isEmpty());
        int shown = Math.min(rows.size(), 100);
        builder.set("#RecordCount.Text", rows.size() > shown
            ? "TOP " + shown + " OF " + number(rows.size()) + " PLAYERS"
            : shown + (shown == 1 ? " PLAYER" : " PLAYERS"));
        int index = 0;
        for (var row : rows.stream().limit(100).toList()) {
            builder.append("#Rows", "Snowballs/LeaderboardRow.ui");
            String rowSelector = "#Rows[" + index + "]";
            String selector = rowSelector + " ";
            builder.set(selector + "#Rank.Text", Integer.toString(index + 1));
            builder.set(selector + "#Name.Text", row.name());
            builder.set(selector + "#BestCombo.Text", number(row.highestCombo()) + "x");
            builder.set(selector + "#BestScore.Text", number(row.highestScore()));
            if (index < 3) {
                String medal = switch (index) {
                    case 0 -> "#e8c77c";
                    case 1 -> "#bed3e5";
                    default -> "#d8a47b";
                };
                builder.set(selector + "#RankFrame.Background", medal);
                builder.set(selector + "#Rank.Style.TextColor", medal);
                builder.set(selector + "#RankFill.Background", "#2a3039");
                builder.set(selector + "#Accent.Background", medal);
            }
            if (row.uuid().equals(playerRef.getUuid())) {
                builder.set(rowSelector + ".Background", "#6caaa9");
                builder.set(selector + "#RowFill.Background", "#1e3c48");
                builder.set(selector + "#Accent.Background", "#a3f3e7");
                builder.set(selector + "#Name.Style.TextColor", "#c4fff3");
                builder.set(selector + "#Name.Style.RenderBold", true);
                builder.set(selector + "#You.Text", "YOU");
            }
            index++;
        }
    }

    private static String number(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
