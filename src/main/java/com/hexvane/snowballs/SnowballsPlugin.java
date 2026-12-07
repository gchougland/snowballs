package com.hexvane.snowballs;

import com.hexvane.snowballs.command.SnowballsCommand;
import com.hexvane.snowballs.config.SnowballsConfig;
import com.hexvane.snowballs.config.SnowballsConfigFile;
import com.hexvane.snowballs.cosmetics.SantaHatService;
import com.hexvane.snowballs.cosmetics.SnowmanCostume;
import com.hexvane.snowballs.game.LeaderboardStore;
import com.hexvane.snowballs.game.SnowballGame;
import com.hexvane.snowballs.storage.FileLeaderboardStore;
import com.hexvane.snowballs.storage.LeaderboardCache;
import com.hexvane.snowballs.storage.PostgresStorage;
import com.hexvane.snowballs.storage.RedisLeaderboardCache;
import com.hexvane.snowballs.throwing.SnowballChargingInteraction;
import com.hexvane.snowballs.throwing.SnowballCombat;
import com.hexvane.snowballs.throwing.SnowballImpactInteraction;
import com.hexvane.snowballs.throwing.SnowballPlayerLifecycleSystem;
import com.hexvane.snowballs.throwing.SnowballThrowInteraction;
import com.hexvane.snowballs.throwing.SnowballTickSystem;
import com.hexvane.snowballs.ui.SnowballHudService;
import com.hexvane.snowballs.util.Players;
import com.hexvane.snowballs.util.Throttle;
import com.hexvane.snowballs.world.SnowballBlockBreakSystem;
import com.hexvane.snowballs.world.SnowballBlockPlaceSystem;
import com.hexvane.snowballs.world.SnowballPileUseInteraction;
import com.hexvane.snowballs.world.SnowballWorldService;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.util.Config;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;

/** Entry point: wires the game rules, storage, systems, interactions and commands together. */
public final class SnowballsPlugin extends JavaPlugin {
    private static final long SAVE_INTERVAL_SECONDS = 10;
    private static SnowballsPlugin instance;

    private final Config<SnowballsConfig> config = withConfig("config", SnowballsConfig.CODEC);
    // While the database is down a warning would otherwise repeat every few seconds.
    private final Throttle sharedWarnings = new Throttle(60_000);
    private SnowballGame game;
    private SnowballWorldService worlds;
    private SnowballHudService hud;
    private SnowballCombat combat;
    private SantaHatService santaHats;
    private ScheduledExecutorService saving;
    // Null when the leaderboard and snowflake progress are kept in this server's files.
    private PostgresStorage database;

    public SnowballsPlugin(@Nonnull JavaPluginInit init) {
        super(init);
        instance = this;
    }

    /** The running plugin, for interactions the engine creates from asset files. */
    public static SnowballsPlugin get() {
        return instance;
    }

    public SnowballCombat combat() {
        return combat;
    }

    public SnowballWorldService worlds() {
        return worlds;
    }

    @Override
    protected void setup() {
        SnowballsConfig settings = config.get();
        Path configPath = getDataDirectory().resolve("config.json");
        try {
            // withConfig loads before setup; only create defaults when no file exists.
            if (!Files.exists(configPath)) {
                config.save().join();
                getLogger().atInfo().log("Created default Snowballs config at %s", configPath);
            }
            SnowballsConfigFile.appendMissingSettings(configPath);
            LeaderboardStore records = leaderboardFile();
            if (settings.usesPostgres()) {
                database = connectDatabase(settings, configPath);
                records = database;
            }
            game = new SnowballGame(records);
            worlds = new SnowballWorldService(getDataDirectory(), this::snowflakeCollected, settings.getSnowballsPerPile());
            if (database != null) {
                game.applyShared(database.board());
                importLeaderboardFile();
                worlds.useShared(database);
            }
        } catch (IOException failure) {
            if (database != null) database.close();
            throw new IllegalStateException("Could not load Snowballs config or player data: " + failure.getMessage(), failure);
        }
        hud = new SnowballHudService(game);
        santaHats = new SantaHatService();
        var costume = new SnowmanCostume();
        combat = new SnowballCombat(game, worlds, hud, santaHats, costume, settings.isArcPreviewEnabled());
        SnowballPlayerLifecycleSystem.attach(this, game, combat, costume, santaHats, worlds, this::playerJoined);
        var interactions = getCodecRegistry(Interaction.CODEC);
        interactions.register("Snowballs_Charging", SnowballChargingInteraction.class, SnowballChargingInteraction.CODEC);
        interactions.register("Snowballs_Throw", SnowballThrowInteraction.class, SnowballThrowInteraction.CODEC);
        interactions.register("Snowballs_Impact", SnowballImpactInteraction.class, SnowballImpactInteraction.CODEC);
        interactions.register("Snowballs_Pile_Use", SnowballPileUseInteraction.class, SnowballPileUseInteraction.CODEC);
        getEntityStoreRegistry().registerSystem(new SnowballBlockPlaceSystem(worlds));
        getEntityStoreRegistry().registerSystem(new SnowballBlockBreakSystem(worlds));
        getEntityStoreRegistry().registerSystem(new SnowballTickSystem(combat, worlds));
        getCommandRegistry().registerCommand(new SnowballsCommand(game, worlds));
        // Instances and other temporary worlds come and go; drop their projectile bookkeeping with them.
        getEventRegistry().registerGlobal(RemoveWorldEvent.class,
            event -> combat.forgetWorld(event.getWorld().getEntityStore().getStore()));
    }

