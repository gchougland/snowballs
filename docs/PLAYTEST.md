# Snowballs manual acceptance pass

Status: **not yet run in a game client**. Record the tested game/server version, date, server log, and results below. A successful build or server asset-load check does not replace these checks.

Use two matching 0.8 pre-release clients, called **A** and **B**, in an ordinary test world. A third client **C** is required for the last multi-target/rivalry cases. Use normal walking/jumping, rather than creative flight, when testing airborne tricks. Give both players `Snowballs_Snowball`; give the builder `Snowballs_Pile`, `Snowballs_Secret_Snowflake`, and `Snowballs_Packed_Snowball`. Start with `runServerNoSync` unless you intend to copy in-game asset edits back to source.

## Controls and flight

- [ ] Tap Primary and Secondary separately. Each throws exactly one snowball and consumes one item.
- [ ] Hold for 0.3, 0.6, and 1.2 seconds, then release. Range/lift changes; the progress indication works. Holding longer keeps the full charge until release.
- [ ] Enable `EnableArcPreview` and restart before the guide-specific checks. Before releasing, A sees small, sparse flat rectangular aim markers with constant size and opacity. There is no glow, expanding/fading animation, or large impact ring. B must not see A's aiming guide. Change aim and charge while holding and check that the guide updates.
- [ ] Aim at a wall less than two blocks away: close markers should be omitted rather than obstructing the crosshair. Longer arcs have markers spaced about 1.5 blocks apart.
- [ ] Check the corrected 90-degree marker orientation from different camera angles. Both regular and endpoint rectangles remain camera-facing and keep a constant size and opacity through each particle's life.
- [ ] First startup creates `mods/Hexvane_Snowballs/config.json` with `EnableArcPreview` false and `SnowballsPerPile` 8. Neither small nor big snowballs shows the guide by default, but charging, release, and flight trails still work. Set the preview to true and restart; the guide returns. Both explicit true and false settings must survive startup.
- [ ] Start with an older config missing `SnowballsPerPile`; startup adds 8 without changing an existing `EnableArcPreview` value. Start with a config missing the arc option; startup adds false and preserves an existing pile quantity. The local development config starts with the guide disabled.
- [ ] Test the guide with crouched lobs, sprinting, jumping, and downward slams. Aim at nearby terrain, slabs, stairs, walls, and B. It ends at the first swept collision; a stationary throw follows it closely.
- [ ] Release, cancel with the other input, switch items, and leave the world while charging. The guide vanishes within 0.2 seconds and never consumes snowballs, starts rivalries, or collects snowflakes by itself.
- [ ] Test crouched lob, sprint fastball, jump throw, and steep downward slam. Confirm their priorities when crouching and aiming down together.
- [ ] Throw in the same direction while still, running, and jumping. Movement adds a modest velocity bonus.
- [ ] Watch throws from both clients. The snowball is visible; the pale ribbon follows the actual arc, with small trailing flakes.
- [ ] Throw at a nearby wall, ceiling, and the ground, including while standing against the wall. Every contact produces a poof without tunnelling.
- [ ] A and B throw directly toward each other. Intersecting balls both disappear with one clash poof. Near misses continue flying.
- [ ] Throw repeatedly, change held items while charging, and empty a stack. No duplicated/free throws or stranded charge animation.

## Hits, frost, and snowman

- [ ] Hit B's torso. Health stays unchanged and knockback is small. Both clients hear/see the snow impact.
- [ ] Hit B's head. A sees Bullseye; the burst is larger and the sound distinct. Repeat while B is crouching.
- [ ] Hit B three times. Edge frost increases in three stages, but the center stays readable at different resolutions/UI scales.
- [ ] Hit B a fourth time before the frost melts. A sees the snowman model; B sees the countdown. Movement still works, without requiring snowman animations.
- [ ] Continue hitting B while transformed. The original ten-second expiry is not extended. After it ends, the correct original player model/skin returns.
- [ ] Let an ordinary three-hit frost stack rest. One layer melts after about 12 seconds, then one every two seconds.
- [ ] Disconnect/reconnect, change worlds, and stop/restart the server while transformed. Check that no permanent snowman, stale frost, or duplicate HUD remains; capture logs for failures.

