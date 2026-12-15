# Island Soundtrack — Konzept & Architektur

## 1. Idee & Ziel

**Island Soundtrack** bringt eigene, dynamisch überblendende Hintergrundmusik für **jede einzelne Hypixel-SkyBlock-Insel**, optionale **Zonen-Overrides** und **Bosskämpfe** in AlpakaAddons — komplett gesteuert im **Sounds**-Tab der Config.

- **Sofort einsatzbereit (Out-of-the-Box):** Der Mod bringt einen komplett eigenständig komponierten 27-Track-Original-Soundtrack (nahtlos loopende OGG-Vorbis-Dateien) für **alle 24 SkyBlock-Inseln** plus **3 Bosskampf-Themes** (Slayer, Dungeon-Boss, Welt-/Drachen-Boss) mit.
- **Eigene lokale OGG-Dateien (Zero-Friction):** Spieler können jederzeit eigene `.ogg`-Dateien nutzen — entweder per **Dateiauswahl (SDL-Dialog)** direkt im Soundtrack-Manager oder durch einfaches Ablegen im Ordner `config/alpaka-soundtracks/` (z. B. `hub.ogg`, `crimson_isle.ogg`, `boss_slayer.ogg`, `zone_dragons_nest.ogg`). Kein Resource-Pack-Reload nötig.
- **Weiche Überblendung (Equal-Power Crossfade):** Beim Wechsel von Insel, Zone oder Bosskampf blenden alter und neuer Track über eine konstante Energie-Kurve (`cos`/`sin`) fließend ineinander über, ohne Lautstärkeloch und ohne harte Schnitte.

---

## 2. Abdeckung: Alle 24 SkyBlock-Inseln + Bosskämpfe + Zonen

### 2.1 Alle 24 SkyBlock-Inseln (1:1 aus `Islands.kt`)

| # | Insel (Tab-List Name) | Slug / Dateiname | Komponierter Built-in Track | Stil & Stimmung |
|---|---|---|---|---|
| 1 | Private Island | `private_island` | *Hearth & Sky* | Warmer 3/4-Walzer (Felt Piano, Harfe, Cello) |
| 2 | Garden | `garden` | *Sunlit Plots* | Entspannt-fröhlich (Akustikgitarre, Marimba, Flöte) |
| 3 | Hub | `hub` | *Village Square* | Klassisches RPG-Dorf-Theme (Laute, Flöte, Streicher) |
| 4 | Dark Auction | `dark_auction` | *Velvet Bids* | Geheimnisvoller 3/4-Takt (Pizzicato, Celesta, Kontrabass) |
| 5 | The Farming Islands | `the_farming_islands` | *Golden Harvest* | Lebhafter Folk (Gitarre, Mandoline, Flöte, Shaker) |
| 6 | The Park | `the_park` | *Canopy Breeze* | Ruhige Wald-Atmosphäre (Marimba, Panflöte, Harfe) |
| 7 | Moonglade Marsh | `moonglade_marsh` | *Bioluminescent Mist* | Ätherisch-mystisch (Shimmer-Bells, Pads, Kalimba) |
| 8 | Torrhus Canyon | `torrhus_canyon` | *Red Rock Echoes* | Staubige Canyon-Gitarre, Echo-Flöte, tiefe Toms |
| 9 | Spider's Den | `spiders_den` | *Silk & Shadow* | Unheimlich-gespannt (Phrygisch, Pizzicato, Woodblock) |
| 10 | The End | `the_end` | *Void Horizon* | Kosmisch-weit (End-Pads, Obsidian-Glocken, Sub-Drone) |
| 11 | Crimson Isle | `crimson_isle` | *Brimstone Reign* | Vulkanisch-dramatisch (Hörner, Kriegstrommeln, Chor) |
| 12 | Gold Mine | `gold_mine` | *Pickaxe & Lantern* | Munterer Minen-Groove (Gitarre, Amboss-Klicks, Bass) |
| 13 | Deep Caverns | `deep_caverns` | *Echoing Shafts* | Hallende Höhlen-Marimba, Tropf-Plucks, tiefer Bass |
| 14 | Dwarven Mines | `dwarven_mines` | *Halls of Mithril* | Erhabene Zwergenhalle (Blechbläser, Amboss, Cello) |
| 15 | Crystal Hollows | `crystal_hollows` | *Prismatic Depths* | Funkelnde FM-Kristall-Chimes, Glas-Marimba, weite Pads |
| 16 | Mineshaft | `mineshaft` | *Glacite Silence* | Eisig-gespannt (Frost-Glocken, sparsames Piano) |
| 17 | Backwater Bayou | `backwater_bayou` | *Swamp Lantern* | Entspannter Sumpf-Groove (Gitarre, Kalimba, Bass) |
| 18 | Lotus Atoll | `lotus_atoll` | *Coral Tide* | Tropische Insel-Marimba, Kalimba, leichte Harfe |
| 19 | Jerry's Workshop | `jerrys_workshop` | *Snowfall Hearth* | Festlicher Winter-Walzer (Celesta, Glöckchen, Streicher) |
| 20 | Dungeon Hub | `dungeon_hub` | *Before the Gate* | Düstere Kathedrale (Chor-Pad, tiefes Horn, Glocken) |
| 21 | Catacombs | `catacombs` | *Crypt Sprint* | Treibender Gothic-Clear (Streicher-Ostinato, Percussion) |
| 22 | Kuudra | `kuudra` | *Tides of Ash* | Schneller Vulkan-Raid (Kriegstrommeln, Brass-Stabs) |
| 23 | The Rift | `the_rift` | *Inverted Clockwork* | Surreales Uhrwerk (Tick-Plucks, schwebende Pads) |
| 24 | Critter Safari | `critter_safari` | *Wild Trail* | Abenteuerliche Natur-Grooves (Kalimba, Marimba, Flöte) |

