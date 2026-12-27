For **Minecraft 1.21.11, 26.1, 26.1.1, 26.1.2, 26.2, 26.3 and 26.4** (Fabric servers). Each jar is named after the Minecraft version it's for: `no-log-off-VERSION+MINECRAFT-fabric.jar`.

When a player logs off, a Carpet simulated player takes their place, with their items and in the same spot, until they come back. Only the server needs the mod. `/carpet noLogOff false` turns it off.

Players can set what their simulated player does after they log off: `/walk forward`, `/key hold shift`, `/key press left 1s` (1 second pressed, 1 second not). `/key` shows what is set, `/key clear` removes it.

**Requires on the server:** Carpet, Fabric API, Fabric Loader 0.20.1+, Java 21 (1.21.11) or 25 (26.x).
