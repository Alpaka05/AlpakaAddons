# Pictures for the README

The README on the repository's front page shows these pictures. They are taken in two places:
menus, editors and effects that need no server come from the dev client's screenshot tour, and
everything that needs Hypixel (real chat, a slayer fight, prices, the Profile Dashboard) is taken
in the game on Hypixel.

Keep each picture under about 1 MB: PNG for menus (flat colors), JPEG at quality 88 for pictures
of the world. Take them at 1920x1080 with the GUI scale on Auto, so every picture has the same
layout as most players see it.

## From the screenshot tour

| File | Tour picture |
| --- | --- |
| `config.png` | `config-slayer` |
| `hud-editor.jpg` | `hud-editor-world` |
| `command-wheel.jpg` | `command-wheel-long` |
| `rare-drop.jpg` | `rare-drop-animation-slayer` (tour mode `rare-drop-animation`) |
| `dungeon-map.png` | `dungeon-map-room-labels` (tour mode `dungeon-map`) |

Several picture names can be given at once, separated by commas:

```bash
ALPAKA_SCREENSHOT_TOUR=config-slayer,hud-editor-world,command-wheel-long \
  ./gradlew runClient -Pdeploy_target=none -PwindowSize=1920x1080
ALPAKA_SCREENSHOT_TOUR=dungeon-map ./gradlew runClient -Pdeploy_target=none -PwindowSize=1920x1080
ALPAKA_SCREENSHOT_TOUR=rare-drop-animation ./gradlew runClient -Pdeploy_target=none -PwindowSize=1920x1080
```

The pictures land in `run/screenshots/`. Commit everything first: the config shows the version,
and uncommitted changes add `.dirty` to it.

## The demo (`demo.gif`)

A recording of the dev client at 960x540 (the same layout as 1920x1080, at half the size): `/aa`
typed in chat, the World, Chat and Dungeon pages, Dungeon Map switched on, then "etherwarp" typed
into the search. About 24 seconds, 12 frames per second, one shared 255-color palette, under 1 MB.
Before recording, switch off the tutorial hints (`tutorialStep:none` in `run/options.txt`) and
clear the chat with F3+D.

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
| `aura.jpg` | An aura and the Custom Name Tag in third person, somewhere scenic. |
