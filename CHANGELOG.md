# Changelog

## 0.1.5 — Unreleased

- Doubled the snowman visual size while retaining the existing player-sized collision box and camera height. The costume temporarily suppresses skin cosmetics and restores the Santa hat after it expires.
- Completing a nonempty world snowflake hunt now unlocks the red Santa hat used by Aetherhaven through Hytale's native `SantaHat.Red` cosmetic. It applies automatically on this server across reconnects and worlds, and returns after a snowman transformation.
- Saved completion rewards survive later changes to the hunt. Existing completed progress migrates on upgrade; empty worlds and removing uncollected markers do not newly award the hat.
- Added `/snowballs resetflakes` to clear your finds and Santa hat entitlement across all saved worlds while preserving placed snowflakes and other players' progress.
- Added `/snowballs clearleaderboard`, requiring `snowballs.admin.clearleaderboard`, to clear all records and cancel pending combo rounds.
- Added `SnowballsPerPile` to the server config: default 8, allowed range 1–100. Restart after changing settings.
- Aiming previews now default to off. Startup adds missing config fields while preserving existing choices; the local development config also has the guide disabled.
- Removed the secret snowflake's support requirement so collectibles can remain floating in midair.

## 0.1.4 — Optional aiming guide

- Rotated both aiming-marker sprites by 90 degrees while retaining their camera-facing behavior and constant size/opacity.
- Added `EnableArcPreview` to the generated server config, enabled by default. Set it to false and restart to disable the pre-throw guide for both normal and big snowballs.

## 0.1.3 — Steady snowflakes and sparse aim markers

- Replaced glowing aim dots and the large impact ring with small, flat rectangular markers that retain constant size and opacity.
- Increased aiming-marker spacing to 1.5 blocks and omitted markers close to the player to reduce screen clutter.
- Replaced repeatedly respawned secret snowflake effects with continuous, individually visible particle systems to remove their periodic flashing.

## 0.1.2 — Charge preview and frostfire

- Added a private aiming arc while holding a charged throw, with an impact ring and automatic cleanup on release or cancellation. It uses the actual launch inputs, projectile gravity/air drag, and swept terrain/player collisions.
- Added the explosive barrel's heavy throw animation and release timing to both carried and inventory big snowballs.
- Replaced the secret snowflake atlas frame with a dedicated transparent 32x32 crystal texture, keeping the nearly block-sized crossed effect.
- Colored combo flames blue and matched high-combo titles and timer colors to the frostfire effect.

## 0.1.1 — Visual refresh

- Made snowball flight ribbons wider and visible from more angles.
- Made secret snowflakes larger and sharper, with clear spinning snowflake shapes.
- Added the bound interaction key to snowball pile prompts.
- Increased snowball and secret snowflake stacks to 100.
- Replaced missing-symbol question marks with image icons, a graphical timer, and clear rivalry scores.
- Restyled the combo display, rivalries, collection popup, and leaderboard with winter colors and title lettering.
- Added a pulse and wobble on combo hits, with animated flames from a 10-hit combo.

## 0.1.0 — Initial implementation

- Added the pre-release mod scaffold, embedded asset pack, Java 25 build, release-JAR checks, and both `runServer` and `runServerNoSync`.
- Imported the Aetherhaven snowball and pile assets into the Snowballs namespace.
- Added nine charge strengths, ballistic throws, player momentum, underhand lobs, sprint fastballs, jump bonuses, and downward slams.
- Added trajectory ribbons, snowflake trails, snow impacts, headshot effects, and projectile-on-projectile snow poofs.
- Added interacting pile pickup with eight snowballs and a 20-second respawn; normal breaks stay removed.
- Added surface splats, eight accumulation stages, native packed-snowball carrying/placing, and a four-block snow burst with stronger knockback.
- Added three frost overlays and a ten-second static snowman transformation on the fourth accumulated hit.
- Added time-decaying combos that survive misses, seven trick-shot bonuses, round scoring, and persistent personal records.
- Added `/snowballs` and `/snowballs leaderboard`, plus a HUD for combos, tricks, results, frost, collectible progress, and pairwise rivalries.
- Added independent rivalries that expire after 20 seconds without a pair hit.
- Added placed secret snowflakes, crossed rotating particle planes, orbiting flakes, private collection effects, and per-player/per-world progress.
- Added persistence for marker identities, collected markers, pile respawns, mound expiry, and leaderboard records.
- Added focused gameplay/maths/persistence tests, a dependency-free asset validator, and a manual multiplayer playtest checklist.

This entry describes the implemented behavior. Client rendering and multiplayer feel require the manual acceptance pass in `docs/PLAYTEST.md`.
