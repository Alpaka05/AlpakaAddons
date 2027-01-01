<div align="center">

<img src="src/main/resources/assets/alpaka/icon.png" alt="Alpaka Addons" width="128">

# Alpaka Addons

**A client-side Fabric mod for Hypixel SkyBlock: slayer and dungeon helpers, prices, a better chat and a cleaner look.**

[![Latest release](https://img.shields.io/github/v/release/Alpaka05/AlpakaAddons?include_prereleases&label=release&color=29B6B2)](https://github.com/Alpaka05/AlpakaAddons/releases)
[![Build](https://github.com/Alpaka05/AlpakaAddons/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/Alpaka05/AlpakaAddons/actions/workflows/build.yml)
![Minecraft 26.4.1](https://img.shields.io/badge/Minecraft-26.4.1-8A6FDF)
![Fabric](https://img.shields.io/badge/loader-Fabric-DBB47E)
![Client-side](https://img.shields.io/badge/client--side-only-4C9A2A)

<img src="docs/readme/demo.gif" alt="In the SkyBlock hub: opening the config with /aa, browsing its pages, switching the Dungeon Map on, searching, and moving the map in the HUD editor" width="100%">

**[Download](https://github.com/Alpaka05/AlpakaAddons/releases)** · [Screenshots](#screenshots) · [Features](#features) · [Fair Play](#fair-play)

</div>

## About

Alpaka Addons adds quality-of-life features, HUDs and visual tweaks for Hypixel SkyBlock, and makes the game a little nicer to look at along the way. It includes:

- **Slayer Tracking:** boss timers, drops and XP for every slayer, with a live session HUD.
- **Dungeons:** a dungeon map, a leap menu, puzzle and terminal solvers, and door and mob highlights.
- **Prices:** what an item or a whole chest is worth, with price history, and a Profile Dashboard for any player.
- **A Better Chat:** tabs for Party, Guild and PMs, search, compact repeats, a filter for Hypixel's spam, smooth scrolling and a peek key.
- **Useful HUDs:** your inventory, a small player model, a performance line with the server's day, and a wide health bar, all movable.
- **Waypoints:** your own waypoints and routes on any island.
- **A Fresh Config:** every setting in one menu with search and four themes, and in OneConfig's own menu as well.

Alpaka Addons is most useful for **Slayers** and **Dungeons**, but a lot of it helps anywhere in SkyBlock, and some of it everywhere in Minecraft.

## Getting Started

1. **Install:** you need [Fabric Loader](https://fabricmc.net/use/installer/), [Fabric API](https://modrinth.com/mod/fabric-api), [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin) and Java 25. Download the newest `alpaka-<version>-mc26.4.1.jar` from [Releases](https://github.com/Alpaka05/AlpakaAddons/releases) and put it in your `mods` folder. [Mod Menu](https://modrinth.com/mod/modmenu) is optional.
2. **Set up:** type `/aa` in-game to open the config. The first time, a short welcome lets you pick the menu's look and start with the recommended features or with everything off. Every feature has its own switch and is easy to find with the search bar, and `/aa <term>` opens the config with that search already filled in. Prices, the Profile Dashboard and the update check need **Network Features**, which is off until you switch it on under General.
3. **Arrange your HUD:** `/alpakahud` opens the HUD editor, where you can move and resize every overlay.

## Screenshots

<!-- The pictures live in docs/readme/; docs/readme/README.md says how to take them again. -->

<table>
<tr>
<td width="50%"><img src="docs/readme/config.png" alt="The config menu on its Slayer page"><br><b>Config:</b> every feature sorted into pages, with a description and its settings next to it.</td>
<td width="50%"><img src="docs/readme/hud-editor.jpg" alt="The HUD editor with the Dungeon Map, the Slayer Session HUD and more"><br><b>HUD Editor:</b> drag and resize every overlay, from the Dungeon Map and the Slayer Session HUD to your inventory.</td>
</tr>
<tr>
<td><img src="docs/readme/command-wheel.jpg" alt="The command wheel"><br><b>Command Wheel:</b> your favorite commands on one key, sorted into pages.</td>
<td><img src="docs/readme/terminal.jpg" alt="The Click in Order terminal in the Custom Terminal GUI"><br><b>Custom Terminal GUI:</b> F7 terminals in a compact window with the solution drawn in. Practice them anywhere with <code>/alpakaterminal</code>.</td>
</tr>
<tr>
<td><img src="docs/readme/rare-drop.jpg" alt="A Judgement Core shown big on the screen with its name and price"><br><b>Rare Drop Animation:</b> a rare drop shows big on your screen, with its name and price. Only you see it.</td>
<td><img src="docs/readme/aura.jpg" alt="A player in the hub with the Arcane Sigil aura"><br><b>Aura:</b> an animated aura of light around you in third person. Only you see it.</td>
</tr>
</table>

## Features

<details>
<summary><b>Slayer</b></summary>

- **Slayer Drop Tracker:** counts kills and rare drops per slayer, with a sound on rare drops and optional share buttons for the rarest one. `/alpakaslayer since <item>` tells you how many bosses ago a drop last came.
- **Boss Timer:** times every fight from spawn to death, calls out personal bests per slayer tier and shows the running time on screen.
- **Session HUD:** live stats while a quest is active, with a choice of lines. It can be limited to slayer areas and pauses when you are idle.
- **Boss Spawn Alert** and **Miniboss Alert**, and the **Sven Alpha Chief Solver**, which marks the wolf to hit on Sven Packmaster V.
- **Clean Blaze** hides the particles, fire, attunement dust and Wisp pet pools of the Blaze slayer, and **Fire Pit Highlight** marks the pits on the floor.
- `/alpakastats` stores your stats in a folder you choose, for example a cloud-synced one, so they follow you across PCs.

</details>

<details>
<summary><b>Dungeons</b></summary>

- **Dungeon Map:** the map during the clear and a map of the boss arena, with room names, puzzles and your teammates.
- **Leap Menu:** the Spirit Leap menu as one big button per teammate, with head, name and class.
- **Solvers:** the solution of every Catacombs puzzle drawn in the room, plus **Terminal Solvers**, a **Custom Terminal GUI** in three styles and **Device Solvers** for F7 and M7. They never click for you. By default the Terminal Solvers ignore clicks made right after a terminal opens or within 50 ms of the last one. `/alpakaterminal` lets you practice terminals anywhere.
- **Dungeon Secrets** (not in 2.0.0 yet, comes with the next release)**:** marks a room's chests, items, bats and essences by kind, or leads you along a route from secret to secret. The marks of your room show through walls, and the route can wait until the room is cleared. Download the FlameOfWar or 3ppopka routes from the Secret Packs menu, and the list of all secrets for what a route leaves out, or import a file from Secret Routes Mod, Dungeon Rooms Mod, Skyblocker or Odin.
- **Door Highlight**, **Starred Mobs Highlight** and **Teammate Class Glow**.

</details>

<details>
<summary><b>Prices & Profiles</b></summary>

- **Item Value:** press a key over an item to see what it is worth, split into enchantments, stars, gemstones and upgrades at current prices, with its price history.
- **Chest Value:** press a key in a chest, backpack or your inventory to see what everything in it is worth.
- **Price Tooltip:** lowest BIN, Auction House average and Bazaar prices under every item's tooltip.
- **Price Guard:** a price typed for a Bazaar order or a BIN auction that is far off the market, such as `1.27` instead of `1.27m`, has to be confirmed twice. Auction prices come from SkyCofl, asked for by item.
- **Profile Dashboard:** `/alpakaprofile [name]` shows a profile's networth, skills, dungeons, slayers, pets, collections, museum and inventories, with graphs of its progress.
- **Custom Sign Input:** a search, price or amount bar instead of Hypixel's sign, which shows what `1.5m` means.
- **Drop Gallery:** takes a picture by itself of rare drops, slayer personal bests and level ups, and keeps them in a gallery you can filter by kind, island and date. `/alpakagallery` opens it.

</details>

<details>
<summary><b>Chat</b></summary>

- **Chat Tabs:** All, Party, Guild, Co-op, PMs and NPCs, with unread counts. Tab cycles through them.
- **Chat Search:** Ctrl+F filters the chat to messages containing your text.
- **Chat Peek:** hold a key to read and scroll the full chat while playing, even with a menu open.
- **Chat in Menus:** open the chat and type while an inventory or menu stays open.
- **Compact Chat:** repeated messages stack into one line with (x2), (x3)…
- **Message Filter:** hides the Hypixel spam you pick. Your own filters can hide a message too, or show a title or a notification with a sound when it arrives.
- **Expand Chat History:** keeps 1000 messages (up to 5000), even after leaving a server.
- **Smooth Chat:** messages slide in, scrolling glides, and an optional blurred, rounded background.
- **Chat Bubbles:** every message in a bubble of its own, colored by its channel.
- **Chat Heads:** a player's head in front of their messages while they are in your lobby.
- **Copy Chat**, **Chat Mentions**, **Custom Guild Tag** and a **Bridge Bot Formatter** that shows relayed Discord messages as `[Discord]`.

</details>

<details>
<summary><b>HUD & Interface</b></summary>

- **Inventory HUD:** your 27 inventory slots on screen, as a frosted panel or a chest.
- **Player Model HUD:** a small 3D version of yourself on screen, with your active pet and equipment.
- **SkyBlock Inventory:** your equipment beside the player in the inventory, and your pet in the offhand slot.
- **Wide Health Bar:** both heart rows in one line, since SkyBlock has no hunger.
- **Performance HUD:** the server's day, FPS, ping and TPS on one line or below each other, each part optional.
- **Notifications** for mentions, boss spawns and party invites, in any corner or at the top center.
- **Player Requests:** accept a party invite or a trade, friend, guild or duel request with Y, or dismiss it with N.
- **NPC Prompts:** answer NPC dialogs and Abiphone calls with a key instead of clicking the chat line.
- **Storage Preview:** hover a backpack or Ender Chest page in the Storage menu to see what is inside.
- **Scrollable Tooltips**, **Keep Item Name Visible**, **Old Master Stars** and **Container Background**, which can show your own picture behind menus.
- **Inventory Particles** drift over your inventory and chests.
- Four menu themes for the config and its windows: Dark, Light, OLED and Alpaka.

</details>

<details>
<summary><b>Visuals</b></summary>

- **Viewmodel:** position, size, rotation and swing of the held item, set with sliders or the mouse, with presets.
- **Enchant Glow:** an outline around the held item in the color of its rarity, in place of the enchantment glint.
- **Swing Trail**, **Equip Animation**, **Inspect Animation** and 1.8 **Sword Blocking** with 1.7 block-hitting.
- **Block Overlay:** custom outline and fill for the targeted block, with chroma and fade-in.
- **Etherwarp Overlay:** shows where you will land, with an optional line to the target.
- **Original Textures:** items, tooltips and text colors look like vanilla or your own resource pack instead of Hypixel's.
- **Hide Visual Clutter**, **Hide Mob Deaths**, **Hide Damage Flash**, **Hide Players**, **Hide Effects** and **Only Show Crit Damage**.
- **Fullbright**, **Zoom** and an option to skip the front view.

</details>

<details>
<summary><b>Cosmetics</b> (only you can see them)</summary>

- **Custom Name Tag** in third person with rainbow, gradient and wave effects.
- **Aura:** an animated aura of light around you in third person.
- **Rare Drop Animation:** a rare drop shows big on your screen, with a white outline, its name and its price.
- **Custom Damage Tags**, the **Sensei Hat** and **Player Scale**.

</details>

<details>
<summary><b>Social & Utility</b></summary>

- **Command Wheel:** a radial menu for your favorite commands, sorted into pages.
- **Command Shortcuts:** short aliases such as `/v` for `/visit`, and keys that run a command.
- **Inventory Buttons:** your own buttons around the inventory and every menu.
- **Waypoints:** your own waypoints and routes on any island, walked stop by stop. Imports waypoints from Coleweight, Skytils and SoopyV2.
- **Party Commands:** when a party member writes `!warp` or `!pt`, a Y/N prompt offers to run it for them.
- **Vanguard Helper:** when someone calls out a Vanguard mineshaft in guild or party chat, press Y to answer `inv`. Find one yourself and it offers to call it out, then to invite whoever answers.
- **Item Protection:** protect an item so it can't be dropped, sold, traded, auctioned or salvaged by accident.
- **Pickaxe Cooldown:** your pickaxe ability's cooldown as a ring or bar at the crosshair.
- **Dopamine Mining:** coins burst out of the block on every Pristine proc, with what it is worth, and a combo with a rank from D to SSS counts the blocks you break in a row.
- **Ragnarock:** the cast countdown under your crosshair instead of in the action bar, and the Strength it gave you in chat.
- **Quick Join**, **Cache Resource Pack**, **Ignore Filler Panes**, **Keep Cursor Position** and **Always Sprint**.
- **Custom Sounds** for menus, the hotbar, hits, slayer drops, boss spawns, a low-HP heartbeat and Etherwarp.

</details>

### Commands

| Command | What it does |
| --- | --- |
| `/aa` (also `/alpaka`) | Opens the config. `/aa <term>` searches it. |
| `/alpakahud` | Opens the HUD editor. |
| `/alpakaprofile [name]` | Opens the Profile Dashboard on your profile or another player's. |
| `/alpakagallery` | Opens the Drop Gallery. |
| `/alpakaslayer [slayer]` | Shows your slayer kills and drops, or the full drop history of one slayer. |
| `/alpakaslayer since <item>` | Shows how many bosses ago a drop last came, with buttons to share it. |
| `/alpakastats folder <path>` | Moves your stats to another folder. `folder default` moves them back. |
| `/alpakapreset <1-3>` | Loads a viewmodel preset. `save <1-3>` saves the current settings. |
| `/alpakaterminal [terminal]` | Opens a practice terminal. Nothing is sent while you practice. |
| `/awp` (also `/alpakawaypoints`) | Opens the Waypoints menu. `/awp help` lists adding, routes, import and export. |

Every key, such as **Zoom**, **Chat Peek**, **Command Wheel** or **Item Value**, is set in the config, right under the feature it belongs to.

## Fair Play

Alpaka Addons runs entirely on your client and follows the [Hypixel rules](https://hypixel.net/rules). It only shows or rearranges what the game already tells you, or what you look up yourself. There are no macros, no automation and nothing that plays the game for you.

**Not affiliated with Hypixel.** Alpaka Addons is a fan-made mod. It is not affiliated with, endorsed by or associated with Hypixel Inc. or Mojang.

**Chat and commands.** The mod sends a chat message or command only when you act: pressing Enter in chat, pressing a key that answers a prompt or runs a command of yours, clicking a button, a slot or a chat line, or picking a command on the command wheel. Each of those sends exactly one command. Share buttons only fill your chat box, so you read the message and send it yourself. Every outgoing command goes through one place in the code, and a test fails the build if anything else tries to send one. Three things send without a click, each only while you have it switched on:

- **Quick Join** sends `/skyblock` once after you join Hypixel (off by default).
- **Auto Answer** replies in party chat when a party member asks for something like `!tps` (off by default, at most once every two seconds).
- The **Performance HUD's ping** uses Minecraft's own ping request to the server, which nobody sees and which changes nothing, at most once every five seconds.

When a server offers a resource pack, the mod's pack cache answers it the way Minecraft itself does.

**What the mod reads.** In the game, only what your client already has:

- chat lines, the sidebar, the tab list and boss name tags, for the slayer tracker and timers
- the item data of your own items, for overlays such as Etherwarp and Item Value
- the contents of menus, and only once you have opened them yourself

**What it contacts.** With "Network Features" on (off by default, under General), the mod asks these services. Each request is made because you opened something or because the feature needs it right then. None of them gets your Minecraft login.

- **Hypixel's public API** (api.hypixel.net): the current mayor, for slayer XP; the list of SkyBlock items, collections, skills and Bingo dates, for icons and the Profile Dashboard; Bazaar prices when the AlpakaAddons API can't be reached. These need no key and send nothing about you.
- **SkyCofl** (sky.coflnet.com): auction prices and price history, for Item Value, its price graph and the Auction House price suggestions. Requests name the item, never you.
- **The NotEnoughUpdates repository** on GitHub: item looks, pet heads and the lists behind the Bestiary, Museum, skill trees and rabbits.
- **The AlpakaAddons API** (api.alpaka.yt), the mod's own server (its code is in `backend/`). For prices it hands out the Bazaar's, Hypixel's public list cut down to what the mod reads, without a login. When you open the Profile Dashboard on a player, it asks Hypixel's API for that player's profile with a key that stays on that server, and answers only with what the dashboard shows of the player you look up, by name or UUID, including whether they are online and where. To log in, the API hands out a one-time id, the game tells Mojang's session server that you join a server with that id, the way joining any server works, and the API asks Mojang whether you did. Your access token only goes to Mojang, never to the API. The login lasts 12 hours and is kept in `config/alpaka-api-login.json`; once you have used the dashboard, the mod renews it in the background when the game starts, so the dashboard opens without waiting for it. The API keeps its answers for up to an hour (your own profile for 10 minutes) and nothing about who asked for what; it is reached through Cloudflare, which sees your address and the request like any website's host. Your own profile's last look is kept in `config/alpaka-profile-cache/` and shown at once the next time you open the dashboard, while the new one loads.
- **For the Profile Dashboard's graphs**, only when you open it on a player: **Soopy** (api.soopy.dev) for the profile's history, and **SkyKings** (api.skykings.net) only if you entered your own SkyKings key. They are asked for the player you look up, by UUID.
- **Secret Routes Mod's repository** on GitHub: the FlameOfWar and 3ppopka dungeon routes, only when you press Download or Update in the Secret Packs menu.
- **Dungeon Rooms Mod's repository** on GitHub: the list of all dungeon secrets, only when you press Download or Update in the Secret Packs menu.
- **GitHub**, with "Update Check" on: once per start, whether a newer release is out. Only after you click Install and confirm does it download that release's jar from GitHub, check it against GitHub's checksum and swap it in when you close the game.

Player heads load their skins from Mojang, as everywhere in Minecraft. With "Network Features" off, the mod makes none of these requests.

**Guardrails.**

- Commands that delete or move your data (`/alpakaslayer reset`, `/alpakastats folder`, `/alpakapreset save`) work only when you type them. A clickable chat message cannot run them.
- An update installs only after you confirm it on a screen. The chat button and `/alpakaupdate install` just open that screen, and the command works only when you type it.

## Feedback & Bugs

Found a bug or have an idea? Open an [issue](https://github.com/Alpaka05/AlpakaAddons/issues). Please include your mod version and, for crashes, the log.

## Building

```bash
./gradlew build
```

The jar ends up in `build/libs`. The AlpakaAddons API behind the Profile Dashboard is a build of its own in `backend/`: `./gradlew -p backend build`. To have every build copied straight into your launcher as well, set `deploy_target` (`modrinth`, `oneclient` or `both`) and, for the Modrinth App, `modrinth_profile` in your own `~/.gradle/gradle.properties`.

### Versions

The version comes from the git tags, not from a file. A tagged commit builds as that version (`1.3.0`); any other commit builds as how far it is past the last release (`1.3.0+4.a1b2c3d`, plus `.dirty` with uncommitted changes). Releasing means tagging:

```bash
git tag 1.4.0 && git push origin 1.4.0
./gradlew build
```

Raise the middle number for a release with new features (1.3.0 → 1.4.0), the last one for a release that only fixes bugs (1.3.0 → 1.3.1).

A branch working towards the next major version sets `version_line` in `gradle.properties`, such as `version_line=3.0.0`. Its builds are then named for that version, `3.0.0-alpha+134.0de331d`, until a tag of it exists. Test builds handed out before the release are tagged as betas, `3.0.0-beta.1`, and published as GitHub pre-releases; only players already on a pre-release, or with Update Stream set to Pre-Releases, are told about them.
