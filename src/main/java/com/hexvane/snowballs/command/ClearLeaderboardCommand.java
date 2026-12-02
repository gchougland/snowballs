package com.hexvane.snowballs.command;

import com.hexvane.snowballs.game.SnowballGame;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import java.io.IOException;
import javax.annotation.Nonnull;

/** Administrative reset; deliberately separate from the public leaderboard command. */
final class ClearLeaderboardCommand extends CommandBase {
    private static final System.Logger LOG = System.getLogger(ClearLeaderboardCommand.class.getName());
    private final SnowballGame game;

    ClearLeaderboardCommand(SnowballGame game) {
        super("clearleaderboard", "Clear every Snowballs high score and active combo");
        this.game = game;
        requirePermission("snowballs.admin.clearleaderboard");
    }

    @Override protected void executeSync(@Nonnull CommandContext context) {
        try {
            int cleared = game.clearLeaderboard();
            context.sendMessage(Message.raw("Snowballs leaderboard cleared: " + cleared
                + " player record(s). Active combos were reset; snowflake progress and rivalries were kept."));
        } catch (IOException failure) {
            LOG.log(System.Logger.Level.ERROR, "Could not persist Snowballs leaderboard reset", failure);
            context.sendMessage(Message.raw("Could not save the leaderboard reset. Records and active combos were kept; see the server log."));
        }
    }
}
