package com.hexvane.snowballs.ui;

import com.hexvane.snowballs.game.SnowballGame;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/** Creates and refreshes each player's Snowballs HUD. */
public final class SnowballHudService {
    private final SnowballGame game;

    public SnowballHudService(SnowballGame game) {
        this.game = game;
    }

    /** Call on the player's world thread. The HUD sends only changed display values. */
    public void update(Player player, PlayerRef playerRef, long now) {
        game.register(playerRef.getUuid(), playerRef.getUsername());
        SnowballHud hud;
        if (player.getHudManager().getCustomHud(SnowballHud.KEY) instanceof SnowballHud existing) {
            hud = existing;
        } else {
            hud = new SnowballHud(playerRef);
            player.getHudManager().addCustomHud(playerRef, hud);
        }
        hud.refresh(game.snapshot(playerRef.getUuid(), now), now);
    }

    public void remove(Player player, PlayerRef playerRef) {
        player.getHudManager().removeCustomHud(playerRef, SnowballHud.KEY);
    }
}
