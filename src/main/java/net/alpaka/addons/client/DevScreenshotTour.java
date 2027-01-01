package net.alpaka.addons.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.client.hud.HudEditorScreen;
import net.alpaka.addons.config.AlpakaConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * A development check, never active for players: walks through the mod's screens and a throwaway
 * world, saves a screenshot at each stop to {@code run/screenshots/}, and quits.
 *
 * Switched on by the environment variable {@code ALPAKA_SCREENSHOT_TOUR} when starting the dev
 * client, so a layout or rendering change can be looked at without anyone at the keyboard:
 *
 *     ALPAKA_SCREENSHOT_TOUR=1 ./gradlew runClient
 *
 * Any other value runs only the stops whose picture name starts with it, e.g. {@code config}.
 *
 * The dev window opens at 854 by 480, which Auto GUI scale turns into 427 by 240 - tighter than the
 * most common real size (480 by 270), so a screen that fits here fits there. The world is a flat
 * creative one in {@code run/saves/alpaka-tour}, made anew on every tour.
 * Settings the tour turns on to show something are changed in memory only and never saved.
 */
public final class DevScreenshotTour {
    private static final String ENV = "ALPAKA_SCREENSHOT_TOUR";
    private static final String WORLD = "alpaka-tour";

    /**
     * One stop: something to do, a condition to wait for, how many ticks to let it settle, and the
     * name of the screenshot to take then - or null for a stop that only sets up the next one.
     */
    private record Stop(String shot, Runnable action, BooleanSupplier ready, int settleTicks) {}

    private static Stop screen(String shot, java.util.function.Supplier<net.minecraft.client.gui.screens.Screen> screen) {
        return new Stop(shot, () -> Minecraft.getInstance().gui.setScreen(screen.get()), () -> true, 30);
    }

