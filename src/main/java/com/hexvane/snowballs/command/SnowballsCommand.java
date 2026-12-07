package com.hexvane.snowballs.command;

import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.ui.SnowballLeaderboardPage;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** Both /snowballs and /snowballs leaderboard open the casual high-score board. */
public final class SnowballsCommand extends AbstractPlayerCommand {
    private final SnowballGame game;

    public SnowballsCommand(SnowballGame game, SnowballWorldService worlds) {
        this("snowballs", "snowballs.commands.snowballs.desc", game, worlds, true);
    }

    private SnowballsCommand(String name, String description, SnowballGame game, SnowballWorldService worlds, boolean root) {
        super(name, description);
        this.game = game;
        // Reading the public game board is available to every player.
        requireNoPermission();
        if (root) {
            addSubCommand(new SnowballsCommand("leaderboard", "snowballs.commands.leaderboard.desc", game, worlds, false));
            addSubCommand(new ResetSnowflakesCommand(game, worlds));
            addSubCommand(new ClearLeaderboardCommand(game));
        }
    }

    @Override
    protected void execute(@Nonnull CommandContext context, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, @Nonnull World world) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) return;
        game.register(playerRef.getUuid(), playerRef.getUsername());
        player.getPageManager().openCustomPage(ref, store, new SnowballLeaderboardPage(playerRef, game));
    }
}
