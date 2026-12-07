# Snowballs

A Hytale mod for casual snowball fights: charged arcing throws, snow clouds, trick shots, growing snowballs, personal snowflake hunts, and spontaneous rivalries.

Version: **0.1.5**. Manifest compatibility: **`>=0.8.0-pre.8 <0.9.0`**. This project targets the **pre-release** update channel (tested on 0.8.0-pre.8) and its native carryable-block mechanics. Use matching pre-release clients and server assets.

## Build and run

Install the Hytale pre-release game through the launcher. The project uses Java 25, the Gradle wrapper, and the `hytale-mod` Gradle plugin. The Java toolchain resolver can provision Java 25 when necessary.

From this project directory in PowerShell:

```powershell
.\gradlew.bat build
.\gradlew.bat runServerNoSync
```

The release artifact is `build/libs/Snowballs-0.1.5.jar`. For another server, replace the previous Snowballs JAR in that server's `mods` directory and restart it. The JAR includes the mod asset pack; it does not package Hytale server classes.

| Task | Behavior |
| --- | --- |
| `runServer` | Runs the pre-release development server, then runs `syncAssets` after it stops. |
| `syncAssets` | Copies `build/resources/main` back into `src/main/resources`, excluding `manifest.json`. This preserves assets edited through the game, and can overwrite source assets with the build copy. |
| `runServerNoSync` | Uses the same server classpath, arguments, environment, Java launcher, and working directory without copying assets back on exit. |
| `test` | Runs the gameplay, throw-math, persistence and shared-storage tests. The storage tests start a temporary embedded Postgres. |
| `validateAssets` | Loads the mod and assets with the installed pre-release server in an isolated build directory, validates, then exits. |
| `verifyReleaseJar` | Checks for the manifest and prevents bundling server classes, nested JARs or unrelocated libraries. Also part of `check`. |

The release JAR bundles the Postgres and Redis drivers, relocated under `com.hexvane.snowballs.lib` so they cannot clash with another plugin's copies. Deploy `Snowballs-<version>.jar`, not the `-plain` JAR.

## Get started

With the normal Hytale give-command permission, run these commands in player chat:

```text
/give Snowballs_Snowball --quantity=100
/give Snowballs_Pile --quantity=8
/give Snowballs_Secret_Snowflake --quantity=8
/give Snowballs_Big_Snowball
/give Snowballs_Packed_Snowball
/snowballs leaderboard
```

`/snowballs` also opens the leaderboard. All players can open it. It shows their personal best and the top 100 players, ordered by highest round score, then highest combo, then name. Records are shared across this server's worlds.

Place piles with normal block placement. Use a pile through the **Use** input shown on screen, normally **F**, to receive **8 snowballs by default**; `SnowballsPerPile` configures the quantity from 1 to 100. The pile returns to the same position and rotation after **20 seconds**. Breaking a pile normally does not schedule a respawn. A block placed in the vacant spot takes priority over the returning pile.

`/snowballs resetflakes` clears your collected snowflakes in **every saved world**, including worlds that are not loaded, and revokes your Santa hat reward. Placed markers and other players' progress remain intact. You can then collect the snowflakes again.

`/snowballs clearleaderboard` clears everyone's leaderboard records and cancels pending combo rounds so an old round cannot restore a cleared score. This administrative command requires `snowballs.admin.clearleaderboard`. Reopen the leaderboard after clearing to view the fresh board.

## Throw controls

The mod uses the player's existing input bindings. **Primary** is normally left mouse, **Secondary** right mouse, and **Jump** Space; use your configured Crouch/Sneak and Sprint bindings.

| Input | Result |
| --- | --- |
| Click Primary or Secondary with an inventory snowball | Normal arcing throw. |
| Hold either throw input, then release | Charge through nine strengths over 1.2 seconds. You may keep holding a full charge. |
| Crouch/Sneak while releasing | Slower, higher underhand lob. |
| Sprint while releasing | Faster, flatter fastball that still falls under gravity. |
| Jump while releasing | Small upward bonus, plus a share of your movement velocity. |
| Look steeply down while releasing | Downward snowball slam. |
| Use a fully grown packed snowball | Pick it up with the game's native carry mechanic. |
| Primary while carrying it | Charge and throw the packed snowball. |
| Secondary while carrying it | Place the packed snowball down. |

Downward aim takes priority over crouching, which takes priority over sprinting. Charge still affects each style. Shots inherit 55% of player velocity, capped before inheritance, and carry pale crossed ribbons and drifting snow along their real flight path. Normal throws consume one snowball. Inventory snowballs and secret snowflakes stack to 100; inventory big snowballs stack to one.

