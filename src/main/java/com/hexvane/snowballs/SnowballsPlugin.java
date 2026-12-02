package com.hexvane.snowballs;

import com.hexvane.snowballs.command.SnowballsCommand;
import com.hexvane.snowballs.config.SnowballsConfig;
import com.hexvane.snowballs.config.SnowballsConfigFile;
import com.hexvane.snowballs.cosmetics.SantaHatService;
import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.throwing.*;
import com.hexvane.snowballs.ui.SnowballHudService;
import com.hexvane.snowballs.world.*;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.util.Config;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.*;
import java.util.logging.Level;
import javax.annotation.Nonnull;

public final class SnowballsPlugin extends JavaPlugin {
    private static SnowballsPlugin instance;
    private final Config<SnowballsConfig> config = withConfig("config", SnowballsConfig.CODEC);
    private SnowballGame game;
    private SnowballWorldService worlds;
    private SnowballHudService hud;
    private SnowballCombat combat;
    private SantaHatService santaHats;
    private ScheduledExecutorService saving;

    public SnowballsPlugin(@Nonnull JavaPluginInit init) { super(init); instance = this; }
    public static SnowballsPlugin get() { return instance; }
    public SnowballCombat combat() { return combat; }

    @Override protected void setup() {
        // withConfig loads before setup; only create defaults when no file exists.
        var settings = config.get();
        var configPath = getDataDirectory().resolve("config.json");
        if (!Files.exists(configPath)) {
            config.save().join();
            getLogger().atInfo().log("Created default Snowballs config at %s", configPath);
        }
        try {
            SnowballsConfigFile.appendMissingSettings(configPath, settings);
            game = new SnowballGame(getDataDirectory());
            worlds = new SnowballWorldService(getDataDirectory(), (player, key, found, total, now) -> {
                game.collectionProgress(player, found, total, now);
                if (total > 0 && found == total) {
                    var winner = Universe.get().getPlayer(player);
                    if (winner != null) winner.sendMessage(Message.raw("All hidden snowflakes found! Santa hat unlocked.").color("#bdefff"));
                }
            }, settings.getSnowballsPerPile());
        } catch (IOException e) { throw new IllegalStateException("Could not load Snowballs config or player data", e); }
        hud = new SnowballHudService(game);
        santaHats = new SantaHatService();
        combat = new SnowballCombat(game, worlds, hud, santaHats, settings.isArcPreviewEnabled());
        SnowballPlayerLifecycleSystem.attach(this, combat, game, hud, santaHats);
        getCodecRegistry(Interaction.CODEC).register("Snowballs_Charging", SnowballChargingInteraction.class, SnowballChargingInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register("Snowballs_Throw", SnowballThrowInteraction.class, SnowballThrowInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register("Snowballs_Impact", SnowballImpactInteraction.class, SnowballImpactInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register("Snowballs_Pile_Use", SnowballPileUseInteraction.class, SnowballPileUseInteraction.CODEC);
        getEntityStoreRegistry().registerSystem(new SnowballBlockPlaceSystem(worlds));
        getEntityStoreRegistry().registerSystem(new SnowballBlockBreakSystem(worlds));
        getEntityStoreRegistry().registerSystem(new SnowballTickSystem(combat, worlds));
        getCommandRegistry().registerCommand(new SnowballsCommand(game, worlds));
    }

    @Override protected void start() {
        saving = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "Snowballs-Save"); thread.setDaemon(true); return thread;
        });
        saving.scheduleWithFixedDelay(() -> {
            try { game.tick(System.currentTimeMillis()); game.save(); }
            catch (Exception e) { getLogger().at(Level.SEVERE).withCause(e).log("Could not save Snowballs leaderboard"); }
        }, 10, 10, TimeUnit.SECONDS);
        getLogger().atInfo().log("Snowballs is ready. Use /snowballs to see the leaderboard.");
    }

    @Override protected void shutdown() {
        if (saving != null) saving.shutdown();
        if (combat != null && Universe.get() != null) {
            for (var world : Universe.get().getWorlds().values()) {
                world.execute(() -> {
                    var store = world.getEntityStore().getStore();
                    combat.restoreWorld(store);
                    santaHats.restoreWorld(store);
                    for (var ref : world.getPlayerRefs()) {
                        if (ref.getReference() == null || !ref.getReference().isValid()) continue;
                        var player = store.getComponent(ref.getReference(), Player.getComponentType());
                        if (player != null) hud.remove(player, ref);
                    }
                });
            }
        }
        if (worlds != null) worlds.close();
        if (game != null) {
            game.finishAll(System.currentTimeMillis());
            try { game.save(); }
            catch (IOException e) { getLogger().at(Level.SEVERE).withCause(e).log("Could not save Snowballs leaderboard on shutdown"); }
        }
    }
}
