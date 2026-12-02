package com.hexvane.snowballs.command;

import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import javax.annotation.Nonnull;

/** Lets a player restart their own hunt without changing anyone else's collection. */
final class ResetSnowflakesCommand extends AbstractPlayerCommand {
    private static final System.Logger LOG = System.getLogger(ResetSnowflakesCommand.class.getName());
    private final SnowballGame game;
    private final SnowballWorldService worlds;

    ResetSnowflakesCommand(SnowballGame game, SnowballWorldService worlds) {
        super("resetflakes", "Clear your hidden snowflake progress in all worlds and remove your reward hat");
        this.game = game;
        this.worlds = worlds;
        // Players may restart only their own hunt; there is no target-player argument.
        requireNoPermission();
    }

    @Override protected void execute(@Nonnull CommandContext context, @Nonnull Store<EntityStore> store,
                                     @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef,
                                     @Nonnull World world) {
        try {
            int cleared = worlds.resetSnowflakeProgress(playerRef.getUuid());
            game.collectionProgress(playerRef.getUuid(), 0, worlds.totalSnowflakes(world), System.currentTimeMillis());
            context.sendMessage(Message.raw("Your snowflake hunt has been reset in all worlds (" + cleared
                + " collected snowflake(s) cleared). Your Santa hat reward is removed until you find them all again."));
        } catch (IOException failure) {
            LOG.log(System.Logger.Level.ERROR, "Could not persist snowflake reset for " + playerRef.getUuid(), failure);
            context.sendMessage(Message.raw("Could not finish saving your snowflake reset. Check the server log and try again."));
        }
    }
}
