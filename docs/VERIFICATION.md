# Verification on September 25, 2026

Target tested: installed Hytale **0.7.0-pre.4**, Java **25.0.1**, Gradle **9.2.1**.

Completed checks:

- `gradlew build --offline`: passed, including release JAR packaging checks.
- **19 JUnit tests passed**: 12 scoring/rivalry/frost/persistence cases, 3 throwing/collision cases, 4 world persistence cases.
- `python tools/validate_assets.py`: 71 JSON assets, 57 schema structures, and Common/server references checked; zero errors.
- `gradlew validateAssets --offline`: completed successfully with the pre-release server asset validator.
- Packaged `Snowballs-0.1.0.jar` loaded through the real server plugin loader in an isolated test directory. The server validated assets, enabled `Hexvane:Snowballs`, printed its ready message, executed the `stop` boot command, and exited with code zero.
- Run-task dry runs confirmed `runServer` is finalized by `syncAssets`; `runServerNoSync` builds classes and starts the server without the sync finalizer.

The packaged-server check used offline authentication and a loopback-only ephemeral port. Its generated worlds and logs are under ignored `build/server-smoke` and `build/server-smoke.log`. It does not modify the normal `run` world.

The base pre-release asset pack reports existing warnings about deprecated instance fields, missing legacy blocks, and NPC animations. No Snowballs asset validation failure or plugin startup exception appeared.

No player clients participated in these checks. Native custom UI rendering, particle appearance, audio balance, timing under network latency, and multiplayer interactions still require the acceptance pass in [PLAYTEST.md](PLAYTEST.md). Automated checks establish compilation, rules, persistence, asset compatibility, and plugin startup, not the final feel of a live snowball fight.

## 0.1.1 visual refresh

- Repeated `build` and the installed pre-release `validateAssets` task successfully after the particle, stack, prompt, and UI changes. All 19 JUnit tests pass, including assertions for the structured rivalry score view.
- The standalone asset checker still reports 71 JSON assets, 57 schema structures, and zero errors.
- Checked UI selectors, sprite syntax, and title/style properties against shipped UI examples. Replaced unsupported decorative text with texture icons and a graphical timer. Trick awards page in groups of three, and rivalry names shrink to fit their available space.
- Copied transparent snowflake and fire textures into the mod's UI assets. Both projectile models now use crossed, explicitly attached trails; secret snowflakes use the branched atlas frame rather than the dot frame.

The server validator does not render client UI or particles. Confirm the revised trail visibility, rotating flake silhouette, combo animation, and leaderboard layout in a connected client using the updated playtest checklist.

## 0.1.2 charge preview and frostfire

- Built against the installed 0.7.0-pre.4 server. All 23 tests pass, including four new trajectory checks for native velocity-first integration, air drag/terminal speed, first-contact termination, and charge/movement prediction bounds.
- `validateAssets` passed with the custom `Snowballs_Charging` interaction and aim particles. `python tools/validate_assets.py` reports 76 JSON assets, 61 schema structures, and zero errors.
- Compared the charge lifecycle, inherited codec/client packet, gravity/drag, initial force-free tick, native collision queries, and time dilation against installed server source. Prediction uses the same launch-input function as release and sends particles only to the shooter. It creates no projectile or gameplay interaction.
- Matched the heavy-throw animation and 0.633-second pre-release timing to the native explosive barrel assets.
- Inspected the dedicated 32x32 transparent crystal and blue 64x64/four-frame fire atlas; checked dimensions and alpha. Image-generation prompts are in [SECRET_SNOWFLAKE_TEXTURE.md](SECRET_SNOWFLAKE_TEXTURE.md) and [COMBO_FROSTFIRE_TEXTURE.md](COMBO_FROSTFIRE_TEXTURE.md).

Client playback remains unverified. The guide predicts air flight and current target positions; it cannot promise a later hit on a moving player or account for water buoyancy. Its finite lifetime handles release, cancellation, and item switching without persistent entities.

## 0.1.3 steady snowflakes and sparse aim markers