    /** The miniboss alert at a GUI scale, shot while it shows. */
    private static Stop minibossAlert(int guiScale) {
        return new Stop("miniboss-alert-gui" + guiScale, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.guiScale().set(guiScale);
            mc.resizeGui();
            AlpakaConfig.instance.minibossAlertEnabled = true;
            net.alpaka.addons.features.slayer.MinibossAlert.devShow("Sven Alpha", 0xFFFF5555);
        }, () -> true, 10);
    }

    /** The Hit Markers marker pinned at one moment, at a GUI scale and size. */
    private static Stop hitMarkersPinned(String shot, int guiScale, int size, String kind, long ageMs) {
        return new Stop(shot, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.guiScale().set(guiScale);
            mc.resizeGui();
            AlpakaConfig.instance.hitMarkerSize = size;
            net.alpaka.addons.features.hitmarker.HitMarkerFeature.devPin(kind, ageMs);
        }, () -> true, 5);
    }

    /** Runs a command on the integrated server, for the Hit Markers tour. */
    private static void hitMarkersCommand(String command) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null) server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
    }

    /**
     * A still pig with this much health two blocks south of the player, who looks down at it; the
     * pigs and damage numbers of earlier stops are gone.
     */
    private static void hitMarkersPig(float health) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        double x = Math.floor(player.getX()) + 0.5, y = Math.floor(player.getY()), z = Math.floor(player.getZ()) + 0.5;
        hitMarkersCommand("kill @e[type=pig]");
        hitMarkersCommand("kill @e[type=armor_stand]");
        hitMarkersCommand(String.format(java.util.Locale.ROOT, "tp @p %.1f %.1f %.1f 0 30", x, y, z));
        hitMarkersCommand(String.format(java.util.Locale.ROOT,
                "summon pig %.1f %.1f %.1f {NoAI:1b,Silent:1b,Health:%.1ff,Rotation:[90f,0f]}", x, y, z + 2.0, health));
    }

    private static net.minecraft.world.entity.animal.pig.Pig hitMarkersPigNear() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        return mc.level.getEntitiesOfClass(net.minecraft.world.entity.animal.pig.Pig.class,
                mc.player.getBoundingBox().inflate(6), net.minecraft.world.entity.LivingEntity::isAlive)
                .stream().findFirst().orElse(null);
    }

    /** A real left click on the pig, the way the attack key sends it. */
    private static void hitMarkersAttack() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.world.entity.animal.pig.Pig pig = hitMarkersPigNear();
        if (pig == null || mc.gameMode == null || mc.player == null) return;
        // The commands' feedback would cover the picture.
        mc.gui.hud.getChat().clearMessages(false);
        mc.gameMode.attack(mc.player, pig);
    }

    /** A crit damage number by the pig, written the way Hypixel writes one. */
    private static void hitMarkersCritTag() {
        net.minecraft.world.entity.animal.pig.Pig pig = hitMarkersPigNear();
        if (pig == null) return;
        hitMarkersCommand(String.format(java.util.Locale.ROOT,
                "summon armor_stand %.2f %.2f %.2f {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,"
                        + "CustomName:\"§f✧§f1§e,§62§c3§c4§f✧\"}",
                pig.getX() + 0.8, pig.getY() + 0.9, pig.getZ() - 0.4));
    }

    /** The Profile Dashboard on a player and page, once what the page loads has arrived. */
    private static Stop profile(String shot, String player, String page) {
        net.alpaka.addons.features.profile.ProfileDashboardScreen[] open = new net.alpaka.addons.features.profile.ProfileDashboardScreen[1];
        return new Stop(shot, () -> {
            open[0] = net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen(player, page);
            Minecraft.getInstance().gui.setScreen(open[0]);
        }, () -> open[0] != null && open[0].devReady(), 30);
    }

    /** The onboarding on top, or null. */
    private static net.alpaka.addons.client.onboarding.OnboardingScreen onboarding() {
        return Minecraft.getInstance().gui.screen() instanceof net.alpaka.addons.client.onboarding.OnboardingScreen o ? o : null;
    }

    private static final List<Stop> STOPS = "onboarding".equals(System.getenv(ENV)) ? List.of(
            // The onboarding as a new player meets it: the config menu opened with none seen yet
            // hands over, the stars give way round the mouse, the steps turn, and Finish hands back.
            new Stop("onboarding-0-fade-in", () -> {
                AlpakaConfig.instance.onboardingVersion = 0;
                placeMouse(0.5, 0.5);
                Minecraft.getInstance().gui.setScreen(new AlpakaConfigScreen(null));
            }, () -> true, 8),
            new Stop("onboarding-1-welcome", () -> {}, () -> onboarding() != null, 40),
            new Stop("onboarding-2-hole", () -> placeMouse(0.3, 0.35), () -> true, 30),
            new Stop("onboarding-3-hole-moved", () -> placeMouse(0.72, 0.6), () -> true, 4),
            new Stop("onboarding-4-hole-settled", () -> {}, () -> true, 30),
            new Stop("onboarding-5-look", () -> onboarding().devNext(), () -> true, 24),
            new Stop("onboarding-6-features", () -> onboarding().devNext(), () -> true, 24),
            new Stop("onboarding-7-leaving", () -> onboarding().devNext(), () -> true, 6),
            new Stop("onboarding-8-takeover", () -> {}, () -> true, 6),
            new Stop("onboarding-9-config", () -> {}, () -> true, 40)
    ) : "player-notes".equals(System.getenv(ENV)) ? List.of(
            // Player Notes: where it sits in the config, the editor on one player and on a Party
            // Finder group, the list with and without a search, and the tag list.
            new Stop(null, net.alpaka.addons.features.playernotes.PlayerNotesTour::seed, () -> true, 5),
            screen("player-notes-00-settings", () -> AlpakaConfigScreen.openOnOption(null, "player_notes")),
            screen("player-notes-01-editor", () -> net.alpaka.addons.features.playernotes.PlayerNotesTour.editor("DctrBean")),
            screen("player-notes-02-group", () -> net.alpaka.addons.features.playernotes.PlayerNotesTour.editor("Spacy_v2", "DctrBean", "FP5DROP", "Throwpo")),
            screen("player-notes-03-list", net.alpaka.addons.features.playernotes.PlayerNotesTour::list),
            screen("player-notes-04-search", () -> net.alpaka.addons.features.playernotes.PlayerNotesTour.search("Alpaka")),
            screen("player-notes-05-tags", net.alpaka.addons.features.playernotes.PlayerNotesTour::tags)
    ) : "leap-menu".equals(System.getenv(ENV)) ? List.of(
            screen("leap-menu-settings", () -> AlpakaConfigScreen.openOnOption(null, "leap_menu_enabled")),
            // The preview's chest holds items, which cannot be made before a world is loaded.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            screen("leap-menu-map", () -> leapMenuPreview(true)),
            screen("leap-menu-buttons", () -> leapMenuPreview(false))
    ) : "menu-chat".equals(System.getenv(ENV)) ? List.of(
            // Chat in Menus, through the keyboard handler as real keys arrive: T over a chest opens
            // the chat (its letter not typed), q is typed and drops nothing, Escape closes the chat
            // alone, / opens it on a command, and Enter sends with the chest still open.
            screen("menu-chat-0-config", () -> AlpakaConfigScreen.openOnOption(null, "chat_in_menus")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop("menu-chat-1-menu", () -> {
                Minecraft mc = Minecraft.getInstance();
                for (int i = 1; i <= 6; i++) {
                    mc.gui.hud.getChat().addClientSystemMessage(net.minecraft.network.chat.Component.literal("§7Chat line " + i));
                }
                mc.gui.setScreen(storageMenu());
                placeMouseAt(storageSlotCenter(27));
            }, () -> true, 20),
            new Stop("menu-chat-2-open", () -> {
                rawKey(InputConstants.KEY_T, InputConstants.PRESS);
                rawChar('t');
                rawKey(InputConstants.KEY_T, InputConstants.RELEASE);
            }, () -> true, 20),
            new Stop("menu-chat-3-typed", () -> {
                for (char c : "hello q".toCharArray()) {
                    int key = c == ' ' ? InputConstants.KEY_SPACE : InputConstants.KEY_A + (c - 'a');
                    rawKey(key, InputConstants.PRESS);
                    rawChar(c);
                    rawKey(key, InputConstants.RELEASE);
                }
            }, () -> true, 10),
            new Stop("menu-chat-4-escaped", () -> rawKey(InputConstants.KEY_ESCAPE, InputConstants.PRESS), () -> true, 10),
            new Stop("menu-chat-5-command", () -> {
                rawKey(InputConstants.KEY_SLASH, InputConstants.PRESS);
                rawChar('/');
                for (char c : "help".toCharArray()) rawChar(c);
            }, () -> true, 20),
            new Stop("menu-chat-6-sent", () -> rawKey(InputConstants.KEY_RETURN, InputConstants.PRESS), () -> true, 20),
            new Stop(null, () -> {
                rawKey(InputConstants.KEY_T, InputConstants.PRESS);
                rawChar('t');
            }, () -> true, 2),
            new Stop("menu-chat-7-message-typed", () -> {
                for (char c : "hi from a chest".toCharArray()) rawChar(c);
            }, () -> true, 5),
            new Stop("menu-chat-8-message-sent", () -> rawKey(InputConstants.KEY_RETURN, InputConstants.PRESS), () -> true, 20),
            new Stop("menu-chat-9-closed", () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 10)
    ) : "message-filter".equals(System.getenv(ENV)) ? List.of(
            // The Message Filter's own filters: the list, a row opened with an alert and without, the
            // sound list, then the messages themselves, sent by the server as Hypixel's are.
            screen("message-filter-0-config", () -> AlpakaConfigScreen.openOnOption(null, "message_filter_custom")),
            screen("message-filter-1-list", DevScreenshotTour::messageFilters),
            screen("message-filter-2-title", () -> messageFilters().devOpen(1)),
            new Stop("message-filter-3-sounds", () -> ((MessageFilterScreen) screen()).devPickSound(), () -> true, 10),
            screen("message-filter-4-notification", () -> messageFilters().devOpen(0)),
            screen("message-filter-5-hide-only", () -> messageFilters().devOpen(2)),
            screen("message-filter-6-own-title", () -> messageFilters().devOpen(6)),
            screen("message-filter-6-last", () -> messageFilters().devOpen(8)),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop("message-filter-7-world-title", () -> {
                AlpakaConfig.instance.inventoryHudEnabled = false;
                Minecraft.getInstance().gui.hud.getChat().clearMessages(false);
                serverSays("§e[NPC] §bMort§f: Here, I found this map when I first entered the dungeon.",
                        "§cThere are blocks in the way!", "§aYour §9Bonzo's Mask §asaved your life!");
            }, () -> true, 25),
            new Stop("message-filter-8-world-own-words-none", () -> serverSays("            §aYour §5Spirit Mask §asaved your life!"),
                    () -> true, 25),
            new Stop("message-filter-9-world-long", () -> serverSays(
                    "§r§4[BOSS] The Watcher§r§f: Things feel a little more roomy now, eh? Let's see how you can handle this."), () -> true, 25),
            // A title of the server's at the same time: ours moves out of its way.
            new Stop("message-filter-a-world-server-title", () -> {
                Minecraft.getInstance().gui.hud.setTitle(Component.literal("§c§lBOSS"));
                Minecraft.getInstance().gui.hud.setSubtitle(Component.literal("§eis spawning"));
                serverSays("§aYour §9Bonzo's Mask §asaved your life! ");
            }, () -> true, 25),
            // Hidden from the chat and shown as a notification, under its own words.
            new Stop(null, () -> {}, () -> true, 110),
            new Stop("message-filter-b-world-notification", () -> serverSays(
                    "§dParty Finder §f> §bAlpaka05 §ejoined the dungeon group! (§bMage Level 32§e)", "§cYou were killed by §eCrypt Lurker§c."),
                    () -> true, 25),
            // Only the filter's own title, without the message: as a title and as a notification.
            new Stop(null, () -> {}, () -> true, 110),
            new Stop("message-filter-c-world-own-title", () -> serverSays("§aYour §dPhoenix Pet §asaved you from certain death!",
                    "§eA §5Wither Key §ewas picked up!"), () -> true, 25)
    ) : "chat-heads".equals(System.getenv(ENV)) ? List.of(
            // Chat Heads: the dev player is the one player in the lobby, so its lines get its head
            // in every channel; a stranger, an NPC and Hypixel's notices get none.
            screen("chat-heads-0-config", () -> AlpakaConfigScreen.openOnOption(null, "chat_heads")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop("chat-heads-1-hud", () -> {
                AlpakaConfig.instance.chatHeadsEnabled = true;
                var chat = Minecraft.getInstance().gui.hud.getChat();
                String me = Minecraft.getInstance().player.getGameProfile().name();
                chat.addClientSystemMessage(Component.literal("§b[MVP§c+§b] " + me + "§f: anyone selling a hyperion"));
                chat.addClientSystemMessage(Component.literal("§9Party §8> §b[MVP§c+§b] " + me + "§f: ready for the boss?"));
                chat.addClientSystemMessage(Component.literal("§2Guild > §a[VIP] " + me + " §e[MEMBER]§f: gg, that drop was insane, how much magic find do you have? This one wraps."));
                chat.addClientSystemMessage(Component.literal("§7[§822§7] §a[VIP] Stranger§f: not in this lobby, no head"));
                chat.addClientSystemMessage(Component.literal("§e[NPC] Gavin§f: You can view it through the §bFishing Skill §fmenu!"));
                chat.addClientSystemMessage(Component.literal("§6§lRARE DROP! §fWalker Scute §b(+87✯ Magic Find)"));
            }, () -> true, 40),
            new Stop("chat-heads-2-open", () -> Minecraft.getInstance().gui.setScreen(new ChatScreen("", false)), () -> true, 20),
            new Stop("chat-heads-3-off", () -> {
                AlpakaConfig.instance.chatHeadsEnabled = false;
                net.alpaka.addons.client.gui.GuiFont.refreshChat();
            }, () -> true, 10)
    ) : "chat-bubbles".equals(System.getenv(ENV)) ? List.of(
            // Chat Bubbles: short, long and wrapped messages, in the HUD and in the open chat,
            // with the glass background and with vanilla's flat one, scrolled, and with a message
            // under the mouse.
            screen("chat-bubbles-0-config", () -> AlpakaConfigScreen.openOnOption(null, "chat_bubbles")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop("chat-bubbles-1-hud", () -> {
                AlpakaConfig.instance.betterChatEnabled = true;
                AlpakaConfig.instance.chatBubblesEnabled = true;
                AlpakaConfig.instance.chatBlurEnabled = true;
                bubbleSample();
            }, () -> true, 40),
            new Stop("chat-bubbles-2-open", () -> Minecraft.getInstance().gui.setScreen(new ChatScreen("", false)), () -> true, 20),
            new Stop("chat-bubbles-3-hover", () -> placeMouse(0.12, 0.62), () -> true, 10),
            new Stop("chat-bubbles-4-flat", () -> AlpakaConfig.instance.chatBlurEnabled = false, () -> true, 10),
            new Stop("chat-bubbles-5-long", () -> {
                Minecraft mc = Minecraft.getInstance();
                for (int i = 1; i <= 30; i++) {
                    mc.gui.hud.getChat().addClientSystemMessage(Component.literal(i % 4 == 0
                            ? "§7Line " + i + " §8- a longer message that wraps onto a second line of the chat box here"
                            : "§7Line " + i));
                }
            }, () -> true, 40),
            new Stop("chat-bubbles-6-scrolled", () -> Minecraft.getInstance().gui.hud.getChat().scrollChat(1000), () -> true, 40),
            new Stop("chat-bubbles-7-glass-scrolled", () -> AlpakaConfig.instance.chatBlurEnabled = true, () -> true, 10),
            new Stop("chat-bubbles-8-off", () -> {
                AlpakaConfig.instance.chatBubblesEnabled = false;
                Minecraft.getInstance().gui.hud.getChat().resetChatScroll();
            }, () -> true, 10),
            new Stop("chat-bubbles-9-closed", () -> {
                AlpakaConfig.instance.chatBubblesEnabled = true;
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 10)
    ) : "viewmodel-mouse".equals(System.getenv(ENV)) ? List.of(
            // The viewmodel's setup mode with a sword in hand and every value at its default, then
            // left open for two minutes, so the mouse controls can be tried with real input from
            // outside (XTEST on the virtual display) and judged by the sliders and the item.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, () -> {
                holdItem(net.minecraft.world.item.Items.DIAMOND_SWORD);
                AlpakaConfig cfg = AlpakaConfig.instance;
                cfg.resetItemViewmodel();
                cfg.itemSizeFeatureEnabled = true;
                cfg.itemSwayDisabled = true;
                cfg.itemNoEquipEnabled = true;
            }, () -> true, 20),
            screen("viewmodel-mouse-0-start", () -> AlpakaConfigScreen.openOn("Viewmodel", "Viewmodel Modifiers").inSetupMode()),
            new Stop("viewmodel-mouse-1-end", () -> {}, () -> true, 2400)
    ) : "hit-direction".equals(System.getenv(ENV)) ? List.of(
            // Hit Direction: its settings, three sample arcs, then real hits from the integrated
            // server: a pig's blow named by its source (the arc on the left), one without a source
            // left to the guess (the pig again), the view turned while that arc shows (it moves
            // behind), an arrow from behind on the right, and a fall, which shows nothing.
            screen("hit-direction-0-config", () -> AlpakaConfigScreen.openOnOption(null, "hit_direction")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, DevScreenshotTour::hitDirectionSetup, () -> true, 40),
            new Stop("hit-direction-1-samples",
                    net.alpaka.addons.features.hitdirection.HitDirectionFeature::devShowSamples, () -> true, 8),
            new Stop(null, () -> {}, () -> true, 50),
            new Stop("hit-direction-2-source",
                    () -> hitDirectionCommand("damage @p 4 minecraft:mob_attack by @e[type=pig,limit=1]"), () -> true, 5),
            // The blow knocked the player back out of the pig's reach; put them beside it again.
            new Stop(null, () -> hitDirectionCommand("execute as @p at @e[type=pig,limit=1] run tp @s ~-3 ~ ~ 0 0"),
                    () -> true, 50),
            new Stop("hit-direction-3-guess", () -> hitDirectionCommand("damage @p 2 minecraft:generic"), () -> true, 5),
            new Stop("hit-direction-4-turned",
                    () -> hitDirectionCommand("execute as @p at @s run tp @s ~ ~ ~ 90 0"), () -> true, 3),
            new Stop(null, () -> {}, () -> true, 50),
            new Stop("hit-direction-5-arrow",
                    () -> hitDirectionCommand("execute at @p run summon arrow ~4 ~1.5 ~-4 {Motion:[-0.9d,0.1d,0.9d]}"),
                    () -> true, 10),
            new Stop(null, () -> {}, () -> true, 50),
            new Stop("hit-direction-6-fall", () -> hitDirectionCommand("damage @p 3 minecraft:fall"), () -> true, 5)
    ) : "storage-freeze".equals(System.getenv(ENV)) ? List.of(
            // Storage Preview's freeze key, pressed through the keyboard handler as a real key is:
            // a backpack's preview, pinned, another page's icon hovered (its tooltip stays hidden),
            // items in the pinned preview hovered, a held key's repeat, and the key again letting go.
            screen("storage-freeze-0-config", () -> AlpakaConfigScreen.openOnOption(null, "storage_preview")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop("storage-freeze-1-hover", () -> {
                storageFreezeKey();
                Minecraft.getInstance().gui.setScreen(storageMenu());
                placeMouseAt(storageSlotCenter(27));
            }, () -> true, 20),
            new Stop("storage-freeze-2-pinned", () -> storageFreezePress(InputConstants.PRESS), () -> true, 10),
            new Stop("storage-freeze-3-other-icon", () -> placeMouseAt(storageSlotCenter(9)), () -> true, 10),
            new Stop("storage-freeze-4-item", () -> placeMouseAt(
                    net.alpaka.addons.features.storagepreview.StoragePreviewFreeze.devSlotCenter(3)), () -> true, 10),
            new Stop("storage-freeze-5-item", () -> placeMouseAt(
                    net.alpaka.addons.features.storagepreview.StoragePreviewFreeze.devSlotCenter(31)), () -> true, 10),
            new Stop("storage-freeze-6-released", () -> storageFreezePress(InputConstants.PRESS), () -> true, 10),
            new Stop(null, () -> placeMouseAt(storageSlotCenter(28)), () -> true, 5),
            new Stop("storage-freeze-7-other-pinned", () -> storageFreezePress(InputConstants.PRESS), () -> true, 10),
            new Stop("storage-freeze-8-repeat", () -> storageFreezePress(InputConstants.REPEAT), () -> true, 10),
            new Stop("storage-freeze-9-closed", () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 10)
    ) : "rpg-hud".equals(System.getenv(ENV)) ? List.of(
            // The RPG HUD in a world. SkyBlock's action bar does not exist here, so each stop feeds
            // one by hand, as Hypixel writes it; the world is switched to survival on the client so
            // the experience bar and the item name stand where they do on SkyBlock.
            screen("rpg-hud-0-settings", () -> AlpakaConfigScreen.openOnOption(null, "rpg_hud_enabled")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.gameMode.setLocalMode(GameType.SURVIVAL);
                // Scale 2 whatever the window: the block next to its card, as on a 1080p screen.
                mc.options.guiScale().set(2);
                mc.resizeGui();
                AlpakaConfig.instance.rpgHudEnabled = true;
                AlpakaConfig.instance.inventoryHudEnabled = false;
                AlpakaConfig.instance.persistentItemNameEnabled = true;
                net.alpaka.addons.features.rpghud.RpgHud.setDemo(true);
                // The HUD hides the action bar only after its hook has seen a message. On Hypixel the
                // first action bar is that message; here an empty one is.
                mc.gui.hud.setOverlayMessage(Component.empty(), false);
                rpgGear();
            }, () -> true, 30),
            // The gear came with advancements; their toasts and chat lines are not the HUD's.
            new Stop("rpg-hud-1-normal", () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.gui.toastManager().clear();
                mc.gui.hud.getChat().clearMessages(false);
                rpgBar("§c9,734/12,480❤     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana");
            }, () -> true, 10),
            new Stop("rpg-hud-2-dungeon", () -> rpgBar(
                    "§c9,734/12,480❤  §6§l10ᝐ§r     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana§a§lⓩⓩⓩ§2§lⓄⓄ     §75/7 Secrets"), () -> true, 20),
            // Four ticks after a hit: the fill is down, the trail still stands at the old value.
            new Stop("rpg-hud-3-hit", () -> rpgBar(
                    "§c5,365/12,480❤  §6§l10ᝐ§r     §a1,039§a❈ Defense     §b1,680/2,436✎ Mana§a§lⓩⓩⓩ§2§lⓄⓄ     §75/7 Secrets"), () -> true, 4),
            new Stop("rpg-hud-4-low", () -> rpgBar(
                    "§c2,120/12,480❤+§c120▄     §a1,039§a❈ Defense     §b146/2,436✎ Mana     §75/7 Secrets"), () -> true, 30),
            new Stop("rpg-hud-5-not-enough-mana", () -> rpgBar(
                    "§c2,120/12,480❤+§c120▄     §a1,039§a❈ Defense     §c§lNOT ENOUGH MANA     §75/7 Secrets"), () -> true, 3),
            // A shield over hurt health: the hearts hold the health, the number both.
            new Stop("rpg-hud-6-shield", () -> {
                Minecraft.getInstance().player.setHealth(9.6f);
                rpgBar("§69,000/12,480❤     §a1,039§a❈ Defense     §b2,436/2,436✎ §3200ʬ");
            }, () -> true, 30),
            new Stop("rpg-hud-7-above-max", () -> {
                Minecraft.getInstance().player.setHealth(20.0f);
                rpgBar("§616,723/12,480❤     §a1,039§a❈ Defense     §b2,436/2,436✎ §3200ʬ");
            }, () -> true, 30),
            // Everything at once, the two optional lines on: the lines go on top of the picture's row.
            new Stop("rpg-hud-8-crowded", () -> {
                AlpakaConfig.instance.rpgHudShowAbility = true;
                AlpakaConfig.instance.rpgHudShowDefense = true;
                rpgBar("§c9,734/12,480❤+§c120▄  §6§l10ᝐ§r     §b-300 Mana (§6Wither Impact§b)     §b1,800/2,436✎ Mana§a§lⓩⓩⓩ§2§lⓄⓄ     §75/7 Secrets");
            }, () -> true, 20),
            // Text no pattern knows, and a client-side overlay message next to Hypixel's bar.
            new Stop("rpg-hud-9-unknown", () -> {
                AlpakaConfig.instance.rpgHudShowAbility = false;
                AlpakaConfig.instance.rpgHudShowDefense = false;
                rpgBar("§c9,734/12,480❤     §dSome New Thing §e12     §b2,100/2,436✎ Mana");
                Minecraft.getInstance().gui.hud.setOverlayMessage(Component.literal("Press Shift to dismount"), false);
            }, () -> true, 20),
            new Stop("rpg-hud-10-rift", () -> {
                Minecraft.getInstance().player.setHealth(15.0f);
                rpgBar("§a71m31sф Left     §7⏣ §dWizard Tower     §b209/209✎ Mana");
            }, () -> true, 30),
            // Over the bright sky, the Mana bar nearly full: the number has to hold there too.
            new Stop("rpg-hud-11-sky", () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.player.setHealth(20.0f);
                mc.player.setXRot(-80.0f);
                rpgBar("§c12,300/12,480❤     §a1,039§a❈ Defense     §b2,410/2,436✎ Mana     §75/7 Secrets");
            }, () -> true, 30),
            new Stop("rpg-hud-12-inventory", () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.player.setXRot(0.0f);
                AlpakaConfig.instance.inventoryHudEnabled = true;
                AlpakaConfig.instance.inventoryHudAttachToHotbar = true;
                AlpakaConfig.instance.inventoryHudVisibility = net.alpaka.addons.features.inventoryhud.InventoryHudVisibility.ALWAYS;
                rpgBar("§c9,734/12,480❤  §6§l10ᝐ§r     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana§a§lⓩⓩⓩ§2§lⓄⓄ     §75/7 Secrets");
            }, () -> true, 30),
            // The card as a column with everything at once: its frame holds the lines, nothing moves.
            new Stop("rpg-hud-20-inventory-crowded", () -> {
                AlpakaConfig.instance.rpgHudShowAbility = true;
                rpgBar("§c9,734/12,480❤+§c120▄  §6§l10ᝐ§r     §b-300 Mana (§6Wither Impact§b)     §b1,800/2,436✎ Mana§a§lⓩⓩⓩ§2§lⓄⓄ     §75/7 Secrets");
            }, () -> true, 20),
            // A name of two lines, as a dungeon weapon has it, with six lines: the frame holds six
            // rows, so the two passing lines stand above the picture and nothing in the frame moves.
            new Stop("rpg-hud-21-long-name", () -> {
                AlpakaConfig.instance.rpgHudShowDefense = true;
                rpgName("\u269A Withered Hyperion \u272A\u272A\u272A\u272A\u272A");
                rpgBar("§c9,734/12,480❤+§c120▄  §6§l10ᝐ§r     §a1,039§a❈ Defense     §b-300 Mana (§6Wither Impact§b)     §b1,800/2,436✎ Mana§a§lⓩⓩⓩ§2§lⓄⓄ     §75/7 Secrets");
            }, () -> true, 20),
            // Under an open menu the bars stay, as vanilla's hearts would.
            new Stop("rpg-hud-13-menu", () -> {
                Minecraft mc = Minecraft.getInstance();
                AlpakaConfig.instance.rpgHudShowAbility = false;
                AlpakaConfig.instance.rpgHudShowDefense = false;
                rpgName(null);
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            }, () -> true, 20),
            new Stop("rpg-hud-14-editor", () -> Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null)), () -> true, 20),
            // An inventory that only peeks in is no part of the block: it comes up above it, in its look.
            new Stop("rpg-hud-15-peek", () -> {
                Minecraft.getInstance().gui.setScreen(null);
                AlpakaConfig.instance.inventoryHudVisibility = net.alpaka.addons.features.inventoryhud.InventoryHudVisibility.ITEM_CHANGE;
                rpgBar("§c9,734/12,480❤     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana");
                rpgPickUp();
            }, () -> true, 16),
            // Vanilla's hotbar kept: the inventory stands on it with a panel of its own.
            new Stop("rpg-hud-16-vanilla-hotbar", () -> {
                AlpakaConfig.instance.inventoryHudVisibility = net.alpaka.addons.features.inventoryhud.InventoryHudVisibility.ALWAYS;
                AlpakaConfig.instance.rpgHudHotbar = false;
                rpgBar("§c9,734/12,480❤     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana");
            }, () -> true, 20),
            new Stop("rpg-hud-17-no-slots", () -> {
                AlpakaConfig.instance.rpgHudHotbar = true;
                AlpakaConfig.instance.rpgHudShowArmor = false;
                AlpakaConfig.instance.rpgHudShowPet = false;
                AlpakaConfig.instance.inventoryHudEnabled = false;
                rpgBar("§c9,734/12,480❤     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana");
            }, () -> true, 20),
            // Without the blur the panels are the plain tint with the same shadow and frame.
            new Stop("rpg-hud-18-no-blur", () -> {
                AlpakaConfig.instance.rpgHudShowArmor = true;
                AlpakaConfig.instance.rpgHudShowPet = true;
                AlpakaConfig.instance.inventoryHudEnabled = true;
                AlpakaConfig.instance.rpgHudBlur = false;
                rpgBar("§c9,734/12,480❤  §6§l10ᝐ§r     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana     §75/7 Secrets");
            }, () -> true, 20),
            // No card: the name is vanilla's line again, lifted above the block, and the lines stand alone.
            new Stop("rpg-hud-19-no-held-item", () -> {
                AlpakaConfig.instance.rpgHudBlur = true;
                AlpakaConfig.instance.rpgHudShowHeldItem = false;
                Minecraft.getInstance().player.getInventory().setSelectedSlot(1);
                rpgBar("§c9,734/12,480❤  §6§l10ᝐ§r     §a1,039§a❈ Defense     §b2,100/2,436✎ Mana     §75/7 Secrets");
            }, () -> true, 20),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                net.alpaka.addons.features.rpghud.RpgHud.setDemo(false);
                Minecraft.getInstance().options.guiScale().set(0);
                Minecraft.getInstance().resizeGui();
                AlpakaConfig.instance.rpgHudEnabled = false;
                AlpakaConfig.instance.rpgHudShowArmor = true;
                AlpakaConfig.instance.rpgHudShowPet = true;
                AlpakaConfig.instance.rpgHudShowHeldItem = true;
                AlpakaConfig.instance.rpgHudBlur = true;
                AlpakaConfig.instance.inventoryHudEnabled = false;
                AlpakaConfig.instance.persistentItemNameEnabled = false;
            }, () -> true, 2)
    ) : "oneconfig".equals(System.getenv(ENV)) ? List.of(
            new Stop("oneconfig-mods", () -> Minecraft.getInstance().gui.setScreen(oneConfigScreen()), () -> true, 120),
            new Stop("oneconfig-alpaka", () -> Minecraft.getInstance().gui.setScreen(oneConfigScreen("alpaka")), () -> true, 120),
            new Stop("oneconfig-alpaka-chat", () -> Minecraft.getInstance().gui.setScreen(oneConfigScreen("alpaka", "Chat")), () -> true, 120),
            new Stop("oneconfig-alpaka-design", () -> Minecraft.getInstance().gui.setScreen(oneConfigScreen("alpaka", "Design")), () -> true, 120)
    ) : "waypoints".equals(System.getenv(ENV)) ? List.of(
            // Waypoints end to end, in a world that passes for the Crystal Hollows: the Add Waypoint
            // key and the commands as a player uses them, a waypoint behind a wall, a route built,
            // walked and skipped through, the menu, a trip through the clipboard, and another island.
            // Every step logs what the groups hold and what is drawn.
            screen("waypoints-00-settings", () -> AlpakaConfigScreen.openOnOption(null, "waypoints")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, DevScreenshotTour::waypointsSetup, () -> true, 20),
            new Stop(null, () -> waypointsStand(0, 10), () -> true, 20),
            new Stop(null, () -> waypointsKey(InputConstants.KEY_F8), () -> true, 5),
            new Stop(null, () -> waypointsStand(-4, 14), () -> true, 20),
            new Stop(null, () -> {
                waypointsCommand("awp add Jungle Temple");
                waypointsSet(60, 20, 400, " Far Away");
                waypointsStand(0, 0);
            }, () -> true, 20),
            new Stop("waypoints-01-plain", () -> waypointsLog("key, add, set"), () -> true, 10),
            // A waypoint set by mistake and taken back with the [Undo] behind its chat line, clicked
            // the way the chat screen passes a click on: the waypoint is gone, the others stay.
            new Stop(null, () -> waypointsKey(InputConstants.KEY_F8), () -> true, 5),
            new Stop("waypoints-01a-added-by-mistake", () -> waypointsLog("a second press of the key"), () -> true, 10),
            new Stop("waypoints-01b-undone", () -> {
                waypointsClickUndo();
                waypointsLog("undo clicked");
                waypointsClickUndo();
            }, () -> true, 10),
            new Stop("waypoints-02-through-wall", () -> waypointsWall(true), () -> true, 20),
            new Stop(null, () -> { waypointsWall(false); waypointsStand(0, 10); }, () -> true, 20),
            new Stop(null, () -> { waypointsCommand("awp remove"); waypointsStand(0, 0); }, () -> true, 20),
            new Stop("waypoints-03-removed", () -> waypointsLog("remove nearest"), () -> true, 10),
            new Stop(null, () -> { waypointsCommand("awp newroute Ruby"); waypointsStand(3, 8); }, () -> true, 20),
            new Stop(null, () -> waypointsKey(InputConstants.KEY_F8), () -> true, 5),
            new Stop(null, () -> {
                int[][] stops = {{6, 12}, {2, 16}, {-3, 14}, {-6, 10}, {-3, 6}};
                for (int[] stop : stops) {
                    waypointsSet(stop[0], -1, stop[1], "");
                }
                waypointsStand(0, 0);
            }, () -> true, 20),
            new Stop("waypoints-04-route", () -> {
                // Standing on the stop just set moved the route on; back to its start.
                waypointsCommand("awp goto 1");
                Minecraft.getInstance().gui.hud.getChat().clearMessages(false);
                waypointsLog("route built");
            }, () -> true, 10),
            new Stop(null, () -> waypointsStand(3, 8), () -> true, 20),
            new Stop(null, () -> waypointsStand(0, 0), () -> true, 20),
            new Stop("waypoints-05-route-walked", () -> waypointsLog("stood on stop 1"), () -> true, 10),
            new Stop("waypoints-06-route-next-key", () -> waypointsKey(InputConstants.KEY_F9), () -> true, 10),
            new Stop("waypoints-07-route-wraps", () -> {
                waypointsLog("next key");
                waypointsCommand("awp goto 6");
            }, () -> true, 10),
            new Stop("waypoints-08-whole-route", () -> {
                waypointsLog("goto 6");
                waypointsCommand("awp insert 2");
                waypointsCommand("awp remove 2");
                waypointsCommand("awp back 5");
                waypointsCommand("awp goto nearest");
                AlpakaConfig.instance.waypointsRouteShowAll = true;
                Minecraft.getInstance().gui.hud.getChat().clearMessages(false);
            }, () -> true, 10),
            new Stop("waypoints-09-menu", () -> {
                waypointsLog("insert, remove, back, nearest; whole route");
                AlpakaConfig.instance.waypointsRouteShowAll = false;
                Minecraft.getInstance().gui.setScreen(new WaypointsScreen(null));
            }, () -> true, 30),
            new Stop("waypoints-10-menu-route", () -> Minecraft.getInstance().gui.setScreen(
                    new WaypointsScreen(null).devShow(waypointsGroup("Ruby"))), () -> true, 30),
            new Stop("waypoints-11-menu-island", () -> Minecraft.getInstance().gui.setScreen(
                    new WaypointsScreen(null).devShow(waypointsGroup("Ruby")).devOpenIslandPicker()), () -> true, 30),
            new Stop("waypoints-12-menu-points", () -> Minecraft.getInstance().gui.setScreen(
                    new WaypointsScreen(null).devShow(waypointsGroup("Crystal Hollows"))), () -> true, 30),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                waypointsCommand("awp export Ruby");
            }, () -> true, 10),
            new Stop(null, () -> waypointsCommand("awp import Ruby Copy"), () -> true, 10),
            new Stop(null, () -> {
                waypointsLog("export, import");
                // A route as Coleweight users pass it on, numbered out of order, and a Skytils export.
                Minecraft.getInstance().keyboardHandler.setClipboard(
                        "[{\"x\":3,\"y\":70,\"z\":3,\"r\":1,\"g\":0,\"b\":0,\"options\":{\"name\":\"2\"}},"
                        + "{\"x\":1,\"y\":70,\"z\":1,\"r\":1,\"g\":0,\"b\":0,\"options\":{\"name\":\"1\"}}]");
            }, () -> true, 10),
            new Stop(null, () -> waypointsCommand("awp import"), () -> true, 10),
            new Stop("waypoints-13-menu-imported", () -> {
                waypointsLog("import of a Coleweight list");
                Minecraft.getInstance().gui.setScreen(new WaypointsScreen(null));
            }, () -> true, 30),
            // The menu used as a player uses it: every click and key goes through the screen's own
            // handlers. A group switched off and renamed, one deleted after the question, then a
            // route's stop moved by typing, one made the next stop, one deleted, one added.
            new Stop("waypoints-14-menu-renamed", () -> {
                click(waypointsMenu().devPoint("group", 2, "toggle"));
                click(waypointsMenu().devPoint("group", 0, "name"));
                key(InputConstants.KEY_A, InputConstants.MOD_CONTROL);
                type("Places");
                key(InputConstants.KEY_RETURN, 0);
            }, () -> true, 10),
            new Stop("waypoints-15-menu-delete-asks", () -> {
                waypointsLog("menu: group 3 off, group 1 renamed");
                click(waypointsMenu().devPoint("group", 3, "delete"));
            }, () -> screen() instanceof AlpakaConfirmScreen, 20),
            new Stop(null, () -> click(((AlpakaConfirmScreen) screen()).devConfirmPoint()),
                    () -> screen() instanceof WaypointsScreen, 10),
            new Stop(null, () -> {
                waypointsLog("menu: group 4 deleted");
                click(waypointsMenu().devPoint("group", 1, "open"));
            }, () -> true, 10),
            new Stop("waypoints-16-menu-stop-edited", () -> {
                click(waypointsMenu().devPoint("point", 0, "x"));
                key(InputConstants.KEY_A, InputConstants.MOD_CONTROL);
                type("-25");
                key(InputConstants.KEY_TAB, 0);
                type("70");
                key(InputConstants.KEY_TAB, 0);
                type("3x3");
                key(InputConstants.KEY_RETURN, 0);
                click(waypointsMenu().devPoint("point", 0, "name"));
                type("Start");
                click(waypointsMenu().devPoint("point", 1, "number"));
                click(waypointsMenu().devPoint("target", 0, "toggle"));
            }, () -> true, 10),
            new Stop(null, () -> {
                waypointsLog("menu: stop 1 at -25 70 33 named Start, next stop 2, target off");
                click(waypointsMenu().devPoint("point", 1, "delete"));
                scroll(0.5, 0.5, -20);
            }, () -> true, 20),
            new Stop("waypoints-17-menu-stop-added", () -> click(waypointsMenu().devPoint("add", 0, "left")), () -> true, 20),
            // Stop 1 dragged by its grip below stop 3: held in mid-drag (the row follows the
            // cursor, the others make room and renumber), then dropped; the next stop stays the same.
            // The list stays scrolled to its end, where every stop is in view and the cursor is
            // away from the edges, which would scroll it on.
            new Stop("waypoints-17a-menu-stop-dragging", () -> {
                waypointsLog("menu: stop 2 deleted, one added");
                int[] grip = waypointsMenu().devPoint("point", 0, "grip");
                // Taken out, stop 1 leaves its room: the cursor where stop 2 was is below stop 3.
                int[] below = waypointsMenu().devPoint("point", 1, "grip");
                press(grip);
                dragTo(grip[0], grip[1] + 6);
                dragTo(below[0], below[1] + 4);
            }, () -> true, 10),
            new Stop("waypoints-17b-menu-stop-dropped", DevScreenshotTour::releaseWhereDragged, () -> true, 10),
            new Stop("waypoints-18-menu-back", () -> {
                waypointsLog("menu: stop 1 dragged below stop 3");
                key(InputConstants.KEY_ESCAPE, 0);
            }, () -> true, 10),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                net.alpaka.addons.features.waypoints.Islands.devOverride("Hub");
                Minecraft.getInstance().gui.hud.getChat().clearMessages(false);
                waypointsStand(0, 10);
            }, () -> true, 20),
            new Stop(null, () -> waypointsKey(InputConstants.KEY_F8), () -> true, 5),
            new Stop(null, () -> waypointsStand(0, 0), () -> true, 20),
            new Stop("waypoints-19-other-island", () -> waypointsLog("in the Hub"), () -> true, 10),
            new Stop("waypoints-20-menu-other-island", () -> Minecraft.getInstance().gui.setScreen(new WaypointsScreen(null)),
                    () -> true, 30),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                net.alpaka.addons.features.waypoints.Islands.devOverride(null);
            }, () -> true, 5)
    ) : "dungeon-secrets".equals(System.getenv(ENV)) ? List.of(
            // Dungeon Secrets end to end: packs imported through the menu, then an L-shaped room that
            // was turned around, its route walked by opening a chest, a bat dying and an item being
            // picked up, and the same room without its route. Every step logs where the run stands.
            screen("dungeon-secrets-00-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_secrets")),
            new Stop("dungeon-secrets-01-menu-empty", () -> {
                secretsPacksFolder();
                Minecraft.getInstance().gui.setScreen(new SecretPacksScreen(null));
            }, () -> true, 30),
            // The real thing from GitHub, then back to an empty folder.
            new Stop("dungeon-secrets-01b-menu-downloaded", () -> {
                AlpakaConfig.instance.allowApiCalls = true;
                click(((SecretPacksScreen) screen()).devPoint("download", 0));
            }, () -> net.alpaka.addons.features.dungeonsecrets.SecretPacks.INSTANCE.all().size() == 1, 30),
            new Stop("dungeon-secrets-01c-menu-newest", () -> click(((SecretPacksScreen) screen()).devPoint("download", 0)),
                    () -> net.alpaka.addons.features.dungeonsecrets.RouteDownload.INSTANCE.getRunning() == null, 30),
            new Stop("dungeon-secrets-01d-menu-both", () -> click(((SecretPacksScreen) screen()).devPoint("download", 1)),
                    () -> net.alpaka.addons.features.dungeonsecrets.SecretPacks.INSTANCE.all().size() == 2, 30),
            new Stop("dungeon-secrets-01e-menu-all", () -> click(((SecretPacksScreen) screen()).devPoint("download", 2)),
                    () -> net.alpaka.addons.features.dungeonsecrets.SecretPacks.INSTANCE.all().size() == 3, 30),
            new Stop("dungeon-secrets-02-menu-imported", () -> {
                secretsPacksFolder();
                secretsImport(DevScreenshotTour.SECRETS_ROUTE);
                secretsImport(DevScreenshotTour.SECRETS_LIST);
            }, () -> true, 30),
            new Stop("dungeon-secrets-03-menu-twice-and-off", () -> {
                secretsImport(DevScreenshotTour.SECRETS_LIST);
                click(((SecretPacksScreen) screen()).devPoint("toggle", 0));
            }, () -> true, 30),
            new Stop("dungeon-secrets-04-menu-delete-asks", () -> {
                click(((SecretPacksScreen) screen()).devPoint("toggle", 0));
                click(((SecretPacksScreen) screen()).devPoint("delete", 0));
            }, () -> true, 30),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, () -> secretsStand(15, 5, 0, 10), () -> true, 60),
            new Stop(null, DevScreenshotTour::secretsBuild, () -> true, 60),
            // Back up from where they fell before there was a floor.
            new Stop(null, () -> secretsStand(15, 5, 0, 10), () -> true, 40),
            new Stop("dungeon-secrets-05-step-1", () -> secretsLog("in the room"), () -> true, 20),
            new Stop("dungeon-secrets-06-chest-opened", () -> secretsOpenChest(25, 70, 22), () -> true, 30),
            new Stop("dungeon-secrets-07-step-2", () -> {
                secretsLog("chest opened");
                secretsStand(17, 29, 0, 5);
            }, () -> true, 30),
            new Stop(null, () -> secretsCommand("kill @e[type=bat]"), () -> true, 40),
            new Stop("dungeon-secrets-08-step-3", () -> {
                secretsLog("bat died");
                secretsStand(20, 40, 0, 20);
            }, () -> true, 30),
            // A mob's drop next to the secret: its going says nothing.
            new Stop(null, () -> secretsCommand("kill @e[type=item,tag=drop]"), () -> true, 20),
            // Picked up as a player would, which empties the stack before the item is gone.
            new Stop(null, () -> {
                secretsLog("drop gone");
                // As opening the packs menu does; how far the route is must survive it.
                net.alpaka.addons.features.dungeonsecrets.SecretPacks.reload();
                secretsCommand("execute as @e[type=item] run data merge entity @s {PickupDelay:0s}");
                secretsStand(20, 46, 0, 20);
            }, () -> true, 20),
            // The route has three of the room's five secrets; the other two come from the list.
            new Stop("dungeon-secrets-08b-left-out", () -> {
                secretsLog("item picked up");
                secretsStand(15, 30, 150, 10);
            }, () -> true, 30),
            new Stop(null, () -> secretsOpenChest(6, 70, 25), () -> true, 30),
            new Stop(null, () -> {
                secretsLog("left out chest opened");
                secretsFill(17, 70, 13, 17, 70, 13, "air");
            }, () -> true, 30),
            new Stop("dungeon-secrets-09-exit", () -> {
                secretsLog("left out essence taken");
                secretsStand(25, 47, -90, 10);
            }, () -> true, 30),
            new Stop(null, () -> secretsStand(40, 47, -90, 10), () -> true, 20),
            new Stop("dungeon-secrets-10-all-marks", () -> {
                secretsLog("at the exit");
                AlpakaConfig.instance.dungeonSecretsRoutes = false;
                secretsStand(15, 5, 0, 10);
            }, () -> true, 30),
            new Stop("dungeon-secrets-11-behind-wall", () -> {
                secretsLog("without the route");
                secretsFill(0, 70, 10, 30, 80, 10, "stone_bricks");
            }, () -> true, 30)
    ) : "island-minimap".equals(System.getenv(ENV)) ? List.of(
            // Island Minimap in a generated world passing for a private island: the settings, the HUD round and
            // turning with the view, square and north up, the full map in 3D (as it opens, turned and
            // tipped, from close up) and flat, the HUD editor, and underground in a dug-out tunnel
            // cross, with wool walled into the rock that must not show, on the HUD and in 3D.
            screen("island-minimap-00-settings", () -> AlpakaConfigScreen.openOnOption(null, "island_minimap")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, DevScreenshotTour::minimapSetup, () -> true, 100),
            new Stop("island-minimap-01-hud", () -> Minecraft.getInstance().gui.hud.getChat().clearMessages(false), () -> true, 5),
            new Stop("island-minimap-02-square-north-up", () -> {
                AlpakaConfig.instance.islandMinimapShape = 1;
                AlpakaConfig.instance.islandMinimapRotate = false;
                AlpakaConfig.instance.islandMinimapZoom = 3;
            }, () -> true, 10),
            new Stop("island-minimap-03-full-map-3d", () -> Minecraft.getInstance().gui.setScreen(
                    new net.alpaka.addons.features.minimap.IslandMapScreen(null)), () -> true, 60),
            new Stop("island-minimap-03b-3d-turned", () -> minimapLook(-40, 32, 90), () -> true, 20),
            new Stop("island-minimap-03c-3d-close", () -> minimapLook(150, 40, 34), () -> true, 20),
            new Stop("island-minimap-03d-3d-far", () -> minimapLook(20, 35, 260), () -> true, 20),
            // Moved with the mouse: the hill's foot dragged to the left, turned, and zoomed in on.
            new Stop("island-minimap-03e-3d-before-drag", () -> minimapLook(0, 48, 110), () -> true, 20),
            new Stop("island-minimap-03f-3d-dragged", () -> minimapDrag(net.alpaka.addons.utils.MouseButtons.LEFT, 0.6, 0.65, 0.4, 0.4), () -> true, 20),
            new Stop("island-minimap-03g-3d-drag-turned", () -> minimapDrag(net.alpaka.addons.utils.MouseButtons.RIGHT, 0.5, 0.5, 0.7, 0.45), () -> true, 20),
            new Stop("island-minimap-03h-3d-zoomed", () -> {
                net.minecraft.client.gui.screens.Screen map = Minecraft.getInstance().gui.screen();
                for (int i = 0; i < 4; i++) map.mouseScrolled(map.width * 0.6, map.height * 0.5, 0, 1);
            }, () -> true, 30),
            new Stop("island-minimap-03i-full-map-flat", () -> {
                AlpakaConfig.instance.islandMinimapFull3d = false;
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.minimap.IslandMapScreen(null));
            }, () -> true, 30),
            new Stop("island-minimap-04-editor", () -> Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null)),
                    () -> true, 30),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                AlpakaConfig.instance.islandMinimapShape = 0;
                AlpakaConfig.instance.islandMinimapRotate = true;
                AlpakaConfig.instance.islandMinimapZoom = 1;
                minimapDig();
            }, () -> true, 120),
            new Stop("island-minimap-05-underground", () -> Minecraft.getInstance().gui.hud.getChat().clearMessages(false),
                    () -> true, 5),
            new Stop("island-minimap-06-underground-3d", () -> {
                AlpakaConfig.instance.islandMinimapFull3d = true;
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.minimap.IslandMapScreen(null));
            }, () -> true, 60),
            new Stop("island-minimap-06b-underground-3d-turned", () -> minimapLook(35, 40, 40), () -> true, 20),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                net.alpaka.addons.features.minimap.NpcLocations.devInstead = null;
                net.alpaka.addons.features.minimap.IslandMinimap.devForce = false;
                net.alpaka.addons.features.waypoints.Islands.devOverride(null);
            }, () -> true, 5)
    ) : "island-map-look".equals(System.getenv(ENV)) ? List.of(
            // The full map on the game's map paper: while it opens, then the Hub with banners and a route, an
            // NPC and a button under the mouse, from afar, flat, and without an island to show.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 60),
            // Far from the Hub's place, where the world's own ground would cover it.
            new Stop(null, () -> {
                net.alpaka.addons.features.minimap.IslandMinimap.devForce = true;
                AlpakaConfig cfg = AlpakaConfig.instance;
                cfg.islandMinimapEnabled = true;
                cfg.islandMinimapNpcs = true;
                cfg.inventoryHudEnabled = false;
                minimapBase = Minecraft.getInstance().player.blockPosition();
                islandMapsLeave();
            }, () -> true, 100),
            new Stop(null, () -> {
                islandMapsGo("Hub", true);
                islandMapWaypoints();
                placeMouse(0.5, 0.97);
            }, () -> true, 60),
            // Meshes are made once the map is open.
            new Stop(null, () -> islandMap(true, -10, 72, -50, -30, 45, 110), () -> true, 260),
            new Stop("island-map-look-01-opening", () -> islandMap(true, -10, 72, -50, -30, 45, 110), () -> true, 7),
            new Stop("island-map-look-02-hub", () -> {}, () -> true, 80),
            // The mouse on the Banker, whose place the map's middle is on.
            new Stop("island-map-look-03-npc", () -> {
                islandMap(true, -28.5, 74, -37.5, -30, 45, 50);
                placeMouseAt(islandMapScreen().devMiddle());
            }, () -> true, 30),
            new Stop("island-map-look-04-button", () -> placeMouse(0.06, 0.19), () -> true, 20),
            new Stop("island-map-look-05-far", () -> islandMap(true, -60, 70, -30, 25, 42, 430), () -> true, 60),
            new Stop("island-map-look-06-flat", () -> islandMap(false, -20, 70, -40, 0, 0, 0), () -> true, 30),
            // An NPC clicked, found by typing its name, one of another island, and then the way there in the world.
            new Stop("island-map-look-07-npc-hint", () -> {
                islandMap(true, -28.5, 74, -37.5, -30, 45, 50);
                placeMouse(0.5, 0.9);
            }, () -> true, 30),
            new Stop("island-map-look-08-led", () -> {
                net.minecraft.client.gui.screens.Screen map = screen();
                int[] middle = islandMapScreen().devMiddle();
                click(middle);
                map.mouseReleased(leftAt(middle[0], middle[1]));
                islandMapLed("clicked the Banker");
            }, () -> true, 20),
            new Stop("island-map-look-09-search-empty", () -> {
                click(islandMapScreen().devSearchPoint(-1));
                placeMouseAt(islandMapScreen().devSearchPoint(2));
            }, () -> true, 20),
            new Stop("island-map-look-10-search-typed", () -> {
                for (char c : "mer".toCharArray()) screen().charTyped(new net.minecraft.client.input.CharacterEvent(c));
            }, () -> true, 20),
            new Stop("island-map-look-11-found", () -> {
                click(islandMapScreen().devSearchPoint(1));
                islandMapLed("chose the second");
                placeMouse(0.5, 0.97);
            }, () -> true, 50),
            new Stop("island-map-look-12-elsewhere", () -> {
                click(islandMapScreen().devSearchPoint(-1));
                for (char c : "fetch".toCharArray()) screen().charTyped(new net.minecraft.client.input.CharacterEvent(c));
                screen().keyPressed(new net.minecraft.client.input.KeyEvent(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN, 0, 0, false));
                islandMapLed("Enter on another island's");
            }, () -> true, 20),
            // Escape leaves the search, not the map; the cross ends the way.
            new Stop("island-map-look-12b-ended", () -> {
                click(islandMapScreen().devSearchPoint(-1));
                screen().keyPressed(new net.minecraft.client.input.KeyEvent(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE, 0, 0, false));
                click(islandMapScreen().devWayEnd());
                islandMapLed("Escape in the search, then the cross");
            }, () -> true, 10),
            // From the player, who is far to the south-east.
            new Stop("island-map-look-12c-way", () -> {
                net.alpaka.addons.features.waypoints.Destination.set("Banker", -29, 73, -38, "Hub");
                islandMap(true, -28.5, 74, -37.5, -30, 45, 80);
            }, () -> true, 30),
            new Stop("island-map-look-12d-way-flat", () -> {
                islandMap(false, -28.5, 74, -37.5, 0, 0, 0);
                placeMouseAt(islandMapScreen().devMiddle());
            }, () -> true, 30),
            // On the player, as it opens.
            new Stop("island-map-look-12e-you", () -> {
                AlpakaConfig.instance.islandMinimapFull3d = true;
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.minimap.IslandMapScreen(null));
                placeMouse(0.5, 0.97);
            }, () -> true, 60),
            // With the Waypoints feature off, as it is by default.
            new Stop("island-map-look-13-world", () -> {
                AlpakaConfig.instance.waypointsEnabled = false;
                Minecraft.getInstance().gui.setScreen(null);
                net.minecraft.core.BlockPos at = Minecraft.getInstance().player.blockPosition();
                net.alpaka.addons.features.waypoints.Destination.set("Banker", at.getX() + 4, at.getY(), at.getZ() + 30, "Hub");
            }, () -> true, 40),
            new Stop("island-map-look-14-there", () -> {
                net.alpaka.addons.features.waypoints.Waypoint to = net.alpaka.addons.features.waypoints.Destination.getWaypoint();
                minimapCommand("tp @a %d %d %d 0 20".formatted(to.x, to.y, to.z - 2));
            }, () -> net.alpaka.addons.features.waypoints.Destination.getWaypoint() == null, 20),
            new Stop("island-map-look-15-no-island", () -> {
                islandMap(true, 0, 70, 0, 0, 45, 110);
                AlpakaConfig.instance.islandMinimapFull3d = true;
                net.alpaka.addons.features.minimap.IslandMinimap.devForce = false;
                net.alpaka.addons.features.waypoints.Islands.devOverride(null);
            }, () -> true, 40)
    ) : "island-maps".equals(System.getenv(ENV)) ? List.of(
            // The islands as they are known beforehand, seen from far outside them, where the game has
            // none of their chunks: maps that ship with the mod, and one remembered from having been there.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, () -> islandMapsGo("Lotus Atoll", false), () -> true, 160),
            new Stop("island-maps-01-walked", () -> islandMapAtStart(), () -> true, 40),
            // Away before the island changes, so the start is not taken for a part of the next one.
            new Stop(null, DevScreenshotTour::islandMapsLeave, () -> true, 120),
            new Stop(null, () -> islandMapsGo("Hub", true), () -> true, 160),
            new Stop("island-maps-02-hub", () -> islandMap(true, -60, 70, -30, 25, 42, 430), () -> true, 200),
            new Stop("island-maps-03-hub-village", () -> islandMap(true, -10, 72, -50, -30, 45, 110), () -> true, 40),
            new Stop("island-maps-04-hub-flat", () -> islandMap(false, -20, 70, -40, 0, 0, 0), () -> true, 40),
            new Stop(null, () -> islandMapsGo("Crimson Isle", true), () -> true, 120),
            new Stop("island-maps-05-crimson-isle", () -> islandMap(true, -360, 90, -740, 20, 45, 700), () -> true, 300),
            new Stop(null, () -> islandMapsGo("Lotus Atoll", true), () -> true, 120),
            new Stop("island-maps-06-remembered", () -> islandMapAtStart(), () -> true, 60),
            new Stop(null, DevScreenshotTour::islandMapsUnderground, () -> true, 160),
            new Stop("island-maps-07-dwarven-mines", () -> islandMap(true, -10, 200, -60, 25, 48, 300), () -> true, 200),
            new Stop("island-maps-08-dwarven-mines-close", () -> islandMap(true, 0, 200, -110, -35, 48, 100), () -> true, 40),
            new Stop("island-maps-09-dwarven-mines-flat", () -> islandMap(false, -10, 200, -90, 0, 0, 0), () -> true, 40),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                net.alpaka.addons.features.minimap.IslandMinimap.devForce = false;
                net.alpaka.addons.features.waypoints.Islands.devOverride(null);
            }, () -> true, 5)
    ) : "dungeon-map".equals(System.getenv(ENV)) ? List.of(
            screen("dungeon-map-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_map_enabled")),
            screen("dungeon-map-player-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_map_player_icons")),
            screen("dungeon-map-color-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_map_colors")),
            screen("dungeon-map-background-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_map_background")),
            screen("dungeon-map-hud", () -> dungeonMapPreview(false, false)),
            screen("dungeon-map-both", () -> dungeonMapPreview(true, false)),
            screen("dungeon-map-transparent", () -> dungeonMapPreview(true, true)),
            screen("dungeon-map-upright-heads", () -> {
                HudEditorScreen editor = dungeonMapPreview(false, false);
                AlpakaConfig.instance.dungeonMapRotateHeads = false;
                AlpakaConfig.instance.dungeonMapNames = true;
                AlpakaConfig.instance.dungeonMapMarkerScale = 1.5f;
                return editor;
            }),
            screen("dungeon-map-room-labels", () -> {
                HudEditorScreen editor = dungeonMapPreview(false, false);
                AlpakaConfig.instance.dungeonMapRoomNames = true;
                AlpakaConfig.instance.dungeonMapRoomSecrets = true;
                AlpakaConfig.instance.dungeonMapScale = 1.5f;
                return editor;
            }),
            screen("dungeon-map-room-labels-pixel-font", () -> {
                HudEditorScreen editor = dungeonMapPreview(false, false);
                AlpakaConfig.instance.dungeonMapRoomNames = true;
                AlpakaConfig.instance.dungeonMapRoomSecrets = true;
                AlpakaConfig.instance.dungeonMapSmoothFont = false;
                AlpakaConfig.instance.dungeonMapScale = 1.5f;
                return editor;
            }),
            screen("dungeon-map-hypixel-colors", () -> {
                HudEditorScreen editor = dungeonMapPreview(false, false);
                AlpakaConfig.instance.dungeonMapCustomColors = false;
                return editor;
            }),
            screen("dungeon-map-room-label-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_map_room_names")),
            screen("dungeon-map-arrows", () -> {
                HudEditorScreen editor = dungeonMapPreview(false, false);
                AlpakaConfig.instance.dungeonMapPlayerHeads = false;
                return editor;
            })
    ) : "vanguard".equals(System.getenv(ENV)) ? List.of(
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 80),
            // The key warning is for SkyBlock only, which the mod knows by the sidebar.
            new Stop(null, DevScreenshotTour::fontInChatAndScoreboard, net.alpaka.addons.utils.SkyblockUtils::isOnSkyblock, 20),
            new Stop("vanguard-prompt", () -> {
                AlpakaConfig.instance.vanguardHelperEnabled = true;
                AlpakaConfig.instance.vanguardMissingKeyWarning = true;
                net.alpaka.addons.features.vanguard.VanguardHelper.devPreview(false);
            }, () -> true, 16),
            new Stop("vanguard-warning", () -> net.alpaka.addons.features.vanguard.VanguardHelper.devPreview(true), () -> true, 14),
            new Stop("vanguard-own-offer", () -> net.alpaka.addons.features.vanguard.VanguardHelper.devPreviewHost(false), () -> true, 16),
            new Stop("vanguard-own-reply", () -> net.alpaka.addons.features.vanguard.VanguardHelper.devPreviewHost(true), () -> true, 24),
            screen("vanguard-settings", () -> AlpakaConfigScreen.openOnOption(null, "vanguard_helper"))
    ) : "dopamine-mining".equals(System.getenv(ENV)) ? List.of(
            // The made-up mining the settings' Test Effects button plays, seen as it goes, then the
            // HUD in the editor and the settings.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 80),
            // In front of gemstones: they are stained glass, which must not show through the coins.
            new Stop(null, DevScreenshotTour::placeGemstones, () -> true, 20),
            new Stop("dopamine-mining-1-start", net.alpaka.addons.features.dopamine.DopaminePreview::start, () -> true, 14),
            new Stop("dopamine-mining-2-double", () -> {}, () -> true, 36),
            new Stop("dopamine-mining-3-triple", () -> {}, () -> true, 36),
            new Stop("dopamine-mining-4-quadruple", () -> {}, () -> true, 36),
            new Stop("dopamine-mining-5-biggest", () -> {}, () -> true, 34),
            new Stop("dopamine-mining-6-milestone", () -> {}, () -> true, 24),
            new Stop("dopamine-mining-7-late", () -> {}, () -> true, 14),
            new Stop("dopamine-mining-8-over", () -> {}, () -> true, 70),
            // The real thing, as Hypixel does it: the player cannot break blocks, the server takes the
            // one they aim at and the one beside it and says so in chat. Three times makes a 6x combo
            // with SPREAD x3; the block the other end of the wall loses is somebody else's.
            new Stop(null, DevScreenshotTour::fontInChatAndScoreboard, net.alpaka.addons.utils.SkyblockUtils::isOnSkyblock, 60),
            // Before the attack key goes down, or a last creative click breaks a block of its own.
            new Stop(null, () -> setGameMode(GameType.ADVENTURE), () -> true, 10),
            new Stop(null, DevScreenshotTour::mineGemstones, () -> true, 14),
            new Stop(null, () -> breakGemstone(16), () -> true, 4),
            new Stop(null, DevScreenshotTour::placeGemstones, () -> true, 14),
            new Stop(null, () -> breakGemstone(17), () -> true, 4),
            new Stop(null, DevScreenshotTour::placeGemstones, () -> true, 14),
            new Stop("dopamine-mining-9-mined", () -> breakGemstone(33), () -> true, 8),
            new Stop(null, () -> Minecraft.getInstance().options.keyAttack.setDown(false), () -> true, 4),
            screen("dopamine-mining-editor", () -> {
                AlpakaConfig.instance.dopamineMiningEnabled = true;
                return new HudEditorScreen(null);
            }),
            screen("dopamine-mining-settings", () -> AlpakaConfigScreen.openOnOption(null, "dopamine_mining"))
    ) : "dungeon-runs".equals(System.getenv(ENV)) ? List.of(
            // Dungeon Run Timeline on made-up runs in a folder of their own: the settings, the window
            // on the latest run, a death and a split hovered, the best run, another floor, a small
            // screen, and the line in chat at a run's end, clicked.
            screen("dungeon-runs-00-settings", () -> AlpakaConfigScreen.openOnOption(null, "dungeon_run_timeline")),
            new Stop(null, () -> {
                net.alpaka.addons.features.dungeonrun.RunSamples.install();
                Minecraft.getInstance().options.guiScale().set(2);
                Minecraft.getInstance().resizeGui();
            }, () -> true, 5),
            screen("dungeon-runs-01-latest", () -> new net.alpaka.addons.features.dungeonrun.RunTimelineScreen(null, null, null)),
            new Stop("dungeon-runs-02-hover-death", () -> placeMouseAt(
                    ((net.alpaka.addons.features.dungeonrun.RunTimelineScreen) Minecraft.getInstance().gui.screen()).devPoint(true)), () -> true, 10),
            new Stop("dungeon-runs-03-hover-split", () -> placeMouseAt(
                    ((net.alpaka.addons.features.dungeonrun.RunTimelineScreen) Minecraft.getInstance().gui.screen()).devPoint(false)), () -> true, 10),
            screen("dungeon-runs-04-best", () -> new net.alpaka.addons.features.dungeonrun.RunTimelineScreen(null, "F7",
                    net.alpaka.addons.features.dungeonrun.RunStore.floor("F7").best.id)),
            screen("dungeon-runs-05-other-floor", () -> new net.alpaka.addons.features.dungeonrun.RunTimelineScreen(null, "F5", null)),
            new Stop("dungeon-runs-06-small", () -> {
                Minecraft.getInstance().options.guiScale().set(3);
                Minecraft.getInstance().resizeGui();
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.dungeonrun.RunTimelineScreen(null, null, null));
            }, () -> true, 30),
            new Stop(null, () -> {
                Minecraft.getInstance().options.guiScale().set(2);
                Minecraft.getInstance().resizeGui();
            }, () -> true, 5),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, () -> {
                AlpakaConfig.instance.dungeonRunTimelineEnabled = true;
                net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.devFinish(net.alpaka.addons.features.dungeonrun.RunSamples.justEnded());
            }, () -> true, 10),
            new Stop("dungeon-runs-07-chat-hint", () -> Minecraft.getInstance().gui.setScreen(new ChatScreen("", false)), () -> true, 20),
            new Stop("dungeon-runs-08-hint-clicked", () -> net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.handleClick(
                    (net.minecraft.network.chat.ClickEvent.Custom) net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.devLastHint),
                    () -> true, 30)
    ) : "drop-gallery".equals(System.getenv(ENV)) ? List.of(
            // The Drop Gallery end to end: its settings and the empty gallery, then moments as
            // Hypixel's chat lines and the Slayer Timer report them, each looked at from elsewhere
            // and one taken without the HUD, each picture waited for, and the gallery they make:
            // the grid, a filter's list, the large view, deleting, and a large GUI scale.
            screen("drop-gallery-00-settings", () -> AlpakaConfigScreen.openOnOption(null, "drop_gallery")),
            screen("drop-gallery-01-empty", () -> new net.alpaka.addons.features.gallery.GalleryScreen(null)),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop(null, () -> {
                AlpakaConfig.instance.dropGalleryEnabled = true;
                AlpakaConfig.instance.rareDropAnimationEnabled = true;
                tourTime("noon");
                galleryLook(-20.0f, -8.0f);
                // The drop's own animation, which the picture waits for.
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test();
                galleryChat("§d§lPRAY TO RNGESUS DROP! §7(§6Judgement Core§7) §b(+412% ✯ Magic Find)", "The End");
            }, DevScreenshotTour::galleryIdle, 2),
            new Stop("drop-gallery-02-saved", () -> {}, () -> true, 4),
            new Stop(null, () -> {
                galleryLook(70.0f, -4.0f);
                galleryChat("  §b§lSKILL LEVEL UP §3Combat §849➜§350", "Hub");
            }, DevScreenshotTour::galleryIdle, 10),
            new Stop(null, () -> {
                AlpakaConfig.instance.dropGalleryHideHud = true;
                galleryLook(150.0f, 0.0f);
                galleryChat("  §b§lDUNGEON LEVEL UP §eThe Catacombs §824➜§e25", "Dungeon Hub");
            }, DevScreenshotTour::galleryIdle, 10),
            new Stop(null, () -> {
                AlpakaConfig.instance.dropGalleryHideHud = false;
                galleryLook(210.0f, -15.0f);
                galleryChat("                         §cThe Catacombs §8- §eFloor V", "Catacombs");
                galleryChat("            §c☠ §eDefeated §cLivid §ein §a03m 10s §d§l(NEW RECORD!)", "Catacombs");
            }, DevScreenshotTour::galleryIdle, 10),
            new Stop(null, () -> {
                galleryLook(-100.0f, -25.0f);
                net.alpaka.addons.features.gallery.DropGallery.devAt("Crimson Isle", () -> net.alpaka.addons.features.gallery.DropGallery
                        .onSlayerBest(net.alpaka.addons.features.slayer.SlayerType.BLAZE, 4, 92_300L, 101_800L));
            }, DevScreenshotTour::galleryIdle, 10),
            new Stop(null, () -> {
                galleryLook(30.0f, 10.0f);
                galleryChat("§6§lPET DROP! §6Ender Dragon §b(+120% ✯ Magic Find)", "The End");
            }, DevScreenshotTour::galleryIdle, 10),
            new Stop(null, () -> {
                galleryLook(-60.0f, -5.0f);
                galleryChat("§d§lWOW! §b[MVP§c+§b] " + Minecraft.getInstance().getUser().getName()
                        + " §efound a §dNecron Dye §8#1,234§e!", "Dungeon Hub");
            }, DevScreenshotTour::galleryIdle, 10),
            // Newest first: 0 the dye, 1 the pet, 2 the Blaze best, 3 the floor record, 4 Catacombs
            // without the HUD, 5 Combat, 6 the Judgement Core with its animation.
            new Stop("drop-gallery-03-grid", () -> Minecraft.getInstance().gui.setScreen(
                    new net.alpaka.addons.features.gallery.GalleryScreen(null)), () -> true, 40),
            new Stop("drop-gallery-04-island-filter", () -> Minecraft.getInstance().gui.setScreen(
                    new net.alpaka.addons.features.gallery.GalleryScreen(null).devOpenFilter(1)), () -> true, 40),
            new Stop("drop-gallery-05-large-drop", () -> Minecraft.getInstance().gui.setScreen(
                    new net.alpaka.addons.features.gallery.GalleryScreen(null).devShowDetail(6)), () -> true, 40),
            new Stop("drop-gallery-06-large-no-hud", () -> Minecraft.getInstance().gui.setScreen(
                    new net.alpaka.addons.features.gallery.GalleryScreen(null).devShowDetail(4)), () -> true, 40),
            new Stop("drop-gallery-07-large-best", () -> Minecraft.getInstance().gui.setScreen(
                    new net.alpaka.addons.features.gallery.GalleryScreen(null).devShowDetail(2)), () -> true, 40),
            new Stop("drop-gallery-08-delete", () -> {
                net.alpaka.addons.features.gallery.GalleryScreen gallery = new net.alpaka.addons.features.gallery.GalleryScreen(null).devShowDetail(1);
                Minecraft.getInstance().gui.setScreen(gallery);
                gallery.devAskDelete();
            }, () -> true, 30),
            // Smaller GUI scales, as on a large screen: more cards to a row, more room beside the picture.
            new Stop("drop-gallery-09-gui-scale-3", () -> galleryAtScale(3, -1), () -> true, 40),
            new Stop("drop-gallery-10-gui-scale-2", () -> galleryAtScale(2, -1), () -> true, 40),
            new Stop("drop-gallery-11-gui-scale-2-large", () -> galleryAtScale(2, 3), () -> true, 40),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 2)
    ) : "private-extras".equals(System.getenv(ENV)) ? List.of(
            // The private features without a tour of their own: everything on in a world that passes for
            // SkyBlock, so they run, a few hits for the DPS Meter, and the soundtrack playing a preview.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 80),
            new Stop(null, () -> {
                AlpakaConfig.instance.islandSoundtrackEnabled = true;
                AlpakaConfig.instance.profitTrackerEnabled = true;
                AlpakaConfig.instance.dpsMeterEnabled = true;
                AlpakaConfig.instance.breakReminderEnabled = true;
                net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.onConfigChanged();
                fontInChatAndScoreboard();
            }, net.alpaka.addons.utils.SkyblockUtils::isOnSkyblock, 40),
            new Stop(null, () -> {
                for (int i = 0; i < 12; i++) {
                    net.alpaka.addons.features.dps.DpsMeter.INSTANCE.devFeed(System.currentTimeMillis() - 1_200 + i * 100, 48_920L * (i + 1), i % 2 == 0);
                }
            }, () -> true, 4),
            new Stop("private-extras-1-playing", () -> {}, () -> true, 10),
            screen("private-extras-2-soundtrack", () -> new IslandSoundtrackScreen(null)),
            new Stop("private-extras-3-preview", () -> net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.startPreview("hub", true), () -> true, 60),
            new Stop(null, () -> {
                for (String line : net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.statusLines()) {
                    AlpakaAddons.LOGGER.info("Screenshot tour: soundtrack: {}", line);
                }
                net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.stopPreview();
            }, () -> true, 20),
            screen("private-extras-4-soundtrack-settings", () -> AlpakaConfigScreen.openOnOption(null, "island_soundtrack")),
            screen("private-extras-5-profit-settings", () -> AlpakaConfigScreen.openOnOption(null, "profit_tracker")),
            screen("private-extras-6-dps-settings", () -> AlpakaConfigScreen.openOnOption(null, "dps_meter")),
            screen("private-extras-7-break-settings", () -> AlpakaConfigScreen.openOnOption(null, "break_reminder"))
    ) : "miniboss-alert".equals(System.getenv(ENV)) ? List.of(
            // The miniboss name under the crosshair at GUI scales 2 to 4: Minecraft's pixel font
            // only stays even when each of its pixels covers a whole number of screen pixels.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 80),
            minibossAlert(2), minibossAlert(3), minibossAlert(4)
    ) : "hit-markers".equals(System.getenv(ENV)) ? List.of(
            // Hit Markers: the settings, then a real hit, crit and kill on a pig in the tour world, then
            // the marker pinned at GUI scales 2 to 4 and in every size, to check its pixels.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 80),
            screen("hit-markers-settings", () -> {
                AlpakaConfig.instance.hitMarkersEnabled = true;
                return AlpakaConfigScreen.openOnOption(null, "hit_markers");
            }),
            new Stop(null, () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.gui.setScreen(null);
                mc.options.guiScale().set(3);
                mc.resizeGui();
                AlpakaConfig.instance.hitMarkerDurationMs = net.alpaka.addons.features.hitmarker.HitMarkerFeature.MAX_DURATION_MS;
                hitMarkersPig(10.0f);
            }, () -> hitMarkersPigNear() != null, 30),
            new Stop("hit-markers-hit", DevScreenshotTour::hitMarkersAttack, () -> true, 3),
            new Stop(null, () -> {}, () -> true, 30),
            new Stop("hit-markers-crit", () -> {
                hitMarkersAttack();
                hitMarkersCritTag();
            }, () -> true, 3),
            new Stop(null, () -> hitMarkersPig(1.0f), () -> hitMarkersPigNear() != null, 40),
            new Stop("hit-markers-kill", DevScreenshotTour::hitMarkersAttack, () -> true, 3),
            new Stop(null, () -> {}, () -> true, 40),
            hitMarkersPinned("hit-markers-pinned-gui2-crit", 2, 1, "CRIT", 100),
            hitMarkersPinned("hit-markers-pinned-gui3-kill-flash", 3, 1, "KILL", 30),
            hitMarkersPinned("hit-markers-pinned-gui4-hit", 4, 1, "HIT", 100),
            hitMarkersPinned("hit-markers-pinned-gui3-small-hit", 3, 0, "HIT", 100),
            hitMarkersPinned("hit-markers-pinned-gui3-large-crit", 3, 2, "CRIT", 100),
            hitMarkersPinned("hit-markers-pinned-gui3-huge-kill-pulse", 3, 3, "KILL", 145),
            new Stop(null, () -> net.alpaka.addons.features.hitmarker.HitMarkerFeature.devPin(null, 0), () -> true, 1)
    ) : "session-recap".equals(System.getenv(ENV)) ? List.of(
            // The settings, then the recap of a made-up evening over a world (items need one), the
            // page scrolled down, the session before it, and the window with nothing recorded.
            screen("session-recap-0-settings", () -> AlpakaConfigScreen.openOnOption(null, "session_recap")),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 80),
            screen("session-recap-1-top", () -> sessionRecap(0, 0)),
            screen("session-recap-2-scrolled", () -> sessionRecap(0, 190)),
            screen("session-recap-3-bottom", () -> sessionRecap(0, 1000)),
            screen("session-recap-4-before", () -> sessionRecap(1, 0)),
            screen("session-recap-5-empty", () -> new net.alpaka.addons.features.sessionrecap.SessionRecapScreen(null, null, List.of()))
    ) : "rare-drop-animation".equals(System.getenv(ENV)) ? List.of(
            // The rare drop animation alone: one drop from its first moment to its end, then each
            // sample drop at rest, by night too, over a menu, and without its texts.
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 60),
            screen("rare-drop-animation-settings", () -> AlpakaConfigScreen.openOnOption(null, "rare_drop_animation")),
            // With the network for the samples' real looks and prices, and time for them to come.
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                Minecraft.getInstance().player.setXRot(-8.0f);
                tourTime("noon");
                AlpakaConfig.instance.allowApiCalls = true;
                net.alpaka.addons.features.itemvalue.ItemPrices.refresh();
                net.alpaka.addons.features.market.ItemNames.refresh();
                net.alpaka.addons.features.market.ItemIcons.ready();
            }, () -> true, 200),
            new Stop(null, () -> {
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test(); // Judgement Core
            }, () -> true, 2),
            new Stop("rare-drop-animation-in", () -> {}, () -> true, 2),
            new Stop("rare-drop-animation-sparks", () -> {}, () -> true, 3),
            new Stop("rare-drop-animation-name", () -> {}, () -> true, 5),
            new Stop("rare-drop-animation-count", () -> {}, () -> true, 11),
            new Stop("rare-drop-animation-slayer", () -> {}, () -> true, 40),
            new Stop(null, net.alpaka.addons.features.cosmetics.RareDropAnimation::test, () -> true, 1),
            new Stop("rare-drop-animation-dye", () -> {}, () -> true, 56),
            new Stop(null, net.alpaka.addons.features.cosmetics.RareDropAnimation::test, () -> true, 1),
            new Stop("rare-drop-animation-dungeon", () -> {}, () -> true, 56),
            new Stop(null, net.alpaka.addons.features.cosmetics.RareDropAnimation::test, () -> true, 1),
            new Stop("rare-drop-animation-pet", () -> {}, () -> true, 56),
            new Stop(null, () -> {
                tourTime("midnight");
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test(); // Smoldering VI
            }, () -> true, 1),
            new Stop("rare-drop-animation-night-book", () -> {}, () -> true, 56),
            new Stop(null, net.alpaka.addons.features.cosmetics.RareDropAnimation::test, () -> true, 1),
            new Stop("rare-drop-animation-night-dice", () -> {}, () -> true, 56),
            new Stop(null, net.alpaka.addons.features.cosmetics.RareDropAnimation::test, () -> true, 1),
            new Stop("rare-drop-animation-night-wolf", () -> {}, () -> true, 56),
            new Stop(null, () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test();
            }, () -> true, 1),
            new Stop("rare-drop-animation-menu", () -> {}, () -> true, 56),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                AlpakaConfig.instance.rareDropAnimationName = false;
                AlpakaConfig.instance.rareDropAnimationPrice = false;
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test();
            }, () -> true, 1),
            new Stop("rare-drop-animation-item-only", () -> {}, () -> true, 56),
            // In the middle of the screen at any GUI scale and size.
            new Stop(null, () -> {
                AlpakaConfig.instance.rareDropAnimationName = true;
                AlpakaConfig.instance.rareDropAnimationPrice = true;
                Minecraft.getInstance().options.guiScale().set(2);
                Minecraft.getInstance().resizeGui();
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test();
            }, () -> true, 1),
            new Stop("rare-drop-animation-gui-scale-2", () -> {}, () -> true, 56),
            new Stop(null, () -> {
                AlpakaConfig.instance.rareDropAnimationSize = 2.0f;
                Minecraft.getInstance().options.guiScale().set(4);
                Minecraft.getInstance().resizeGui();
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test();
            }, () -> true, 1),
            new Stop("rare-drop-animation-size-2", () -> {}, () -> true, 56)
    ) : List.of(
            screen("config", () -> new AlpakaConfigScreen(null, "")),
            screen("config-chat", () -> AlpakaConfigScreen.openOn("Chat", "Chat Tabs")),
            screen("config-chat-peek-key", () -> AlpakaConfigScreen.openOn("Chat", "Chat Peek")),
            screen("config-zoom-key", () -> AlpakaConfigScreen.openOn("World", "Zoom")),
            screen("config-chest-value-key", () -> AlpakaConfigScreen.openOn("Markets", "Chest Value")),
            screen("config-slot-highlight", () -> AlpakaConfigScreen.openOn("Tools", "Slot Highlight")),
            screen("config-damage-tags", () -> AlpakaConfigScreen.openOn("Cosmetics", "Custom Damage Tags")),
            screen("config-sensei-hat", () -> AlpakaConfigScreen.openOn("Cosmetics", "Sensei Hat")),
            screen("config-name-tag", () -> AlpakaConfigScreen.openOn("Cosmetics", "Custom Name Tag")),
            screen("config-aura", () -> AlpakaConfigScreen.openOn("Cosmetics", "Aura")),
            screen("config-search", () -> new AlpakaConfigScreen(null, "blaze")),
            screen("config-search-more", () -> new AlpakaConfigScreen(null, "blaze").withMoreOptionsOpen()),
            screen("config-inventory-hud", () -> AlpakaConfigScreen.openOn("Interface", "Inventory HUD")),
            screen("config-hud-style", () -> AlpakaConfigScreen.openOn("Design", "HUD Style")),
            screen("config-message-filter", () -> AlpakaConfigScreen.openOnOption(null, "message_filter_types")),
            screen("config-message-filter-slayer", () -> AlpakaConfigScreen.openOnOption(null, "message_filter_slayer")),
            screen("config-better-chat", () -> AlpakaConfigScreen.openOn("Chat", "Better Chat")),
            screen("config-style-timer", () -> AlpakaConfigScreen.openOn("Slayer", "Slayer Boss Timer")),
            screen("config-reset-all", () -> AlpakaConfigScreen.openOn("Main", "Setup & Reset")),
            screen("config-sounds", () -> AlpakaConfigScreen.openOn("Sounds", "Hotbar Scroll Sound")),
            screen("config-notification", () -> AlpakaConfigScreen.openOn("Main", "Notifications")),
            new Stop("config-notification-test", () -> net.alpaka.addons.features.notification.AlpakaNotifications.send("Test Notification",
                    "This is how a notification looks. It slides away after the duration you set."), () -> true, 20),
            // Switched on, so its row shows today's statistic; then its card with the Done and Snooze buttons.
            screen("config-break-reminder", () -> {
                AlpakaConfig.instance.breakReminderEnabled = true;
                return AlpakaConfigScreen.openOn("Main", "Break Reminder");
            }),
            new Stop("config-break-reminder-test", net.alpaka.addons.features.breakreminder.BreakReminderFeature::sendTest, () -> true, 20),
            screen("config-slayer-hud", () -> AlpakaConfigScreen.openOn("Slayer", "Slayer Session HUD")),
            screen("config-slayer", () -> AlpakaConfigScreen.openOn("Slayer", "Share Buttons on RNG Drops")),
            screen("config-tooltips", () -> AlpakaConfigScreen.openOn("Interface", "Scrollable Tooltips")),
            screen("config-menu-font", () -> AlpakaConfigScreen.openOn("Design", "Menu Font").withChoiceOpen()),
            screen("config-menu-animations", () -> AlpakaConfigScreen.openOn("Design", "Menu Animations").withChoiceOpen()),
            screen("config-world", () -> AlpakaConfigScreen.openOn("World", "Block Overlay")),
            screen("config-world-clutter", () -> AlpakaConfigScreen.openOn("World", "Hide Visual Clutter")),
            screen("config-dungeon", () -> AlpakaConfigScreen.openOn("Dungeon", "Solvers")),
            // Further down Solvers' settings: the Water Board ones below the puzzle list.
            new Stop("config-dungeon-water-board", () -> scroll(0.75, 0.6, -6), () -> true, 30),
            screen("config-dungeon-teammate-glow", () -> AlpakaConfigScreen.openOn("Dungeon", "Teammate Class Glow")),
            screen("config-dungeon-terminals", () -> AlpakaConfigScreen.openOn("Dungeon", "Terminal Solvers")),
            screen("config-viewmodel", () -> AlpakaConfigScreen.openOn("Viewmodel", "Viewmodel Modifiers")),
            screen("config-viewmodel-inspect", () -> AlpakaConfigScreen.openOn("Viewmodel", "Inspect Animation")),
            // The wheel turned on over the settings in several goes, well past their end: the column
            // stops at its last setting instead of scrolling on into emptiness.
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(AlpakaConfigScreen.openOn("Viewmodel", "Viewmodel Modifiers")),
                    () -> true, 10),
            new Stop(null, () -> scroll(0.97, 0.5, -10), () -> true, 10),
            new Stop(null, () -> scroll(0.97, 0.5, -10), () -> true, 10),
            new Stop(null, () -> scroll(0.97, 0.5, -10), () -> true, 10),
            new Stop("config-viewmodel-scrolled-end", () -> scroll(0.97, 0.5, -10), () -> true, 30),
            // Turned on right at the end: the same picture, as nothing may give way.
            new Stop("config-viewmodel-scrolled-past", () -> scroll(0.97, 0.5, -10), () -> true, 1),
            // A changed slider: its reset arrow shows with the mouse on the row, and a click on it
            // puts the slider back.
            new Stop(null, () -> {
                AlpakaConfig.instance.itemScale = 1.8f;
                Minecraft.getInstance().gui.setScreen(AlpakaConfigScreen.openOn("Viewmodel", "Viewmodel Modifiers"));
            }, () -> true, 30),
            new Stop("config-slider-reset-row", () -> {
                int[] arrow = ((AlpakaConfigScreen) screen()).devTextFieldPoint("item_scale#reset", 0.5);
                placeMouseAt(new int[] {arrow[0] - 30, arrow[1]});
            }, () -> true, 12),
            new Stop("config-slider-reset-hover", () -> placeMouseAt(
                    ((AlpakaConfigScreen) screen()).devTextFieldPoint("item_scale#reset", 0.5)), () -> true, 30),
            new Stop("config-slider-reset-clicked", () -> click(
                    ((AlpakaConfigScreen) screen()).devTextFieldPoint("item_scale#reset", 0.5)), () -> true, 30),
            // The cross in the header, and the menu gone after a click on it.
            new Stop("config-close-hover", () -> placeMouseAt(
                    ((AlpakaConfigScreen) screen()).devTextFieldPoint("close", 0.5)), () -> true, 20),
            new Stop("config-close-clicked", () -> click(
                    ((AlpakaConfigScreen) screen()).devTextFieldPoint("close", 0.5)), () -> true, 20),
            screen("color-picker", () -> new ColorPickerScreen(null, "Accent Color", 0xFF29B6B2, 0xFF00E5FF, color -> {})),
            // A picker whose option offers a rainbow, once with Chroma off and once with it on.
            screen("color-picker-chroma-off", () -> chromaPicker(false)),
            screen("color-picker-chroma-on", () -> chromaPicker(true)),
            screen("color-picker-gradient", () -> new ColorPickerScreen(null, "Name Tag Color", 0xFF55FFFF, 0xFF55FFFF, color -> {},
                    new ColorPickerScreen.ChromaSpec(new net.alpaka.addons.config.Chroma(), new net.alpaka.addons.config.Chroma(), true),
                    new ColorPickerScreen.GradientSpec(0xFFFF55FF, 0xFFFF55FF, true, true, (on, end) -> {}))),
            screen("wheel-editor", () -> new CommandWheelConfigScreen(new TitleScreen())),
            new Stop("shortcuts-editor", () -> {
                AlpakaConfig.instance.commandAliases = new java.util.ArrayList<>(List.of(
                        new AlpakaConfig.CommandAlias("/v", "/visit"),
                        new AlpakaConfig.CommandAlias("/pa", "/p accept"),
                        new AlpakaConfig.CommandAlias("/v", "/viewrecipe")));
                AlpakaConfig.instance.commandKeyShortcuts = new java.util.ArrayList<>(List.of(
                        new AlpakaConfig.KeyShortcut("key.keyboard.y", 0, "/sb menu"),
                        new AlpakaConfig.KeyShortcut("key.keyboard.h", 2, "/warp hub")));
                Minecraft.getInstance().gui.setScreen(new CommandShortcutsConfigScreen(new TitleScreen()));
            }, () -> true, 30),
            screen("config-shortcuts", () -> AlpakaConfigScreen.openOn("Main", "Command Shortcuts")),
            screen("hud-editor", () -> {
                // Every HUD at its default place, as a fresh config has them.
                for (net.alpaka.addons.client.hud.HudElement element : net.alpaka.addons.client.hud.HudRegistry.ELEMENTS) {
                    element.reset();
                }
                return new HudEditorScreen(null);
            }),
            // Where a right click on each HUD in the editor leads.
            screen("hud-settings-performance", () -> AlpakaConfigScreen.openOnOption(null,
                    net.alpaka.addons.features.performance.PerformanceHudElement.INSTANCE.getSettingsOptionId())),
            // The same with the dropdown of the shown values open.
            screen("hud-settings-performance-values", () -> AlpakaConfigScreen.openOnOption(null,
                    net.alpaka.addons.features.performance.PerformanceHudElement.INSTANCE.getSettingsOptionId()).withListOpen()),
            screen("hud-settings-slayer", () -> AlpakaConfigScreen.openOnOption(null,
                    net.alpaka.addons.features.slayer.SlayerHudElement.INSTANCE.getSettingsOptionId())),
            screen("hud-settings-boss-timer", () -> AlpakaConfigScreen.openOnOption(null,
                    net.alpaka.addons.features.slayer.SlayerTimerHudElement.INSTANCE.getSettingsOptionId())),
            screen("hud-settings-player-model", () -> AlpakaConfigScreen.openOnOption(null,
                    net.alpaka.addons.features.playermodel.PlayerModelHudElement.INSTANCE.getSettingsOptionId())),
            screen("hud-settings-inventory", () -> AlpakaConfigScreen.openOnOption(null,
                    net.alpaka.addons.features.inventoryhud.InventoryHudElement.INSTANCE.getSettingsOptionId())),
            // A setting's description as a tooltip, after resting the mouse on it.
            new Stop("config-tooltip", () -> {
                Minecraft.getInstance().gui.setScreen(AlpakaConfigScreen.openOn("Interface", "Scrollable Tooltips"));
                placeMouse(0.66, 0.47);
            }, () -> true, 30),
            new Stop(null, () -> placeMouse(0.5, 0.5), () -> true, 1),
            // A search longer than its field: cut with an ellipsis while the field is not focused.
            screen("config-search-long", () -> new AlpakaConfigScreen(null, "blaze slayer drop tracker share")),
            // The Menu Theme: the config, its choice list, the color picker, a dialog and the wheel
            // editor in the light and the OLED look, then back to dark for whatever comes after.
            new Stop(null, () -> net.alpaka.addons.client.gui.AlpakaStyle.applyTheme(
                    net.alpaka.addons.client.gui.AlpakaStyle.Theme.LIGHT), () -> true, 1),
            screen("theme-light-config", () -> AlpakaConfigScreen.openOn("Design", "Menu Theme").withChoiceOpen()),
            screen("theme-light-config-chat", () -> AlpakaConfigScreen.openOn("Chat", "Chat Tabs")),
            screen("theme-light-color-picker", () -> new ColorPickerScreen(null, "Accent Color", 0xFF29B6B2, 0xFF00E5FF, color -> {})),
            screen("theme-light-wheel-editor", () -> new CommandWheelConfigScreen(new TitleScreen())),
            screen("theme-light-confirm-config", () -> AlpakaConfigScreen.openOn("Main", "Setup & Reset")),
            new Stop("theme-light-confirm-dialog", () -> trigger("reset_all_settings"), () -> true, 30),
            new Stop(null, () -> net.alpaka.addons.client.gui.AlpakaStyle.applyTheme(
                    net.alpaka.addons.client.gui.AlpakaStyle.Theme.OLED), () -> true, 1),
            screen("theme-oled-config", () -> AlpakaConfigScreen.openOn("Design", "Menu Theme").withChoiceOpen()),
            screen("theme-oled-config-chat", () -> AlpakaConfigScreen.openOn("Chat", "Chat Tabs")),
            screen("theme-oled-color-picker", () -> new ColorPickerScreen(null, "Accent Color", 0xFF29B6B2, 0xFF00E5FF, color -> {})),
            new Stop(null, () -> net.alpaka.addons.client.gui.AlpakaStyle.applyTheme(
                    net.alpaka.addons.client.gui.AlpakaStyle.Theme.ALPAKA), () -> true, 1),
            screen("theme-alpaka-config", () -> AlpakaConfigScreen.openOn("Design", "Menu Theme").withChoiceOpen()),
            screen("theme-alpaka-config-chat", () -> AlpakaConfigScreen.openOn("Chat", "Chat Tabs")),
            screen("theme-alpaka-color-picker", () -> new ColorPickerScreen(null, "Accent Color", 0xFF29B6B2, 0xFF00E5FF, color -> {})),
            screen("theme-alpaka-config-main", () -> AlpakaConfigScreen.openOn("Main", "Network Features")),
            screen("theme-alpaka-confirm-config", () -> AlpakaConfigScreen.openOn("Main", "Setup & Reset")),
            new Stop("theme-alpaka-confirm-dialog", () -> trigger("reset_all_settings"), () -> true, 30),
            new Stop(null, () -> net.alpaka.addons.client.gui.AlpakaStyle.applyTheme(
                    net.alpaka.addons.client.gui.AlpakaStyle.Theme.DARK), () -> true, 1),
            // The page list with more pages than fit above its field: it scrolls, its edges fading.
            new Stop("wheel-editor-page-picker-many", () -> {
                java.util.List<java.util.List<String>> pages = new java.util.ArrayList<>();
                for (int i = 1; i <= 14; i++) pages.add(new java.util.ArrayList<>(java.util.List.of("/page" + i)));
                AlpakaConfig.instance.commandWheelPages = pages;
                Minecraft.getInstance().gui.setScreen(new CommandWheelConfigScreen(new TitleScreen()));
            }, () -> true, 20),
            new Stop("wheel-editor-page-picker-many-open", () -> click(((CommandWheelConfigScreen) screen()).devPagePickerPoint()),
                    () -> true, 20),
            new Stop(null, () -> AlpakaConfig.instance.commandWheelPages = null, () -> true, 1),
            // The quick commands' page list, open above its field.
            screen("wheel-editor-page-picker-closed", () -> new CommandWheelConfigScreen(new TitleScreen())),
            new Stop("wheel-editor-page-picker", () -> click(((CommandWheelConfigScreen) screen()).devPagePickerPoint()),
                    () -> true, 20),
            // Every action that asks first, through the one dialog: opened the way a player opens it,
            // from its row in the config or its button, and Cancel taking them back unchanged.
            screen("confirm-config-disable-all", () -> AlpakaConfigScreen.openOn("Main", "Setup & Reset")),
            new Stop("confirm-dialog-disable-all", () -> trigger("disable_all_features"), () -> true, 30),
            new Stop("confirm-cancel-back-to-config", () -> click(((AlpakaConfirmScreen) screen()).devCancelPoint()),
                    () -> true, 30),
            screen("confirm-config-reset-all", () -> AlpakaConfigScreen.openOn("Main", "Setup & Reset")),
            new Stop("confirm-dialog-reset-all", () -> trigger("reset_all_settings"), () -> true, 30),
            screen("confirm-config-viewmodel-reset", () -> AlpakaConfigScreen.openOn("Viewmodel", "Reset Viewmodel Settings")),
            new Stop("confirm-dialog-viewmodel-reset", () -> trigger("item_viewmodel_reset"), () -> true, 30),
            // The presets as cards: one named and active, one named, one left unnamed.
            new Stop("config-presets", () -> {
                AlpakaConfig config = AlpakaConfig.instance;
                while (config.itemPresets.size() < 3) config.itemPresets.add(new AlpakaConfig.ItemPreset());
                config.itemPresets.get(0).name = "Dungeons Sword";
                config.itemPresets.get(1).name = "Farming - low hand";
                config.itemPresets.get(2).name = "";
                config.activeItemPresetIndex = 0;
                Minecraft.getInstance().gui.setScreen(AlpakaConfigScreen.openOn("Viewmodel", "Presets"));
            }, () -> true, 30),
            // Editing a text setting: a click puts the caret where it lands, typing goes in there,
            // Shift+Left selects, Ctrl+A selects all, typing replaces the selection, Ctrl+Z undoes.
            new Stop(null, () -> {
                AlpakaConfig.instance.bridgeBotName = "CultureGround";
                Minecraft.getInstance().gui.setScreen(AlpakaConfigScreen.openOn("Social", "Bridge Bot Formatter"));
            }, () -> true, 30),
            new Stop("textedit-config-click", () -> click(((AlpakaConfigScreen) screen()).devTextFieldPoint("bridge_bot_name", 0.4)),
                    () -> true, 2),
            new Stop("textedit-config-type", () -> type("XY"), () -> true, 2),
            new Stop("textedit-config-shift-left", () -> {
                key(InputConstants.KEY_LEFT, InputConstants.MOD_SHIFT);
                key(InputConstants.KEY_LEFT, InputConstants.MOD_SHIFT);
                key(InputConstants.KEY_LEFT, InputConstants.MOD_SHIFT);
            }, () -> true, 2),
            new Stop("textedit-config-home", () -> key(InputConstants.KEY_HOME, 0), () -> true, 2),
            new Stop("textedit-config-select-all", () -> key(InputConstants.KEY_A, InputConstants.MOD_CONTROL),
                    () -> true, 2),
            new Stop("textedit-config-replace", () -> type("Bot"), () -> true, 2),
            new Stop("textedit-config-undo", () -> key(InputConstants.KEY_Z, InputConstants.MOD_CONTROL),
                    () -> true, 2),
            new Stop(null, () -> {
                key(InputConstants.KEY_ESCAPE, 0);
                AlpakaConfig.instance.bridgeBotName = "";
                java.util.List<java.util.List<String>> pages = new java.util.ArrayList<>();
                pages.add(new java.util.ArrayList<>(java.util.List.of("/hub")));
                AlpakaConfig.instance.commandWheelPages = pages;
                Minecraft.getInstance().gui.setScreen(new CommandWheelConfigScreen(new TitleScreen()));
            }, () -> true, 30),
            new Stop(null, () -> {
                click(((CommandWheelConfigScreen) screen()).devInputPoint(0.5));
                type("warp garden");
                key(InputConstants.KEY_LEFT, InputConstants.MOD_CONTROL);
            }, () -> true, 2),
            new Stop("textedit-wheel-word-select", () -> key(InputConstants.KEY_RIGHT,
                    InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT), () -> true, 2),
            screen("confirm-config-player-scale",() -> AlpakaConfigScreen.openOn("Cosmetics", "Player Scale")),
            new Stop("confirm-dialog-player-scale", () -> trigger("player_scale_reset"), () -> true, 30),
            // Quick commands with one of the player's own: Reset asks, Cancel keeps it, Reset for
            // real puts the default set back and returns to the editor.
            new Stop("confirm-quick-commands", () -> {
                java.util.List<java.util.List<String>> pages = new java.util.ArrayList<>();
                pages.add(new java.util.ArrayList<>(java.util.List.of("/tour-own-command", "/hub")));
                AlpakaConfig.instance.commandWheelPages = pages;
                Minecraft.getInstance().gui.setScreen(new CommandWheelConfigScreen(new TitleScreen()));
            }, () -> true, 30),
            new Stop("confirm-dialog-quick-commands", () -> click(((CommandWheelConfigScreen) screen()).devResetPoint()),
                    () -> true, 30),
            new Stop("confirm-quick-commands-after-cancel", () -> click(((AlpakaConfirmScreen) screen()).devCancelPoint()),
                    () -> true, 30),
            new Stop("confirm-dialog-quick-commands-again", () -> click(((CommandWheelConfigScreen) screen()).devResetPoint()),
                    () -> true, 10),
            new Stop("confirm-quick-commands-after-reset", () -> click(((AlpakaConfirmScreen) screen()).devConfirmPoint()),
                    () -> true, 30),
            // The Profile Dashboard on real profiles, every page, a mid-game one and a name that does not exist.
            profile("profile-overview", "Refraction", "OVERVIEW"),
            profile("profile-skills", "Refraction", "SKILLS"),
            profile("profile-dungeons", "Refraction", "DUNGEONS"),
            profile("profile-slayers", "Refraction", "SLAYERS"),
            profile("profile-networth", "Refraction", "NETWORTH"),
            profile("profile-pets", "Refraction", "PETS"),
            profile("profile-collections", "Refraction", "COLLECTIONS"),
            profile("profile-rift", "Refraction", "RIFT"),
            profile("profile-chocolate", "Refraction", "CHOCOLATE"),
            profile("profile-midgame", "TimeDeo", "OVERVIEW"),
            new Stop("profile-midgame-lower", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenScrolled("TimeDeo", "OVERVIEW")), () -> true, 30),
            new Stop("profile-skills-lower", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenScrolled("TimeDeo", "SKILLS")), () -> true, 30),
            // The value under the mouse on the graph.
            new Stop("profile-graph-hover", () -> placeMouse(0.7, 0.75), () -> true, 10),
            // Years of networth over all time, with the months nobody recorded dotted; the mouse in such a gap.
            new Stop("profile-history-all", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devRange("ALL");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "NETWORTH"));
                placeMouse(0.05, 0.05);
            }, () -> true, 160),
            new Stop("profile-history-gap", () -> placeMouse(0.82, 0.88), () -> true, 10),
            new Stop(null, () -> net.alpaka.addons.features.profile.ProfileDashboardScreen.devRange("MONTH"), () -> true, 1),
            profile("profile-unknown-player", "zzqqxxnotaname123", "OVERVIEW"),
            new Stop(null, DevScreenshotTour::enterWorld,
                    () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null, 100),
            new Stop("world-hud", DevScreenshotTour::showHuds, () -> true, 30),
            // The Performance HUD with its values under each other.
            new Stop("world-hud-performance-vertical", () -> performanceVertical(true), () -> true, 30),
            new Stop(null, () -> performanceVertical(false), () -> true, 1),
            // The overview with the player as a figure beside the graph, in their armor and with
            // their pet, which only exist once a world is loaded; the own profile, so a kept one
            // shows without a login.
            profile("profile-overview-in-world", "", "OVERVIEW"),
            // The mouse on the sidebar: the figure still looks at it.
            new Stop("profile-overview-figure", () -> placeMouse(0.08, 0.2), () -> true, 60),
            // The pets with their heads and skins, which only exist once a world is loaded; then the
            // Skills page with the item icons.
            profile("profile-pets-in-world", "Refraction", "PETS"),
            new Stop("profile-pets-heads", () -> {}, () -> true, 60),
            // The tooltip of a pet: its exact XP and how far past the max level it is.
            new Stop("profile-pets-tooltip", () -> placeMouse(0.45, 0.86), () -> true, 30),
            profile("profile-skills-in-world", "TimeDeo", "SKILLS"),
            // The inventories: each tab once its items are in, and an item's own tooltip.
            new Stop("profile-inv-inventory", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("INVENTORY");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 100),
            new Stop("profile-inv-backpacks", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("BACKPACKS");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 200),
            new Stop("profile-inv-wardrobe", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("WARDROBE");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 300),
            new Stop("profile-inv-ender-chest", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("ENDER_CHEST");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 300),
            new Stop("profile-inv-accessories", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("ACCESSORIES");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 300),
            new Stop("profile-inv-bags", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("BAGS");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 300),
            new Stop("profile-inv-tooltip", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("INVENTORY");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpen("Alpakaa", "INVENTORY"));
                placeMouse(0.405, 0.667);
            }, () -> true, 60),
            // The Farming and Mining pages of the Skills page, the pets and accessories still missing.
            new Stop("profile-page-farming", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenSkill("Alpakaa", "farming", false)), () -> true, 60),
            new Stop("profile-page-farming-crops", () -> ((net.alpaka.addons.features.profile.ProfileDashboardScreen) screen()).devScroll(330),
                    () -> true, 10),
            new Stop("profile-page-farming-crop-tip", () -> placeMouse(0.45, 0.5), () -> true, 15),
            new Stop("profile-page-farming-lower", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenSkill("Alpakaa", "farming", true)), () -> true, 30),
            new Stop("profile-page-mining", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenSkill("Alpakaa", "mining", false)), () -> true, 30),
            new Stop("profile-page-mining-middle", () -> ((net.alpaka.addons.features.profile.ProfileDashboardScreen) screen()).devScroll(330),
                    () -> true, 10),
            new Stop("profile-page-mining-lower", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenSkill("Alpakaa", "mining", true)), () -> true, 30),
            // The Museum with its items, which need a world for their icons, and one category.
            profile("profile-museum", "Alpakaa", "MUSEUM"),
            new Stop("profile-museum-combat", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenDetail("Alpakaa", "MUSEUM", "combat")), () -> true, 120),
            new Stop("profile-museum-tip", () -> placeMouse(0.36, 0.3), () -> true, 15),
            new Stop("profile-page-pets-missing", () -> Minecraft.getInstance().gui.setScreen(
                    net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenScrolled("Alpakaa", "PETS")), () -> true, 120),
            new Stop("profile-page-acc-missing", () -> {
                net.alpaka.addons.features.profile.ProfileDashboardScreen.devInventoryTab("ACCESSORIES");
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.profile.ProfileDashboardScreen.devOpenScrolled("Alpakaa", "INVENTORY"));
                placeMouse(0.02, 0.02);
            }, () -> true, 200),
            new Stop("profile-page-acc-tooltip", () -> placeMouse(0.40, 0.55), () -> true, 20),
            // The search sign as Hypixel writes it: two lines for the answer, the question last.
            screen("market-input-search", () -> net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.AUCTION_HOUSE, "withered dark claymore")),
            // The same search sign opened the way the game opens Hypixel's, through the player's
            // sign opening: the input bar has to take over there, not vanilla's sign.
            new Stop("market-input-hypixel", () -> net.alpaka.addons.features.market.MarketPreview.openLikeHypixel(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"}), () -> true, 30),
            // Suggestions while a search is typed: names from SkyCofl's list, which loads from the network.
            new Stop("market-input-suggest", () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.AUCTION_HOUSE, "aspect")), () -> true, 80),
            // Items Hypixel's list leaves out, whose looks come from the NEU repository: a skin, pets, runes.
            new Stop("market-input-suggest-neu", () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.AUCTION_HOUSE, "ember")), () -> true, 80),
            new Stop("market-input-suggest-shard", () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.BAZAAR, "shard")), () -> true, 80),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.AUCTION_HOUSE, "aotd")), () -> true, 10),
            new Stop("market-input-suggest-initials", () -> screen().keyPressed(
                    new net.minecraft.client.input.KeyEvent(InputConstants.KEY_DOWN, 0, 0, false)), () -> true, 5),
            new Stop("market-input-suggest-bazaar", () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.BAZAAR, "ench hay")), () -> true, 20),
            // Many matches, and no plain Minecraft swords among them: the list scrolls.
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"},
                    net.alpaka.addons.features.market.MarketKind.AUCTION_HOUSE, "sword")), () -> true, 20),
            new Stop("market-input-suggest-scroll", () -> screen().mouseScrolled(0, 0, 0, -3), () -> true, 15),
            screen("market-input-price", () -> net.alpaka.addons.features.market.MarketPreview.binPrice("4m")),
            screen("market-input-amount", () -> net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "^^^^^^^^^^^^^^^", "Enter amount", "to order"},
                    net.alpaka.addons.features.market.MarketKind.BAZAAR, null)),
            screen("market-input-rancher", () -> net.alpaka.addons.features.market.MarketPreview.input(
                    new String[] {"", "^^^^^^", "Set your", "speed cap!"}, null, null)),
            new Stop("market-input-rancher-keys", () -> {
                screen().keyPressed(new net.minecraft.client.input.KeyEvent(InputConstants.KEY_DOWN, 0, 0, false));
                screen().keyPressed(new net.minecraft.client.input.KeyEvent(InputConstants.KEY_DOWN, 0, 0, false));
            }, () -> true, 5),
            screen("market-config-price-history", () -> AlpakaConfigScreen.openOn("Markets", "Price History")),
            // The custom terminal window for each F7/M7 terminal, on chests filled locally.
            screen("terminal-gui-panes", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.PANES)),
            screen("terminal-gui-rubix", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.RUBIX)),
            screen("terminal-gui-numbers", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.NUMBERS)),
            screen("terminal-gui-starts-with", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.STARTS_WITH)),
            screen("terminal-gui-select-all", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.SELECT_ALL)),
            screen("terminal-gui-melody", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.MELODY)),
            // The same windows in the Glass and the Minecraft style; the tour's config is not saved.
            new Stop(null, () -> AlpakaConfig.instance.terminalGuiStyle = 1, () -> true, 1),
            screen("terminal-gui-glass-panes", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.PANES)),
            screen("terminal-gui-glass-rubix", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.RUBIX)),
            screen("terminal-gui-glass-numbers", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.NUMBERS)),
            screen("terminal-gui-glass-starts-with", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.STARTS_WITH)),
            screen("terminal-gui-glass-select-all", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.SELECT_ALL)),
            screen("terminal-gui-glass-melody", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.MELODY)),
            new Stop(null, () -> AlpakaConfig.instance.terminalGuiStyle = 2, () -> true, 1),
            screen("terminal-gui-minecraft-panes", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.PANES)),
            screen("terminal-gui-minecraft-rubix", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.RUBIX)),
            screen("terminal-gui-minecraft-numbers", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.NUMBERS)),
            screen("terminal-gui-minecraft-starts-with", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.STARTS_WITH)),
            screen("terminal-gui-minecraft-select-all", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.SELECT_ALL)),
            screen("terminal-gui-minecraft-melody", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.preview(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.MELODY)),
            new Stop(null, () -> AlpakaConfig.instance.terminalGuiStyle = 0, () -> true, 1),
            // Terminal practice ("/alpakaterminal"): a dealt terminal with the timer under it.
            new Stop("terminal-practice-rubix", () -> net.alpaka.addons.features.dungeon.terminal.TerminalPractice.open(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.RUBIX, 0), () -> true, 30),
            // The same terminals in the vanilla chest, with the Terminal Solvers overlay (the default
            // mode). Switched on for the tour only; not saved.
            new Stop(null, () -> AlpakaConfig.instance.terminalSolversEnabled = true, () -> true, 1),
            screen("terminal-overlay-panes", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.previewVanilla(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.PANES)),
            screen("terminal-overlay-rubix", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.previewVanilla(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.RUBIX)),
            screen("terminal-overlay-numbers", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.previewVanilla(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.NUMBERS)),
            screen("terminal-overlay-starts-with", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.previewVanilla(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.STARTS_WITH)),
            screen("terminal-overlay-select-all", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.previewVanilla(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.SELECT_ALL)),
            screen("terminal-overlay-melody", () -> net.alpaka.addons.features.dungeon.terminal.TerminalScreen.previewVanilla(
                    net.alpaka.addons.features.dungeon.terminal.TerminalKind.MELODY)),
            new Stop(null, () -> AlpakaConfig.instance.terminalSolversEnabled = false, () -> true, 1),
            // The Item Value popup over a chest of SkyBlock items, opened the way the key opens it, over
            // the item under the mouse. Its prices come from the network, so it waits for them.
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.itemvalue.ItemValuePreview.chest()),
                    () -> true, 5),
            new Stop(null, () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePreview.slotCenter(10)), () -> true, 3),
            new Stop("item-value", net.alpaka.addons.features.itemvalue.ItemValueFeature::devPress,
                    net.alpaka.addons.features.itemvalue.ItemValuePreview::settled, 60),
            // A group's line under the mouse: lit, and after a moment its tooltip.
            new Stop("item-value-hover", () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePopup.devRowPoint("Upgrades")),
                    () -> true, 15),
            new Stop("item-value-groups-open", () -> net.alpaka.addons.features.itemvalue.ItemValuePopup.devFold(false), () -> true, 10),
            new Stop(null, () -> net.alpaka.addons.features.itemvalue.ItemValuePopup.devFold(true), () -> true, 1),
            // A click on a group opens it; a click on one of its parts shows that part's price history.
            new Stop("item-value-enchantments", () -> net.alpaka.addons.features.itemvalue.ItemValuePopup.devClick(
                    net.alpaka.addons.features.itemvalue.ItemValuePopup.devRowPoint("Enchantments")), () -> true, 10),
            new Stop("item-value-graph-part", () -> net.alpaka.addons.features.itemvalue.ItemValuePopup.devClick(
                    net.alpaka.addons.features.itemvalue.ItemValuePopup.devRowPoint("Sharpness VII")), () -> true, 80),
            // The item's own price history.
            new Stop("item-value-graph", () -> net.alpaka.addons.features.itemvalue.ItemValuePopup.devGraph(), () -> true, 80),
            new Stop(null, net.alpaka.addons.features.itemvalue.ItemValuePopup::close, () -> true, 1),
            new Stop(null, () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePreview.slotCenter(12)), () -> true, 3),
            new Stop("item-value-pet", net.alpaka.addons.features.itemvalue.ItemValueFeature::devPress, () -> true, 20),
            new Stop(null, net.alpaka.addons.features.itemvalue.ItemValuePopup::close, () -> true, 1),
            new Stop(null, () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePreview.slotCenter(13)), () -> true, 3),
            new Stop("item-value-drill", net.alpaka.addons.features.itemvalue.ItemValueFeature::devPress, () -> true, 20),
            new Stop(null, net.alpaka.addons.features.itemvalue.ItemValuePopup::close, () -> true, 1),
            new Stop(null, () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePreview.slotCenter(14)), () -> true, 3),
            new Stop("item-value-stack", net.alpaka.addons.features.itemvalue.ItemValueFeature::devPress, () -> true, 20),
            new Stop(null, net.alpaka.addons.features.itemvalue.ItemValuePopup::close, () -> true, 1),
            new Stop(null, () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePreview.slotCenter(16)), () -> true, 3),
            new Stop("item-value-no-id", net.alpaka.addons.features.itemvalue.ItemValueFeature::devPress, () -> true, 20),
            new Stop(null, net.alpaka.addons.features.itemvalue.ItemValuePopup::close, () -> true, 1),
            // The Chest Value panel beside the same chest, shown the way its key shows it, left of the
            // chest; then a line under the mouse lighting up its slots, and a slot lighting up its line.
            new Stop(null, () -> placeMouse(0.5, 0.97), () -> true, 1),
            new Stop("chest-value", net.alpaka.addons.features.chestvalue.ChestValueFeature::devShow,
                    net.alpaka.addons.features.itemvalue.ItemValuePreview::settled, 40),
            new Stop("chest-value-line", () -> placeMouseAt(net.alpaka.addons.features.chestvalue.ChestValuePanel.devRowPoint(2)),
                    () -> true, 20),
            new Stop("chest-value-slot", () -> placeMouseAt(net.alpaka.addons.features.itemvalue.ItemValuePreview.slotCenter(14)),
                    () -> true, 5),
            new Stop("chest-value-breakdown", () -> net.alpaka.addons.features.chestvalue.ChestValuePanel.devClick(
                    net.alpaka.addons.features.chestvalue.ChestValuePanel.devRowPoint(0)), () -> true, 20),
            // The player's own inventory counted too, as the chip under the header switches it on. The
            // tour plays in creative, where the inventory itself opens as the creative one.
            new Stop(null, () -> {
                net.alpaka.addons.features.itemvalue.ItemValuePopup.close();
                net.alpaka.addons.features.itemvalue.ItemValuePreview.fillInventory();
                AlpakaConfig.instance.chestValueIncludeInventory = true;
                Minecraft.getInstance().gui.setScreen(net.alpaka.addons.features.itemvalue.ItemValuePreview.chest());
                placeMouse(0.5, 0.97);
            }, () -> true, 10),
            new Stop("chest-value-inventory", () -> {}, () -> true, 10),
            new Stop(null, () -> {
                AlpakaConfig.instance.chestValueIncludeInventory = false;
                net.alpaka.addons.features.chestvalue.ChestValueFeature.devHide();
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 5),
            screen("chest-value-config", () -> AlpakaConfigScreen.openOn("Markets", "Chest Value")),
            screen("item-value-config", () -> AlpakaConfigScreen.openOn("Markets", "Item Value")),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5),
            new Stop("hud-editor-world", () -> Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null)), () -> true, 20),
            // The pet beside the player model. No pet is out in the tour's world, so the editor shows
            // its sample one; the second picture is half a bob later, the head at another height.
            new Stop("player-model-pet", () -> {
                AlpakaConfig.instance.playerModelEnabled = true;
                AlpakaConfig.instance.playerModelShowPet = true;
                AlpakaConfig.instance.playerModelShowPetNameTag = true;
                AlpakaConfig.instance.playerModelShowEquipment = true;
                // Stand-ins for SkyBlock's pieces, which only exist on Hypixel; the belt slot empty.
                net.alpaka.addons.features.playermodel.CurrentEquipment.devWorn(java.util.List.of(
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.HEART_OF_THE_SEA),
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ELYTRA),
                        net.minecraft.world.item.ItemStack.EMPTY,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEATHER)));
                AlpakaConfig.instance.playerModelScale = 40;
                // Clear of the editor's header and of the other HUDs' previews.
                AlpakaConfig.instance.playerModelX = 330;
                AlpakaConfig.instance.playerModelY = 150;
                Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null));
            }, () -> true, 80),
            new Stop("player-model-pet-bob", () -> {}, () -> true, 26),
            screen("player-model-pet-config", () -> AlpakaConfigScreen.openOnOption(null, "player_model_show_equipment")),
            new Stop(null, () -> {
                AlpakaConfig.instance.playerModelEnabled = false;
                AlpakaConfig.instance.playerModelShowPet = false;
                AlpakaConfig.instance.playerModelShowPetNameTag = false;
                AlpakaConfig.instance.playerModelShowEquipment = false;
                net.alpaka.addons.features.playermodel.CurrentEquipment.devWorn(null);
                AlpakaConfig.instance.playerModelScale = net.alpaka.addons.features.playermodel.PlayerModelRenderer.DEFAULT_SCALE;
                AlpakaConfig.instance.playerModelX = net.alpaka.addons.features.playermodel.PlayerModelRenderer.DEFAULT_X;
                AlpakaConfig.instance.playerModelY = net.alpaka.addons.features.playermodel.PlayerModelRenderer.DEFAULT_Y;
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 5),
            // SkyBlock Inventory: vanilla with the recipe book open first, then with the equipment
            // column (the belt empty, the gloves not seen yet) and without the recipe book.
            new Stop(null, () -> setGameMode(net.minecraft.world.level.GameType.SURVIVAL), () -> true, 10),
            new Stop("skyblock-inventory-off", () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.player.getRecipeBook().setOpen(net.minecraft.world.inventory.RecipeBookType.CRAFTING, true);
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                placeMouse(0.5, 0.9);
            }, () -> true, 20),
            new Stop("skyblock-inventory", () -> {
                Minecraft mc = Minecraft.getInstance();
                net.alpaka.addons.features.skyblockinventory.SkyblockInventory.devOnSkyblock = true;
                net.alpaka.addons.features.playermodel.CurrentEquipment.devWorn(java.util.Arrays.asList(
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.HEART_OF_THE_SEA),
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ELYTRA),
                        net.minecraft.world.item.ItemStack.EMPTY,
                        null));
                net.minecraft.world.item.ItemStack pet = net.alpaka.addons.features.market.ItemIcons.head(
                        "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMmU5ZjliMWZj"
                                + "MDE0MTY2Y2I0NmEwOTNlNTM0OWIyYmY2ZWRkMjAxYjY4MGQ2MmU0OGRiZjNhZjliMDQ1OTExNiJ9fX0=");
                net.minecraft.network.chat.Component petName = net.alpaka.addons.features.playermodel.CurrentPet.sampleNameTag();
                pet.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, petName);
                net.alpaka.addons.features.playermodel.CurrentPet.devPet(new net.alpaka.addons.features.playermodel.CurrentPet.View(true, petName, pet));
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            }, () -> true, 20),
            new Stop("skyblock-inventory-hover-piece", () -> placeMouse(210.0 / 427, 71.0 / 240), () -> true, 10),
            new Stop("skyblock-inventory-hover-unknown", () -> placeMouse(210.0 / 427, 107.0 / 240), () -> true, 10),
            new Stop("skyblock-inventory-hover-pet", () -> placeMouse(231.0 / 427, 107.0 / 240), () -> true, 10),
            // The same pet once the Pets menu has shown it, at level 99, two hours ago.
            new Stop("skyblock-inventory-hover-pet-seen", () -> {
                net.minecraft.world.item.ItemStack seen = net.alpaka.addons.features.market.ItemIcons.head(
                        "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMmU5ZjliMWZj"
                                + "MDE0MTY2Y2I0NmEwOTNlNTM0OWIyYmY2ZWRkMjAxYjY4MGQ2MmU0OGRiZjNhZjliMDQ1OTExNiJ9fX0=");
                seen.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        net.minecraft.network.chat.Component.literal("§7[Lvl 99] §6Golden Dragon"));
                seen.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(java.util.stream.Stream.of(
                        "§8Combat Pet", "", "§7Strength: §c+74", "§7Bonus Attack Speed: §c+24%", "§7Magic Find: §a+9",
                        "", "§6Gold's Power", "§7Adds §c+180 ✦ Strength §7to all", "§7golden weapons.",
                        "", "§7Held Item: §5Dwarf Turtle Shelmet", "", "§7Progress to Level 100: §e42.5%",
                        "", "§cClick to despawn!").map(s -> (net.minecraft.network.chat.Component) net.minecraft.network.chat.Component.literal(s)).toList()));
                net.alpaka.addons.features.skyblockinventory.PetMenuItems.devSeen = new net.alpaka.addons.features.skyblockinventory.PetMenuItems.Seen(
                        seen, 99, System.currentTimeMillis() - 2 * 3_600_000L);
                net.minecraft.network.chat.Component petName = net.alpaka.addons.features.playermodel.CurrentPet.sampleNameTag();
                net.alpaka.addons.features.playermodel.CurrentPet.devPet(new net.alpaka.addons.features.playermodel.CurrentPet.View(
                        true, petName, seen, "Golden Dragon|4|false", 100));
                placeMouse(231.0 / 427, 108.0 / 240);
            }, () -> true, 10),
            // Every empty slot's outline: no equipment, no pet, and the equipment column switched off.
            new Stop("skyblock-inventory-empty", () -> {
                Minecraft mc = Minecraft.getInstance();
                net.alpaka.addons.features.skyblockinventory.PetMenuItems.devSeen = null;
                net.alpaka.addons.features.playermodel.CurrentEquipment.devWorn(java.util.Collections.nCopies(4, net.minecraft.world.item.ItemStack.EMPTY));
                net.alpaka.addons.features.playermodel.CurrentPet.devPet(new net.alpaka.addons.features.playermodel.CurrentPet.View(true, null, null));
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                placeMouse(0.5, 0.9);
            }, () -> true, 20),
            new Stop("skyblock-inventory-no-equipment", () -> {
                Minecraft mc = Minecraft.getInstance();
                AlpakaConfig.instance.skyblockInventoryShowEquipment = false;
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            }, () -> true, 20),
            screen("skyblock-inventory-config", () -> AlpakaConfigScreen.openOnOption(null, "skyblock_inventory_equipment")),
            new Stop(null, () -> {
                Minecraft mc = Minecraft.getInstance();
                net.alpaka.addons.features.skyblockinventory.SkyblockInventory.devOnSkyblock = false;
                net.alpaka.addons.features.playermodel.CurrentEquipment.devWorn(null);
                net.alpaka.addons.features.playermodel.CurrentPet.devPet(null);
                AlpakaConfig.instance.skyblockInventoryShowEquipment = true;
                mc.player.getRecipeBook().setOpen(net.minecraft.world.inventory.RecipeBookType.CRAFTING, false);
                mc.gui.setScreen(null);
                setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            }, () -> true, 5),
            // Inventory Particles: the snow crystals behind the inventory, twice to see them move.
            new Stop("particles-snow-1", () -> {
                AlpakaConfig.instance.inventorySnowEnabled = true;
                AlpakaConfig.instance.inventoryParticleType = net.alpaka.addons.features.snow.SnowOverlayRenderer.TYPE_SNOW;
                Minecraft mc = Minecraft.getInstance();
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                placeMouse(0.5, 0.9);
            }, () -> true, 40),
            new Stop("particles-snow-2", () -> {}, () -> true, 10),
            new Stop(null, () -> {
                AlpakaConfig.instance.inventorySnowEnabled = false;
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 5),
            // The inventory buttons: in the inventory, in a large chest, and in their editor.
            new Stop("inventory-buttons", () -> {
                AlpakaConfig.instance.inventoryButtonsEnabled = true;
                AlpakaConfig.instance.inventoryButtonsSkyblockOnly = false;
                Minecraft mc = Minecraft.getInstance();
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                placeMouse(0.5, 0.5);
            }, () -> true, 20),
            new Stop("inventory-buttons-chest", () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.ContainerScreen(
                        net.minecraft.world.inventory.ChestMenu.sixRows(0, mc.player.getInventory()),
                        mc.player.getInventory(), net.minecraft.network.chat.Component.literal("Large Chest")));
            }, () -> true, 20),
            screen("inventory-buttons-editor", () -> new InventoryButtonsEditorScreen(null)),
            screen("inventory-buttons-editor-edit", () -> new InventoryButtonsEditorScreen(null, 2)),
            screen("inventory-buttons-config", () -> AlpakaConfigScreen.openOn("Social", "Inventory Buttons")),
            new Stop(null, () -> {
                AlpakaConfig.instance.inventoryButtonsEnabled = false;
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 5),
            // Every HUD on its blurred panel and in the menu font, a notice in the corner.
            new Stop("hud-style", DevScreenshotTour::hudStyle, () -> true, 20),
            // The HUD editor with the world age HUD dragged away: Reset All asks, Cancel leaves it
            // where it is, and confirming puts every HUD back.
            new Stop("confirm-hud-editor-moved", () -> {
                for (net.alpaka.addons.client.hud.HudElement element : net.alpaka.addons.client.hud.HudRegistry.ELEMENTS) {
                    if (element.getId().contains("world")) {
                        element.setAnchorX(160);
                        element.setAnchorY(140);
                    }
                }
                Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null));
            }, () -> true, 30),
            new Stop("confirm-dialog-hud-reset", () -> click(((HudEditorScreen) screen()).devResetAllPoint()), () -> true, 30),
            new Stop("confirm-hud-editor-after-cancel", () -> click(((AlpakaConfirmScreen) screen()).devCancelPoint()),
                    () -> true, 30),
            new Stop("confirm-dialog-hud-reset-again", () -> click(((HudEditorScreen) screen()).devResetAllPoint()),
                    () -> true, 10),
            new Stop("confirm-hud-editor-after-reset", () -> click(((AlpakaConfirmScreen) screen()).devConfirmPoint()),
                    () -> true, 30),
            // A HUD under the mouse in the editor: its name on a pill, its outline lit.
            new Stop("hud-editor-hover", () -> placeMouse(0.13, 0.45), () -> true, 10),
            new Stop(null, () -> placeMouse(0.5, 0.5), () -> true, 1),
            // The quick command wheel in the world, a segment under the mouse.
            new Stop("command-wheel", () -> {
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.wheel.CommandWheelScreen());
                placeMouse(0.56, 0.36);
            }, () -> true, 20),
            new Stop("command-wheel-opening", () -> {
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.wheel.CommandWheelScreen());
                placeMouse(0.5, 0.5);
            }, () -> true, 2),
            // The wheel on a full page of long names: they must not run into each other, and the
            // page arrows sit at the edges.
            new Stop("command-wheel-long", () -> {
                AlpakaConfig.instance.commandWheelPages = new java.util.ArrayList<>(List.of(
                        new java.util.ArrayList<>(List.of("/warp dungeon_hub", "/party transfer someone",
                                "/visit portalhub", "/warp crimson_isle", "/wardrobe", "/pets",
                                "/call kat", "/warp garden", "/storage", "/viewrecipe hyperion",
                                "/equipment", "/hotm")),
                        new java.util.ArrayList<>(List.of("/hub", "/island"))));
                Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.wheel.CommandWheelScreen());
                placeMouse(0.56, 0.3);
            }, () -> true, 30),
            new Stop("command-wheel-arrow", () -> placeMouse(0.97, 0.5), () -> true, 20),
            new Stop(null, () -> AlpakaConfig.instance.commandWheelPages = null, () -> true, 1),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5),
            // Two ticks after a burst: the lines are mid-slide inside the chat's box.
            new Stop("chat-slide", DevScreenshotTour::chatBurst, () -> true, 2),
            new Stop("chat-rest", () -> {}, () -> true, 40),
            // Two ticks after opening: the chat is still unrolling and the input bar rising.
            new Stop("chat-opening", () -> Minecraft.getInstance().gui.setScreen(new ChatScreen("", false)), () -> true, 2),
            new Stop("chat-open", () -> Minecraft.getInstance().gui.setScreen(new ChatScreen("", false)), () -> true, 10),
            // Better Chat's scrollbar: a chat longer than the box, at the bottom and then dragged up.
            new Stop("chat-scrollbar", () -> {
                Minecraft mc = Minecraft.getInstance();
                for (int i = 1; i <= 30; i++) {
                    mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§7Scroll line " + i + " §8- enough lines to scroll"));
                }
                mc.gui.setScreen(new ChatScreen("", false));
            }, () -> true, 40),
            new Stop("chat-scrollbar-dragged", () -> {
                if (Minecraft.getInstance().gui.hud.getChat() instanceof net.alpaka.addons.features.chat.AlpakaChatScroll chat) {
                    chat.alpaka$scrollTo(12.5);
                }
            }, () -> true, 10),
            // Movable Chat: the open chat moved up and right, then its handle in the HUD editor.
            new Stop("chat-moved", () -> {
                AlpakaConfig.instance.chatMovable = true;
                AlpakaConfig.instance.chatOffsetX = 120;
                AlpakaConfig.instance.chatOffsetY = -40;
                Minecraft.getInstance().gui.setScreen(new ChatScreen("", false));
            }, () -> true, 10),
            new Stop("chat-moved-hud-editor", () -> Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null)), () -> true, 20),
            new Stop("chat-moved-reset", () -> {
                AlpakaConfig.instance.chatMovable = false;
                AlpakaConfig.instance.chatOffsetX = 0;
                AlpakaConfig.instance.chatOffsetY = 0;
                Minecraft.getInstance().gui.hud.getChat().resetChatScroll();
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 5),
            new Stop("chat-share", () -> net.alpaka.addons.features.slayer.SlayerDropTracker.devShareSample(), () -> true, 10),
            new Stop("font-chat-scoreboard", DevScreenshotTour::fontInChatAndScoreboard, () -> true, 20),
            new Stop("third-person", DevScreenshotTour::thirdPerson, () -> true, 40),
            // Survival with armour and an action bar: what the attached inventory HUD has to clear.
            new Stop(null, DevScreenshotTour::survival,
                    () -> Minecraft.getInstance().gameMode != null && Minecraft.getInstance().gameMode.canHurtPlayer(), 20),
            new Stop("survival-hud", DevScreenshotTour::actionBar, () -> true, 10),
            // The wide health bar: centred, with absorption gold over the first hearts, then on its own row.
            // Top-centre notices: below the notch area with no boss bar, below the bars with two.
            new Stop("notice-top-center", () -> topCenterNotice(0), () -> true, 20),
            new Stop("notice-top-center-bossbars", () -> topCenterNotice(2), () -> true, 20),
            new Stop("health-bar-centered", () -> healthBar(true, 1), () -> true, 20),
            new Stop("health-bar-own-row", () -> healthBar(false, 0), () -> true, 20),
            new Stop("health-bar-centered-own-row", () -> healthBar(true, 0), () -> true, 20),
            new Stop("health-bar-hidden", () -> healthBar(true, 2), () -> true, 20),
            // Chat lines reaching down over the action bar: the bar has to stay readable on the panel.
            new Stop("actionbar-over-chat", () -> { chatBurst(); actionBar(); }, () -> true, 40),
            // With the chat open the bar stays readable behind the wider panel too.
            new Stop("actionbar-chat-open", () -> {
                actionBar();
                Minecraft.getInstance().gui.setScreen(new ChatScreen("", false));
            }, () -> true, 10),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5),
            // A sidebar like Hypixel's over its blurred panel, and a sword with Enchant Glow; twice, to
            // see the runes drift and the glow breathe.
            new Stop(null, DevScreenshotTour::scoreboardAndGlow, () -> true, 20),
            new Stop("scoreboard-enchant-glow", () -> {}, () -> true, 5),
            new Stop("scoreboard-enchant-glow-later", () -> {}, () -> true, 15),
            // The DPS meter during a Blaze boss, its summary once the fight ended, and its settings.
            new Stop(null, DevScreenshotTour::dpsMeterSetup, () -> net.alpaka.addons.utils.SkyblockUtils.isOnSkyblock(), 20),
            new Stop(null, DevScreenshotTour::dpsMeterFight, () -> true, 2),
            new Stop("dps-meter", () -> {}, () -> true, 10),
            new Stop("dps-meter-summary", () -> net.alpaka.addons.features.dps.DpsMeter.devFinish(System.currentTimeMillis()),
                    () -> true, 10),
            screen("dps-meter-config", () -> {
                Minecraft.getInstance().gui.toastManager().clear();
                return AlpakaConfigScreen.openOnOption(null, "dps_meter");
            }),
            new Stop(null, () -> {
                AlpakaConfig.instance.dpsMeterEnabled = false;
                Minecraft.getInstance().gui.setScreen(null);
            }, () -> true, 5),
            // A Water Board room as far as the solver reads it, turned (its clay in the north-east
            // corner) and in an F7 run by the sidebar: from the water lever with the board in a start
            // state, then with a fourth door closed, which has no solution, then from the board
            // looking back. Then back where the player stood, out of the run. Three doors close only
            // once the player is in the room, after the solver read them all open, as real runs had it.
            new Stop(null, () -> waterBoardRoom(true), () -> net.alpaka.addons.utils.DungeonState.inDungeon(), 60),
            new Stop("dungeon-water-board", () -> {
                for (int door = 0; door < 5; door += 2) waterBoardDoor(door, true);
            }, () -> true, 30),
            new Stop("dungeon-water-board-four-doors", () -> waterBoardDoor(1, true), () -> true, 30),
            new Stop("dungeon-water-board-back", () -> {
                waterBoardDoor(1, false);
                waterBoardStand(15.5, 22.5, net.minecraft.core.Direction.NORTH);
            }, () -> true, 40),
            new Stop(null, () -> waterBoardRoom(false), () -> true, 20),
            // Teammate Class Glow on the player in third person, glowing the way Hypixel makes dungeon
            // teammates glow: first in the team color (white without a team), then as a Healer.
            new Stop(null, () -> teammateGlow(true), () -> net.alpaka.addons.utils.DungeonState.inDungeon(), 40),
            new Stop("dungeon-teammate-glow-rank", () -> {}, () -> true, 5),
            new Stop("dungeon-teammate-glow-class", () -> {
                AlpakaConfig.instance.teammateClassGlowEnabled = true;
                net.alpaka.addons.features.teammateglow.TeammateClassGlow.remember(List.of(new net.alpaka.addons.features.dungeonmap.PartyMember(
                        Minecraft.getInstance().player.getGameProfile().name(), "Healer")));
            }, () -> true, 10),
            new Stop(null, () -> teammateGlow(false), () -> true, 20),
            screen("viewmodel-setup", () -> AlpakaConfigScreen.openOn("Viewmodel", "Viewmodel Modifiers").inSetupMode()),
            screen("viewmodel-setup-swing", () -> AlpakaConfigScreen.openOn("Viewmodel", "Swing").inSetupMode()),
            new Stop("viewmodel-setup-swinging", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 1),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5),
            // Enchant Glow on enchanted items only: a plain sword without it, an enchanted one with it.
            new Stop("enchant-glow-plain", () -> glowSword(false, 1), () -> true, 30),
            new Stop("enchant-glow-enchanted", () -> glowSword(true, 1), () -> true, 30),
            // A wide rainbow outline with a wide glow and runes.
            new Stop("enchant-glow-rainbow", () -> {
                AlpakaConfig.instance.itemGlowOutlineChroma.enabled = true;
                AlpakaConfig.instance.itemGlowOutlineThickness = 0.75f;
                AlpakaConfig.instance.itemGlowSize = 40.0f;
                AlpakaConfig.instance.itemGlowRunesEnabled = true;
            }, () -> true, 10),
            // Outline only, and a block in hand.
            new Stop("enchant-glow-outline-only", () -> {
                AlpakaConfig.instance.itemGlowOutlineChroma.enabled = false;
                AlpakaConfig.instance.itemGlowSize = 0.0f;
                AlpakaConfig.instance.itemGlowOutlineThickness = 0.3f;
                AlpakaConfig.instance.itemGlowRunesEnabled = false;
            }, () -> true, 5),
            new Stop("enchant-glow-block", () -> {
                glowSword(false, 0);
                AlpakaConfig.instance.itemGlowSize = 24.0f;
                holdItem(net.minecraft.world.item.Items.GOLD_BLOCK);
            }, () -> true, 30),
            // Shapes with steps, gaps and deep sides at night, where a glow is meant to be seen.
            new Stop("enchant-glow-night-hoe", () -> {
                glowSword(false, 0);
                tourTime("13000");
                AlpakaConfig.instance.itemLightingDisabled = true;
                holdItem(net.minecraft.world.item.Items.NETHERITE_HOE);
            }, () -> true, 30),
            new Stop("enchant-glow-night-axe", () -> holdItem(net.minecraft.world.item.Items.NETHERITE_AXE), () -> true, 40),
            new Stop("enchant-glow-night-pickaxe", () -> holdItem(net.minecraft.world.item.Items.DIAMOND_PICKAXE), () -> true, 40),
            new Stop("enchant-glow-night-sword", () -> holdItem(net.minecraft.world.item.Items.DIAMOND_SWORD), () -> true, 40),
            new Stop("enchant-glow-night-trident", () -> holdItem(net.minecraft.world.item.Items.TRIDENT), () -> true, 40),
            new Stop("enchant-glow-night-head", () -> holdItem(net.minecraft.world.item.Items.CREEPER_HEAD), () -> true, 40),
            new Stop("enchant-glow-night-shield", () -> holdItem(net.minecraft.world.item.Items.SHIELD), () -> true, 40),
            // The outline's corners at other widths, on the shapes with the narrowest gaps.
            new Stop("enchant-glow-corners-thin", () -> {
                AlpakaConfig.instance.itemGlowShimmerEnabled = false;
                AlpakaConfig.instance.itemGlowOutlineThickness = 0.2f;
                holdItem(net.minecraft.world.item.Items.DIAMOND_SWORD);
            }, () -> true, 40),
            new Stop("enchant-glow-corners-default", () -> AlpakaConfig.instance.itemGlowOutlineThickness = 0.3f, () -> true, 20),
            new Stop("enchant-glow-corners-wide", () -> AlpakaConfig.instance.itemGlowOutlineThickness = 0.45f, () -> true, 20),
            new Stop("enchant-glow-corners-half", () -> AlpakaConfig.instance.itemGlowOutlineThickness = 0.5f, () -> true, 20),
            new Stop("enchant-glow-corners-bow", () -> holdItem(net.minecraft.world.item.Items.BOW), () -> true, 40),
            new Stop("enchant-glow-corners-bow-default", () -> AlpakaConfig.instance.itemGlowOutlineThickness = 0.3f, () -> true, 20),
            new Stop("enchant-glow-corners-axe", () -> holdItem(net.minecraft.world.item.Items.NETHERITE_AXE), () -> true, 40),
            new Stop("enchant-glow-corners-hoe", () -> holdItem(net.minecraft.world.item.Items.NETHERITE_HOE), () -> true, 40),
            new Stop(null, () -> AlpakaConfig.instance.itemGlowShimmerEnabled = true, () -> true, 1),
            // The shimmer frozen on its way over a sword, then on other shapes, and the rarity colors, another
            // on each hand.
            new Stop("enchant-glow-shimmer-1", () -> {
                glowSword(false, 0);
                tourTime("noon");
                AlpakaConfig.instance.itemLightingDisabled = true;
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(0.4);
            }, () -> true, 40),
            new Stop("enchant-glow-shimmer-2", () -> {
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(0.75);
            }, () -> true, 3),
            new Stop("enchant-glow-shimmer-3", () -> {
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(1.05);
            }, () -> true, 3),
            new Stop("enchant-glow-shimmer-4", () -> {
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(1.5);
            }, () -> true, 3),
            new Stop("enchant-glow-shimmer-pickaxe", () -> {
                holdItem(net.minecraft.world.item.Items.DIAMOND_PICKAXE);
            }, () -> true, 40),
            new Stop("enchant-glow-shimmer-trident", () -> {
                holdItem(net.minecraft.world.item.Items.TRIDENT);
            }, () -> true, 40),
            new Stop("enchant-glow-shimmer-block", () -> {
                holdItem(net.minecraft.world.item.Items.GOLD_BLOCK);
            }, () -> true, 40),
            new Stop("enchant-glow-shimmer-head", () -> {
                holdItem(net.minecraft.world.item.Items.CREEPER_HEAD);
            }, () -> true, 40),
            new Stop("enchant-glow-shimmer-shield", () -> {
                holdItem(net.minecraft.world.item.Items.SHIELD);
            }, () -> true, 40),
            // Running: the first sweep after taking an item in hand.
            new Stop("enchant-glow-shimmer-running-1", () -> {
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(-1.0);
                holdItem(net.minecraft.world.item.Items.NETHERITE_AXE);
            }, () -> true, 19),
            new Stop("enchant-glow-shimmer-running-2", () -> {}, () -> true, 3),
            new Stop("enchant-glow-shimmer-running-3", () -> {}, () -> true, 3),
            screen("enchant-glow-menu", () -> AlpakaConfigScreen.openOn("Viewmodel", "Enchant Glow")),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5),
            new Stop("enchant-glow-rarity-off", () -> {
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(0.65);
                AlpakaConfig.instance.itemGlowRarityColor = false;
                AlpakaConfig.instance.itemGlowRunesEnabled = true;
                holdRarity("LEGENDARY DUNGEON SWORD", "a MYTHIC BOW a");
            }, () -> true, 40),
            new Stop("enchant-glow-rarity-on", () -> {
                AlpakaConfig.instance.itemGlowRarityColor = true;
                tourTime("13000");
            }, () -> true, 20),
            new Stop("enchant-glow-rarity-divine", () -> {
                holdRarity("DIVINE SWORD", null);
            }, () -> true, 40),
            new Stop("enchant-glow-rarity-none", () -> {
                holdRarity(null, null);
            }, () -> true, 40),
            new Stop(null, () -> {
                net.alpaka.addons.features.viewmodel.HandItemGlowFeature.devShimmer(-1.0);
                AlpakaConfig.instance.itemGlowRunesEnabled = false;
            }, () -> true, 25),
            // Mid-swing with Disable Item Lighting.
            new Stop(null, () -> {
                tourTime("noon");
                glowSword(true, 0);
                AlpakaConfig.instance.itemLightingDisabled = true;
            }, () -> true, 30),
            // The swing animation only, as the config's swing preview plays it: the one-argument
            // swing also tells the server, which only Outbound may.
            new Stop("enchant-glow-unlit-swing", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 3),
            new Stop(null, () -> {
                AlpakaConfig.instance.itemLightingDisabled = false;
                AlpakaConfig defaults = new AlpakaConfig();
                AlpakaConfig.instance.itemGlowSize = defaults.itemGlowSize;
                AlpakaConfig.instance.itemGlowOutlineThickness = defaults.itemGlowOutlineThickness;
            }, () -> true, 1),
            // Swing Trail on a swing slowed to a second: early in the strike, and on the way back,
            // when the sweep is left hanging. Then at half speed, with the sword turned and
            // shrunk, and on a pickaxe - the sweep has to hang on the tip every time.
            new Stop(null, () -> swingTrail(net.minecraft.world.item.Items.DIAMOND_SWORD, 0.25f, 0.0f, 1.0f), () -> true, 20),
            new Stop("swing-trail-strike", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 3),
            new Stop("swing-trail-back", () -> {}, () -> true, 5),
            // Each swing is left to play out before the next setup: changed mid-swing, the item jumps.
            new Stop(null, () -> {}, () -> true, 15),
            new Stop(null, () -> swingTrail(net.minecraft.world.item.Items.DIAMOND_SWORD, 0.5f, 0.0f, 1.0f), () -> true, 20),
            new Stop("swing-trail-full", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 3),
            new Stop(null, () -> {}, () -> true, 10),
            new Stop(null, () -> swingTrail(net.minecraft.world.item.Items.DIAMOND_SWORD, 0.25f, -40.0f, 0.6f), () -> true, 30),
            new Stop("swing-trail-turned", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 3),
            new Stop(null, () -> {}, () -> true, 20),
            new Stop(null, () -> swingTrail(net.minecraft.world.item.Items.DIAMOND_PICKAXE, 0.25f, 0.0f, 1.0f), () -> true, 30),
            new Stop("swing-trail-pickaxe", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 3),
            new Stop(null, () -> {}, () -> true, 20),
            // Turning fast while striking: the hand lags behind the view, which must move the
            // sweep along with the item and not draw it out across the screen.
            new Stop(null, () -> swingTrail(net.minecraft.world.item.Items.DIAMOND_SWORD, 0.25f, 0.0f, 1.0f), () -> true, 30),
            new Stop("swing-trail-turning", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> tourTurn(60.0f), 5),
            new Stop(null, DevScreenshotTour::tourTurnBack, () -> true, 20),
            // At night, where a white sweep stands out.
            new Stop(null, () -> {
                swingTrail(net.minecraft.world.item.Items.DIAMOND_SWORD, 0.25f, 0.0f, 1.0f);
                tourTime("midnight");
            }, () -> true, 30),
            new Stop("swing-trail-night", net.alpaka.addons.features.viewmodel.SwingPreview::swing, () -> true, 3),
            new Stop("swing-trail-night-back", () -> {}, () -> true, 6),
            new Stop("swing-trail-night-fading", () -> {}, () -> true, 5),
            new Stop(null, () -> tourTime("noon"), () -> true, 20),
            new Stop(null, () -> {
                AlpakaConfig.instance.itemSwingSpeed = 1.0f;
                AlpakaConfig.instance.itemSwingTrailDuration = 250.0f;
                AlpakaConfig.instance.itemRotationZ = 0.0f;
                AlpakaConfig.instance.itemScale = 1.0f;
            }, () -> true, 25),
            screen("swing-trail-menu", () -> AlpakaConfigScreen.openOn("Viewmodel", "Swing Trail")),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                AlpakaConfig.instance.itemSwingTrailEnabled = false;
            }, () -> true, 5),
            // Inspect Animation: every variant of a few kinds at four points, frozen there.
            new Stop(null, () -> {
                AlpakaConfig.instance.itemInspectEnabled = true;
                AlpakaConfig.instance.itemGlowEnabled = false;
            }, () -> true, 1),
            new Stop(null, () -> holdItem(net.minecraft.world.item.Items.DIAMOND_SWORD), () -> true, 10),
            new Stop("inspect-sword0-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.2f), () -> true, 2),
            new Stop("inspect-sword0-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.4f), () -> true, 2),
            new Stop("inspect-sword0-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.6f), () -> true, 2),
            new Stop("inspect-sword0-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.8f), () -> true, 2),
            new Stop("inspect-sword1-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.2f), () -> true, 2),
            new Stop("inspect-sword1-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.4f), () -> true, 2),
            new Stop("inspect-sword1-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.6f), () -> true, 2),
            new Stop("inspect-sword1-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.8f), () -> true, 2),
            new Stop("inspect-sword2-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.2f), () -> true, 2),
            new Stop("inspect-sword2-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.4f), () -> true, 2),
            new Stop("inspect-sword2-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.6f), () -> true, 2),
            new Stop("inspect-sword2-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.8f), () -> true, 2),
            new Stop("inspect-sword3-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(3, 0.2f), () -> true, 2),
            new Stop("inspect-sword3-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(3, 0.4f), () -> true, 2),
            new Stop("inspect-sword3-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(3, 0.6f), () -> true, 2),
            new Stop("inspect-sword3-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(3, 0.8f), () -> true, 2),
            new Stop("inspect-sword4-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(4, 0.2f), () -> true, 2),
            new Stop("inspect-sword4-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(4, 0.4f), () -> true, 2),
            new Stop("inspect-sword4-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(4, 0.6f), () -> true, 2),
            new Stop("inspect-sword4-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(4, 0.8f), () -> true, 2),
            new Stop(null, () -> holdItem(net.minecraft.world.item.Items.BOW), () -> true, 10),
            new Stop("inspect-bow0-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.2f), () -> true, 2),
            new Stop("inspect-bow0-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.4f), () -> true, 2),
            new Stop("inspect-bow0-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.6f), () -> true, 2),
            new Stop("inspect-bow0-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.8f), () -> true, 2),
            new Stop("inspect-bow1-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.2f), () -> true, 2),
            new Stop("inspect-bow1-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.4f), () -> true, 2),
            new Stop("inspect-bow1-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.6f), () -> true, 2),
            new Stop("inspect-bow1-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.8f), () -> true, 2),
            new Stop(null, () -> holdItem(net.minecraft.world.item.Items.GRASS_BLOCK), () -> true, 10),
            new Stop("inspect-block0-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.2f), () -> true, 2),
            new Stop("inspect-block0-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.4f), () -> true, 2),
            new Stop("inspect-block0-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.6f), () -> true, 2),
            new Stop("inspect-block0-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.8f), () -> true, 2),
            new Stop("inspect-block1-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.2f), () -> true, 2),
            new Stop("inspect-block1-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.4f), () -> true, 2),
            new Stop("inspect-block1-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.6f), () -> true, 2),
            new Stop("inspect-block1-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.8f), () -> true, 2),
            new Stop("inspect-block2-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.2f), () -> true, 2),
            new Stop("inspect-block2-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.4f), () -> true, 2),
            new Stop("inspect-block2-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.6f), () -> true, 2),
            new Stop("inspect-block2-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.8f), () -> true, 2),
            new Stop(null, () -> holdItem(net.minecraft.world.item.Items.AIR), () -> true, 10),
            new Stop("inspect-hand0-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.2f), () -> true, 2),
            new Stop("inspect-hand0-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.4f), () -> true, 2),
            new Stop("inspect-hand0-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.6f), () -> true, 2),
            new Stop("inspect-hand0-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(0, 0.8f), () -> true, 2),
            new Stop("inspect-hand1-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.2f), () -> true, 2),
            new Stop("inspect-hand1-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.4f), () -> true, 2),
            new Stop("inspect-hand1-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.6f), () -> true, 2),
            new Stop("inspect-hand1-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(1, 0.8f), () -> true, 2),
            // The Propeller on a smaller sword: it has to turn about the sword's middle all the same.
            new Stop(null, () -> {
                holdItem(net.minecraft.world.item.Items.DIAMOND_SWORD);
                AlpakaConfig.instance.itemSizeFeatureEnabled = true;
                AlpakaConfig.instance.itemScale = 0.5f;
            }, () -> true, 10),
            new Stop("inspect-small-0", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.0f), () -> true, 2),
            new Stop("inspect-small-20", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.2f), () -> true, 2),
            new Stop("inspect-small-40", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.4f), () -> true, 2),
            new Stop("inspect-small-60", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.6f), () -> true, 2),
            new Stop("inspect-small-80", () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(2, 0.8f), () -> true, 2),
            new Stop(null, () -> {
                AlpakaConfig.instance.itemSizeFeatureEnabled = false;
                AlpakaConfig.instance.itemScale = 1.0f;
            }, () -> true, 1),
            new Stop(null, () -> {
                net.alpaka.addons.features.viewmodel.ItemInspectFeature.devShow(-1, -1.0f);
                AlpakaConfig.instance.itemInspectEnabled = false;
            }, () -> true, 1),
            // Sword Blocking: at rest, blocking, and a block-hit at three points of its swing.
            new Stop(null, () -> {
                AlpakaConfig.instance.swordBlockEnabled = true;
                holdItem(net.minecraft.world.item.Items.DIAMOND_SWORD);
            }, () -> true, 10),
            new Stop("sword-block-rest", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(false, -1.0f), () -> true, 2),
            new Stop("sword-block-in-25", () -> {
                net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(true, 0.0f);
                net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devTransition(0.25f);
            }, () -> true, 2),
            new Stop("sword-block-in-50", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devTransition(0.5f), () -> true, 2),
            new Stop("sword-block-in-75", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devTransition(0.75f), () -> true, 2),
            new Stop("sword-block-hold", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(true, 0.0f), () -> true, 2),
            new Stop("sword-block-hit-25", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(true, 0.25f), () -> true, 2),
            new Stop("sword-block-hit-50", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(true, 0.5f), () -> true, 2),
            new Stop("sword-block-hit-75", () -> net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(true, 0.75f), () -> true, 2),
            screen("sword-block-menu", () -> AlpakaConfigScreen.openOn("Viewmodel", "Sword Blocking")),
            new Stop(null, () -> {
                Minecraft.getInstance().gui.setScreen(null);
                net.alpaka.addons.features.viewmodel.SwordBlockAnimation.devShow(false, -1.0f);
                AlpakaConfig.instance.swordBlockEnabled = false;
            }, () -> true, 1),
            // The fire pit preview has to be on a tick before the clay arrives, as in a real fight.
            new Stop(null, DevScreenshotTour::firePitPreview, () -> true, 5),
            new Stop("fire-pits", DevScreenshotTour::placeFirePits, () -> true, 30),
            // Every aura effect in third person, each after a moment to get going.
            new Stop(null, DevScreenshotTour::auraPreview, () -> true, 5),
            new Stop("aura-spirit-orbs", () -> AlpakaConfig.instance.auraEffect = 0, () -> true, 20),
            new Stop("aura-matrix", () -> AlpakaConfig.instance.auraEffect = 1, () -> true, 20),
            new Stop("aura-arcane-sigil", () -> AlpakaConfig.instance.auraEffect = 2, () -> true, 20),
            new Stop("aura-inferno", () -> AlpakaConfig.instance.auraEffect = 3, () -> true, 20),
            new Stop("aura-galaxy", () -> AlpakaConfig.instance.auraEffect = 4, () -> true, 20),
            new Stop("aura-fireflies", () -> AlpakaConfig.instance.auraEffect = 5, () -> true, 20),
            new Stop("aura-storm", () -> AlpakaConfig.instance.auraEffect = 6, () -> true, 20),
            new Stop("aura-rainbow", () -> AlpakaConfig.instance.auraColorMode = 1, () -> true, 20),
            // At night, where a glow is meant to be seen.
            new Stop("aura-night-orbs", () -> {
                AlpakaConfig.instance.auraColorMode = 0;
                AlpakaConfig.instance.auraEffect = 0;
                net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
                if (server != null) server.execute(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack(), "time set midnight"));
            }, () -> true, 30),
            new Stop("aura-night-galaxy", () -> AlpakaConfig.instance.auraEffect = 4, () -> true, 20),
            new Stop("aura-night-inferno", () -> AlpakaConfig.instance.auraEffect = 3, () -> true, 20),
            new Stop("aura-night-storm", () -> AlpakaConfig.instance.auraEffect = 6, () -> true, 20),
            new Stop("aura-night-matrix", () -> AlpakaConfig.instance.auraEffect = 1, () -> true, 20),
            new Stop(null, () -> {
                AlpakaConfig.instance.auraEnabled = false;
                AlpakaConfig.instance.auraColorMode = 0;
                Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
            }, () -> true, 1),
            // The rare drop animation, still at night: coming in, with its sparks and at rest. All
            // of it is in the tour of its own, "rare-drop-animation".
            new Stop(null, () -> {
                Minecraft.getInstance().player.setXRot(-8.0f);
                net.alpaka.addons.features.cosmetics.RareDropAnimation.test();
            }, () -> true, 2),
            new Stop("rare-drop-in", () -> {}, () -> true, 1),
            new Stop("rare-drop-sparks", () -> {}, () -> true, 3),
            new Stop("rare-drop-rest", () -> {}, () -> true, 52),
            new Stop(null, () -> Minecraft.getInstance().gui.setScreen(null), () -> true, 5)
    );

    /** The Message Filter's sub menu with a filter of every kind. */
    private static MessageFilterScreen messageFilters() {
        java.util.List<net.alpaka.addons.features.chat.CustomMessageFilter> filters = new java.util.ArrayList<>(List.of(
                messageFilter("Party Finder >", "STARTS_WITH", true, "NOTIFICATION", "Party Finder", 2),
                messageFilter("Your Bonzo's Mask saved your life!", "CONTAINS", false, "TITLE", "Bonzo Popped!", 5),
                messageFilter("There are blocks in the way!", "EQUALS", true, "OFF", "", -1),
                messageFilter("^This ability is on cooldown for \\d+s\\.$", "REGEX", true, "OFF", "", -1),
                messageFilter("Your Spirit Mask saved your life!", "EQUALS", false, "TITLE", "", 1),
                messageFilter("You were killed by", "STARTS_WITH", false, "NOTIFICATION", "", -1),
                withoutMessage(messageFilter("Phoenix Pet saved you", "CONTAINS", true, "TITLE", "Phoenix Popped!", 5)),
                withoutMessage(messageFilter("Wither Key was picked up!", "CONTAINS", true, "NOTIFICATION", "Wither Key", 2)),
                messageFilter("[BOSS] The Watcher:", "STARTS_WITH", true, "TITLE", "", -1)));
        AlpakaConfig.instance.messageFilterEnabled = true;
        AlpakaConfig.instance.messageFilterCustom = filters;
        return new MessageFilterScreen(new TitleScreen());
    }

    private static net.alpaka.addons.features.chat.CustomMessageFilter messageFilter(String text, String mode, boolean hide,
                                                                                    String alert, String title, int sound) {
        var filter = new net.alpaka.addons.features.chat.CustomMessageFilter(text,
                net.alpaka.addons.features.chat.CustomMessageFilter.Mode.valueOf(mode));
        filter.hide = hide;
        filter.alert = net.alpaka.addons.features.chat.CustomMessageFilter.Alert.valueOf(alert);
        filter.title = title;
        filter.sound = sound;
        return filter;
    }

    private static net.alpaka.addons.features.chat.CustomMessageFilter withoutMessage(
            net.alpaka.addons.features.chat.CustomMessageFilter filter) {
        filter.showMessage = false;
        return filter;
    }

    /** Chat lines from the integrated server, so they take the same way as Hypixel's. */
    private static void serverSays(String... lines) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            for (String line : lines) server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
        });
    }

    private static net.minecraft.client.gui.screens.Screen screen() {
        return Minecraft.getInstance().gui.screen();
    }

    /** The mouse wheel turned at this share of the window's width and height, as the player would turn it. */
    private static void scroll(double x, double y, double amount) {
        net.minecraft.client.gui.screens.Screen screen = screen();
        if (screen != null) screen.mouseScrolled(screen.width * x, screen.height * y, 0, amount);
    }

    /** A key press on the open screen, with these modifier bits held. */
    private static void key(int key, int modifiers) {
        screen().keyPressed(new net.minecraft.client.input.KeyEvent(key, 0, modifiers, false));
    }

    /** Typing this text into the open screen, one character at a time. */
    private static void type(String text) {
        text.codePoints().forEach(c -> screen().charTyped(new net.minecraft.client.input.CharacterEvent(c)));
    }

    /**
     * OneConfig's own menu, on the mod's page (and a category of it): ALPAKA_SCREENSHOT_TOUR=oneconfig.
     * Only in a dev client that has OneConfig, which is not a dependency: its jar and the Compose
     * bundle it needs go into run/mods by hand, and without a display server AWT has to stay
     * headless (JAVA_TOOL_OPTIONS=-Djava.awt.headless=true). The screen's class is OneConfig's
     * internal one, hence by name.
     */
    private static net.minecraft.client.gui.screens.Screen oneConfigScreen(String... args) {
        try {
            Class<?> type = Class.forName("org.polyfrost.oneconfig.internal.ui.compose.impls.OneConfigUIScreen");
            Class<?>[] types = new Class<?>[args.length];
            java.util.Arrays.fill(types, String.class);
            return (net.minecraft.client.gui.screens.Screen) type.getConstructor(types).newInstance((Object[]) args);
        } catch (ReflectiveOperationException e) {
            AlpakaAddons.LOGGER.error("Screenshot tour: OneConfig's menu could not be opened", e);
            return null;
        }
    }

    /** A left click at this point of the open screen, as the player's mouse would deliver it. */
    private static void click(int[] point) {
        screen().mouseClicked(new net.minecraft.client.input.MouseButtonEvent(point[0], point[1],
                new net.minecraft.client.input.MouseButtonInfo(net.alpaka.addons.utils.MouseButtons.LEFT, 0)), false);
    }

    /**
     * The cursor put at a point of the GUI, as the window reports it to screens while drawing; a
     * drag draws where the mouse is, not where the events said it was.
     */
    private static void moveCursor(double x, double y) {
        Minecraft mc = Minecraft.getInstance();
        com.mojang.blaze3d.platform.Window window = mc.getWindow();
        try {
            java.lang.reflect.Field xpos = net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
            java.lang.reflect.Field ypos = net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
            xpos.setAccessible(true);
            ypos.setAccessible(true);
            xpos.setDouble(mc.mouseHandler, x * window.getScreenWidth() / window.getGuiScaledWidth());
            ypos.setDouble(mc.mouseHandler, y * window.getScreenHeight() / window.getGuiScaledHeight());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static net.minecraft.client.input.MouseButtonEvent leftAt(double x, double y) {
        return new net.minecraft.client.input.MouseButtonEvent(x, y,
                new net.minecraft.client.input.MouseButtonInfo(net.alpaka.addons.utils.MouseButtons.LEFT, 0));
    }

    /** The left button pressed at a point and held, with the cursor there. */
    private static void press(int[] point) {
        moveCursor(point[0], point[1]);
        click(point);
    }

    /** Where the held left button was moved last; the drop lets go there. */
    private static final double[] lastDrag = new double[2];

    /** The held left button moved to a point. */
    private static void dragTo(double x, double y) {
        lastDrag[0] = x;
        lastDrag[1] = y;
        moveCursor(x, y);
        screen().mouseDragged(leftAt(x, y), 0, 0);
    }

    /** The held left button let go where it was moved last. */
    private static void releaseWhereDragged() {
        release(lastDrag[0], lastDrag[1]);
    }

    /** The held left button let go at a point. */
    private static void release(double x, double y) {
        moveCursor(x, y);
        screen().mouseReleased(leftAt(x, y));
    }

    /** What clicking the config row of the action with this id does, on the config screen that is open. */
    private static void trigger(String id) {
        for (net.alpaka.addons.client.gui.ConfigCategory category : net.alpaka.addons.client.gui.ConfigCategory.values()) {
            for (net.alpaka.addons.client.gui.ConfigOption option : net.alpaka.addons.client.gui.AlpakaConfigRegistry.getOptions(category, "")) {
                if (id.equals(option.getId())) {
                    option.triggerAction(screen());
                    return;
                }
            }
        }
        AlpakaAddons.LOGGER.warn("Screenshot tour: no option {}", id);
    }

    private static int ticks = 0;
    private static int stop = -1;
    private static boolean done = false;

    /** The Max Level Color picker on a copy of its chroma, so nothing the tour shows is saved. */
    private static ColorPickerScreen chromaPicker(boolean on) {
        net.alpaka.addons.config.Chroma chroma = new net.alpaka.addons.config.Chroma();
        chroma.enabled = on;
        return new ColorPickerScreen(null, "Max Level Color", 0xFFFFAA00, 0xFFFFAA00, color -> {},
                new ColorPickerScreen.ChromaSpec(chroma, new net.alpaka.addons.config.Chroma(), true));
    }

    /** A focused map tour uses the normal HUD editor and only changes this dev client's config. */
    /** The recap of one of the made-up sessions, scrolled down by {@code scroll} pixels. */
    private static net.minecraft.client.gui.screens.Screen sessionRecap(int index, int scroll) {
        java.util.List<net.alpaka.addons.features.sessionrecap.SessionRecord> history =
                net.alpaka.addons.features.sessionrecap.RecapSamples.history(System.currentTimeMillis());
        return new net.alpaka.addons.features.sessionrecap.SessionRecapScreen(null, history.get(index), history).devScroll(scroll);
    }

    private static HudEditorScreen dungeonMapPreview(boolean both, boolean transparent) {
        AlpakaConfig.instance.dungeonMapEnabled = true;
        AlpakaConfig.instance.dungeonMapShowBoss = true;
        AlpakaConfig.instance.dungeonMapBossMode = both ? 2 : 0;
        AlpakaConfig.instance.dungeonMapBackground = !transparent;
        AlpakaConfig.instance.dungeonMapFrame = !transparent;
        AlpakaConfig.instance.dungeonMapScale = 0.8f;
        AlpakaConfig.instance.dungeonMapX = 220;
        AlpakaConfig.instance.dungeonMapY = 50;
        AlpakaConfig.instance.dungeonMapPlayerHeads = true;
        AlpakaConfig.instance.dungeonMapRotateHeads = true;
        AlpakaConfig.instance.dungeonMapNames = false;
        AlpakaConfig.instance.dungeonMapMarkerScale = 1.0f;
        AlpakaConfig.instance.dungeonMapRoomNames = false;
        AlpakaConfig.instance.dungeonMapRoomSecrets = false;
        AlpakaConfig.instance.dungeonMapCurrentRoom = true;
        AlpakaConfig.instance.dungeonMapSmoothFont = true;
        AlpakaConfig.instance.dungeonMapCustomColors = true;
        return new HudEditorScreen(null);
    }

    /** The Storage menu with three pages whose content is known, for the freeze key. */
    private static net.minecraft.client.gui.screens.Screen storageMenu() {
        var player = Minecraft.getInstance().player;
        var chest = new net.minecraft.world.SimpleContainer(54);
        chest.setItem(9, storageIcon(net.minecraft.world.item.Items.ENDER_CHEST, "§aEnder Chest Page 1"));
        chest.setItem(27, storageIcon(net.minecraft.world.item.Items.CHEST, "§6Backpack Slot 1"));
        chest.setItem(28, storageIcon(net.minecraft.world.item.Items.CHEST, "§6Backpack Slot 2"));
        net.minecraft.world.item.Item[] kinds = {net.minecraft.world.item.Items.DIAMOND_SWORD, net.minecraft.world.item.Items.ENCHANTED_BOOK,
                net.minecraft.world.item.Items.GOLDEN_PICKAXE, net.minecraft.world.item.Items.EMERALD, net.minecraft.world.item.Items.BONE,
                net.minecraft.world.item.Items.LEATHER_CHESTPLATE, net.minecraft.world.item.Items.ENDER_PEARL};
        java.util.Map<String, List<net.minecraft.world.item.ItemStack>> pages = new java.util.HashMap<>();
        for (String page : new String[] {"bp1", "bp2", "ec1"}) {
            List<net.minecraft.world.item.ItemStack> content = new java.util.ArrayList<>();
            int size = page.equals("bp2") ? 27 : 45;
            for (int i = 0; i < size; i++) {
                if (i % 11 == 10) {
                    content.add(net.minecraft.world.item.ItemStack.EMPTY);
                    continue;
                }
                var stack = new net.minecraft.world.item.ItemStack(kinds[(i + page.length()) % kinds.length], 1 + i % 3);
                stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        net.minecraft.network.chat.Component.literal("§9Test Item " + page + "#" + i));
                stack.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
                        net.minecraft.network.chat.Component.literal("§7Slot " + i + " of " + page),
                        net.minecraft.network.chat.Component.literal("§9§lRARE"))));
                content.add(stack);
            }
            pages.put(page, content);
        }
        net.alpaka.addons.features.storagepreview.StoragePreviewFeature.devPages(pages);
        var menu = net.minecraft.world.inventory.ChestMenu.sixRows(0, player.getInventory(), chest);
        return new net.minecraft.client.gui.screens.inventory.ContainerScreen(menu, player.getInventory(),
                net.minecraft.network.chat.Component.literal("Storage"));
    }

    private static net.minecraft.world.item.ItemStack storageIcon(net.minecraft.world.item.Item item, String name) {
        var stack = new net.minecraft.world.item.ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(name));
        stack.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
                net.minecraft.network.chat.Component.literal("§7This backpack has §a45 §7slots."),
                net.minecraft.network.chat.Component.literal(""),
                net.minecraft.network.chat.Component.literal("§eLeft-click to open!"))));
        return stack;
    }

    /** The middle of a slot of the six-row Storage menu, which is 176 by 222 and centred. */
    private static int[] storageSlotCenter(int slot) {
        Minecraft mc = Minecraft.getInstance();
        int left = (mc.getWindow().getGuiScaledWidth() - 176) / 2;
        int top = (mc.getWindow().getGuiScaledHeight() - 222) / 2;
        return new int[] {left + 8 + (slot % 9) * 18 + 8, top + 18 + (slot / 9) * 18 + 8};
    }

    /** Binds the freeze key to F8 for the tour. */
    private static void storageFreezeKey() {
        net.alpaka.addons.features.storagepreview.StoragePreviewFreeze.KEY.setKey(
                InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F8));
        net.minecraft.client.KeyMapping.resetMapping();
    }

    /** A key through the keyboard handler, as the window hands it over; dev only. */
    private static void rawKey(int key, int action) {
        Minecraft mc = Minecraft.getInstance();
        try {
            java.lang.reflect.Method keyPress = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress",
                    long.class, int.class, net.minecraft.client.input.KeyEvent.class);
            keyPress.setAccessible(true);
            keyPress.invoke(mc.keyboardHandler, mc.getWindow().handle(), action, new net.minecraft.client.input.KeyEvent(key, 0, 0, false));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A typed character through the keyboard handler, as the window hands it over; dev only. */
    private static void rawChar(int codepoint) {
        Minecraft mc = Minecraft.getInstance();
        try {
            java.lang.reflect.Method charTyped = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("charTyped",
                    long.class, net.minecraft.client.input.CharacterEvent.class);
            charTyped.setAccessible(true);
            charTyped.invoke(mc.keyboardHandler, mc.getWindow().handle(), new net.minecraft.client.input.CharacterEvent(codepoint));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** F8 pressed (or repeating) through the keyboard handler, as the window hands a key to it; dev only. */
    private static void storageFreezePress(int action) {
        Minecraft mc = Minecraft.getInstance();
        try {
            java.lang.reflect.Method keyPress = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress",
                    long.class, int.class, net.minecraft.client.input.KeyEvent.class);
            keyPress.setAccessible(true);
            keyPress.invoke(mc.keyboardHandler, mc.getWindow().handle(), action,
                    new net.minecraft.client.input.KeyEvent(InputConstants.KEY_F8, 0, 0, false));
            if (action == InputConstants.PRESS) {
                keyPress.invoke(mc.keyboardHandler, mc.getWindow().handle(), InputConstants.RELEASE,
                        new net.minecraft.client.input.KeyEvent(InputConstants.KEY_F8, 0, 0, false));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        AlpakaAddons.LOGGER.info("Screenshot tour: storage freeze pinned={}",
                net.alpaka.addons.features.storagepreview.StoragePreviewFreeze.devPinned());
    }

    /**
     * Hit Direction on, its arcs kept up for two seconds, the player in survival on easy (peaceful
     * takes a mob's damage away), facing south, and a pig standing still three blocks east of them,
     * which is on their left.
     */
    private static void hitDirectionSetup() {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.hitDirectionEnabled = true;
        AlpakaConfig.instance.hitDirectionDuration = 2.0f;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        hitDirectionCommand("difficulty easy");
        hitDirectionCommand("gamemode survival @p");
        hitDirectionCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");
        hitDirectionCommand("execute at @p run summon pig ~3 ~ ~ {NoAI:1b,Rotation:[90f,0f]}");
    }

    /** A command run by the integrated server, as the server. */
    private static void hitDirectionCommand(String command) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
    }

    /** A Spirit Leap chest with four teammates, one of them dead, as Hypixel sends it. */
    private static net.minecraft.client.gui.screens.Screen leapMenuPreview(boolean map) {
        AlpakaConfig.instance.leapMenuShowMap = map;
        var player = Minecraft.getInstance().player;
        var chest = new net.minecraft.world.SimpleContainer(27);
        String[][] team = {{"Alpaka05", "HEALER"}, {"Technoblade", "BERSERK"}, {"Dream", "MAGE"}, {"Grian", "TANK"}};
        for (int i = 0; i < team.length; i++) {
            var head = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD);
            head.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("§b" + team[i][0]));
            head.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
                    net.minecraft.network.chat.Component.literal(i == 3 ? "§cThis player is dead!" : "§7Click to teleport!"))));
            chest.setItem(11 + i, head);
            net.alpaka.addons.features.leapmenu.LeapMenu.INSTANCE.rememberClass(team[i][0],
                    net.alpaka.addons.features.leapmenu.DungeonClass.valueOf(team[i][1]));
        }
        var menu = net.minecraft.world.inventory.ChestMenu.threeRows(0, player.getInventory(), chest);
        return new net.alpaka.addons.features.leapmenu.LeapMenuScreen(menu, player.getInventory(),
                net.minecraft.network.chat.Component.literal("Spirit Leap"), true);
    }

    private DevScreenshotTour() {}

    /**
     * Only in the dev client: the variable alone could be set on a player's machine, and the tour
     * opens screens, presses keys and quits the game.
     */
    /**
     * Whether the tour keeps the onboarding from taking over the config menu: always while it runs,
     * except in its own "onboarding" part.
     */
    public static boolean holdsOnboardingBack() {
        String env = System.getenv(ENV);
        return env != null && !"onboarding".equals(env);
    }

    public static void register() {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        if (System.getenv(ENV) == null) return;
        AlpakaAddons.LOGGER.info("Screenshot tour on: {} stops", STOPS.size());
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        if (stop < 0) {
            if (ticks >= 100) {
                // The tour runs while someone works in another window; a game that pauses on losing
                // focus opens the pause menu in the world, and the tour waits for it forever. Set
                // here rather than at registration, when the options do not exist yet. In memory only.
                mc.options.pauseOnLostFocus = false;
                // Nor the tutorial's toasts, which would sit over the HUD editor's bar.
                mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
                begin(mc, 0);
            }
            return;
        }
        if (stop >= STOPS.size()) {
            // A while after the last picture, so its file has been written.
            if (!done && ticks >= 20) {
                done = true;
                AlpakaAddons.LOGGER.info("Screenshot tour done");
                mc.stop();
            }
            return;
        }

        Stop current = STOPS.get(stop);
        if (!current.ready().getAsBoolean()) {
            ticks = 0;
            return;
        }
        if (ticks < current.settleTicks()) return;

        if (current.shot() != null) {
            String name = "tour-" + current.shot() + ".png";
            Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1,
                    message -> AlpakaAddons.LOGGER.info("Screenshot tour: {}", message.getString()));
        }
        begin(mc, stop + 1);
    }

    private static void begin(Minecraft mc, int index) {
        // Any value other than "1" picks the stops whose picture starts with it, so a change to one
        // screen can be looked at without the whole tour: ALPAKA_SCREENSHOT_TOUR=config. Several
        // starts separated by commas pick each of them in one run, as the README's pictures are
        // taken (docs/readme/README.md).
        String only = System.getenv(ENV);
        if (only != null && !only.equals("1")) {
            // A stop without a picture sets up the ones after it, the world for instance, so it runs
            // whenever a picked one follows.
            while (index < STOPS.size() && !picked(index, only)) index++;
        }
        stop = index;
        ticks = 0;
        if (index < STOPS.size()) STOPS.get(index).action().run();
    }

    private static boolean picked(int index, String only) {
        String shot = STOPS.get(index).shot();
        if (shot != null) return startsWithAny(shot, only);
        for (int later = index + 1; later < STOPS.size(); later++) {
            String laterShot = STOPS.get(later).shot();
            if (laterShot != null && startsWithAny(laterShot, only)) return true;
        }
        return false;
    }

    private static boolean startsWithAny(String shot, String starts) {
        for (String start : starts.split(",")) {
            if (!start.isBlank() && shot.startsWith(start.trim())) return true;
        }
        return false;
    }

    /**
     * Creates a fresh flat creative world for the tour. Made anew each time: reopening one stops at
     * a confirmation screen that nobody is there to click.
     */
    private static void enterWorld() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(null);
        java.nio.file.Path old = mc.getLevelSource().getBaseDir().resolve(WORLD);
        if (java.nio.file.Files.exists(old)) {
            try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(old)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (java.io.IOException e) {
                AlpakaAddons.LOGGER.warn("Screenshot tour: could not delete the old tour world", e);
            }
        }
        LevelSettings settings = new LevelSettings("Alpaka Tour", GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                WorldPresets::createTestWorldDimensions, new TitleScreen());
    }

    /** Made up for the tour; the real packs belong to their authors. */
    private static final String SECRETS_ROUTE = """
            {"#copyright": "Made up for the screenshot tour", "Market-5": [
              {"locations": [[15, 70, 6], [15, 70, 12], [20, 70, 18], [23, 70, 21]], "mines": [[10, 70, 16], [10, 71, 16]],
               "interacts": [[20, 71, 15]], "tnts": [[5, 70, 18]], "secret": {"type": "interact", "location": [25, 70, 22]}},
              {"locations": [[25, 70, 21], [17, 70, 30], [15, 70, 38]], "etherwarps": [[12, 69, 36]],
               "enderpearls": [[19.5, 70, 33.5]], "enderpearlangles": [[-24.5, 12.0]], "secret": {"type": "bat", "location": [16, 72, 41]}},
              {"locations": [[16, 70, 41], [20, 70, 45]], "secret": {"type": "item", "location": [20, 70, 46]}},
              {"locations": [[20, 70, 46], [30, 70, 47], [40, 70, 47]], "secret": {"type": "exitroute", "location": [40, 70, 47]}}
            ]}""";
    private static final String SECRETS_LIST = """
            {"Market-5": [
              {"secretName": "1 - Chest", "category": "chest", "x": 25, "y": 70, "z": 22},
              {"secretName": "1 - Lever", "category": "lever", "x": 20, "y": 71, "z": 15},
              {"secretName": "2 - Bat", "category": "bat", "x": 13, "y": 73, "z": 38},
              {"secretName": "3 - Item", "category": "item", "x": 21, "y": 70, "z": 44},
              {"secretName": "4 - Superboom", "category": "superboom", "x": 5, "y": 70, "z": 18},
              {"secretName": "4 - Chest", "category": "chest", "x": 6, "y": 70, "z": 25},
              {"secretName": "5 - Wither Essence", "category": "wither", "x": 17, "y": 70, "z": 13}
            ], "Nowhere-1": [{"secretName": "1 - Chest", "category": "chest", "x": 1, "y": 70, "z": 1}]}""";
    /** The tour's room is turned by half: its corner is the south-east one, and it runs from there to the north-west. */
    private static final int SECRETS_CORNER = -106;

    private static void secretsPacksFolder() {
        java.io.File folder = new java.io.File(Minecraft.getInstance().gameDirectory, "screenshots/secret-packs-tour");
        java.io.File[] old = folder.listFiles();
        if (old != null) for (java.io.File file : old) file.delete();
        net.alpaka.addons.features.dungeonsecrets.SecretPacks.useFolder(folder);
        AlpakaConfig.instance.dungeonSecretsEnabled = true;
        AlpakaConfig.instance.inventoryHudEnabled = false;
    }

    private static void secretsImport(String pack) {
        Minecraft.getInstance().keyboardHandler.setClipboard(pack);
        click(((SecretPacksScreen) screen()).devPoint("import", 0));
    }

    private static void secretsCommand(String command) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withSuppressedOutput(), command));
    }

    /** Puts the player at a place of the room, looking along the room's own yaw. */
    private static void secretsStand(int x, int z, int yaw, int pitch) {
        secretsCommand("tp @a " + (SECRETS_CORNER - x + 0.5) + " 70 " + (SECRETS_CORNER - z + 0.5) + " " + (yaw + 180) + " " + pitch);
    }

    private static void secretsFill(int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        secretsCommand("fill " + (SECRETS_CORNER - x0) + " " + y0 + " " + (SECRETS_CORNER - z0) + " "
                + (SECRETS_CORNER - x1) + " " + y1 + " " + (SECRETS_CORNER - z1) + " " + block);
    }

    /** The room, the blocks its secrets are, and the sidebar of a run. */
    private static void secretsBuild() {
        Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
        secretsFill(0, 69, 0, 30, 69, 62, "polished_andesite");
        secretsFill(31, 69, 32, 62, 69, 62, "polished_andesite");
        secretsFill(0, 90, 0, 0, 90, 0, "blue_terracotta");
        secretsFill(25, 70, 22, 25, 70, 22, "chest");
        secretsFill(20, 70, 15, 20, 70, 15, "stone_bricks");
        secretsFill(20, 71, 15, 20, 71, 15, "lever[face=floor]");
        secretsFill(10, 70, 16, 10, 71, 16, "stone");
        secretsFill(5, 70, 18, 5, 70, 18, "cracked_stone_bricks");
        secretsFill(6, 70, 25, 6, 70, 25, "chest");
        secretsFill(17, 70, 13, 17, 70, 13, "wither_skeleton_skull");
        secretsCommand("summon bat " + (SECRETS_CORNER - 16 + 0.5) + " 72 " + (SECRETS_CORNER - 41 + 0.5)
                // A secret's bat has 100 health; one with a plain bat's 6 does not count.
                + " {NoAI:1b,Health:100f,attributes:[{id:\"minecraft:max_health\",base:100.0}]}");
        secretsCommand("summon item " + (SECRETS_CORNER - 20 + 0.5) + " 70 " + (SECRETS_CORNER - 46 + 0.5)
                + " {Item:{id:\"ender_pearl\",count:1,components:{\"minecraft:custom_name\":\"Spirit Leap\"}},PickupDelay:32767}");
        secretsCommand("summon item " + (SECRETS_CORNER - 21 + 0.5) + " 70 " + (SECRETS_CORNER - 46 + 0.5)
                + " {Item:{id:\"rotten_flesh\",count:1},PickupDelay:32767,Tags:[\"drop\"]}");
        secretsCommand("scoreboard objectives add tour dummy \"SKYBLOCK\"");
        secretsCommand("scoreboard objectives setdisplay sidebar tour");
        secretsCommand("scoreboard players set tour tour 1");
        secretsCommand("scoreboard players display name tour tour \" \u23e3 The Catacombs (F7)\"");
        net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.devPlace("Market", List.of(1 + 6, 2 + 6, 2 + 12), 90);
    }

    /** The lid goes up as it does when somebody opens the chest. */
    private static void secretsOpenChest(int x, int y, int z) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> server.overworld().blockEvent(new net.minecraft.core.BlockPos(SECRETS_CORNER - x, y, SECRETS_CORNER - z),
                net.minecraft.world.level.block.Blocks.CHEST, 1, 1));
    }

    private static void secretsLog(String step) {
        AlpakaAddons.LOGGER.info("Dungeon Secrets tour [{}]: {}", step, net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.devState());
    }

    /** Where the Waypoints tour starts: the block the player's feet are in. */
    private static net.minecraft.core.BlockPos waypointsBase = net.minecraft.core.BlockPos.ZERO;

    /**
     * Waypoints on, kept in a file of the tour's own so the dev client's waypoints stay as they are,
     * the world passing for the Crystal Hollows, and the Add Waypoint and Next Stop keys on F8 and F9.
     */
    private static void waypointsSetup() {
        Minecraft mc = Minecraft.getInstance();
        java.io.File file = new java.io.File(mc.gameDirectory, "screenshots/alpaka-waypoints-tour.json");
        file.delete();
        net.alpaka.addons.features.waypoints.WaypointStore.useFile(file);
        net.alpaka.addons.features.waypoints.Islands.devOverride("Crystal Hollows");
        AlpakaConfig.instance.waypointsEnabled = true;
        AlpakaConfig.instance.inventoryHudEnabled = false;
        net.alpaka.addons.features.waypoints.WaypointsFeature.ADD_KEY.setKey(
                InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F8));
        net.alpaka.addons.features.waypoints.WaypointsFeature.NEXT_KEY.setKey(
                InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F9));
        net.minecraft.client.KeyMapping.resetMapping();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.gui.hud.getChat().clearMessages(false);
        waypointsBase = mc.player.blockPosition();
    }

    /** Puts the player this many blocks east and south of the tour's start, looking south and a little down. */
    private static void waypointsStand(int dx, int dz) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        String command = String.format(java.util.Locale.ROOT, "tp @a %.1f %d %.1f 0 12",
                waypointsBase.getX() + dx + 0.5, waypointsBase.getY(), waypointsBase.getZ() + dz + 0.5);
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
    }

    /** A wall between the start and the first waypoint, or gone again. */
    private static void waypointsWall(boolean build) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        net.minecraft.core.BlockPos base = waypointsBase;
        server.execute(() -> {
            for (int dx = -7; dx <= 7; dx++) {
                for (int dy = 0; dy <= 5; dy++) {
                    server.overworld().setBlockAndUpdate(base.offset(dx, dy, 5), build
                            ? net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState()
                            : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
        });
    }

    /** A key pressed and let go through the keyboard handler, as the window hands a key to it; dev only. */
    private static void waypointsKey(int key) {
        Minecraft mc = Minecraft.getInstance();
        try {
            java.lang.reflect.Method keyPress = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress",
                    long.class, int.class, net.minecraft.client.input.KeyEvent.class);
            keyPress.setAccessible(true);
            for (int action : new int[]{InputConstants.PRESS, InputConstants.RELEASE}) {
                keyPress.invoke(mc.keyboardHandler, mc.getWindow().handle(), action, new net.minecraft.client.input.KeyEvent(key, 0, 0, false));
            }
        } catch (ReflectiveOperationException e) {
            AlpakaAddons.LOGGER.warn("Screenshot tour: could not press a key", e);
        }
    }

    /** A client command as typed into chat, run by Fabric's own dispatcher. */
    /** Where the Island Minimap tour starts: the block the player's feet are in. */
    private static net.minecraft.core.BlockPos minimapBase = net.minecraft.core.BlockPos.ZERO;

    /**
     * The map on, in a world passing for a private island, which is never known beforehand, with waypoints and a route of the tour's own around
     * the player, who looks south-south-west. The tour's world is flat sand, so a village, a stepped
     * hill with trees and a pond are put into it to show colors, slopes and water depth.
     */
    private static void minimapSetup() {
        Minecraft mc = Minecraft.getInstance();
        java.io.File file = new java.io.File(mc.gameDirectory, "screenshots/alpaka-minimap-tour.json");
        file.delete();
        net.alpaka.addons.features.waypoints.WaypointStore.useFile(file);
        net.alpaka.addons.features.waypoints.Islands.devOverride("Private Island");
        net.alpaka.addons.features.minimap.IslandMinimap.devForce = true;
        AlpakaConfig cfg = AlpakaConfig.instance;
        cfg.islandMinimapEnabled = true;
        cfg.islandMinimapShape = 0;
        cfg.islandMinimapRotate = true;
        cfg.islandMinimapZoom = 2;
        cfg.waypointsEnabled = true;
        cfg.inventoryHudEnabled = false;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.gui.hud.getChat().clearMessages(false);
        minimapBase = mc.player.blockPosition();
        net.minecraft.core.BlockPos b = minimapBase;
        net.alpaka.addons.features.waypoints.WaypointGroup spots =
                new net.alpaka.addons.features.waypoints.WaypointGroup("Tour Spots", "Private Island", false, 0xFFFFC857);
        spots.waypoints.add(new net.alpaka.addons.features.waypoints.Waypoint(b.getX() + 20, b.getY(), b.getZ() - 14, "Bank"));
        spots.waypoints.add(new net.alpaka.addons.features.waypoints.Waypoint(b.getX() - 26, b.getY(), b.getZ() + 8, "Forge"));
        net.alpaka.addons.features.waypoints.WaypointGroup route =
                new net.alpaka.addons.features.waypoints.WaypointGroup("Tour Route", "Private Island", true, 0xFF4FC3F7);
        int[][] stops = {{-18, -18}, {10, -30}, {34, -6}, {24, 26}, {-8, 34}, {-30, 10}};
        for (int[] stop : stops) {
            route.waypoints.add(new net.alpaka.addons.features.waypoints.Waypoint(b.getX() + stop[0], b.getY(), b.getZ() + stop[1], ""));
        }
        net.alpaka.addons.features.waypoints.WaypointStore.getGroups().add(spots);
        net.alpaka.addons.features.waypoints.WaypointStore.getGroups().add(route);
        net.alpaka.addons.features.waypoints.WaypointStore.changed();
        cfg.islandMinimapFull3d = true;
        cfg.islandMinimapNpcs = true;
        // The list has none for a private island; these stand around the player.
        net.alpaka.addons.features.minimap.NpcLocations.devInstead = List.of(
                new net.alpaka.addons.features.minimap.Npc("Banker", b.getX() + 16, b.getY(), b.getZ() - 20, 60),
                new net.alpaka.addons.features.minimap.Npc("Auction Master", b.getX() + 6, b.getY(), b.getZ() + 12, 43),
                new net.alpaka.addons.features.minimap.Npc("Bazaar", b.getX() + 9, b.getY(), b.getZ() + 13, 285),
                new net.alpaka.addons.features.minimap.Npc("Hilltop Hermit", b.getX() + 30, b.getY() + 7, b.getZ() + 28, 39),
                new net.alpaka.addons.features.minimap.Npc("Fisherman", b.getX() - 27, b.getY(), b.getZ() - 12, 388),
                new net.alpaka.addons.features.minimap.Npc("Librarian", b.getX() - 24, b.getY(), b.getZ() + 40, 0));
        minimapCommand("time set day");
        int x = b.getX();
        int y = b.getY();
        int z = b.getZ();
        minimapCommand("place structure minecraft:village_plains %d %d %d".formatted(x - 30, y, z + 45));
        for (int step = 0; step < 7; step++) {
            minimapCommand("fill %d %d %d %d %d %d grass_block".formatted(
                    x + 18 + step, y + step, z + 18 + step, x + 44 - step, y + step, z + 44 - step));
        }
        minimapCommand("place feature minecraft:fancy_oak %d %d %d".formatted(x + 31, y + 7, z + 31));
        minimapCommand("place feature minecraft:oak %d %d %d".formatted(x + 22, y + 1, z + 40));
        minimapCommand("fill %d %d %d %d %d %d water".formatted(x - 44, y - 5, z - 20, x - 28, y - 1, z - 4));
        minimapCommand("fill %d %d %d %d %d %d water".formatted(x - 40, y - 1, z - 24, x - 32, y - 1, z - 20));
        minimapCommand(String.format(java.util.Locale.ROOT, "tp @a %.1f %d %.1f 20 15", b.getX() + 0.5, b.getY(), b.getZ() + 0.5));
    }

    /**
     * A block of stone over the start with a tunnel cross, a room with a pool and a pit dug out at
     * the player's level, and pink wool walled into the rock beside the crossing; the player in the
     * crossing, looking north.
     */
    private static void minimapDig() {
        net.minecraft.core.BlockPos b = minimapBase;
        int x = b.getX();
        int y = b.getY();
        int z = b.getZ();
        String[] fills = {
                "fill %d %d %d %d %d %d stone".formatted(x - 20, y - 1, z - 20, x + 20, y + 8, z + 20),
                "fill %d %d %d %d %d %d air".formatted(x - 18, y, z - 1, x + 18, y + 1, z + 1),
                "fill %d %d %d %d %d %d air".formatted(x - 1, y, z - 18, x + 1, y + 1, z + 18),
                "fill %d %d %d %d %d %d air".formatted(x + 6, y, z + 6, x + 13, y + 2, z + 13),
                "fill %d %d %d %d %d %d water".formatted(x + 9, y - 1, z + 9, x + 11, y - 1, z + 11),
                "fill %d %d %d %d %d %d air".formatted(x - 12, y - 6, z - 1, x - 8, y - 1, z + 1),
                "fill %d %d %d %d %d %d pink_wool".formatted(x + 3, y, z + 3, x + 4, y + 1, z + 4),
        };
        for (String fill : fills) minimapCommand(fill);
        minimapCommand(String.format(java.util.Locale.ROOT, "tp @a %.1f %d %.1f 180 10", x + 0.5, y, z + 0.5));
    }

    /** How far outside the islands the player stands, where the map keeps none of their chunks. */
    private static final int ISLAND_MAPS_X = 5520;
    private static final int ISLAND_MAPS_Z = 5888;

    /** On {@code island}: at the tour's start, which gets a village, or far outside of what is known of it. */
    private static void islandMapsGo(String island, boolean outside) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(null);
        if (!outside) {
            minimapBase = mc.player.blockPosition();
            net.alpaka.addons.features.minimap.IslandMinimap.devForce = true;
            AlpakaConfig cfg = AlpakaConfig.instance;
            cfg.islandMinimapEnabled = true;
            cfg.islandMinimapFull3d = true;
            cfg.islandMinimapNpcs = true;
            cfg.inventoryHudEnabled = false;
            mc.options.renderDistance().set(6);
            minimapCommand("time set day");
            minimapCommand("place structure minecraft:village_plains %d %d %d".formatted(
                    minimapBase.getX(), minimapBase.getY(), minimapBase.getZ()));
        }
        net.alpaka.addons.features.waypoints.Islands.devOverride(island);
    }

    private static void islandMapsLeave() {
        Minecraft.getInstance().gui.setScreen(null);
        minimapCommand("tp @a %d %d %d 0 20".formatted(ISLAND_MAPS_X, minimapBase.getY(), ISLAND_MAPS_Z));
    }

    /** In the Dwarven Mines, in a room of stone at the height of their village, so the map goes underground. */
    private static void islandMapsUnderground() {
        islandMapsGo("Dwarven Mines", true);
        int x = ISLAND_MAPS_X;
        int z = ISLAND_MAPS_Z;
        minimapCommand("fill %d 199 %d %d 206 %d stone".formatted(x - 7, z - 7, x + 7, z + 7));
        minimapCommand("fill %d 200 %d %d 203 %d air".formatted(x - 5, z - 5, x + 5, z + 5));
        minimapCommand("tp @a %d 200 %d 0 20".formatted(x, z));
    }

    private static void islandMapAtStart() {
        islandMap(true, minimapBase.getX(), minimapBase.getY(), minimapBase.getZ(), 30, 40, 130);
    }

    /** The full map opened at a place, in 3D as {@link #minimapLook} has it, or flat. */
    private static void islandMapWaypoints() {
        AlpakaConfig.instance.waypointsEnabled = true;
        AlpakaConfig.instance.islandMinimapWaypoints = true;
        net.alpaka.addons.features.waypoints.WaypointGroup spots =
                new net.alpaka.addons.features.waypoints.WaypointGroup("Tour Spots", "Hub", false, 0xFFFFC857);
        spots.waypoints.add(new net.alpaka.addons.features.waypoints.Waypoint(-3, 70, -90, "Meeting Point"));
        spots.waypoints.add(new net.alpaka.addons.features.waypoints.Waypoint(28, 70, -30, "Fishing Spot"));
        net.alpaka.addons.features.waypoints.WaypointGroup route =
                new net.alpaka.addons.features.waypoints.WaypointGroup("Tour Route", "Hub", true, 0xFF4FC3F7);
        int[][] stops = {{-50, -60}, {-40, -20}, {-5, -25}, {10, -55}, {-12, -72}};
        for (int[] stop : stops) route.waypoints.add(new net.alpaka.addons.features.waypoints.Waypoint(stop[0], 71, stop[1], ""));
        net.alpaka.addons.features.waypoints.WaypointStore.getGroups().add(spots);
        net.alpaka.addons.features.waypoints.WaypointStore.getGroups().add(route);
        net.alpaka.addons.features.waypoints.WaypointStore.changed();
    }

    private static net.alpaka.addons.features.minimap.IslandMapScreen islandMapScreen() {
        return (net.alpaka.addons.features.minimap.IslandMapScreen) screen();
    }

    private static void islandMapLed(String after) {
        net.alpaka.addons.features.waypoints.Waypoint to = net.alpaka.addons.features.waypoints.Destination.getWaypoint();
        AlpakaAddons.LOGGER.info("Island map tour [{}]: led to {}", after, to == null ? "nobody"
                : to.name + " " + to.x + " " + to.y + " " + to.z + " on " + net.alpaka.addons.features.waypoints.Destination.getIsland());
    }

    private static void islandMap(boolean model, double x, double y, double z, double yaw, double pitch, double blocksHigh) {
        AlpakaConfig.instance.islandMinimapFull3d = model;
        net.alpaka.addons.features.minimap.IslandMapScreen map = new net.alpaka.addons.features.minimap.IslandMapScreen(null);
        Minecraft.getInstance().gui.setScreen(map);
        if (model) minimapLook(yaw, pitch, blocksHigh);
        map.devGo(x, y, z);
    }

    /** The open 3D map turned to {@code yaw}, tipped to {@code pitch} degrees, {@code blocksHigh} blocks high. */
    private static void minimapLook(double yaw, double pitch, double blocksHigh) {
        if (Minecraft.getInstance().gui.screen() instanceof net.alpaka.addons.features.minimap.IslandMapScreen map) {
            map.devLook((float) Math.toRadians(yaw), (float) Math.toRadians(pitch), blocksHigh);
        }
    }

    /** A drag over the open map with {@code button}, from and to parts of the screen's width and height. */
    private static void minimapDrag(int button, double fromX, double fromY, double toX, double toY) {
        net.minecraft.client.gui.screens.Screen map = Minecraft.getInstance().gui.screen();
        net.minecraft.client.input.MouseButtonInfo info = new net.minecraft.client.input.MouseButtonInfo(button, 0);
        double x = map.width * fromX;
        double y = map.height * fromY;
        double stepX = map.width * (toX - fromX) / 10;
        double stepY = map.height * (toY - fromY) / 10;
        map.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, info), false);
        for (int i = 1; i <= 10; i++) {
            map.mouseDragged(new net.minecraft.client.input.MouseButtonEvent(x + i * stepX, y + i * stepY, info), stepX, stepY);
        }
        map.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(x + 10 * stepX, y + 10 * stepY, info));
    }

    /** A command run by the tour's integrated server, as an operator. */
    private static void minimapCommand(String command) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
    }

    private static void waypointsCommand(String command) {
        Minecraft mc = Minecraft.getInstance();
        try {
            net.fabricmc.fabric.api.client.command.v2.ClientCommands.getActiveDispatcher().execute(command,
                    (net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource) mc.getConnection().getSuggestionsProvider());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            AlpakaAddons.LOGGER.warn("Screenshot tour: /{} failed: {}", command, e.getMessage());
        }
    }

    /** "/awp set" at a place this far from the tour's start. */
    private static void waypointsSet(int dx, int dy, int dz, String name) {
        waypointsCommand("awp set " + (waypointsBase.getX() + dx) + " " + (waypointsBase.getY() + dy) + " "
                + (waypointsBase.getZ() + dz) + name);
    }

    /** A click on the last [Undo] in chat, through the chat screen's own handling of a clicked line. */
    private static void waypointsClickUndo() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.gui.screens.ChatScreen chat = new net.minecraft.client.gui.screens.ChatScreen("", false);
        mc.gui.setScreen(chat);
        try {
            java.lang.reflect.Method clicked = net.minecraft.client.gui.screens.ChatScreen.class.getDeclaredMethod(
                    "handleComponentClicked", net.minecraft.network.chat.Style.class, boolean.class);
            clicked.setAccessible(true);
            clicked.invoke(chat, net.minecraft.network.chat.Style.EMPTY.withClickEvent(
                    net.alpaka.addons.features.waypoints.WaypointsFeature.getDevLastUndo()), false);
        } catch (ReflectiveOperationException e) {
            AlpakaAddons.LOGGER.warn("Screenshot tour: could not click [Undo]", e);
        }
        mc.gui.setScreen(null);
    }

    private static WaypointsScreen waypointsMenu() {
        return (WaypointsScreen) screen();
    }

    private static net.alpaka.addons.features.waypoints.WaypointGroup waypointsGroup(String name) {
        for (net.alpaka.addons.features.waypoints.WaypointGroup group : net.alpaka.addons.features.waypoints.WaypointStore.getGroups()) {
            if (group.name.equals(name)) return group;
        }
        AlpakaAddons.LOGGER.warn("Screenshot tour: no waypoint group named {}", name);
        return new net.alpaka.addons.features.waypoints.WaypointGroup();
    }

    /** What the groups hold and what is drawn, relative to the tour's start, into the log. */
    private static void waypointsLog(String step) {
        StringBuilder text = new StringBuilder();
        for (net.alpaka.addons.features.waypoints.WaypointGroup group : net.alpaka.addons.features.waypoints.WaypointStore.getGroups()) {
            text.append(" | ").append(group.name).append(group.enabled ? "" : " (off)")
                    .append(group == net.alpaka.addons.features.waypoints.WaypointStore.getTarget() ? " (target)" : "")
                    .append(" @").append(group.island).append(group.route ? " route next="
                    + (net.alpaka.addons.features.waypoints.Routes.target(group) + 1) : "").append(" [");
            for (net.alpaka.addons.features.waypoints.Waypoint waypoint : group.waypoints) {
                text.append(waypoint.x - waypointsBase.getX()).append(',').append(waypoint.y - waypointsBase.getY()).append(',')
                        .append(waypoint.z - waypointsBase.getZ()).append(waypoint.name.isEmpty() ? "" : "=" + waypoint.name).append(' ');
            }
            text.append(']');
        }
        StringBuilder drawn = new StringBuilder();
        for (net.alpaka.addons.features.waypoints.WaypointRenderer.Mark mark : net.alpaka.addons.features.waypoints.WaypointRenderer.shown()) {
            drawn.append(mark.getName().isEmpty() ? "-" : mark.getName()).append(mark.getBeam() ? "* " : " ");
        }
        AlpakaAddons.LOGGER.info("Waypoints tour [{}]: groups{} || drawn: {}|| lines: {}", step, text, drawn,
                net.alpaka.addons.features.waypoints.WaypointRenderer.shownSegments().size());
    }

    /** Puts the mouse on this point of the screen, in GUI pixels. */
    private static void placeMouseAt(int[] point) {
        Minecraft mc = Minecraft.getInstance();
        placeMouse((point[0] + 0.5) / mc.getWindow().getGuiScaledWidth(), (point[1] + 0.5) / mc.getWindow().getGuiScaledHeight());
    }

    /**
     * Puts the mouse at this share of the window's width and height. The tour runs without anyone at
     * the mouse, so the handler's private position is set directly; dev only.
     */
    /**
     * The tour player's game mode, set on the integrated server: in creative the inventory key
     * opens the creative inventory instead of the player's own.
     */
    private static void setGameMode(net.minecraft.world.level.GameType mode) {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(mc.player.getUUID());
            if (player != null) player.setGameMode(mode);
        });
    }

    private static void placeMouse(double x, double y) {
        Minecraft mc = Minecraft.getInstance();
        try {
            java.lang.reflect.Field xpos = net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
            java.lang.reflect.Field ypos = net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
            xpos.setAccessible(true);
            ypos.setAccessible(true);
            double px = mc.getWindow().getScreenWidth() * x;
            double py = mc.getWindow().getScreenHeight() * y;
            xpos.setDouble(mc.mouseHandler, px);
            ypos.setDouble(mc.mouseHandler, py);
            // The pointer itself goes there too: 26.3 reads the real one again when a screen is set
            // and with every move the window reports (setting a screen from the world moves it to
            // the middle), which put the fields back before the picture was taken.
            org.lwjgl.sdl.SDLMouse.SDL_WarpMouseInWindow(mc.getWindow().handle(), (float) px, (float) py);
        } catch (ReflectiveOperationException e) {
            AlpakaAddons.LOGGER.warn("Screenshot tour: could not place the mouse", e);
        }
    }

    /** Every HUD back at its default place, and the inventory HUD on and attached to the hotbar. */
    private static void showHuds() {
        for (net.alpaka.addons.client.hud.HudElement element : net.alpaka.addons.client.hud.HudRegistry.ELEMENTS) {
            element.reset();
        }
        AlpakaConfig cfg = AlpakaConfig.instance;
        cfg.inventoryHudEnabled = true;
        cfg.inventoryHudAttachToHotbar = true;
        cfg.inventoryHudVisibility = 0;
        cfg.performanceHudEnabled = true;
    }

    /** All four values of the Performance HUD, under each other or back on one line. */
    private static void performanceVertical(boolean vertical) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        cfg.performanceHudShowDay = cfg.performanceHudShowFps = cfg.performanceHudShowPing = cfg.performanceHudShowTps = true;
        cfg.performanceHudVertical = vertical;
    }

    /** The HUD editor's previews and a notice, all drawn in the shared HUD style. */
    private static void hudStyle() {
        net.alpaka.addons.features.notification.AlpakaNotifications.send("Boss Spawned!",
                "Inferno Demonlord IV is up. Kill it before the timer runs out.");
        Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null));
    }

    /** One action bar for the RPG HUD, written with formatting codes as Hypixel sends it. */
    private static void rpgBar(String text) {
        net.alpaka.addons.features.rpghud.RpgHud.demoBar(Component.literal(text));
    }

    /**
     * What the RPG HUD's block shows: a sword in hand and a few things in the hotbar, a filled
     * inventory, armor with the boots missing, and some experience. Through the server, as the game
     * would.
     */
    private static void rpgGear() {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            net.minecraft.world.item.Item[] items = {
                    net.minecraft.world.item.Items.DIAMOND_SWORD, net.minecraft.world.item.Items.BOW,
                    net.minecraft.world.item.Items.ENDER_PEARL, net.minecraft.world.item.Items.GOLDEN_APPLE,
                    net.minecraft.world.item.Items.ENCHANTED_BOOK, net.minecraft.world.item.Items.BLAZE_ROD,
                    net.minecraft.world.item.Items.DIAMOND, net.minecraft.world.item.Items.OAK_LOG,
                    net.minecraft.world.item.Items.NETHER_STAR, net.minecraft.world.item.Items.EMERALD,
                    net.minecraft.world.item.Items.DIAMOND_PICKAXE, net.minecraft.world.item.Items.ARROW,
            };
            for (int slot = 0; slot < 36; slot++) {
                // Gaps, as a real inventory has them; the last hotbar slots stay free.
                if (slot % 4 == 3 || slot == 7 || slot == 8) continue;
                net.minecraft.world.item.Item item = items[slot % items.length];
                int count = Math.min(new net.minecraft.world.item.ItemStack(item).getMaxStackSize(), 1 + slot * 7 % 64);
                player.getInventory().setItem(slot, new net.minecraft.world.item.ItemStack(item, count));
            }
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET));
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE));
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_LEGGINGS));
            player.experienceProgress = 0.62f;
            player.setExperienceLevels(86);
        });
    }

    /** Names the held item as SkyBlock names one, in a color of its own and upright; null takes the name away. */
    private static void rpgName(String name) {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            player.getMainHandItem().set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name == null ? null
                    : Component.literal(name).withStyle(style -> style.withColor(net.minecraft.ChatFormatting.GOLD).withItalic(false)));
        });
    }

    /** One more item in the inventory, which is what makes an Inventory HUD set to On Item Change peek in. */
    private static void rpgPickUp() {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            player.getInventory().setItem(11, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_INGOT, 12));
        });
    }

    /** A burst of lines, as a busy chat delivers them. */
    /** Puts an item in the player's main hand, through the server as the game would. */
    private static void holdItem(net.minecraft.world.item.Item item) {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(item));
        });
    }

    /** A sword in the main hand and a bow in the off hand, each with that rarity line in its lore; null for none. */
    private static void holdRarity(String mainLine, String offLine) {
        Minecraft mc = Minecraft.getInstance();
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            net.minecraft.world.item.ItemStack sword = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
            if (mainLine != null) sword.set(net.minecraft.core.component.DataComponents.LORE,
                    new net.minecraft.world.item.component.ItemLore(List.of(Component.literal("Damage: +260"), Component.literal(mainLine))));
            net.minecraft.world.item.ItemStack bow = net.minecraft.world.item.ItemStack.EMPTY;
            if (offLine != null) {
                bow = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW);
                bow.set(net.minecraft.core.component.DataComponents.LORE,
                        new net.minecraft.world.item.component.ItemLore(List.of(Component.literal(offLine))));
            }
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword);
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, bow);
        });
    }

    /** A diamond sword in hand, with a glint or without, and Enchant Glow on in the given mode. */
    private static void glowSword(boolean glint, int mode) {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.itemSizeFeatureEnabled = true;
        AlpakaConfig.instance.itemGlowEnabled = true;
        AlpakaConfig.instance.itemGlowMode = mode;
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            net.minecraft.world.item.ItemStack sword = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
            if (glint) sword.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword);
        });
    }

    private static void tourTime(String time) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null) {
            server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set " + time));
        }
    }

    /** For the Drop Gallery's tour: a chat line as Hypixel sends it, on an island. */
    private static void galleryChat(String line, String island) {
        net.alpaka.addons.features.gallery.DropGallery.devChat(line, island);
    }

    /** For the Drop Gallery's tour: a view of its own for each picture. */
    private static void galleryLook(float yaw, float pitch) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setXRot(pitch);
    }

    /** For the Drop Gallery's tour: the gallery at a GUI scale, on its grid or a picture's large view. */
    private static void galleryAtScale(int scale, int picture) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeGui();
        net.alpaka.addons.features.gallery.GalleryScreen gallery = new net.alpaka.addons.features.gallery.GalleryScreen(null);
        mc.gui.setScreen(picture < 0 ? gallery : gallery.devShowDetail(picture));
    }

    /** For the Drop Gallery's tour: every picture taken and on disk. */
    private static boolean galleryIdle() {
        return !net.alpaka.addons.features.gallery.GalleryCapture.INSTANCE.busy();
    }

    /** How far {@link #tourTurn} has turned the player, to turn back by. */
    private static float tourTurned = 0.0f;

    /** Turns the player's view by so many degrees, the way moving the mouse does. Always true, to serve as a stop's condition that turns every tick. */
    private static boolean tourTurn(float degrees) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.setYRot(player.getYRot() + degrees);
            player.yRotO += degrees;
            tourTurned += degrees;
        }
        return true;
    }

    private static void tourTurnBack() {
        tourTurn(-tourTurned);
    }

    /** An item in hand with the swing trail on, swinging at the given speed, turned and scaled as given. */
    private static void swingTrail(net.minecraft.world.item.Item item, float swingSpeed, float rotationZ, float scale) {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.itemSizeFeatureEnabled = true;
        AlpakaConfig.instance.itemGlowEnabled = false;
        AlpakaConfig.instance.itemSwingTrailEnabled = true;
        AlpakaConfig.instance.itemSwingSpeed = swingSpeed;
        // The sweep stays as much longer as the swing is slower, so the picture is the one a
        // swing at full speed gives.
        AlpakaConfig.instance.itemSwingTrailDuration = 250.0f / swingSpeed;
        AlpakaConfig.instance.itemRotationZ = rotationZ;
        AlpakaConfig.instance.itemScale = scale;
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(item));
        });
    }

    private static void chatBurst() {
        Minecraft mc = Minecraft.getInstance();
        for (int i = 1; i <= 6; i++) {
            mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§7Tour line " + i + " §8- a message arriving in a burst"));
        }
    }

    /** Chat as it comes on SkyBlock: one-line notices, wrapped messages and a few in a row. */
    private static void bubbleSample() {
        var chat = Minecraft.getInstance().gui.hud.getChat();
        chat.addClientSystemMessage(Component.literal("§3Sea Creature Guide §ftracks all of the §3Sea Creatures §ffound throughout SkyBlock."));
        chat.addClientSystemMessage(Component.literal("§b§lTASK COMPLETE §7(x3)\n §fFishing Outpost - Chapter II\n §7Talk to Gavin\n §a§lREWARD\n §6+100 Coins"));
        chat.addClientSystemMessage(Component.literal("§c§lHUB FISHING CHALLENGE! §eYou caught your first Sea Archer! Talk to Angler Marvin to claim your Rewards!"));
        chat.addClientSystemMessage(Component.literal("§e[NPC] Gavin§f: You can view it through the §bFishing Skill §fmenu, or by typing §b/scg§f!"));
        chat.addClientSystemMessage(Component.literal("§6§lBESTIARY §e§lSea Archer §79 → §e10"));
        chat.addClientSystemMessage(Component.literal("§3You caught a Sea Archer! §7(x4)"));
        chat.addClientSystemMessage(Component.literal("§3You caught a Sea Walker! §7(x6)"));
        chat.addClientSystemMessage(Component.literal("§6§lRARE DROP! §fWalker Scute §b(+87✯ Magic Find)"));
        String me = Minecraft.getInstance().getUser().getName();
        chat.addClientSystemMessage(Component.literal("§9Party §8> §b[MVP§c+§b] " + me + "§f: ready for the boss?"));
        chat.addClientSystemMessage(Component.literal("§2Guild > §a[VIP] Someone §e[MEMBER]§f: gg, that drop was insane, how much magic find do you have?"));
        chat.addClientSystemMessage(Component.literal("§dFrom §b[MVP§c+§b] Friend§7: wanna do dungeons later?"));
        chat.addClientSystemMessage(Component.literal("§bCo-op > §a[VIP] Islandmate§f: I put the scutes in the chest"));
        chat.addClientSystemMessage(Component.literal("§7[§822§7] §b[MVP§c+§b] Stranger§f: anyone selling a hyperion"));
        chat.addClientSystemMessage(Component.literal("§7[§8301§7] §b[MVP§c+§b] " + me + "§f: (selling) one for 780m, msg me"));
        chat.addClientSystemMessage(Component.literal("§dTo §b[MVP§c+§b] Friend§7: sure, after the boss"));
    }

    /** The menu font in the chat and on a sidebar laid out like SkyBlock's. */
    private static void fontInChatAndScoreboard() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(null);
        mc.gui.toastManager().clear();
        endIslandSidebar(false);
        AlpakaConfig.instance.menuFontInChat = true;
        AlpakaConfig.instance.menuFontInScoreboard = true;
        net.alpaka.addons.client.gui.GuiFont.refreshChat();
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§9Party §8> §b[MVP§c+§b] Alpaka§f: ready for the boss?"));
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§2Guild > §a[VIP] Someone §e[MEMBER]§f: gg"));
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§6§lRARE DROP! §9Flawed Opal Gemstone §b(+212% ✯ Magic Find)"));

        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.world.scores.Scoreboard board = server.getScoreboard();
            net.minecraft.world.scores.Objective objective = board.getObjective("tour");
            if (objective == null) {
                objective = board.addObjective("tour", net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY,
                        Component.literal("§e§lSKYBLOCK"), net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER,
                        false, null);
            }
            board.setDisplayObjective(net.minecraft.world.scores.DisplaySlot.SIDEBAR, objective);
            String[] lines = {"§710/12/26 §8m12AB", " ", " Late Summer 12th", " §79:40pm ☀", " §7⏣ §cSmoldering Tomb", " ",
                    "Purse: §638,429,113", "Bits: §b12,450", " ", "Slayer Quest", "§4Inferno Demonlord IV", " §7(§e412§7/§c1,500§7) Combat XP", " ", "§ewww.hypixel.net"};
            for (int i = 0; i < lines.length; i++) {
                // A color code as the holder's name draws as nothing, as on Hypixel; the line is the prefix.
                String owner = "§" + "0123456789abcdef".charAt(i);
                board.getOrCreatePlayerScore(net.minecraft.world.scores.ScoreHolder.forNameOnly(owner), objective).set(lines.length - i);
                net.minecraft.world.scores.PlayerTeam team = board.getPlayerTeam("tour" + i);
                if (team == null) team = board.addPlayerTeam("tour" + i);
                board.addPlayerToTeam(owner, team);
                team.setPlayerPrefix(Component.literal(lines[i]));
            }
        });
    }

    /** Back in first person, in survival and wearing a chestplate, so hearts and armour show. */
    private static void survival() {
        Minecraft mc = Minecraft.getInstance();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            player.setGameMode(GameType.SURVIVAL);
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
        });
    }

    /**
     * The tour's sidebar zone line reads "⏣ The End", as on SkyBlock's End island, or its dungeon
     * again. The space needs a team prefix: score holder names cannot hold one.
     */
    private static void endIslandSidebar(boolean endIsland) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        String[] commands = endIsland ? new String[]{
                "scoreboard players reset §c⏣Catacombs§7(M7) tour",
                "team add tourzone",
                "team modify tourzone prefix {text:\"⏣ The End\",color:\"light_purple\"}",
                "team join tourzone §5",
                "scoreboard players set §5 tour 4",
        } : new String[]{
                "scoreboard players reset §5 tour",
                "team remove tourzone",
                "scoreboard players set §c⏣Catacombs§7(M7) tour 4",
        };
        server.execute(() -> {
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            }
        });
    }

    /** A scoreboard sidebar with a few lines, and a diamond sword in hand with Enchant Glow on. */
    private static void scoreboardAndGlow() {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.itemSizeFeatureEnabled = true;
        AlpakaConfig.instance.itemGlowEnabled = true;
        AlpakaConfig.instance.scoreboardBlurEnabled = true;
        mc.player.setXRot(0.0f);
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD));
            }
            String[] commands = {
                    "scoreboard objectives add tour dummy {text:\"SKYBLOCK\",color:\"yellow\",bold:true}",
                    "scoreboard objectives setdisplay sidebar tour",
                    // Score holder names cannot hold spaces; these stand in for Hypixel's lines.
                    "scoreboard players set §710/06/26 tour 6",
                    "scoreboard players set Spring_11th tour 5",
                    "scoreboard players set §c⏣Catacombs§7(M7) tour 4",
                    "scoreboard players set Cleared:§a100% tour 3",
                    "scoreboard players set §bAshFall-Nonu tour 2",
                    "scoreboard players set §ewww.hypixel.net tour 1",
            };
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            }
        });
    }

    /** The DPS meter switched on at its default place, on a sidebar that says SkyBlock. */
    private static void dpsMeterSetup() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(null);
        AlpakaConfig.instance.dpsMeterEnabled = true;
        AlpakaConfig.instance.dpsMeterShowBiggestHit = true;
        net.alpaka.addons.features.dps.DpsHudElement.INSTANCE.reset();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            String[] commands = {
                    "scoreboard objectives add tour dummy {text:\"SKYBLOCK\",color:\"yellow\",bold:true}",
                    "scoreboard objectives setdisplay sidebar tour",
            };
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            }
        });
    }

    /**
     * Twenty-four seconds of a Blaze boss fed to the meter, with numbers as the fight log has them:
     * hits every 200 ms, a crit every third, the fire's tick each second, and the boss immune for
     * three seconds in the middle.
     */
    private static void dpsMeterFight() {
        // The fresh world's recipe and advancement toasts sit in the same corner, and the sidebar
        // commands left their echo in the chat.
        Minecraft mc = Minecraft.getInstance();
        mc.gui.toastManager().clear();
        mc.gui.hud.getChat().clearMessages(false);
        long now = System.currentTimeMillis();
        long start = now - 24_000L;
        java.util.Random random = new java.util.Random(613L);
        int hit = 0;
        for (long t = start; t <= now; t += 200L, hit++) {
            long age = t - start;
            if (age > 11_000L && age < 14_000L) continue;
            double ramp = Math.min(1.0, 0.3 + age / 6_000.0);
            boolean crit = hit % 3 == 0;
            long amount = crit ? 3_400_000L + random.nextInt(900_000) : 900_000L + random.nextInt(1_100_000);
            net.alpaka.addons.features.dps.DpsMeter.devFeed(t, Math.round(amount * ramp), crit);
            if (hit % 5 == 0) net.alpaka.addons.features.dps.DpsMeter.devFeed(t, 373_116L, false);
        }
    }

    /** An action bar line like Hypixel's, which is up the whole time on SkyBlock. */
    private static void topCenterNotice(int bossBars) {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.notificationCorner = net.alpaka.addons.features.notification.AlpakaNotifications.TOP_CENTER;
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> {
                for (int i = 0; i < 2; i++) {
                    String id = "tour:boss" + i;
                    String command = i < bossBars
                            ? "bossbar add " + id + " \"Boss " + (i + 1) + "\""
                            : "bossbar remove " + id;
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
                    if (i < bossBars) {
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "bossbar set " + id + " players @a");
                    }
                }
            });
        }
        net.alpaka.addons.features.notification.AlpakaNotifications.send("Test Notification", "Where top-center notices sit.");
    }

    private static void healthBar(boolean centered, int absorptionMode) {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.wideHealthBarEnabled = true;
        AlpakaConfig.instance.wideHealthBarCentered = centered;
        AlpakaConfig.instance.wideHealthBarAbsorption = absorptionMode;
        AlpakaConfig.instance.inventoryHudEnabled = false;
        mc.gui.hud.getChat().clearMessages(false);
        java.util.UUID id = mc.player.getUUID();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(40.0);
            player.setHealth(30.0f);
            player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_ABSORPTION).setBaseValue(20.0);
            player.setAbsorptionAmount(8.0f);
            player.setExperienceLevels(37);
        });
    }

    private static void actionBar() {
        Minecraft.getInstance().gui.hud.setOverlayMessage(
                Component.literal("§c100/100❤     §a50❈ Defense     §b100/100✎ Mana"), false);
    }

    /** The fire pit highlight without a Blaze boss, looking at the floor ahead. */
    private static void firePitPreview() {
        Minecraft mc = Minecraft.getInstance();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        AlpakaConfig.instance.blazeFirePitsEnabled = true;
        if (!net.alpaka.addons.features.blaze.FirePitFeature.togglePreview()) {
            net.alpaka.addons.features.blaze.FirePitFeature.togglePreview();
        }
        // A clear view: nothing over the floor ahead.
        AlpakaConfig.instance.inventoryHudEnabled = false;
        mc.gui.hud.getChat().clearMessages(false);
        mc.player.setXRot(20.0f);
    }

    /** Holds the attack key on the wall. */
    private static void mineGemstones() {
        Minecraft mc = Minecraft.getInstance();
        AlpakaConfig.instance.dopamineMiningEnabled = true;
        mc.options.keyAttack.setDown(true);
    }

    private static void breakGemstone(int amount) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)) return;
        net.minecraft.core.Direction side = mc.player.getDirection().getClockWise();
        net.minecraft.core.BlockPos aimed = hit.getBlockPos();
        mc.getSingleplayerServer().execute(() -> {
            net.minecraft.server.level.ServerLevel level = mc.getSingleplayerServer().overworld();
            for (net.minecraft.core.BlockPos pos : List.of(aimed.relative(side), aimed, aimed.relative(side, -4))) {
                level.setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            level.players().getFirst().sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "\u00a7d\u00a7lPRISTINE! \u00a7fYou found \u00a7a\u2618 Flawed Jade Gemstone \u00a78x" + amount + "\u00a7f!"));
        });
    }

    /** A wall of Jade behind where the coins of the Dopamine Mining tour come up. */
    private static void placeGemstones() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        net.minecraft.core.Direction ahead = mc.player.getDirection();
        net.minecraft.core.BlockPos middle = mc.player.blockPosition().relative(ahead, 4);
        server.execute(() -> {
            for (int across = -4; across <= 4; across++) {
                for (int up = 0; up < 5; up++) {
                    server.overworld().setBlockAndUpdate(middle.relative(ahead.getClockWise(), across).above(up),
                            net.minecraft.world.level.block.Blocks.STAINED_GLASS.lime().defaultBlockState());
                }
            }
        });
    }

    /**
     * A three-by-three patch of clay in the floor ahead, and one lone block beside it, placed by the
     * integrated server so they reach the client as block updates - the way Hypixel's arrive. On the
     * other side stands a pillar like the boss's, which must stay without a column.
     */
    private static void placeFirePits() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        net.minecraft.core.BlockPos floor = mc.player.blockPosition().below();
        net.minecraft.core.Direction ahead = mc.player.getDirection();
        net.minecraft.core.Direction side = ahead.getClockWise();
        java.util.List<net.minecraft.core.BlockPos> pits = new java.util.ArrayList<>();
        for (int forward = 4; forward <= 6; forward++) {
            for (int across = -1; across <= 1; across++) {
                pits.add(floor.relative(ahead, forward).relative(side, across));
            }
        }
        pits.add(floor.relative(ahead, 5).relative(side, 3));
        for (int up = 1; up <= 4; up++) pits.add(floor.relative(ahead, 6).relative(side, -3).above(up));
        server.execute(() -> {
            net.minecraft.server.level.ServerLevel level = server.overworld();
            for (net.minecraft.core.BlockPos pos : pits) {
                level.setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.CLAY.defaultBlockState());
            }
        });
    }

    /**
     * The tour's Water Board room: grid cell 2,3 of the Catacombs, its blue terracotta in the roof's
     * north-east corner, so every position goes through a turn the way most real rooms' do.
     */
    private static final net.alpaka.addons.features.dungeon.room.RoomFrame WATER_BOARD = net.alpaka.addons.features.dungeon.room.RoomFrame.of(
            2, 3, net.alpaka.addons.features.dungeon.room.RoomFrame.centre(2) + net.alpaka.addons.features.dungeon.room.RoomFrame.HALF,
            net.alpaka.addons.features.dungeon.room.RoomFrame.centre(3) - net.alpaka.addons.features.dungeon.room.RoomFrame.HALF, 100);

    /** Where the player stood before the Water Board room: x, y, z, yaw, pitch. */
    private static double[] beforeWaterBoard = null;

    /**
     * Builds the room and puts the player at its water lever, in an F7 run by the sidebar, or takes
     * them back where they were and out of the run. Only what the solver reads is built: a floor,
     * the roof's middle and its clay corner, the seven levers, the five doors all open (real runs
     * read them so on entering; the first stop closes 0, 2 and 4), and a board with layout 1's
     * blocks where they start.
     */
    private static void waterBoardRoom(boolean build) {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        AlpakaConfig.instance.dungeonSolversEnabled = build;
        AlpakaConfig.instance.solveWaterBoard = true;
        AlpakaConfig.instance.inventoryHudEnabled = false;
        mc.gui.hud.getChat().clearMessages(false);
        String[] commands = build ? new String[]{
                "team add tourdungeon",
                "team modify tourdungeon prefix {text:\" ⏣ The Catacombs (F7)\",color:\"red\"}",
                "team join tourdungeon §9",
                "scoreboard players set §9 tour 7",
        } : new String[]{
                "scoreboard players reset §9 tour",
                "team remove tourdungeon",
        };
        if (build) {
            beforeWaterBoard = new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot()};
        } else {
            net.alpaka.addons.utils.DungeonState.reset();
        }
        double[] back = beforeWaterBoard;
        server.execute(() -> {
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            }
            if (build) {
                buildWaterBoard(server.overworld());
            } else if (back != null) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), String.format(java.util.Locale.ROOT,
                        "execute in minecraft:overworld run tp @a %.3f %.3f %.3f %.1f %.1f", back[0], back[1], back[2], back[3], back[4]));
            }
        });
        if (build) waterBoardStand(15.5, 7.5, net.minecraft.core.Direction.SOUTH);
    }

    private static void buildWaterBoard(net.minecraft.server.level.ServerLevel level) {
        net.alpaka.addons.features.dungeon.room.RoomFrame frame = WATER_BOARD;
        net.minecraft.world.level.block.state.BlockState bricks = net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState();
        for (int rx = 0; rx <= 30; rx++) {
            for (int rz = 0; rz <= 30; rz++) level.setBlock(frame.toWorld(rx, 59, rz), bricks, 2);
        }
        // Only the roof's middle, where the probe finds its height, and the corner: daylight gets in.
        level.setBlock(frame.toWorld(15, 100, 15), bricks, 2);
        level.setBlock(frame.clay(), net.minecraft.world.level.block.Blocks.DYED_TERRACOTTA.pick(net.minecraft.world.item.DyeColor.BLUE).defaultBlockState(), 2);

        java.util.Set<net.minecraft.core.BlockPos> starts = new java.util.HashSet<>();
        for (net.alpaka.addons.features.dungeon.puzzle.WaterBoardLever lever : net.alpaka.addons.features.dungeon.puzzle.WaterBoardLever.values()) {
            if (lever.representative(1) != null) starts.add(lever.representative(1));
        }
        for (int rx = 6; rx <= 24; rx++) {
            for (int y = 58; y <= 81; y++) {
                level.setBlock(frame.toWorld(rx, y, 28), bricks, 2);
                // A maze of sorts in the water's plane, open in front of the blocks set back behind it.
                boolean wall = rx == 6 || rx == 24 || (y % 4 == 0 && rx % 6 != 3);
                net.minecraft.core.BlockPos plane = new net.minecraft.core.BlockPos(rx, y, 26);
                boolean open = starts.contains(plane) || starts.contains(plane.offset(0, 0, 1));
                level.setBlock(frame.toWorld(rx, y, 26), wall && !open ? bricks : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
                level.setBlock(frame.toWorld(rx, y, 27), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            }
        }
        for (net.alpaka.addons.features.dungeon.puzzle.WaterBoardLever lever : net.alpaka.addons.features.dungeon.puzzle.WaterBoardLever.values()) {
            net.minecraft.core.BlockPos start = lever.representative(1);
            if (start != null) level.setBlock(frame.toWorld(start), waterBoardMaterial(lever), 2);
            net.minecraft.core.BlockPos at = frame.toWorld(lever.lever());
            if (!lever.isWater()) level.setBlock(at.below(), waterBoardMaterial(lever), 2);
            level.setBlock(at, net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState().setValue(
                    net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                    net.minecraft.world.level.block.state.properties.AttachFace.FLOOR), 2);
        }
        for (int door = 0; door < 5; door++) waterBoardDoor(level, door, false);
    }

    private static net.minecraft.world.level.block.state.BlockState waterBoardMaterial(net.alpaka.addons.features.dungeon.puzzle.WaterBoardLever lever) {
        return (switch (lever) {
            case COAL -> net.minecraft.world.level.block.Blocks.COAL_BLOCK;
            case GOLD -> net.minecraft.world.level.block.Blocks.GOLD_BLOCK;
            case QUARTZ -> net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK;
            case DIAMOND -> net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK;
            case EMERALD -> net.minecraft.world.level.block.Blocks.EMERALD_BLOCK;
            case TERRACOTTA -> net.minecraft.world.level.block.Blocks.TERRACOTTA;
            case WATER -> net.minecraft.world.level.block.Blocks.STONE_BRICKS;
        }).defaultBlockState();
    }

    /** Opens or closes one of the room's doors, by the index the solutions use. */
    private static void waterBoardDoor(int door, boolean closed) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null) server.execute(() -> waterBoardDoor(server.overworld(), door, closed));
    }

    private static void waterBoardDoor(net.minecraft.server.level.ServerLevel level, int door, boolean closed) {
        net.minecraft.world.level.block.state.BlockState state = closed
                ? net.minecraft.world.level.block.Blocks.WOOL.pick(net.minecraft.world.item.DyeColor.PURPLE).defaultBlockState()
                : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        for (int y = 56; y <= 57; y++) level.setBlock(WATER_BOARD.toWorld(15, y, 19 - door), state, 2);
    }

    /** The player on the room's floor at this room position, facing this way in the room. */
    private static void waterBoardStand(double rx, double rz, net.minecraft.core.Direction facing) {
        net.minecraft.client.server.IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        net.minecraft.world.phys.Vec3 at = WATER_BOARD.toWorld(new net.minecraft.world.phys.Vec3(rx, 60.0, rz));
        float yaw = WATER_BOARD.toWorld(facing).toYRot();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), String.format(java.util.Locale.ROOT,
                "execute in minecraft:overworld run tp @a %.3f %.3f %.3f %.1f %.1f", at.x, at.y, at.z, yaw, 8.0f)));
    }

    /**
     * The player in third person in an F7 run by the sidebar, glowing through the Glowing effect the
     * way Hypixel makes dungeon teammates glow; or all of that undone, out of the run.
     */
    private static void teammateGlow(boolean on) {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        mc.gui.setScreen(null);
        mc.gui.hud.getChat().clearMessages(false);
        AlpakaConfig.instance.inventoryHudEnabled = false;
        AlpakaConfig.instance.teammateClassGlowEnabled = false;
        String[] commands = on ? new String[]{
                "team add tourdungeon",
                "team modify tourdungeon prefix {text:\" ⏣ The Catacombs (F7)\",color:\"red\"}",
                "team join tourdungeon §9",
                "scoreboard players set §9 tour 7",
                "effect give @a minecraft:glowing infinite 0 true",
        } : new String[]{
                "effect clear @a minecraft:glowing",
                "scoreboard players reset §9 tour",
                "team remove tourdungeon",
        };
        server.execute(() -> {
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            }
        });
        if (on) {
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc.player.setXRot(18.0f);
        } else {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            net.alpaka.addons.features.teammateglow.TeammateClassGlow.reset();
            net.alpaka.addons.utils.DungeonState.reset();
        }
    }

    /** The aura in third person, facing away from the fire pits, nothing else on screen. */
    private static void auraPreview() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(null);
        mc.gui.hud.getChat().clearMessages(false);
        AlpakaConfig.instance.inventoryHudEnabled = false;
        AlpakaConfig.instance.auraEnabled = true;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.player.setYRot(mc.player.getYRot() + 180.0f);
        mc.player.setXRot(18.0f);
    }

    /** Third person with the custom name tag, so the camera glide's end and the tag are visible. */
    private static void thirdPerson() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(null);
        AlpakaConfig cfg = AlpakaConfig.instance;
        cfg.customNameTagEnabled = true;
        cfg.nameTagBackgroundEnabled = true;
        cfg.nameTagBackgroundOpacity = 60;
        cfg.nameTagChromaBorderEnabled = true;
        cfg.renderHandInThirdPerson = false;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
    }
}
