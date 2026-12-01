# MapPregen — projektnoter

Fabric-mod til Minecraft **26.1.2** (range `~26.1`): forudgenererer verdenen i serveren og flyver spilleren hen over den i spectator, så en kort-mod (Xaero's World Map) bliver fyldt ud. Afløser datapack-forken `mgjuhler/world-pregen`. Skrevet fra bunden, MIT.

- Spec: `docs/superpowers/specs/2026-11-30-mappregen-design.html`
- Plan: `docs/superpowers/plans/2026-11-30-mappregen.html`

## Status (2026-11-30)

- Alt i planen er bygget og testet automatisk (opgave 1–11): 55 JUnit-tests og 75 in-game-tjek, alle grønne. Uafhængigt review af hele grenen er kørt, og de seks vigtige fund er rettet (commit "fix: review findings before 1.0.0").
- `mappregen-1.0.0.jar` ligger i Mads' instans (`Fabulously Optimized (1)\mods`). Xaero-data er sikkerhedskopieret til `C:\Users\mgjuh\mappregen-backup-2026-11-30\xaero` (taget mens spillet kørte).
- **01-12-2026, efter Mads' første rigtige kørsel** (radius 10000, renderafstand 16, 14 baner på 1 t 40 min, ca. 65 chunks/s, CPU på fuld kraft, ingen timeouts): standardtempo sænket til 2 chunks og 2 blokke pr. tick, højst dobbelt så mange chunks i gang som budgettet, flyveren holder igen ved presset server, kameraet kigger op, og fremdriften overlever en ændret renderafstand. 62 JUnit og 80 in-game-tjek grønne. Xaero viste ingen huller i hans kørsel: 133 kortlagte regioner før, 458 efter, som ét kvadrat.
- **Udestår:** Mads' vurdering af det nye tempo, CurseForge-projektet (oprettes af Mads), release 1.0.0, arkivering af world-pregen-forken.
- Udskudte småting fra reviewet står i afsnittet "Udskudt fra review" nederst.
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
- **Et trin er aldrig længere end ventradius × 16 blokke og går aldrig forbi et hjørne** (`SweepPath.nextStop`). Spilleren tjekkes kun, hvor den stopper, og et hjørnes yderste chunks ligger kun i vente-kvadratet for et stop på selve hjørnet.
- **Tjekket gælder stoppet på stien, ikke hvor spilleren er.** En spectator kan drive med WASD; er spilleren ude af stoppets chunk, sættes den tilbage.
- **Fløjet betyder genereret.** Ved start løftes `generatedBands` til `sweptBands`, så generatoren ikke går de fløjne baner igennem igen, mens spilleren venter.
- **Timeout går videre, afbrydelse ruller tilbage.** Et enkelt trin, der timer ud, tælles og meldes til sidst (muligt hul). 20 i træk afbryder kørslen og ruller fremdriften tilbage til sidste bekræftede punkt.
- **`mark-swept` runder ned** til hele baner. Oprunding ville give huller.
- **Gendannelse af spilleren**: `ProgressData.returnPoint` findes kun, mens spilleren er flyttet. `clearRun()` beholder return point og spiller-id, hvis spilleren ikke kunne sættes tilbage (offline), så det sker ved næste join (`SweepController.restoreIfNeeded`).
- **Ingen automatisk genoptagelse** ved join. Spilleren får en besked og skriver `/pregen resume`.
- **Kun nyt centrum nulstiller.** Anden banebredde (ændret renderafstand) omregnes i `Runs.adoptGeometry`: det dækkede område bæres over som hele baner af den nye bredde, rundet ned (`BandPlanner.coveredChunks` + `bandsWithinChunks`).
- **Belastningen styres af chunks i gang, ikke af startraten.** Generering sker på arbejdstrådene og ses næsten ikke i serverens tick-tid. `Throttle.maxInFlight` er derfor 2 × budgettet.
- **Flyveren holder igen, når serverens tick-tid er over målet** (`SweepStepper.tick(ready, serverBusy)`), højst 100 ticks i træk, og et hold tæller ikke mod timeout.
- **Kameraet kigger op under flyvning** (pitch −90), så klienten ikke bygger terrænet. Kan slås fra (`lookUpWhileFlying`).
- **Config har version.** `MapPregenConfig.migrate()` flytter gamle standardværdier (4 og 8) til de nye (2 og 2), men rører ikke værdier, brugeren selv har valgt.
- **`/pregen speed` gemmes ikke** i config; den gælder kun den kørende kørsel.
- Generatoren behandler én bane ad gangen og venter, til alle dens chunks er færdige, før næste bane begynder. Den gemte position er den ældste ufærdige chunk.

## Tests

- JUnit (`src/test`): 55 tests på core, config og sprogfiler (samme nøgler og pladsholdere på dansk og engelsk).
- Client gametests (`src/gametest`, `MapPregenGameTest`): starter en rigtig klient med integreret server og efterprøver generering på disk, flyvning og gendannelse, stop, klient der ikke svarer, dimensionsskift, resume/pause, allerede dækket radius, reset, mark-swept, start (begge dele), speed/status/bossbar, centrum-argument og spring-over, auto-ventradius ved renderafstand 12, stop-tast, config-skærm, og at lukke verdenen midt i en flyvetur og fortsætte bagefter.
- Test-krog: `ChunkArrivalWatcher.suppress(true)` får klienten til at tie, som en klient uden modden.

### Manuel tjekliste (Mads' verden, før release)

1. **Xaero-spike:** `/pregen sweep 400` i et område, der ikke er på kortet. Tjek kortet for huller, og om spillet lagger. Huller → hæv "mindste ophold pr. trin" (5, 10, 20), find mindste værdi uden huller, og gør den til standard. Skriv resultatet under "Xaero-spike" herunder.
2. `/pregen mark-swept <radius>` for det område, datapacken har dækket.
3. `/pregen start` med større radius. Spillet skal være til at bruge imens.
4. Nether og End én kørsel hver.
5. Laptop: verden synket via minecraft-sync, `/pregen status` viser samme fremdrift.

### Xaero-spike

Kørt af Mads 01-12-2026 som en fuld kørsel (start 10000 omkring eget centrum, renderafstand 16, standardværdier fra første build). Ingen timeouts i loggen. Xaeros cache gik fra 133 til 458 regioner og dækker et sammenhængende kvadrat, altså ingen huller på regionsniveau. "Mindste ophold pr. trin" bliver derfor på 0. Bemærk: i singleplayer gemmer Xaero ikke egne regionsfiler, kun cache (`xaero/world-map/<verden>/null/cache_1/x_z.xwmc`, én pr. 512 × 512 blokke) og læser resten fra verdenen.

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

## Udskudt fra review (30-11-2026)

Små fund, der ikke er rettet. Ingen af dem rammer normal singleplayer-brug.

- Antal timeouts nulstilles ved pause/resume, og pause ruller ikke ubekræftede timeout-trin tilbage.
- En fast ventradius, der er større end renderafstanden tillader, afvises ikke ved start. `resume` tjekker mod auto-værdien.
- Spilreglen `spectators_generate_chunks=false` tjekkes ikke ved start (står i README).
- En klient uden modden flyver ca. 200 s, før kørslen afbrydes. Start kunne afvise med det samme via `canSend`.
- `mark-swept` nulstiller geometri uden advarslen `geometry_reset`.
- Mens flyveren venter på generatoren, står spilleren på næste bane, så vanilla genererer omkring den uden om bremsen.
- Multiplayer: starter en anden spiller en kørsel, før en strandet spiller er kommet ind igen, overskrives dennes return point.
- Svar på pause/stop går kun til den, der startede kørslen.
- Bossbaren er bundet til spiller-objektet og forsvinder efter genforbindelse i en generate-kørsel.
- Et mislykket `ChunkResult` tælles som genereret (ingen realistisk udløser fundet).
- Config-skærmen ændrer den levende config-instans fra klienttråden.
- Testhuller: død under flyvning, advarslen ved lav renderafstand, generator-pause midt i en bane.

## Mulige forbedringer (ikke bestilt)

- Lad modden læse Xaeros cache-filer og selv springe det over, der allerede er på kortet (kræver, at flyveren kan springe stykker af en bane over). Foreslået til Mads 01-12, ikke bestilt.
- To faste tempoer ("nat" og "spil imens") i stedet for tal.

- Vente-området kunne følge sende-cirklen i stedet for et kvadrat, så banerne bliver bredere og flyveturen kortere.
- Disk-tjekket læser hele chunk-tagget for at se status. `IOWorker.scanChunk` med en visitor, der kun læser `Status`, ville være hurtigere på meget store verdener.
- Modrinth-udgivelse.