### 2.2 Bosskampf-Overrides (3 Built-in Tracks + optionale Spezial-Overrides)

| Trigger | Erkennung | Built-in Track | Optionale lokale Spezial-Dateien |
|---|---|---|---|
| **Dungeon Boss** | `DungeonState.inBossRoom` | `boss_dungeon` (*Necron's Throne*) | `boss_dungeon_<floor>.ogg` (z. B. `boss_dungeon_f7.ogg`, `boss_dungeon_m7.ogg`) |
| **Slayer Boss** | `SlayerQuestDetector.inBossFight` | `boss_slayer` (*Blood & Steel*) | `boss_slayer_<type>.ogg` (z. B. `boss_slayer_blaze.ogg`, `boss_slayer_enderman.ogg`) |
| **Welt- / Drachen-Boss** | `BossHealthOverlayAccessor` (SkyBlock Dragons, Arachne, Magma Boss, Ashfang, Barbarian Duke X, Bladesoul, Mage Outlaw; Kuudra nutzt seinen eigenen Insel-Track) | `boss_world` (*Wings of the Void*) | `boss_dragon.ogg`, `boss_arachne.ogg` usw. |

### 2.3 Zonen-Overrides

Die aktuelle Zone wird über die bereits gecachte Sidebar-Zeile `⏣ <Zone>` aus `SkyblockUtils.getSidebarLines()` gelesen.

- Spieler können im **Soundtrack Manager** beliebige Zonen-Regeln anlegen (z. B. `Dragon's Nest`, `Crystal Nucleus`, `Void Sepulture`, `Bazaar Alley`) oder einfach `zone_<slug>.ogg` in `config/alpaka-soundtracks/` ablegen.
- Zonen-Wechsel nutzen eine kurze **Stabilitäts-Hysterese (0,8 s)**, damit beim Laufen über eine Zonengrenze kein ständiges Hin- und Her-Faden entsteht.

---

## 3. Prioritäts-Hierarchie (Track-Auflösung)

Zu jedem Tick ermittelt `SoundtrackResolver` den Ziel-Track in strikter Reihenfolge:

1. **Vorschau / Test-Override:** Aktive Preview aus dem Soundtrack-Manager oder `/alpakasoundtrack play <slug>`.
2. **Nicht auf SkyBlock:** Wenn `Island Soundtrack` aktiv ist, aber der Spieler SkyBlock verlässt, blendet der Soundtrack sauber aus und gibt an Vanilla-Musik zurück.
3. **Bosskampf** (wenn `Boss Fight Music` aktiviert):
   - Dungeon Boss (`boss_dungeon_<floor>` → `boss_dungeon`)
   - Slayer Boss (`boss_slayer_<type>` → `boss_slayer`)
   - Welt-Boss (`boss_world`)
   - Mit **Boss-Cooldown (2,5 s)** nach Kampfende, um kurzes Sidebar-Flackern abzufangen.
4. **Zone** (exakter Match auf `⏣ <Zone>` in den Zonen-Regeln oder `zone_<slug>.ogg` im Ordner).
5. **Insel** (`Islands.current()` — benutzerdefinierte Zuweisung / lokale `<slug>.ogg` / Built-in Track, sofern nicht auf *Muted* gestellt und `Built-in Soundtrack` aktiv).

---

## 4. Technische Architektur (Minecraft 26.3 / OpenAL)

### 4.1 Playback & Streaming ohne RAM-Overhead

- **SoundSource.MUSIC:** Alle Soundtrack-Instanzen laufen auf dem Musik-Kanal von Minecraft. Dadurch funktionieren Minecrafts eigene **Master-** und **Music-Lautstärkeregler**, OpenAL-Gerätewechsel und das Weiterlaufen im Pause-/Config-Menü automatisch.
- **Built-in Tracks:** Liegen unter `assets/alpaka/sounds/soundtrack/<slug>.ogg` und sind in `assets/alpaka/sounds.json` mit `"stream": true` registriert.
- **Lokale OGG-Dateien (`config/alpaka-soundtracks/`):**
  - Über ein gezieltes, optionales Mixin in `SoundBufferLibraryMixin` (`alpaka.cosmetic.mixins.json`) werden Identifiers mit dem Pfad-Präfix `sounds/soundtrack_local/` auf den registrierten lokalen `Path` aufgelöst.
  - Statt Vanillas `LoopingAudioStream` (der per `BufferedInputStream.mark(Integer.MAX_VALUE)` die komplette Datei im RAM puffert!) nutzt Alpaka einen eigenen **`LoopingFileAudioStream`**, der am Dateiende einfach den `InputStream` neu öffnet — konstanter Minimal-RAM selbst bei großen 50-MB-OGGs.
  - Beim Import über den Dateidialog wird per `OggS`-Header-Prüfung, Dateigrößenlimit (128 MB) und `JOrbisAudioStream`-Probelauf auf einem Worker-Thread validiert, dass die Datei wirklich gültiges Ogg Vorbis ist.

### 4.2 Equal-Power Crossfade & Vanilla-Musik-Unterdrückung

- **`SoundtrackPlayer`** verwaltet ein aktives Deck sowie eine Liste ausblendender Decks (typisch 0–1 während eines Übergangs; Minecrafts Streaming-Pool hat 8 Kanäle).
- Lautstärke-Kurve während des Crossfades (`t ∈ [0, 1]`):
  - Einblendend: `sin(t * π / 2)`
  - Ausblendend: `cos(t * π / 2)`
- Bei jedem Fade-Schritt oder Slider-Update wird `soundManager.refreshCategoryVolume(SoundSource.MUSIC)` aufgerufen — dadurch laufen Crossfades und Live-Previews auch dann butterweich, wenn das Spiel im Singleplayer-Pause- oder Config-Menü steht.
- **`MusicManagerMixin`** (`alpaka.cosmetic.mixins.json`) stoppt und pausiert Vanillas `MusicManager`, solange `IslandSoundtrackFeature.shouldSuppressVanillaMusic()` aktiv ist, und gibt ihn sofort wieder frei, sobald der Soundtrack aus ist oder SkyBlock verlassen wird.

---

## 5. UI & Integration im Sounds-Tab

In `ConfigTree.LAYOUT` unter **General → Sounds** erscheint `Island Soundtrack` als eigenes Feature (vor `Custom Sounds` oder direkt danach) mit folgenden Optionen:

- **Island Soundtrack** *(Toggle)* — Hauptschalter (auch in `Disable All Features` enthalten)
- **Volume** *(Slider, 0–100 %, Standard 70 %)* — Musiklautstärke (multipliziert mit Minecrafts Music/Master)
- **Crossfade** *(Slider, 0.5–8.0 s, Standard 2.5 s)* — Überblenddauer
- **Built-in Soundtrack** *(Toggle, Standard An)* — Nutzt die 27 komponierten Tracks für Inseln ohne eigene `.ogg`-Datei
- **Boss Fight Music** *(Toggle, Standard An)* — Schaltet bei Slayer-, Dungeon- und Weltbossen auf Bossmusik um
- **Now Playing Notice** *(Toggle, Standard An)* — Zeigt beim Track-Wechsel kurz den aktuellen Titel an
- **Manage Tracks** *(Action → `IslandSoundtrackScreen`)* — AlpakaStyle-Manager mit:
  - Filter-Tabs (**All / Islands / Bosses / Zones**) + Suchfeld (`TakesTypedText`)
  - Liste aller 24 Inseln, 3 Boss-Kategorien und eigener Zonen-Regeln
  - Pro Eintrag: Status (*Built-in*, *Custom: datei.ogg*, *Muted*), **Play/Stop Preview**, **Pick .ogg** (nativer `SDLDialog`), **Mute / Reset**
  - Footer: Neue Zonen-Regel anlegen (+ *Use Current Zone*), **Open Folder**, **Stop Preview**
- **Open Soundtrack Folder** *(Action)* — Öffnet direkt `config/alpaka-soundtracks/`

Alle Optionen erscheinen über `OneConfigTree` automatisch auch in OneConfig (OneClient).

---

## 6. Testen & Entwickler-Befehl

Für sofortiges Testen — auch ohne jede Insel einzeln abzufliegen oder im Singleplayer:

- `/alpakasoundtrack` — Zeigt aktuelle Insel, Zone, Boss-Status und laufenden Track.
- `/alpakasoundtrack play <slug>` — Spielt jeden der 27 Tracks (inkl. Crossfade!) sofort mit Tab-Completion an.
- `/alpakasoundtrack stop` — Beendet den Test-Override und kehrt zur automatischen Insel-Erkennung zurück.
- `/alpakasoundtrack reload` — Liest `config/alpaka-soundtracks/` neu ein.