## Combos, tricks, and leaderboard

- [ ] A hits B, misses, then hits B again before 4.5 seconds from the first hit. Combo becomes 2; the miss never resets it.
- [ ] Continue missing for 4.5 seconds after the last successful hit. The round banks once. Two ordinary hits should bank 230 points.
- [ ] Land a hit exactly around expiry. It starts a new round after banking the old one rather than losing records.
- [ ] Confirm Long Shot at 20+ blocks, Skyball after 2+ seconds of flight, Air Shot when A is airborne at impact, and Airborne Target when B is hit during a jump.
- [ ] B hits A; A returns a hit to B within five seconds. Return Fire appears. Repeat after more than five seconds and verify it does not.
- [ ] Combine eligible tricks on one hit. Their bonuses add before the combo multiplier; the HUD text fits.
- [ ] Each combo increase briefly enlarges and wobbles the title; it settles after about half a second. The combo has no backing panel, and its timer is a shrinking line rather than text symbols.
- [ ] At 10 hits, icy blue text and animated blue frostfire appear around the combo. Confirm the fire is visibly colored, not grayscale. Let it expire and confirm the flames disappear. At 20 hits the title reads `UNSTOPPABLE`.
- [ ] Check rivalry cards and collection notices: snowflake images render without question marks. Check leaderboard borders, title font, personal-best cards, and your highlighted row.
- [ ] Run `/snowballs` and `/snowballs leaderboard` as a non-admin. Both open the board; personal best, highest combo, and highest score are correct. Close with the normal dismiss input.
- [ ] Stop the server normally and restart. Personal records remain. Live rivalries are cleared.
- [ ] A non-admin runs `/snowballs clearleaderboard` without `snowballs.admin.clearleaderboard`: permission is denied and records remain. Grant the permission and repeat during another player's active combo; every record clears, the pending round is canceled, and waiting past its old expiry does not restore its score. Reopen the board and restart to verify the clear persists; fresh hits can start new records.

## Piles, splats, and packed snowballs

- [ ] With default config, place a pile and press Use. Receive exactly eight snowballs; the pile disappears and returns after 20 seconds at the same position and rotation.
- [ ] Set `SnowballsPerPile` to 1, then 100, restarting between checks. Each pickup grants exactly the configured quantity. Values outside 1–100 must be rejected rather than producing oversized, empty, or negative stacks.
- [ ] Rebind Use and look at the pile: its prompt must show the bound key. Snowballs and secret snowflake items should stack to 100.
- [ ] Break a different pile normally. It stays gone after 20 seconds.
- [ ] Pick up a pile and place another block in its spot. Respawn never overwrites that block.
- [ ] Test pickup with a full inventory and two clients using the pile at once. Check for lost or duplicated items.
- [ ] Hit horizontal, vertical, and angled surfaces. Splats sit against the hit face rather than floating or clipping badly, and fade.
- [ ] Hit the same ground mound repeatedly. It grows from stage one through seven and becomes a packed snowball on hit eight. Later stages last longer.
- [ ] Let stage one expire after about 15 seconds; let stage eight expire after about 85 seconds. Replacing a mound with another block protects the replacement.
- [ ] Use the packed snowball to carry it. Secondary places it; Primary charges and throws it. Inventory `Snowballs_Big_Snowball` also throws correctly.
- [ ] Both big-ball forms play the native explosive barrel heavy-throw swing, retaining the held ball through the 0.633-second windup and releasing at the end. Test turning, moving, canceling, and changing items during windup without duplication.
- [ ] Detonate a big ball near B. Verify the large puff, stronger knockback, four-block range, unchanged health, and unchanged terrain. Repeat with B behind solid cover.
- [ ] Repeat pile/mound expiry after unloading the chunk and after server restart. Timers resume safely without overwriting terrain or returning carried balls.

## Secret snowflakes