    private FileLeaderboardStore leaderboardFile() {
        return new FileLeaderboardStore(getDataDirectory().resolve("leaderboard.json"));
    }

    private void snowflakeCollected(UUID player, int found, int total, long now) {
        game.collectionProgress(player, found, total, now);
        if (total <= 0 || found != total) return;
        var winner = Universe.get().getPlayer(player);
        if (winner != null) winner.sendMessage(Message.translation("snowballs.chat.huntComplete").color("#bdefff"));
    }

    private PostgresStorage connectDatabase(SnowballsConfig settings, Path configPath) throws IOException {
        LeaderboardCache cache = LeaderboardCache.NONE;
        if (!settings.getRedisUrl().isEmpty()) {
            // The cache is optional: a bad URL or missing Redis only means reading Postgres.
            try {
                cache = new RedisLeaderboardCache(settings.getRedisUrl(), settings.getTablePrefix());
            } catch (RuntimeException | LinkageError failure) {
                getLogger().at(Level.WARNING).log("Snowballs could not set up its Redis cache and will read Postgres instead: %s",
                    failure.getMessage());
            }
        }
        try {
            var storage = PostgresStorage.connect(new PostgresStorage.Settings(settings.getPostgresUrl(),
                settings.getPostgresUser(), settings.getPostgresPassword(), settings.getTablePrefix()), cache);
            // Never log the URL or user: either can carry credentials.
            getLogger().atInfo().log("Snowballs is sharing its leaderboard and snowflake progress through Postgres%s.",
                cache == LeaderboardCache.NONE ? "" : ", with a Redis leaderboard cache");
            return storage;
        } catch (IOException failure) {
            throw new IOException("Could not connect to the Snowballs Postgres database. Check PostgresUrl, PostgresUser and "
                + "PostgresPassword in " + configPath + ". Snowballs does not fall back to files, so servers never disagree.", failure);
        }
    }

    /** Copies records from this server's old leaderboard.json into the shared board once, then renames the file. */
    private void importLeaderboardFile() throws IOException {
        var legacy = leaderboardFile();
        if (!Files.exists(legacy.path())) return;
        var rows = legacy.load();
        database.save(rows, rows, game.epoch());
        Files.move(legacy.path(), legacy.path().resolveSibling("leaderboard.json.imported"), StandardCopyOption.REPLACE_EXISTING);
        getLogger().atInfo().log("Imported %d Snowballs record(s) from leaderboard.json into the shared leaderboard.", rows.size());
    }

    private void playerJoined(UUID player) {
        worlds.playerJoined(player);
        if (database == null) return;
        database.loadBest(player).whenComplete((stored, failure) -> {
            if (failure != null) warnShared(failure);
            else stored.ifPresent(row -> game.mergeStored(row.best(), row.epoch()));
        });
    }

    private void warnShared(Throwable failure) {
        if (sharedWarnings.tryAcquire()) {
            getLogger().at(Level.WARNING).log("Snowballs could not reach its shared storage; play continues and saves are retried: %s",
                failure.getMessage());
        }
    }

    @Override
    protected void start() {
        saving = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("Snowballs-Save").daemon().factory());
        saving.scheduleWithFixedDelay(this::periodicSave, SAVE_INTERVAL_SECONDS, SAVE_INTERVAL_SECONDS, TimeUnit.SECONDS);
        getLogger().atInfo().log("Snowballs is ready. Use /snowballs to see the leaderboard.");
    }

    // Every step catches Throwable: an error escaping here would silently end this repeating task for good.
    private void periodicSave() {
        try {
            game.tick(System.currentTimeMillis());
            game.save();
        } catch (Throwable failure) {
            getLogger().at(Level.SEVERE).withCause(failure).log("Could not save Snowballs leaderboard");
        }
        if (database != null) {
            // Retry unsaved finds and pick up other servers' records and leaderboard clears.
            try {
                database.flushSoon();
                game.applyShared(database.board());
            } catch (Throwable failure) {
                warnShared(failure);
            }
        }
        try {
            Set<World> loaded = Set.copyOf(Universe.get().getWorlds().values());
            combat.pruneWorlds(loaded);
            worlds.pruneVisuals(loaded.stream().map(world -> world.getWorldConfig().getUuid()).collect(Collectors.toSet()));
        } catch (Throwable failure) {
            getLogger().at(Level.WARNING).withCause(failure).log("Could not prune unloaded Snowballs worlds");
        }
    }

    @Override
    protected void shutdown() {
        if (saving != null) saving.shutdown();
        if (combat != null && Universe.get() != null) {
            for (var world : Universe.get().getWorlds().values()) world.execute(() -> restoreWorld(world));
        }
        if (worlds != null) worlds.close();
        if (game != null) {
            game.finishAll(System.currentTimeMillis());
            try {
                game.save();
            } catch (IOException failure) {
                getLogger().at(Level.SEVERE).withCause(failure).log("Could not save Snowballs leaderboard on shutdown");
            }
        }
        if (database != null) database.close();
    }

    /** Takes off costumes and hats and removes HUDs, leaving players as they were before the plugin. */
    private void restoreWorld(World world) {
        var store = world.getEntityStore().getStore();
        combat.restoreWorld(store);
        santaHats.restoreWorld(store);
        Players.forEachIn(store, (playerRef, ref) -> {
            var player = store.getComponent(ref, Player.getComponentType());
            if (player != null) hud.remove(player, playerRef);
        });
    }
}
