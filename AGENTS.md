# AlpakaAddons

Client-side Fabric mod for Hypixel SkyBlock (Java + some Kotlin), mod id `alpaka`. Players install it
from the GitHub releases. The maintainer plays and tests on a Mac; the agents work on a Linux server
without a display.

This file is for every coding agent (Claude Code, Codex, or any agent run through T3 Code);
`CLAUDE.md` only imports it. More rules live in `.agents/rules/`. The maintainer's words in a
session always win over this file.

## Minecraft 26.3: what changed without a compile error

`main` is on Minecraft 26.3 since 2026-12-07 (before, `mc-26.3` was a twin line next to a 26.2
main). 26.3 swapped GLFW for SDL3 and moved the render API to `com.mojang.renderpearl`; that code
compiles does not mean it works. Code taken over from the 26.2 line (`mc-26.2`, old PRs and drafts)
has to be ported with these in mind:

- **Keys and mouse:** `KeyEvent.key()` is an SDL scancode (`InputConstants.KEY_*`; 1 to 9 run in
  a row and 0 comes after 9), `keycode()` is the character on the player's layout, mouse buttons
  count from 1 (`MouseButtons`; a container click is still left 0, right 1) and the modifier bits
  are per side (`InputConstants.MOD_*`).
- **Typed characters** only arrive while text input is switched on. A screen with a `charTyped`
  of its own implements `TakesTypedText` (see `TypedTextInput`); `TypedTextInputTest` fails for
  one that does not.