- [ ] Place two markers normally. Both clients see rotating crossed large flakes with smaller orbiting flakes; no ordinary marker block is visible.
- [ ] Place a marker against temporary support, then remove every adjacent block. The marker and its particles remain floating, still register in the total, and can be collected. Repeat after a chunk unload and server restart.
- [ ] The large snowflake has six distinct branches, fills almost a block, and does not wash out into an additive glowing orb.
- [ ] Inspect the dedicated 32x32 white/blue crystal at close range and while rotating; its edges and transparent gaps remain readable.
- [ ] Watch a secret snowflake for at least 30 seconds. It rotates continuously without the former three-quarter-second flashes. Walk beyond 50 blocks and return, then change worlds and reconnect; only eligible players see one continuous effect per marker.
- [ ] A hits one marker. A hears the collection chime, sees `1 / 2`, and its continuous particle effect disappears immediately. B still sees it.
- [ ] A shoots the collected marker again. It gives no second collection, and B can still collect it once.
- [ ] A collects the second marker. The toast reads `2 / 2` and disappears after roughly 2.5 seconds. A receives the completion message and the red Santa hat appears on A for both clients. B remains unchanged until completing their own hunt.
- [ ] Restart the server and reconnect both clients. Each player's collected markers remain hidden independently.
- [ ] After A unlocks the hat, change worlds, reconnect, and restart the server. The hat applies automatically even when the completed world is unloaded. A's account cosmetic selection outside this server stays unchanged.
- [ ] Turn the rewarded player into a snowman. It is twice the original visual size, roughly player height, with the original camera height and collision dimensions. The hat is hidden during the transformation and returns after the original player model is restored. Check reconnecting and transferring worlds during this sequence; have another client enter viewing range while the costume is active.
- [ ] Run `/snowballs resetflakes` while wearing the snowman costume. The costume stays visible for its remaining duration, then the player's original head cosmetic returns without the reward hat. Recollect the full hunt to unlock it again.
- [ ] Add another marker after A has earned the hat; it remains unlocked. With B still missing a marker, remove that uncollected marker: this must not newly grant B the reward. An empty hunt never grants a hat.
- [ ] Upgrade a copy of old saved progress where one player has found every marker in a nonempty world. That player receives the hat on login; an incomplete player and a player with no existing markers do not. Restart again to verify the migration persists.
- [ ] Complete hunts in two worlds, unload one, then run `/snowballs resetflakes` as A. A's hat is revoked and A's counts clear in both worlds, while placed markers, B's progress, and B's hat remain intact. Nearby markers reappear for A within the next maintenance pass and can be collected again. Restart and revisit the unloaded world to verify the reset persisted.
- [ ] Break a marker, then place a replacement at the same coordinates. The total changes correctly; the replacement is a new collectible for both players.
- [ ] Check totals in a second world. Counts and collected identities are world-specific.
- [ ] Fire a fastball through a marker and fire at one next to terrain. Collection still occurs without breaking the marker or leaving a growing mound there.
- [ ] View from multiple directions and beyond 50 blocks. The cross reads as dimensional, and distance culling behaves reasonably.

## Third-client extension

- [ ] A hits B and C. A sees independent pair scores; B and C each see only their relevant rivalry. No teams form.
- [ ] Leave A–B idle for 20 seconds while continuing A–C. Only A–B quietly disappears. Rivalry announcements go only to their pair.
- [ ] Throw a packed snowball so it bursts within four blocks of both B and C. Both register once; A gains two combo hits and one Double Hit bonus.
- [ ] Place one target outside the radius and one behind solid cover. Neither receives the burst through that protection.

## Shared storage (two servers, one Postgres)

- [ ] Start two servers with `"Storage": "Postgres"` and the same database. Both log that they are sharing through Postgres.
- [ ] A banks a combo on server 1. Within about 10 seconds the record shows in `/snowballs` on server 2.
- [ ] A finds a snowflake on server 1, then joins server 2 running a copy of the same world. That snowflake stays hidden for A, and the count continues from where it was.
- [ ] A completes the hunt on server 1, then joins server 2. The Santa hat appears shortly after joining.
- [ ] `/snowballs clearleaderboard` on server 1 empties the board on server 2 within about 10 seconds, and an old combo banked on server 2 afterwards does not bring a cleared record back.
- [ ] Chat messages, HUD labels and the leaderboard show text, not translation keys such as `snowballs.hud.combo`.

## Test record

```text
Date:
Server / client version:
Mod build:
Clients / resolution / UI scale:
Passed cases:
Failed cases and reproduction steps:
Screenshots or video:
Server log path:
```
