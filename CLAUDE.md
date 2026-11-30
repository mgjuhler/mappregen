# MapPregen — projektnoter

Fabric-mod til Minecraft **26.1.2** (range `~26.1`): forudgenererer verdenen i serveren og flyver spilleren hen over den i spectator, så en kort-mod (Xaero's World Map) bliver fyldt ud. Afløser datapack-forken `mgjuhler/world-pregen`. Skrevet fra bunden, MIT.

- Spec: `docs/superpowers/specs/2026-11-30-mappregen-design.html`
- Plan: `docs/superpowers/plans/2026-11-30-mappregen.html`

## Status (2026-11-30)

- Alt i planen er bygget og testet automatisk (opgave 1–11): 47 JUnit-tests og 70 in-game-tjek, alle grønne.
- **Udestår:** Xaero-testen i Mads' egen verden (planens opgave 6b), CurseForge-projektet (oprettes af Mads), release 1.0.0, arkivering af world-pregen-forken.
- Version til 26.3/26.4 er ikke lavet endnu. Update-check-workflowet holder et issue åbent om det.

## Build og test

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.3.9-hotspot'   # JDK 25 påkrævet
.\gradlew.bat build              # kompilerer + JUnit; jar i build\libs\
.\gradlew.bat runClientGameTest  # automatiske in-game-tests (ca. 2 min)
.\gradlew.bat runClient          # starter Minecraft med modden
```

Fra WSL: `powershell.exe -NoProfile -ExecutionPolicy Bypass -File 'C:\dev\mappregen\gradle-task.ps1' build runClientGameTest --no-daemon`. Git i `/mnt/c` via Windows-git.

`build` kompilerer ikke gametest-kildesættet. Brug `compileGametestJava` eller `runClientGameTest` for at se fejl dér.

Kør altid begge dele før commit af kodeændringer.

## Toolchain (verificeret virkende)

| Ting | Version |
|---|---|
| Java | 25 (Temurin) |
| Gradle | 9.5.1 (wrapper) |
| fabric-loom | 1.17-SNAPSHOT |
| Fabric Loader | 0.19.3 |
| Fabric API | 0.155.2+26.1.2 |
| Cloth Config | 26.1.154 |
| Mod Menu | 18.0.0 (Modrinth maven) |

API-navne slås op med javap mod `C:\Users\mgjuh\.gradle\caches\fabric-loom\26.1.2\minecraft-client.jar`. Gæt ikke.

### API-noter for 26.1.2

- Payloads: `PayloadTypeRegistry.serverboundPlay()` / `clientboundPlay()` (ikke `playC2S`/`playS2C`).
- Rettigheder: `src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)`; singleplayer-ejer: `server.isSingleplayerOwner(player.nameAndId())`.
- SavedData: `new SavedDataType<>(Identifier, Supplier, Codec, DataFixTypes)`. Vanilla har ingen generisk DataFixTypes; vi giver `null`, hvilket Fabric API's `SavedDataStorageMixin` tillader. `RecordCodecBuilder` tager højst 16 felter pr. gruppe — `ProgressData` bruger præcis 16, så næste felt kræver en indlejret record.
- Disk-tjek: `level.getChunkSource().chunkMap.read(ChunkPos)` + `SerializableChunkData.getChunkStatusFromTag(tag) == ChunkStatus.FULL`.
- Asynkron chunk-indlæsning: `ServerChunkCache.addTicketAndLoadWithRadius(type, pos, 0)` med egen `new TicketType(NO_TIMEOUT, FLAG_LOADING)`; ticket fjernes med `removeTicketWithRadius`, når fremtiden er færdig. Typen er ikke registreret og gemmes aldrig.
- Klientens renderafstand på serveren: `player.requestedViewDistance()`. Den opdateres kun, når klienten sender sine indstillinger (`options.broadcastOptions()`).
- Tastebinding: `KeyMappingHelper.registerKeyMapping(new KeyMapping(navn, tast, KeyMapping.Category.register(Identifier)))`.
- Skærm i 26.1.2: `mc.screen` / `mc.setScreen(...)` (ændres til `mc.gui.screen()` i 26.2).
- `save-all` findes ikke i singleplayer. I tests: `server.saveAllChunks(true, true, true)`.

## Arkitektur

- `core/` — ren JVM-logik uden Minecraft-imports, JUnit-testet: `BandPlanner` (baner, ventradius, chunk-tal), `SweepPath` (flyvesti), `SweepStepper` (vent/gå videre/timeout/afbryd), `Throttle`, `Eta`, `config/`.
- `server/` — `Runs` ejer hele livscyklussen (start, tick, pause, resume, stop, status, mark-swept, reset). `Generator` og `SweepController` gør arbejdet. `ProgressData` er SavedData pr. dimension. `RunState` er kørslen i hukommelsen (én pr. server). `PregenCommands` er kun Brigadier-træet. `PregenHud` er bossbaren. `Messages` giver oversættelige tekster med engelsk fallback.
- `net/` — `SweepStatePayload` (server → klient: flyvning til/fra + ventradius), `ChunkReadyPayload` (klient → server: er alle chunks inden for ventradius modtaget).
- `client/` — `ChunkArrivalWatcher` sender rapporten hver tick under flyvning. `StopKeybind`, `ConfigScreenBuilder`, `ModMenuIntegration`.
- Ingen mixins.

### Adfærdsregler der er nemme at glemme

- **Serveren sender chunks i en cirkel, ikke et kvadrat** (`ChunkTrackingView.isWithinDistance`: `max(0,|dx|-1)² + max(0,|dz|-1)² < view²`). `BandPlanner.autoWaitRadius` vælger derfor det største kvadrat inden for cirklen minus 1. "Renderafstand − 2" virker ikke over renderafstand 10.
- **Et trin er aldrig længere end ventradius × 16 blokke**, så de tjekkede områder ved to stop altid overlapper.
- **Timeout går videre, afbrydelse ruller tilbage.** Et enkelt trin, der timer ud, tælles og meldes til sidst (muligt hul). 20 i træk afbryder kørslen og ruller fremdriften tilbage til sidste bekræftede punkt.
- **`mark-swept` runder ned** til hele baner. Oprunding ville give huller.
- **Gendannelse af spilleren**: `ProgressData.returnPoint` findes kun, mens spilleren er flyttet. `clearRun()` beholder return point og spiller-id, hvis spilleren ikke kunne sættes tilbage (offline), så det sker ved næste join (`SweepController.restoreIfNeeded`).
- **Ingen automatisk genoptagelse** ved join. Spilleren får en besked og skriver `/pregen resume`.
- **Ny geometri nulstiller**: andet centrum eller anden banebredde nulstiller tællerne med en advarsel. Generatoren koster ikke noget, fordi disk-tjekket springer eksisterende chunks over.
- **`/pregen speed` gemmes ikke** i config; den gælder kun den kørende kørsel.
- Generatoren behandler én bane ad gangen og venter, til alle dens chunks er færdige, før næste bane begynder. Den gemte position er den ældste ufærdige chunk.

## Tests

- JUnit (`src/test`): 47 tests på core og config.
- Client gametests (`src/gametest`, `MapPregenGameTest`): starter en rigtig klient med integreret server og efterprøver generering på disk, flyvning og gendannelse, stop, klient der ikke svarer, dimensionsskift, resume/pause, allerede dækket radius, reset, mark-swept, start (begge dele), speed/status/bossbar, centrum-argument og spring-over, auto-ventradius ved renderafstand 12, stop-tast, config-skærm, og at lukke verdenen midt i en flyvetur og fortsætte bagefter.
- Test-krog: `ChunkArrivalWatcher.suppress(true)` får klienten til at tie, som en klient uden modden.

### Manuel tjekliste (Mads' verden, før release)

1. **Xaero-spike:** `/pregen sweep 400` i et område, der ikke er på kortet. Tjek kortet for huller, og om spillet lagger. Huller → hæv "mindste ophold pr. trin" (5, 10, 20), find mindste værdi uden huller, og gør den til standard. Skriv resultatet under "Xaero-spike" herunder.
2. `/pregen mark-swept <radius>` for det område, datapacken har dækket.
3. `/pregen start` med større radius. Spillet skal være til at bruge imens.
4. Nether og End én kørsel hver.
5. Laptop: verden synket via minecraft-sync, `/pregen status` viser samme fremdrift.

### Xaero-spike

Ikke kørt endnu.

## Release

1. `gradlew build` og `gradlew runClientGameTest` grønne.
2. Bump `mod_version` i `gradle.properties`, commit, tag `vX.Y.Z`, push.
3. `gh release create vX.Y.Z build/libs/mappregen-X.Y.Z.jar --title "MapPregen X.Y.Z — Minecraft 26.1.2" --notes-file <changelog>`.
4. CurseForge: tjek først, om Mads selv har uploadet. Ellers `bash scripts/upload-curseforge.sh build/libs/mappregen-X.Y.Z.jar X.Y.Z 26.1.2 <changelog.md>`. Projekt-id står i scriptet (`PROJECT_ID=TODO`, indtil Mads har oprettet projektet). Display name er altid kun "MapPregen X.Y.Z". Token i `~/.curseforge/token`.

## Ny Minecraft-version

1. Bump versionerne i `gradle.properties` (tjek https://fabricmc.net/develop).
2. Ret kompilérfejl ved at slå navne op med javap i den nye klient-jar. Kendte ændringer fra AutoToolSwap: 26.2 flyttede `Minecraft.screen` til `mc.gui.screen()`.
3. Ret `minecraft`-range i `fabric.mod.json`.
4. Build + gametests grønne, så release som ovenfor.

`.github/workflows/check-updates.yml` kører `scripts/check-updates.py` dagligt og holder ét issue med label `update-check` ajour.

## Mulige forbedringer (ikke bestilt)

- Vente-området kunne følge sende-cirklen i stedet for et kvadrat, så banerne bliver bredere og flyveturen kortere.
- Disk-tjekket læser hele chunk-tagget for at se status. `IOWorker.scanChunk` med en visitor, der kun læser `Status`, ville være hurtigere på meget store verdener.
- Modrinth-udgivelse.
