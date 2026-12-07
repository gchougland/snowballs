package com.hexvane.snowballs.ui;

import com.hexvane.snowballs.SnowballAssets;
import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.game.TrickShot;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/** Native UI sprites animate locally; short score punches use bounded style/anchor updates. */
public final class SnowballHud extends CustomUIHud {
    public static final String KEY = "snowballs:play";
    private static final int RIVAL_ROWS = 3;
    private static final int TRICKS_PER_PAGE = 3;
    private static final long TRICK_PAGE_MS = 800;
    private static final long PULSE_MS = 550;
    private static final int TIMER_WIDTH = 300;
    private Display previous;
    private Motion previousMotion;
    private int previousTimerWidth = -1;
    private long lastHit = Long.MIN_VALUE;
    private long pulseStarted = Long.MIN_VALUE;

    public SnowballHud(PlayerRef playerRef) {
        super(playerRef, KEY, 4);
    }

    @Override
    protected void build(@Nonnull UICommandBuilder builder) {
        builder.append(SnowballAssets.HUD_UI);
        for (int i = 0; i < RIVAL_ROWS; i++) builder.append("#RivalRows", SnowballAssets.RIVAL_ROW_UI);
    }

    public void refresh(SnowballGame.Snapshot state, long now) {
        if (state.combo() > 0) {
            long hitAt = now - (SnowballGame.COMBO_TIMEOUT_MS - state.comboRemainingMillis());
            if (hitAt != lastHit) {
                lastHit = hitAt;
                pulseStarted = now;
            }
        }
        Heat heat = Heat.of(state.combo());
        // Show every award without wrapping a long string beyond the achievement area.
        int pages = Math.max(1, (state.tricks().size() + TRICKS_PER_PAGE - 1) / TRICKS_PER_PAGE);
        int page = lastHit == Long.MIN_VALUE ? 0 : Math.min(pages - 1, (int) (Math.max(0, now - lastHit) / TRICK_PAGE_MS));
        List<TrickShot> tricks = state.tricks().stream().skip((long) page * TRICKS_PER_PAGE).limit(TRICKS_PER_PAGE).toList();
        int snowmanSeconds = (int) ((state.snowmanRemainingMillis() + 999) / 1_000);
        String collection = state.showSnowflakes() ? state.snowflakesFound() + " / " + state.snowflakesTotal() : "";
        boolean showingRound = state.combo() == 0 && state.finishedCombo() > 0;
        Display display = new Display(state.combo() + "x",
            Integer.toString(showingRound ? state.finishedScore() : state.projectedScore()),
            tricks, showingRound ? state.finishedCombo() : 0, snowmanSeconds, collection,
            state.rivalries(), Math.min(3, state.snow()), state.combo() > 0 || showingRound || !tricks.isEmpty(),
            state.combo() > 0, state.combo() >= Heat.FROSTFIRE.minCombo,
            showingRound ? "snowballs.hud.roundComplete" : heat.translationKey,
            showingRound ? "#a1f3d9" : heat.color);
        double t = state.combo() > 0 && pulseStarted != Long.MIN_VALUE ? (now - pulseStarted) / (double) PULSE_MS : 1;
        double punch = t >= 0 && t < 1 ? Math.exp(-4 * t) * Math.cos(t * Math.PI * 3) : 0;
        int wobble = t >= 0 && t < 1 ? (int) Math.round(5 * Math.sin(t * Math.PI * 5) * (1 - t)) : 0;
        Motion motion = new Motion(64 + (int) Math.round(16 * punch), 8 + wobble, 21 - (int) Math.round(5 * punch));
        // The timer shrinks on every refresh during a combo; track it apart so that only its anchor is resent.
        int timerWidth = Math.max(0,
            (int) Math.round(TIMER_WIDTH * state.comboRemainingMillis() / (double) SnowballGame.COMBO_TIMEOUT_MS));
        if (display.equals(previous) && motion.equals(previousMotion) && timerWidth == previousTimerWidth) return;
        UICommandBuilder builder = new UICommandBuilder();
        if (!display.equals(previous)) {
            builder.set("#ComboPanel.Visible", display.showCombo());
            builder.set("#ComboMotion.Visible", display.active());
            builder.set("#Combo.Text", display.combo());
            builder.set("#Combo.Style.TextColor", display.color());
            builder.set("#ComboWord.Style.TextColor", display.color());
            builder.set("#Heat.Text", Message.translation(display.heatKey()));
            builder.set("#Heat.Style.TextColor", display.color());
            builder.set("#ProjectedScore.Text", display.score());
            builder.set("#Tricks.Text", tricksText(display.tricks()));
            builder.set("#TrickPanel.Visible", !display.tricks().isEmpty());
            builder.set("#Round.Text", Message.translation("snowballs.hud.comboBanked").param("count", display.bankedCombo()));
            builder.set("#Round.Visible", display.bankedCombo() > 0);
            builder.set("#ComboTimerTrack.Visible", display.active());
            // A plain string sent to Background is read as a texture path; colours go in a PatchStyle.
            builder.setObject("#ComboTimerFill.Background", new PatchStyle().setColor(Value.of(display.color())));
            builder.set("#ComboFlames.Visible", display.fire());
            builder.set("#RivalsPanel.Visible", !display.rivalries().isEmpty());
            if (previous == null || previous.rivalries().size() != display.rivalries().size()) {
                Anchor rivalsAnchor = new Anchor();
                rivalsAnchor.setRight(Value.of(36));
                rivalsAnchor.setTop(Value.of(437));
                rivalsAnchor.setWidth(Value.of(330));
                rivalsAnchor.setHeight(Value.of(67 + 53 * display.rivalries().size()));
                builder.setObject("#RivalsPanel.Anchor", rivalsAnchor);
            }
            for (int i = 0; i < RIVAL_ROWS; i++) {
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
            builder.set("#SnowmanText.Text", Message.translation("snowballs.hud.snowman").param("seconds", display.snowmanSeconds()));
            builder.set("#Snowman.Visible", display.snowmanSeconds() > 0);
            builder.set("#CollectionCount.Text", display.collection());
            builder.set("#CollectionToast.Visible", !display.collection().isEmpty());
            for (int level = 1; level <= 3; level++) builder.set("#Frost" + level + ".Visible", display.snow() == level);
        }
        if (timerWidth != previousTimerWidth) {
            Anchor fill = new Anchor();
            fill.setLeft(Value.of(0));
            fill.setTop(Value.of(0));
            fill.setHeight(Value.of(4));
            fill.setWidth(Value.of(timerWidth));
            builder.setObject("#ComboTimerFill.Anchor", fill);
        }
        if (!motion.equals(previousMotion)) {
            builder.set("#Combo.Style.FontSize", motion.fontSize());
            Anchor anchor = new Anchor();
            anchor.setLeft(Value.of(motion.left()));
            anchor.setTop(Value.of(motion.top()));
            anchor.setWidth(Value.of(340));
            anchor.setHeight(Value.of(86));
            builder.setObject("#ComboMotion.Anchor", anchor);
        }
        previous = display;
        previousMotion = motion;
        previousTimerWidth = timerWidth;
        update(false, builder);
    }

    /** One line per trick, such as "Long Shot  +75". */
    private static Message tricksText(List<TrickShot> tricks) {
        List<Message> lines = new ArrayList<>();
        for (TrickShot trick : tricks) {
            if (!lines.isEmpty()) lines.add(Message.raw("\n"));
            lines.add(Message.translation("snowballs.hud.trick")
                .param("name", Message.translation(trick.translationKey())).param("bonus", trick.bonus()));
        }
        return Message.join(lines.toArray(Message[]::new));
    }

    /** The combo's label and colour, rising with its length. */
    private enum Heat {
        UNSTOPPABLE(20, "unstoppable", "#75baff"),
        FROSTFIRE(10, "frostfire", "#70ecff"),
        ICE_COLD(7, "iceCold", "#a3f4ff"),
        ON_A_ROLL(4, "onARoll", "#91f4e1"),
        COMBO(0, "combo", "#d9f6ff");

        final int minCombo;
        final String translationKey;
        final String color;

        Heat(int minCombo, String key, String color) {
            this.minCombo = minCombo;
            this.translationKey = "snowballs.hud.heat." + key;
            this.color = color;
        }

        static Heat of(int combo) {
            for (Heat heat : values()) if (combo >= heat.minCombo) return heat;
            return COMBO;
        }
    }

    private record Motion(int fontSize, int left, int top) {}

    // Compared with the last one sent, so only changes go to the client.
    private record Display(String combo, String score, List<TrickShot> tricks, int bankedCombo, int snowmanSeconds,
                           String collection, List<SnowballGame.RivalryView> rivalries, int snow,
                           boolean showCombo, boolean active, boolean fire, String heatKey, String color) {}
}