- `build validateAssets --offline` passed against the installed pre-release server. All 23 existing tests pass. The standalone checker reports 76 JSON assets, 61 schema structures, and zero errors.
- Aim markers use a dedicated opaque 32x32 white texture, linear blending, a fixed 4:1 rectangle shape, and identical opacity keyframes. Markers are spaced 1.5 blocks apart and omitted within two blocks of launch. No size/fade animation or large impact ring remains.
- Secret snowflakes start once per eligible player, loop locally with constant opacity and fixed UV orientation, and receive native instant cancellation on collection or visibility/lifecycle changes. Reviewed marker replacement, world transfer, disconnect, and shutdown cleanup. Native burst timing was checked against the ParticleSpawner codec and shipped looping effects.
- Server validation initially rejected omitted aim animation maps; the required maps now contain identical opacity values at both endpoints. The final validator run passed with no Snowballs asset errors.

Client rendering remains to be checked, especially snowflake rotation across the eight-second local particle cycle and sparse marker readability at different resolutions.

## 0.1.4 optional rotated aiming guide

- `build validateAssets --offline` passed, including all 23 tests. Standalone asset validation reports 76 assets, 61 schema structures, and zero errors.
- Both aim spawners now use a fixed 90-degree billboard Z rotation. Their scale and opacity settings are unchanged.
- The real server generated `mods/Hexvane_Snowballs/config.json` under the isolated validation directory with `EnableArcPreview` set to true. Native configuration loading runs before plugin setup; existing files are not overwritten.
- Reviewed the disabled path: `previewCharge` returns before accessing interaction data, computing trajectories, querying collisions, or sending particle packets. Both throw sizes share this path. The launch code does not consult the option.

Confirm the revised orientation and the disabled/enabled experience in the client using the playtest checklist. Config edits require a server restart.

## 0.1.5 collection rewards and larger snowman

- Final `build --offline` passed with **36 JUnit tests**: 15 game rules/reset cases, 7 throw/trajectory cases, 11 world progress/reset cases, and 3 cosmetic overlay cases. The new checks cover persisted rewards, legacy migration, unloaded-world resets, failed-write rollback/retry, canceling pending leaderboard scores, and preserving original head cosmetics.
- `validateAssets --offline` passed for the new support/config/reward changes. After the final snowman scale and appearance changes, the standalone checker again reported 76 JSON assets, 61 schema structures, and zero errors; the final packaged mod also loaded its assets successfully through the native server.
- The final `Snowballs-0.1.5.jar` was copied into isolated `build/rewards-smoke/mods` and matched the release artifact's SHA-256. The real pre-release server loaded and enabled it, created a fresh world, executed `snowballs clearleaderboard` from the console against the empty test board, then stopped with exit code zero. No normal development-world data was cleared. The log is `build/rewards-smoke.log`.
- Fresh server configuration generated `EnableArcPreview: false` and `SnowballsPerPile: 8`. The existing asset-validation configuration retained its explicit `EnableArcPreview: true` while gaining the new pile setting. The normal development configuration has the preview disabled.
- Confirmed Aetherhaven's Santa hat uses the same base-game model/texture as native `SantaHat.Red`. The reward changes a copied live skin's head slot, leaving the account selection intact. Departing holders restore their previous head cosmetic before player saving.
- Reviewed native skin/model tracking: snowman activation clears the visible skin and temporarily removes its skin component, preventing subsequent cosmetic updates from replacing the costume. Expiry restores the skin before refreshing the earned reward. World transfers preserve the remaining costume duration and repeat this ordering.
- Both snowman entry paths use scale 2. The asset's unscaled eye height, crouch offset, and hitbox compensate for scaling, retaining the previous 1.65 eye height and 0.7 by 1.9 by 0.7 collision dimensions.

No player client was connected. Verify the Santa hat, two-times snowman appearance, restoration after expiration/reset/world transfer, and support-free placement with the updated multiplayer checklist. The server smoke log includes native allocation messages and normal shutdown/world-removal messages; it contains no Snowballs startup exception.
