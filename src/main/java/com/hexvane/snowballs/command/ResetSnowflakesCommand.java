package com.hexvane.snowballs.command;

import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.logging.Level;
import javax.annotation.Nonnull;

/** Lets a player restart their own hunt without changing anyone else's collection. */
final class ResetSnowflakesCommand extends AbstractPlayerCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private final SnowballGame game;
    private final SnowballWorldService worlds;

    ResetSnowflakesCommand(SnowballGame game, SnowballWorldService worlds) {
        super("resetflakes", "snowballs.commands.resetflakes.desc");
        this.game = game;
        this.worlds = worlds;
        // Players may restart only their own hunt; there is no target-player argument.
        requireNoPermission();
    }

    @Override
    protected void execute(@Nonnull CommandContext context, @Nonnull Store<EntityStore> store,
                                     @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef,
                                     @Nonnull World world) {
        // Shared progress is cleared in the database, so the reply comes when that has finished.
        worlds.resetSnowflakeProgress(playerRef.getUuid()).whenComplete((cleared, failure) -> {
            if (failure != null) {
                LOG.at(Level.SEVERE).withCause(failure).log("Could not persist snowflake reset for %s", playerRef.getUuid());
                context.sendMessage(Message.translation("snowballs.chat.flakesResetFailed"));
                return;
            }
            game.collectionProgress(playerRef.getUuid(), 0, worlds.totalSnowflakes(world), System.currentTimeMillis());
            context.sendMessage(Message.translation("snowballs.chat.flakesReset").param("count", cleared));
        });
    }
}