With `EnableArcPreview` enabled, the charging player sees an aiming arc made of small, flat ice-white rectangles, spaced 1.5 blocks apart. This optional guide is **off by default**. Their size and opacity remain constant; there is no glow or large impact ring, and markers within two blocks of the launch position are omitted to keep the view clear. The guide refreshes with aim, charge tier, crouch/sprint, and movement using the same launch calculation as release, plus the projectile's gravity and air drag. Native swept hitboxes stop it at terrain or another player. It previews up to six seconds or roughly 64 blocks of travel, and disappears within 0.2 seconds of releasing, canceling, or switching items. It predicts current target positions and air flight; moving targets and water can change the eventual impact. Big snowballs play the explosive barrel's heavy-throw windup for 0.633 seconds before release; turning or moving during that windup changes the final throw.

## Hits, snow, and rivalries

Snowballs apply small knockback without dealing health damage. Head hits use a larger snow burst and a separate chime. Two mod snowballs meeting in flight disappear into one snow poof, including big snowballs.

The first three hits build a frost border around the target's screen while keeping the center clear. The **fourth hit** turns their visible model into a static snowman for **10 seconds**. The snowman is rendered at twice its original size, with player-sized collision and camera height. Further hits during that transformation do not extend it. Ordinary snow accumulation begins melting after **12 seconds** without a new hit, losing one layer every **2 seconds** afterward.

A hit starts a rivalry between those two players, announced only to them: “Gibson started a snowball fight with Bob!” Their HUD shows a temporary pair score. Each pair expires quietly **20 seconds** after its last hit. Other opponents create separate pairs; the HUD shows the three most recently active rivalries. There are no teams, queues, or arenas.

## Combos and scoring

**A miss never resets a combo.** Successful player hits extend it. After **4.5 seconds without a successful player hit**, the round banks its score and shows the result briefly. Hitting terrain, snowflakes, or another projectile does not add to or refresh the combo.

The combo counter floats over the world without a background. Each hit gives its title a brief size pulse and wobble. Its colors shift through mint and ice blue; at 10 hits animated blue frostfire appears, and at 20 the title becomes `UNSTOPPABLE`. A graphical bar shows the remaining combo time. Rivalry cards and collection notices use snowflake images instead of font symbols. The leaderboard has framed personal-best cards, ranked badges, and a highlighted row for the viewing player.

```text
round score = round((100 × hits + trick bonuses) × (1 + 0.15 × (hits − 1)))
```

Two ordinary hits are worth **230** points. Three hits containing one Bullseye are worth **553**. Highest combo updates as it grows; highest score updates when a round is banked. Orderly server shutdown also banks active rounds.

| Trick | Condition | Bonus |
| --- | --- | ---: |
| Long Shot | Impact is at least 20 blocks from the launch position. | 75 |
| Skyball | Projectile has been airborne for at least 2 seconds. | 100 |
| Air Shot | Shooter is jumping/falling when the snowball hits. | 50 |
| Airborne Target | Target is jumping/falling when hit. | 75 |
| Double Hit | The second player hit by the same projectile; achievable with a packed snowball's area burst. | 150 |
| Return Fire | Hit that opponent within 5 seconds after they hit you. | 100 |
| Bullseye | Normal snowball impacts the upper 23% of the target's current bounding box. | 125 |

Applicable tricks stack and show beside the combo for 2.5 seconds. Flying, swimming, and climbing do not count as airborne tricks. Big snowballs award one hit per affected opponent, with Double Hit awarded once on the second target. Their area burst does not award Bullseye.

## Splats and packed snowballs

Block hits leave temporary white splat particles oriented to the surface. Ground hits can also create a small snow mound in an empty adjacent cell. Each further nearby hit grows it one stage, up to a roughly block-sized packed snowball on stage eight.

Mounds last **15 seconds** at stage one. Each stage adds **10 seconds**, up to **85 seconds** at stage eight, refreshed on subsequent hits. There is a limit of 256 tracked mounds per world. Mounds expire only while their original mod block is still present; player replacement blocks are preserved.

The fully grown snowball can be carried, placed, and thrown. It flies more slowly and bursts into a large snow cloud affecting other players within **4 blocks**, with stronger knockback. Solid cover shields targets. The burst does not destroy terrain or damage health.

## Place secret snowflakes

Give yourself `Snowballs_Secret_Snowflake`, select it, and place it normally while Snowballs is running. Secret snowflakes have **no block-support requirement** and remain floating in midair when neighboring blocks are removed. Normal placement can use a temporary adjacent block that you remove afterward. The marker itself has invisible geometry; the mod sends two perpendicular spinning snowflake particles and smaller orbiting flakes to nearby players who have not found it.

