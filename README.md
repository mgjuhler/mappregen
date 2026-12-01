# MapPregen

Fabric-mod til Minecraft, der forudgenererer verdenen i baggrunden og flyver din spiller hen over den i spectator, så dit kort (fx Xaero's World Map) bliver fyldt ud. Flyveren går først videre, når chunks er nået frem til din klient, tempoet kan styres, og en større radius fortsætter ved kanten i stedet for at starte forfra.

Understøtter Minecraft **26.1 – 26.1.2**. Kræver [Fabric API](https://modrinth.com/mod/fabric-api) og [Cloth Config](https://modrinth.com/mod/cloth-config). [Mod Menu](https://modrinth.com/mod/modmenu) er valgfri og giver adgang til indstillingsskærmen.

## Hvorfor

En kort-mod tegner kun de chunks, din klient har modtaget, og det sker kun inden for renderafstanden af din spiller. Rene pregen-mods genererer chunks inde i serveren, så kortet forbliver tomt. MapPregen gør begge dele:

- **Generatoren** laver chunks i serveren forud, flere ad gangen, og springer dem over, der allerede findes på disken.
- **Flyveren** flytter din spiller i spectator langs baner omkring centrum og går først videre, når klienten har modtaget alle chunks omkring den.

Når flyveren kommer forbi, ligger chunks allerede klar, så turen går hurtigt og let.

## Sådan bruger du den

1. Læg jar-filen i `mods` sammen med Fabric API og Cloth Config.
2. Gå ind i din verden og skriv `/pregen start`. Radius og centrum tages fra indstillingerne (standard 5000 blokke omkring 0,0 i Overworld).
3. Lad spillet stå. Bjælken øverst viser bane, procent og anslået resttid. Når den er færdig, står du igen præcis, hvor du startede, i samme gamemode.

Vil du ud undervejs, så skriv `/pregen stop`, eller sæt en tast til "Stop MapPregen" under Indstillinger → Styring.

### Kommandoer

| Kommando | Gør |
|---|---|
| `/pregen start [radius] [centerX centerZ]` | Genererer forud og flyver. Det er den, du normalt bruger. |
| `/pregen generate [radius] [centerX centerZ]` | Kun generering. Du kan spille videre imens. Også egnet på en server. |
| `/pregen sweep [radius] [centerX centerZ]` | Kun flyvning, til en verden der allerede er genereret. |
| `/pregen pause` og `/pregen resume` | Pause sætter dig tilbage. Resume fortsætter, hvor den slap. |
| `/pregen stop` | Stopper og sætter dig tilbage. Fremdriften gemmes. |
| `/pregen status` | Bane, procent, tempo og resttid. |
| `/pregen speed <chunksPrTick> [blokkePrTick]` | Ændrer tempo under kørslen. |
| `/pregen mark-swept <radius>` | Markerer området inden for radius som allerede fløjet. |
| `/pregen reset [confirm] [dimension]` | Glemmer fremdriften for en dimension. Chunks på disken røres ikke. |

Radius er afstanden fra centrum i hver akse, målt i blokke. Radius 5000 giver cirka 10.000 × 10.000 blokke.

### Større radius

Fremdriften gemmes i verdenen pr. dimension. Kører du `/pregen start 8000` efter en færdig kørsel på 5000, fortsætter den ved kanten. Stopper du midt i det, fortsætter næste kørsel, hvor du slap.

### Har du brugt world-pregen-datapacken før?

Så er en del af kortet allerede fløjet. Skriv `/pregen mark-swept <radius>` med den radius, datapacken nåede, før du starter. Markeringen runder ned til hele baner, så den aldrig springer noget over, der ikke er på kortet.

### Tempo

Standarden er rolig: 2 nye chunks og 2 blokke pr. tick. Flyveren holder desuden igen, når serveren er presset, og bjælken viser det. Skal det gå hurtigere, mens du ikke bruger maskinen, så skriv fx `/pregen speed 8 8`. Det gælder kun den kørende kørsel.

Under flyvningen kigger kameraet op i himlen. Så skal spillet ikke bygge det terræn, du flyver over, og kortet får stadig sine chunks. Det kan slås fra i indstillingerne.

Melder den til sidst, at nogle trin gik videre, før alle chunks var nået frem, kan kortet have huller dér. Kør i så fald med lavere tempo eller længere ventetid.

### Indstillinger

Mod Menu → MapPregen, eller filen `config/mappregen.json`:

- radius, centrum og flyvehøjde pr. dimension
- nye chunks pr. tick og automatisk bremse
- højst blokke pr. tick, ventradius (auto som standard), ventetid og mindste ophold pr. trin
- fremdriftsbjælke og chatbesked pr. bane

## Begrænsninger

- Kortet fyldes kun ud hos den spiller, der flyver.
- Flyvning på en server kræver modden på både server og klient. `/pregen generate` virker med modden på serveren alene.
- Ændrer du renderafstand mellem to kørsler, bevares fremdriften, rundet ned til hele baner af den nye bredde. Ændrer du centrum, starter den forfra. Allerede genererede chunks springes stadig hurtigt over.
- Området er kvadratisk, ikke cirkulært.
- Spilreglen `spectators_generate_chunks` skal være slået til (standard). Ellers indlæser serveren intet omkring en spectator, og flyvningen går i stå.
- I singleplayer står kørslen stille, mens spillet er på pause (Esc-menuen, eller når vinduet mister fokus med "pause ved tabt fokus" slået til, F3+P).
- På en dedikeret server skal Cloth Config også ligge på serveren. Sæt `pause-when-empty-seconds=0` i `server.properties`, hvis `/pregen generate` skal køre uden spillere online.

## Byg selv

Kræver JDK 25.

```
gradlew build              # jar i build/libs + enhedstests
gradlew runClientGameTest  # automatiske in-game-tests
```

## Licens

MIT. Skrevet fra bunden; afløser forken [mgjuhler/world-pregen](https://github.com/mgjuhler/world-pregen).

---

## English

MapPregen is a Fabric mod that pre-generates your world in the background and flies your player over it in spectator mode, so a map mod such as Xaero's World Map fills in. A map mod only draws chunks your client has received, which is why server-side pre-generators leave the map empty.

- `/pregen start [radius] [centerX centerZ]` generates ahead and flies. Leave the game running; you are put back exactly where you were when it finishes.
- `/pregen generate` only generates, `/pregen sweep` only flies.
- `/pregen pause`, `/pregen resume`, `/pregen stop`, `/pregen status`, `/pregen speed <chunksPerTick> [blocksPerTick]`.
- `/pregen mark-swept <radius>` marks an area an earlier tool already covered as flown.
- Progress is stored in the world per dimension. A larger radius continues at the edge instead of starting over.
- The player only steps on once the client has received every chunk around it. If a step times out it moves on and tells you at the end, so a possible hole is never silent.

Requires Fabric API and Cloth Config. Mod Menu is optional. Settings live in Mod Menu or `config/mappregen.json`. Flying on a server needs the mod on both sides.
