# Pictures for the README

The README on the repository's front page shows these pictures. They are all taken in the SkyBlock
hub, with the dev client on a local [HypixelRecreation](https://github.com/Swofty-Developments/HypixelRecreation)
server. What that server can't show (real chat, prices, the Profile Dashboard, a real dungeon) is
taken in the game on Hypixel.

Keep each picture under about 1 MB: PNG for menus (flat colors), JPEG at quality 88 for pictures
of the world. Take them at 1920x1080 with the GUI scale on Auto, so every picture has the same
layout as most players see it.

## From the hub

| File | What it shows |
| --- | --- |
| `config.png` | `/aa`, Slayer page, Slayer Session HUD selected. |
| `hud-editor.jpg` | `/alpakahud` with the Dungeon Map (room names and secrets on), slayer, inventory and player model HUDs. |
| `command-wheel.jpg` | The Command Wheel with eight commands and a second page. |
| `terminal.jpg` | `/alpakaterminal numbers` with Terminal Solvers and the Custom Terminal GUI on. |
| `rare-drop.jpg` | Rare Drop Animation, Test Animation (the first one is the Judgement Core). |
| `aura.jpg` | Aura, Arcane Sigil, third person from behind, HUD hidden with F1. |

- Check out the release's tag before starting the client: the config shows the version, and a commit
  after the tag or uncommitted changes add to it.
- Pass the address to the client:
  `./gradlew runClient --args="--username Alpaka --quickPlayMultiplayer localhost:25565 --width 1920 --height 1080"`.
  Use `localhost`, not `127.0.0.1`: the mod takes only Hypixel and `localhost` for SkyBlock.
- The server's items carry no Hypixel item id, so Item Value and Chest Value can't price them.
- The sky follows the SkyBlock clock and is bright from about 9pm to 2pm. Put the pet away, it
  floats in front of the camera, and clear the chat with F3+D.

Without such a server, the screenshot tour shows the same menus in a flat world
(`ALPAKA_SCREENSHOT_TOUR=config-slayer,hud-editor-world,command-wheel-long`, see `DevScreenshotTour`).

## The demo (`demo.gif`)

A recording of the same client at 960x540 (the same layout as 1920x1080, at half the size): the hub,
`/aa` typed in chat, the World, Chat and Dungeon pages, Dungeon Map switched on, "etherwarp" typed
into the search, then the HUD Editor button, the map dragged, and back to the hub. About 21 seconds,
12 frames per second, one shared 255-color palette without dithering, under 2 MB. Before recording,
switch off the tutorial hints (`tutorialStep:none` in `run/options.txt`).

## From Hypixel

To be taken in the game and added to the Screenshots table of the README:

| File | What it shows |
| --- | --- |
| `slayer.jpg` | A slayer boss fight with the Session HUD and the Boss Timer. |
| `profile-overview.png` | `/alpakaprofile` on a well-known profile, Overview page. |
| `profile-networth.png` | The same profile's Networth page with its graph. |
| `item-value.jpg` | The Item Value popup over an expensive weapon or armor piece. |
| `chest-value.jpg` | Chest Value open in a full backpack or Ender Chest page. |
| `chat.jpg` | The chat in the hub with Chat Tabs, unread counts and compact repeats. |
| `etherwarp.jpg` | The Etherwarp Overlay on a target block, with the line to it. |
| `dungeon-run.jpg` | The Dungeon Map and a solved puzzle during a real run. |