Placement adds a new collectible identity to that world's total. A snowball passing through it collects it for its thrower, plays the collection sound, and displays **found / total** for 2.5 seconds. The marker block remains in place, so another player can find it independently. Each eligible player receives one continuous snowflake effect; collecting it immediately cancels only that player's effect. Effects appear within 50 blocks and remain until 55 blocks to avoid flickering at the range boundary. Removing a marker, leaving its world, or disconnecting clears the corresponding effect.

Breaking a marker removes it from the total and removes that identity from collected counts. Replacing it creates a new collectible, even at the same coordinates. Registration currently comes from normal player placement events: marker blocks introduced solely by prefab import, direct world edits, or a different plugin need to be placed again through that route to enter the registry.

Successfully collecting the last hidden snowflake in a **nonempty world hunt** unlocks a Santa hat. The reward is saved for your player UUID and automatically applied while you are on this server, including after reconnecting, restarting, or entering another world. It uses the game's native red `SantaHat.Red` cosmetic. Your normal head cosmetic returns when the reward is cleared; the server reward does not change your account's global cosmetic selection.

An earned hat remains unlocked if the builder later adds or removes snowflakes. Removing an uncollected marker does not itself grant a reward. On upgrade, existing progress that already completes a nonempty world hunt earns the reward once. During a snowman transformation the hat is hidden, then returns when your player model is restored. Use `/snowballs resetflakes` to revoke the reward and restart your hunts.

## Persistence and tuning

Data lives under the server working directory at `mods/Hexvane_Snowballs/` (normally `run/mods/Hexvane_Snowballs/` during development).

| File | Stored data |
| --- | --- |
| `leaderboard.json` | `version`, `players`; each row contains `uuid`, `name`, `highestCombo`, and `highestScore`. |
| `worlds/<world-uuid>.properties` | World-local marker identities, collected identities and earned Santa hat rewards per player, pending pile respawns, and mound expiry. With Postgres storage, player finds and rewards live in the database instead (see below). |

World-property keys are `format=2`, `flake.x,y,z=<collectible UUID>`, `found.<player UUID>=<comma-separated collectible UUIDs>`, `completed.<player UUID>=true`, `pile.x,y,z=<respawn epoch milliseconds>,<rotation>`, and `splat.x,y,z=<stage>,<expiry epoch milliseconds>`. Data is saved through temporary files and atomic replacement where supported. Leaderboard changes save every 10 seconds; dirty world data saves approximately every 5 seconds and on shutdown. Earning a reward, resetting progress, and clearing the leaderboard save immediately. Saved worlds are read at startup so rewards and resets include unloaded worlds. Unloaded chunks retain timers and are reconciled after loading. Active rivalry and frost state are transient.

The mod creates `mods/Hexvane_Snowballs/config.json` inside the server directory on first start (`run/mods/Hexvane_Snowballs/config.json` for the Gradle development server). The defaults are:

```json
{
  "EnableArcPreview": false,
  "SnowballsPerPile": 8,
  "Storage": "File",
  "PostgresUrl": "jdbc:postgresql://localhost:5432/hytale",
  "PostgresUser": "",
  "PostgresPassword": "",
  "TablePrefix": "hexvane_snowballs_",
  "RedisUrl": ""
}
```

Restart the server after changing this file. `EnableArcPreview: true` enables the aiming guide while charging both normal and big snowballs; charge strength, release behavior, and flight trails remain available with either setting. `SnowballsPerPile` must be an integer from **1 to 100**. Startup adds missing settings while preserving existing choices, including an explicitly enabled arc preview. This project's local development config has its arc preview set to false.

### Sharing the leaderboard across servers

With `"Storage": "Postgres"`, every server pointing at the same database shares one leaderboard and one snowflake hunt. Players keep their records, finds and Santa hat when they move between servers.

