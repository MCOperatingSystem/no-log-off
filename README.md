# No Log-Off

A server-side Fabric mod for [Carpet](https://modrinth.com/mod/carpet). When a player logs off, a
simulated player takes their place: same spot, items, health and effects. Their farms keep running
and their chunks stay loaded. When they come back, they take over from wherever it is now.

Only the server needs it, with Carpet and Fabric API. Players join with plain Minecraft.

Minecraft 1.21.11, 26.1, 26.1.1, 26.1.2, 26.2, 26.3 and 26.4.

- The simulated player is a real target: mobs and players can hurt it. If it dies, its items drop
  there, and its player gets the death screen when they come back.
- After a server restart or crash, everyone who was in the world gets a simulated player.
- Simulated players don't take up player slots, and others can still sleep through the night.
- Players who are kicked or banned aren't replaced, and neither are spectators or players who log
  off on the death screen.
- What Carpet told a player to do (`/player NAME use continuous`) goes on after they log off.
- `/player NAME kill` removes a simulated player. Carpet's other `/player` commands work on it too.
- `/carpet noLogOff false` turns the mod off until the next restart, `/carpet setDefault noLogOff false`
  for good. Simulated players already in the world stay until then.

Who is in the world is saved in `no-log-off.json` in the world folder.

## Building

`./gradlew build` builds a jar for every Minecraft version into `versions/<mc>/build/libs` (JDK 25).
`tests/live_server.py` plays through all of the above on a real server; how to run it is at the top of
the file. Every merge to `main` publishes a release with all jars and `builds.json`.

## License

GPL-3.0-or-later