- **Mixins:** a hook whose target moved or changed its signature still compiles. Apply them all
  offline after porting (`mixcheck`, see the maintainer's memory) and compare vanilla's hooked
  methods with 26.2.
- **Rendering:** a pipeline draws to no target unless it calls `withColorTargetState`. Shaders
  need `#extension GL_ARB_separate_shader_objects`, a `layout(location = ...)` on every `in` and
  `out`, `#include` instead of `#moj_import`, and 26.3's member order in `DynamicTransforms` and
  `Globals`. Every blended render type drawn in the level needs `setOitPipelines`. `pipecheck`
  (maintainer's memory) compiles all pipelines without the game.
- **First-person hands** are two classes: `FirstPersonHandsAndItems` holds the items and hand
  heights and ticks, `FirstPersonHandsAndItemsRenderer` draws.
- **Tooltips** only keep the gap under their first line when asked to: pass `true` as the last
  argument of `setTooltipForNextFrame(font, lines, image, x, y, style, true)` for a title over
  its details.

## Minecraft 26.4.1: what changed without a compile error

The same kind of list for 26.4.1. Code taken over from the 26.3 line has to be ported with these in
mind:

- **Slots are widgets** (`SlotWidget`, in `SlotGroup`s). They are laid out in `init`, before Fabric's
  `AFTER_INIT`: moving a slot afterwards needs `updateScreenPositions()`. `slotClicked` takes the
  widget and is the one place every click goes through, the keyboard's included: Enter and space
  click the slot that has the focus, which is the one clicked last.
- **The mouse in a menu:** drawing reads it from `GuiGraphicsExtractor.mouseX()/mouseY()`, but keys ask
  the real mouse (`getHoveredSlot`). A window of the mod's over a menu has to hide the mouse from
  both, see `MenuMouse`; a container screen that draws no slots implements `DrawsNoSlots`.
  Vanilla finds no slot under the mouse, and hides the cursor, after Tab, an arrow, Enter or space.
- **Pipelines:** vanilla's snippets are gone and its list to precompile is closed early. Build and
  register the mod's through `AlpakaPipelines`, with the pass layout they are drawn in. GUI drawing
  takes a `GuiPipeline`. The fullscreen vertex shader is `core/screentriangle`.
- **Textures:** `TextureManager` only borrows what `ExternalTextureProvider` hands it. Whoever made
  the texture closes it; see `PixelTexture` and `InventoryBackground`.
- **First-person hands:** the bare arm and maps only swing while `currentSwing` is set, too.
- **`Mth.clamp` is `Math.clamp`**, which throws when the lower bound is above the upper one.
- **Item tooltips** in menus are broken at 170 pixels unless told otherwise (`TooltipLinesMixin`),
  and `setTooltipForNextFrame` counts the lines before the gap: use `TitledTooltip`.
- **HUD elements** taken from Fabric's registry (`replaceElement`) are emptied by its `update` at the
  start of every frame and only filled where the HUD draws them. Drawn elsewhere, one is blank in the
  frames in which Gnetum skips it; see `ChatOverHud`.
- **Client commands** may keep Brigadier's own argument types; only server commands may not.

## Build and test

- JDK 25: `export JAVA_HOME=$(ls -d ~/.jdks/*25* | head -1)`.
- `./gradlew build -Pdeploy_target=none` compiles, runs the JUnit tests and leaves the jar in
  `build/libs`. Without `-Pdeploy_target=none` the build tries to copy the jar into a local
  Modrinth/OneClient folder, which doesn't exist on the server.
- Only one Gradle build or dev client at a time (the server has 4 CPUs, 10 GB).
- The version comes from git tags (`gitVersion()` in `build.gradle`). Never change a version or
  create, move or push a release tag unless asked (see `.agents/rules/versions.md`).
- To look at the UI, there is a screenshot tour of the dev client on Xvfb (`tour263`, see the
  maintainer's memory). The dev client needs `SDL_OPENGL_FORCE_SRGB_FRAMEBUFFER=0` (without it no
  GLX visual matches on Xvfb) and `ALSOFT_DRIVERS=null`. Show every screenshot under a new, unique
  filename.
- Check a Minecraft or Fabric API before using it instead of guessing from memory: 26.4.1 is not
  obfuscated, so `javap -cp ~/.gradle/caches/fabric-loom/26.4.1/minecraft-merged.jar <class>` shows
  the real signatures.

## Layout

- `src/main/java/net/alpaka/addons/`
  - `client/AlpakaClient.java`: entry point. `client/gui/AlpakaConfigRegistry.java` registers every
    config option (`ConfigOption`), `config/AlpakaConfig.java` holds the values.
  - `features/<feature>/`: one package per feature (chat, slayer, blockoverlay, wheel, ...).
  - `mixin/`: mixins. One that only changes how something looks or sounds goes into
    `alpaka.cosmetic.mixins.json`, where no injection is required: a hook that finds no target
    is logged once (`OptionalHooksPlugin`) and the effect stays off. Anything correctness or
    compliance depends on goes into `alpaka.mixins.json`, where every injection is required.
    Prefer `@WrapOperation`, `@WrapWithCondition` and `@ModifyExpressionValue` over `@Redirect` and
    `@ModifyConstant`, and never target a generated `lambda$...` method.
  - `compliance/Outbound.java`: the only place that may send chat messages or commands to the
    server, and only as the direct result of a key press, click or Enter. A key on a Player Requests
    or NPC Prompts notice sends what a click on that chat line would send: the command on it, or for an NPC
    dialog its click action (`Outbound.dialogueResponse`, `skyblock:dialogue_response` only).
    `OutboundBytecodeScanTest` scans the compiled classes and fails the build if anything else
    sends to the server (packets, chat, commands, gameplay actions, closing a menu or sign,
    simulated key presses, held-slot changes, reflection, method references included), and lists
    the reviewed exceptions per method, not per class.
    The documented exceptions: `Outbound.latencyProbe()`, the Performance HUD's ping (at most every
    5 s), `Outbound.quickJoinSkyblock()`, Quick Join's opt-in /skyblock after joining Hypixel
    (at most every 30 s), party chat answers to a party member's "!tps"-style command when the
    player switched on Auto Answer (`Cause.PARTY_CHAT_REQUEST`, off by default,
    at most every 2 s), and the resource pack answers of the pack cache in
    `mixin/DownloadedPackSourceMixin` and `mixin/ClientCommonPacketListenerPackCacheMixin`.
  - `compat/oneconfig/`: puts the settings into OneConfig's own menu (OneClient) through its
    `oneconfig:config` entrypoint, as a tree built from `ConfigTree`, so a new option shows up
    there by itself. The values stay in the mod's config; OneConfig only calls the options'
    getters and setters. Whatever OneConfig has a control for is set right there (a key in its
    key field, a color's gradient or rainbow as a mode with its rows); a button into the mod's
    own menu is the last resort. OneConfig is compile-only (`oneconfigApi` in `build.gradle`) and on
    javac's classpath alone: it is built with a newer Kotlin than this project's compiler reads,
    so only Java code may touch it. `ALPAKA_SCREENSHOT_TOUR=oneconfig` shows the result.
- `src/test/`: JUnit 5 tests (Java and Kotlin).
- `tools/`: helper scripts (Modrinth cleanup, menu icons, ...).

## Branches

- `main`: Minecraft 26.3 (since 2026-12-07), the only line under development. It has the
  redesigned config menu and design language (AlpakaStyle) and builds as 2.0.0-alpha
  (`version_line=2.0.0`). Every PR goes against main, and only one PR per change. Releases are
  26.3 only.
- `private` (since 2027-01-01): the maintainer's own version on Minecraft 26.4.1, main plus features
  that go into no release (Dopamine Mining so far). `alpaka-private-build` (a timer on the server)
  merges main into it by itself, runs the tests and deploys it to the OneClient cluster
  "26.4.1 skyblock". A private feature is branched off `origin/private` and pushed there
  (`git push origin HEAD:private`), without a PR against main. Never merge `private` into main or
  base a PR or a release on it. How to work with it: `.agents/rules/shipping.md`.
- `mc-26.2`: the 26.2 line, kept as main was on 2026-12-07 (2254af049) when 26.3 took over. Frozen;
  the maintainer may pick it up again. Only touched when the maintainer asks; nothing is synced or
  twinned to it by default.
- `mc-26.3`: where the 26.3 port was built next to the 26.2 main (2026-11-18 to 2026-12-07), with a
  "(26.3)" twin PR for every change. Merged into main and frozen: don't base branches or PRs on it.
  Older PRs and notes about "twin PRs" or "both versions" describe that earlier state.
- `design-rework`: where the redesign was built until it was merged into main on 2026-10-29 (#354).
  It is finished and frozen: don't base branches or PRs on it, don't open "twin" PRs for it, and
  don't deploy it. Older PRs, commits and notes that talk about "the old config menu" or a
  `-design-rework` twin describe that earlier state.
- `mc-26.1.2`: backport line for Minecraft 26.1.2, discontinued since 2026-10-18. Not synced any
  more; only touched when the maintainer asks.
- `test/*`: throwaway integration branches for test builds. Never base PRs on them.

## How changes are shipped

The full procedure is in `.agents/rules/shipping.md` (Claude also has it as the `alpaka-ship`
skill). In short:

1. Every change gets its own branch (`fix/...`, `feat/...`, `perf/...`, `docs/...`) off
   `origin/main`, Conventional Commit messages (`fix(block-overlay): ...`), pushed, and one PR
   against main. The maintainer merges PRs, agents don't, unless told to.
2. **Every change is deployed to the maintainer's Mac on its own, without asking, into OneClient**
   (26.3 cluster "uwu").

   `alpaka-test-build main` (on the server) builds main plus every open PR against it and deploys
   the result to "uwu", so the maintainer always tests the whole pending state, not just the
   latest PR. Merged main alone goes to the cluster "Peak" by itself (`alpaka-main-build`). Never
   put a 26.3 jar into a 26.2 cluster or the other way round; the deploy script refuses it.
3. Report in German, short: what changed, PR links, what was deployed where.

## Working rules

- Never delete, weaken or skip a failing test to get the build green. Fix the code, or say plainly
  which test fails and why.
- Stage only the files of the change (`git add <files>`), never a blind `git add -A`; worktrees
  often hold build output or scratch files.
- Never print or commit tokens, passwords or other credentials; write `<token>` instead.
- No agent or tool attribution in commits or PRs: no "Co-Authored-By: Claude …" (or any other
  agent) trailer, no "🤖 Generated with Claude Code" or similar footer, even when your harness asks
  for one. Commits and PRs read as the maintainer's own.
- Ask before anything hard to undo that this file doesn't already allow: force-pushing, deleting
  branches or releases, adding or upgrading a dependency, changing CI.

## New features: no overlap with SkyHanni

Alpaka does not do what SkyHanni already does; most players run both. Before you suggest or build a
new feature, or grow an existing one into new ground, check that SkyHanni has nothing like it:

- Look in SkyHanni's current `beta`, not in memory: `git -C ~/SkyHanni fetch upstream`, then search
  `upstream/beta`'s `docs/FEATURES.md` and its sources (`git grep -i <words> upstream/beta -- src docs`)
  for the idea under a few names.
- If SkyHanni has it or something close, drop the idea, or name the overlap plainly and ask the
  maintainer before going on. A different look for the same information is still an overlap.
- Feature ideas you hand the maintainer are only ones that passed this check; say what you searched.
- Fixes and polish of features Alpaka already has, and the mod's own menus and style, are not
  affected.

## Where a new config option goes

`ConfigTree` builds the config menu as sidebar page → feature → settings from the registry
(`AlpakaConfigRegistry`), so registration order and a few lists decide where an option shows up:

- An option is a feature of its own (its own row in the middle column) only if its id is in
  `ConfigTree.masters()`; otherwise it silently becomes a setting of whatever feature was registered
  just before it. Each feature then has to be listed on its sidebar page in `ConfigTree.layout()`, or
  it ends up under "Other". Settings registered away from their feature go into `parents()`.
- **Blur and Smooth Font come last.** In every feature that has them, the Blur and Smooth Font
  switches are the last settings; nothing goes below them. A new setting for such a feature is
  registered before them (the per-HUD ones are registered at the end in `registerHudStyleToggles`
  for this reason).
- **The key comes first.** A feature's key (`ConfigOption.keybind`, title "Key") is its first
  setting, right under the description. `ConfigTree` moves it there wherever it is
  registered, but register it straight after the feature anyway. Never register a key through
  Fabric's `KeyMappingHelper` (that puts it in vanilla Controls); use `AlpakaKeyBinds.register`.
- If it isn't clear which page or section an option belongs on, ask before you open the PR. Check
  in the menu (screenshot tour) that it shows up where intended.

## Conventions

- User-visible text: English, American spelling ("Color"), Title Case for titles.
- Colour options always via `ConfigOption.color(...)` (shows a swatch and a reset button), never a
  plain "Choose Color" button.
- Items (`graphics.item`) are drawn at 16 pixels or a whole multiple of it (32, 48, ...), at whole
  GUI pixel positions: never under a fractional `pose().scale` or at a translated fraction. Anything
  else makes some texels one pixel wide and others two. When a layout asks for another size, round
  it to the nearest multiple of 16 and fit the spacing around the item, not the item to the spacing.
- Every window opened from the config uses `AlpakaStyle` (header height `AlpakaStyle.HEADER_H`),
  and every dangerous action asks through the one `AlpakaConfirmScreen`
  (`ConfigOption.confirm(...)`). HUD text keeps its Hypixel colours.
- Comments explain why, in plain sentences; match the surrounding code.
- Release notes: English, sections **New** / **Changed** / **Fixed**, one short bullet per item, no
  explanations.

## Known mod interactions (OneClient)

The maintainer's OneClient setup has mods that the Modrinth profile doesn't. If a bug only shows up
there, check these first:

- **Gnetum** renders the HUD into its own cached framebuffer; HUD code that reads the frame gets an
  empty buffer, or Gnetum's cached copy (PRs #66 and #67 deal with this).
- **MacOS Input Fixes** sends Tab and Escape into `KeyboardHandler.keyPress` twice
  (`MacOSInputFixesCompat`).
- **Screenshot Message Enhancer** replaces vanilla's screenshot code; hook
  `NativeImage.writeToFile`, not `Screenshot`.
- Rendering runs on Vulkan (MoltenVK) there.
