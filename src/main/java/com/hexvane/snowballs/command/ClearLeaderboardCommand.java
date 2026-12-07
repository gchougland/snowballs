package com.hexvane.snowballs.command;

import com.hexvane.snowballs.game.SnowballGame;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import javax.annotation.Nonnull;

/** Administrative reset; deliberately separate from the public leaderboard command. */
final class ClearLeaderboardCommand extends CommandBase {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private final SnowballGame game;

    ClearLeaderboardCommand(SnowballGame game) {
        super("clearleaderboard", "snowballs.commands.clearleaderboard.desc");
        this.game = game;
        requirePermission("snowballs.admin.clearleaderboard");
    }

    @Override
    protected void executeSync(@Nonnull CommandContext context) {
        // Clearing a shared board waits on the database, so it runs off the command thread.
        CompletableFuture.supplyAsync(() -> {
            try {
                return game.clearLeaderboard();
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        }).whenComplete((cleared, failure) -> {
            if (failure != null) {
                LOG.at(Level.SEVERE).withCause(failure).log("Could not persist Snowballs leaderboard reset");
                context.sendMessage(Message.translation("snowballs.chat.leaderboardClearFailed"));
                return;
            }
            context.sendMessage(Message.translation(game.isShared()
                ? "snowballs.chat.leaderboardClearedShared" : "snowballs.chat.leaderboardCleared").param("count", cleared));
        });
    }
}
