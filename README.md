# Snowballs

A Hytale mod for casual snowball fights: charged throws, trick shots, giant snowballs, rivalries, and a hidden snowflake hunt.

## Installing

Put `Snowballs-<version>.jar` in your server's `mods` folder and restart the server.

## Getting started

Place **Snowball Piles** around your world and use one (normally **F**) to grab a handful of snowballs. A pile comes back a little while after it's emptied.

To give yourself items directly:

```text
/give Snowballs_Snowball --quantity=100
/give Snowballs_Pile --quantity=8
/give Snowballs_Secret_Snowflake --quantity=8
```

## Throwing

- **Click** to throw. **Hold and release** to charge a stronger throw.
- **Crouch** while releasing for a high lob, **sprint** for a fast, flat throw, or **jump** for extra height.
- **Look down** while releasing to slam a snowball at your feet.

## Giant snowballs

Keep hitting the same patch of ground and the snow piles up into a mound. Keep going and it grows into a giant snowball you can pick up, carry and throw. It bursts into a big cloud that knocks back everyone nearby.

## Hits and rivalries

Snowballs knock players back but never hurt them. Each hit frosts up the target's screen, and the fourth hit turns them into a snowman for a few seconds.

Hitting someone starts a rivalry, and your score against each other shows on screen.

## Combos and trick shots

Keep landing hits to build a combo. Missing never breaks it, and it's banked a few seconds after your last hit. Trick shots add bonus points:

- **Bullseye**: a head hit
- **Long Shot**: a hit from far away
- **Skyball**: a snowball that stayed in the air a long time
- **Air Shot**: hitting someone while you're in the air
- **Airborne Target**: hitting someone who's in the air
- **Return Fire**: hitting back someone who just hit you
- **Double Hit**: one giant snowball hitting two players

Use `/snowballs` to see the leaderboard.

## Secret snowflakes

Builders can place **Secret Snowflakes** around the world. Players find them by hitting them with a snowball, and finding them all unlocks a Santa hat.

## Commands

| Command | Does |
| --- | --- |
| `/snowballs` | Opens the leaderboard. |
| `/snowballs resetflakes` | Resets your snowflake hunt so you can play it again. |
| `/snowballs clearleaderboard` | Clears the leaderboard for everyone (admins only). |

## Settings

The server creates `mods/Hexvane_Snowballs/config.json` the first time it starts. Restart the server after changing it.

| Setting | Does |
| --- | --- |
| `SnowballsPerPile` | How many snowballs a pile gives (1 to 100, default 8). |
| `EnableArcPreview` | Shows an aiming guide while charging (default off). |
| `Storage` | `File` keeps everything on this server. `Postgres` shares the leaderboard and snowflake hunt across servers. |
| `PostgresUrl`, `PostgresUser`, `PostgresPassword` | The database to use with `Postgres` storage. |
| `RedisUrl` | Optional Redis cache for the leaderboard with `Postgres` storage. |
| `TablePrefix` | Prefix for the mod's database tables. |
