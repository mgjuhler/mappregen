# MapPregen

A Fabric mod for Minecraft that pre-generates your world in the background and flies your player over it in spectator mode, so your map (for example Xaero's World Map) fills in. The flyer only moves on once chunks have reached your client, the pace can be controlled, and a larger radius continues at the edge instead of starting over.

Supports Minecraft **26.1 – 26.1.2**. Requires [Fabric API](https://modrinth.com/mod/fabric-api) and [Cloth Config](https://modrinth.com/mod/cloth-config). [Mod Menu](https://modrinth.com/mod/modmenu) is optional and gives access to the settings screen.

## Why

A map mod only draws the chunks your client has received, and that only happens within render distance of your player. Plain pre-generation mods generate chunks inside the server, so the map stays empty. MapPregen does both:

- **The generator** creates chunks in the server ahead of time, several at once, and skips the ones already on disk.
- **The flyer** moves your player in spectator along bands around the centre, and only moves on once the client has received every chunk around it.

By the time the flyer arrives, the chunks are ready, so the trip is fast and light.

## How to use it

1. Put the jar in `mods` together with Fabric API and Cloth Config.
2. Join your world and type `/pregen start`. The first time, radius and centre come from the settings (default 5000 blocks around 0,0 in the Overworld). After that, a bare `/pregen start` continues the stored run with its own centre and radius.
3. Leave the game running. The bar at the top shows band, percentage and estimated time left. When it is done, you are back exactly where you started, in the same game mode.

To get out early, type `/pregen stop`, or bind a key to "Stop MapPregen" under Options → Controls.

### Commands

| Command | Does |
|---|---|
| `/pregen start [radius] [centerX centerZ]` | Generates ahead and flies. This is the one you normally use. |
| `/pregen generate [radius] [centerX centerZ]` | Generation only. You can keep playing meanwhile. Also suited for a server. |
| `/pregen sweep [radius] [centerX centerZ]` | Flying only, for a world that is already generated. |
| `/pregen pause` and `/pregen resume` | Pause puts you back. Resume continues where it left off. |
| `/pregen stop` | Stops and puts you back. Progress is kept. |
| `/pregen status` | Band, percentage, pace and time left. |
| `/pregen speed <chunksPerTick> [blocksPerTick]` | Changes the pace during the run. |
| `/pregen mark-swept <radius>` | Marks the area within the radius as already flown. |
| `/pregen reset [confirm] [dimension]` | Forgets the progress for a dimension. Chunks on disk are not touched. |

The radius is the distance from the centre along each axis, in blocks. Radius 5000 gives about 10,000 × 10,000 blocks.

### Larger radius

Progress is stored in the world per dimension, together with its centre and radius. Running `/pregen start 8000` after a finished run at 5000 continues at the edge, around the same centre. If you stop halfway, a bare `/pregen start` continues where you left off. Leaving out the radius uses the larger of the stored one and the one in the settings. To start over around the centre in the settings, type `/pregen reset confirm` first.

### Used the world-pregen datapack before?

Then part of the map has already been flown. Type `/pregen mark-swept <radius>` with the radius the datapack reached before you start. The marking rounds down to whole bands, so it never skips anything that is not on the map.

### Pace

The default is calm: 2 new chunks and 2 blocks per tick. The flyer also holds back when the server is under load, and the bar shows it. To go faster while you are not using the computer, type for example `/pregen speed 8 8`. It only applies to the current run.

While flying, the camera looks up at the sky. The game then does not have to render the terrain you fly over, and the map still gets its chunks. This can be turned off in the settings.

If it reports at the end that some steps moved on before all chunks arrived, the map may have holes there. Run again at a lower pace or with a longer wait.

### Settings

Mod Menu → MapPregen, or the file `config/mappregen.json`:

- radius, centre and flight height per dimension
- new chunks per tick and automatic brake
- maximum blocks per tick, wait radius (auto by default), wait time and minimum stay per step
- progress bar and a chat message per band

## Limitations

- The map only fills in for the player who flies.
- Flying on a server needs the mod on both server and client. `/pregen generate` works with the mod on the server alone.
- If you change render distance between two runs, progress is kept, rounded down to whole bands of the new width. If you change the centre, it starts over. Chunks already generated are still skipped quickly.
- The area is square, not circular.
- The game rule `spectators_generate_chunks` must be on (the default). Otherwise the server loads nothing around a spectator and the flight stalls.
- In singleplayer the run stands still while the game is paused (the Esc menu, or when the window loses focus with "pause on lost focus" on, F3+P).
- On a dedicated server Cloth Config must also be on the server. Set `pause-when-empty-seconds=0` in `server.properties` if `/pregen generate` should run with no players online.

## Building

Requires JDK 25.

```
gradlew build              # jar in build/libs + unit tests
gradlew runClientGameTest  # automated in-game tests
```

## License

MIT. Written from scratch; replaces the fork [mgjuhler/world-pregen](https://github.com/mgjuhler/world-pregen).
