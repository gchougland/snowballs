package com.hexvane.snowballs.ui;

import com.hexvane.snowballs.game.SnowballGame;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;

/** Native UI sprites animate locally; short score punches use bounded style/anchor updates. */
public final class SnowballHud extends CustomUIHud {
    public static final String KEY = "snowballs:play";
    private Display previous;
    private Motion previousMotion;
    private long lastHit = Long.MIN_VALUE;
    private long pulseStarted = Long.MIN_VALUE;

    public SnowballHud(PlayerRef playerRef) { super(playerRef, KEY, 4); }

    @Override protected void build(@Nonnull UICommandBuilder builder) {
        builder.append("Snowballs/PlayHud.ui");
        for (int i = 0; i < 3; i++) builder.append("#RivalRows", "Snowballs/RivalRow.ui");
    }

    public void refresh(SnowballGame.Snapshot state, long now) {
        if (state.combo() > 0) {
            long hitAt = now - (SnowballGame.COMBO_TIMEOUT_MS - state.comboRemainingMillis());
            if (hitAt != lastHit) { lastHit = hitAt; pulseStarted = now; }
        }
        String color = state.combo() >= 20 ? "#75baff" : state.combo() >= 10 ? "#70ecff"
            : state.combo() >= 7 ? "#a3f4ff" : state.combo() >= 4 ? "#91f4e1" : "#d9f6ff";
        String heat = state.combo() >= 20 ? "UNSTOPPABLE" : state.combo() >= 10 ? "FROSTFIRE"
            : state.combo() >= 7 ? "ICE COLD" : state.combo() >= 4 ? "ON A ROLL" : "SNOWBALL COMBO";
        // Show every award without wrapping a long string beyond the achievement area.
        int pages = Math.max(1, (state.tricks().size() + 2) / 3);
        int page = lastHit == Long.MIN_VALUE ? 0 : Math.min(pages - 1, (int)(Math.max(0, now - lastHit) / 800));
        String tricks = state.tricks().stream().skip(page * 3L).limit(3)
            .map(trick -> trick.label() + "  +" + trick.bonus()).collect(Collectors.joining("\n"));
        String snowman = state.snowmanRemainingMillis() > 0
            ? "SNOWMAN!  " + ((state.snowmanRemainingMillis() + 999) / 1_000) + "s" : "";
        String collection = state.showSnowflakes() ? state.snowflakesFound() + " / " + state.snowflakesTotal() : "";
        boolean showingRound = state.combo() == 0 && state.finishedCombo() > 0;
        Display display = new Display(state.combo() + "x", Integer.toString(showingRound ? state.finishedScore() : state.projectedScore()),
            tricks, showingRound ? state.finishedCombo() + " HIT COMBO BANKED" : "", snowman, collection,
            (int)Math.round(300 * state.comboRemainingMillis() / (double)SnowballGame.COMBO_TIMEOUT_MS),
            state.rivalries(), Math.min(3, state.snow()), state.combo() > 0 || showingRound || !tricks.isEmpty(),
            state.combo() > 0, state.combo() >= 10, showingRound ? "ROUND COMPLETE" : heat,
            showingRound ? "#a1f3d9" : color);
        double t = state.combo() > 0 && pulseStarted != Long.MIN_VALUE ? (now - pulseStarted) / 550.0 : 1;
        double punch = t >= 0 && t < 1 ? Math.exp(-4 * t) * Math.cos(t * Math.PI * 3) : 0;
        int wobble = t >= 0 && t < 1 ? (int)Math.round(5 * Math.sin(t * Math.PI * 5) * (1 - t)) : 0;
        Motion motion = new Motion(64 + (int)Math.round(16 * punch), 8 + wobble, 21 - (int)Math.round(5 * punch));
        if (display.equals(previous) && motion.equals(previousMotion)) return;
        UICommandBuilder builder = new UICommandBuilder();
        if (!display.equals(previous)) {
            builder.set("#ComboPanel.Visible", display.showCombo());
            builder.set("#ComboMotion.Visible", display.active());
            builder.set("#Combo.Text", display.combo());
            builder.set("#Combo.Style.TextColor", display.color());
            builder.set("#ComboWord.Style.TextColor", display.color());
            builder.set("#Heat.Text", display.heat());
            builder.set("#Heat.Style.TextColor", display.color());
            builder.set("#ProjectedScore.Text", display.score());
            builder.set("#Tricks.Text", display.tricks());
            builder.set("#TrickPanel.Visible", !display.tricks().isEmpty());
            builder.set("#Round.Text", display.round());
            builder.set("#Round.Visible", !display.round().isEmpty());
            builder.set("#ComboTimerTrack.Visible", display.active());
            Anchor fill = new Anchor();
            fill.setLeft(Value.of(0)); fill.setTop(Value.of(0)); fill.setHeight(Value.of(4));
            fill.setWidth(Value.of(Math.max(0, display.timerWidth())));
            builder.setObject("#ComboTimerFill.Anchor", fill);
            builder.set("#ComboTimerFill.Background", display.color());
            builder.set("#ComboFlames.Visible", display.fire());
            builder.set("#RivalsPanel.Visible", !display.rivalries().isEmpty());
            if (previous == null || previous.rivalries().size() != display.rivalries().size()) {
                Anchor rivalsAnchor = new Anchor();
                rivalsAnchor.setRight(Value.of(36)); rivalsAnchor.setTop(Value.of(437));
                rivalsAnchor.setWidth(Value.of(330));
                rivalsAnchor.setHeight(Value.of(67 + 53 * display.rivalries().size()));
                builder.setObject("#RivalsPanel.Anchor", rivalsAnchor);
            }
            for (int i = 0; i < 3; i++) {
                String row = "#RivalRows[" + i + "]";
                boolean visible = i < display.rivalries().size();
                builder.set(row + ".Visible", visible);
                if (!visible) continue;
                var rival = display.rivalries().get(i);
                builder.set(row + " #OwnName.Text", rival.ownName());
                builder.set(row + " #OpponentName.Text", rival.opponentName());
                builder.set(row + " #OwnScore.Text", Integer.toString(rival.ownScore()));
                builder.set(row + " #OpponentScore.Text", Integer.toString(rival.opponentScore()));
                builder.set(row + " #OwnScore.Style.TextColor", rival.ownScore() >= rival.opponentScore() ? "#9ef2e0" : "#cde9f4");
                builder.set(row + " #OpponentScore.Style.TextColor", rival.opponentScore() > rival.ownScore() ? "#ffd593" : "#cde9f4");
            }
            builder.set("#Snowman.Text", display.snowman());
            builder.set("#Snowman.Visible", !display.snowman().isEmpty());
            builder.set("#CollectionCount.Text", display.collection());
            builder.set("#CollectionToast.Visible", !display.collection().isEmpty());
            builder.set("#Frost1.Visible", display.snow() == 1);
            builder.set("#Frost2.Visible", display.snow() == 2);
            builder.set("#Frost3.Visible", display.snow() == 3);
        }
        if (!motion.equals(previousMotion)) {
            builder.set("#Combo.Style.FontSize", motion.fontSize());
            Anchor anchor = new Anchor();
            anchor.setLeft(Value.of(motion.left())); anchor.setTop(Value.of(motion.top()));
            anchor.setWidth(Value.of(340)); anchor.setHeight(Value.of(86));
            builder.setObject("#ComboMotion.Anchor", anchor);
        }
        previous = display;
        previousMotion = motion;
        update(false, builder);
    }

    private record Motion(int fontSize, int left, int top) {}
    private record Display(String combo, String score, String tricks, String round, String snowman,
                           String collection, int timerWidth, List<SnowballGame.RivalryView> rivalries, int snow,
                           boolean showCombo, boolean active, boolean fire, String heat, String color) {}
}
