package com.hexvane.snowballs.ui;

import com.hexvane.snowballs.SnowballAssets;
import com.hexvane.snowballs.game.PersonalBest;
import com.hexvane.snowballs.game.SnowballGame;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.entity.entities.player.pages.BasicCustomUIPage;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.Locale;
import javax.annotation.Nonnull;

/** The /snowballs page: the player's own bests and the top 100 records. */
public final class SnowballLeaderboardPage extends BasicCustomUIPage {
    private static final int ROWS = 100;
    private static final String[] MEDALS = {"#e8c77c", "#bed3e5", "#d8a47b"};
    private final SnowballGame game;

    public SnowballLeaderboardPage(PlayerRef playerRef, SnowballGame game) {
        super(playerRef, CustomPageLifetime.CanDismiss);
        this.game = game;
    }

    @Override
    public void build(@Nonnull UICommandBuilder builder) {
        builder.append(SnowballAssets.LEADERBOARD_UI);
        PersonalBest own = game.personalBest(playerRef.getUuid());
        builder.set("#PersonalCombo.Text", number(own.highestCombo()) + "x");
        builder.set("#PersonalScore.Text", number(own.highestScore()));
        var rows = game.leaderboard();
        builder.set("#Empty.Visible", rows.isEmpty());
        int shown = Math.min(rows.size(), ROWS);
        builder.set("#RecordCount.Text", rows.size() > shown
            ? Message.translation("snowballs.leaderboard.topOf").param("shown", shown).param("total", number(rows.size()))
            : Message.translation(shown == 1 ? "snowballs.leaderboard.onePlayer" : "snowballs.leaderboard.players")
                .param("count", shown));
        int index = 0;
        for (var row : rows.subList(0, shown)) {
            builder.append("#Rows", SnowballAssets.LEADERBOARD_ROW_UI);
            String rowSelector = "#Rows[" + index + "]";
            String selector = rowSelector + " ";
            builder.set(selector + "#Rank.Text", Integer.toString(index + 1));
            builder.set(selector + "#Name.Text", row.name());
            builder.set(selector + "#BestCombo.Text", number(row.highestCombo()) + "x");
            builder.set(selector + "#BestScore.Text", number(row.highestScore()));
            if (index < MEDALS.length) {
                String medal = MEDALS[index];
                builder.setObject(selector + "#RankFrame.Background", color(medal));
                builder.set(selector + "#Rank.Style.TextColor", medal);
                builder.setObject(selector + "#RankFill.Background", color("#2a3039"));
                builder.setObject(selector + "#Accent.Background", color(medal));
            }
            if (row.uuid().equals(playerRef.getUuid())) {
                builder.setObject(rowSelector + ".Background", color("#6caaa9"));
                builder.setObject(selector + "#RowFill.Background", color("#1e3c48"));
                builder.setObject(selector + "#Accent.Background", color("#a3f3e7"));
                builder.set(selector + "#Name.Style.TextColor", "#c4fff3");
                builder.set(selector + "#Name.Style.RenderBold", true);
                builder.set(selector + "#You.Text", Message.translation("snowballs.leaderboard.you"));
            }
            index++;
        }
    }

    /** A plain string sent to Background is read as a texture path; colours go in a PatchStyle. */
    private static PatchStyle color(String hex) {
        return new PatchStyle().setColor(Value.of(hex));
    }

    private static String number(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