- **Connection:** `PostgresUrl`, `PostgresUser` and `PostgresPassword`. The `SNOWBALLS_POSTGRES_PASSWORD` environment variable overrides the password, so it can stay out of the file.
- **Tables:** the mod creates `<prefix>meta`, `<prefix>leaderboard`, `<prefix>snowflakes` and `<prefix>completions` itself. `TablePrefix` defaults to `hexvane_snowballs_` and may contain only lowercase letters, digits and underscores.
- **Redis (optional):** set `RedisUrl` (for example `redis://:password@host:6379/0`) to cache the top 100 for 5 seconds under `hexvane:snowballs:leaderboard`, so servers do not each query Postgres for it. Postgres stays the source of truth; if Redis is down, servers read Postgres.
- **Startup:** if the database cannot be reached, Snowballs does not start and logs why. It never falls back to files, so two servers can never disagree. Once running, a database outage does not stop play: records and finds are kept and retried.
- **Moving from files:** on the first Postgres start, each server copies its `leaderboard.json` into the database (keeping each player's best values) and renames it `leaderboard.json.imported`. Finds and earned hats in `worlds/*.properties` are copied too and then removed from those files, which keep only the course layout, piles and splats. Doing this on several servers merges their data.
- **Snowflakes are matched by world UUID and block position.** Servers running copies of the same world folder, such as containers built from one world template, share one hunt. Copy `mods/Hexvane_Snowballs/worlds/<world-uuid>.properties` along with the world: it holds where the snowflakes are. A different map is a separate hunt. Replacing a snowflake at the same spot keeps it found.
- **Clearing:** `/snowballs clearleaderboard` clears the board for every server. Other servers drop their pending combos within about 10 seconds. `/snowballs resetflakes` clears the player's finds everywhere.

Gameplay never waits on the database. Records are written every 10 seconds, finds right away in the background, and a player's data loads in the background when they join; their Santa hat appears once it has loaded.

These are the remaining source tuning points:

| Location | Keys or values |
| --- | --- |
| `game/SnowballGame.java` | Combo, rivalry, return-fire, snowman and melt timings, trick thresholds, and `calculateScore`. |
| `game/TrickShot.java` | Point bonuses for all seven tricks. |
| `throwing/ThrowMath.java` | Speed/lift curves, style priority, `SLAM_PITCH`, `MOMENTUM_SHARE`, `MAX_MOMENTUM`, `AIRBORNE_LIFT`. |
| `throwing/SnowballCombat.java` | `BIG_PUFF_RADIUS_SQUARED`, knockback, `HEADSHOT_HEIGHT`, `PROJECTILE_LIFETIME_MS`, `MAX_ACTIVE_PER_PLAYER`, `THROW_COOLDOWN_MS`. |
| `world/SnowballWorldService.java` | `PILE_RESPAWN_MILLIS`, `MAX_SPLATS`, `splatLifetime`, snowflake visibility range and hit radius. |
| `Server/Languages/en-US/snowballs.lang` | Every player-facing text: item names, chat, HUD, leaderboard, trick names and command descriptions. |
| `Server/Item/RootInteractions/Snowballs/` | Charging `Next` thresholds, custom `Charge`/`Big` fields, input cooldowns. |
| `Server/ProjectileConfigs/Snowballs/` | `Physics.Gravity` (`18`), terminal velocity, contact behavior. |
| `Server/Particles/Snowballs/`, `Server/Entity/Trails/Snowballs/` | Effect sizes, durations, opacity, and trajectory ribbon. |
| `Common/UI/Custom/Snowballs/` | HUD, leaderboard, and three frost textures. |

Java paths above are relative to `src/main/java/com/hexvane/snowballs/`; asset paths are relative to `src/main/resources/`. Rebuild after editing.

## Code layout

| Package | Contents |
| --- | --- |
| `game` | Server-independent rules: combos, tricks, rivalries, frost, personal records. Unit tested without a server. |
| `throwing` | Interactions, throw and collision math, projectile tracking, the tick system and the player lifecycle. |
| `world` | Piles, splats, secret snowflakes and their per-world files. |
| `cosmetics` | The snowman costume and the Santa hat reward. |
| `storage` | Leaderboard and progress storage: the local file, Postgres and the optional Redis cache. |
| `ui` | The HUD and the leaderboard page. |
| `command`, `config`, `util` | `/snowballs`, `config.json`, and small shared helpers. |

`SnowballAssets` lists every asset ID the code refers to. `SnowballsPlugin` wires everything together.

## Asset provenance and verification

The snowball and pile models, snow texture, and corresponding icons were copied from the author's **Aetherhaven** mod into the Snowballs namespace. Projectile-centered variants and growing/packed snowball geometry derive from that snowball model. The base game's **WinterHoliday_Snowman** model and texture were copied from the installed pre-release assets into `Common/Characters/Snowballs/Snowman` for use as a player model. The secret icon comes from the base WinterHoliday snowflake. The Santa hat uses Hytale's native `SantaHat.Red` cosmetic.

Custom particle definitions, sound-event layering, and animation mappings reference textures, audio recordings, and animations supplied by Hytale. Snowballs' UI and gameplay code were created for this project. This repository does not assign a new license to Aetherhaven or Hytale assets, or to the shared-source reference material.

Automated tests and asset checks do not establish how the mod looks or feels in a client. The multiplayer visual, audio, control, and persistence checks in `docs/PLAYTEST.md` remain a manual acceptance pass; no in-game playtest is claimed here.
