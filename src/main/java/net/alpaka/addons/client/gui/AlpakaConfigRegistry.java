package net.alpaka.addons.client.gui;

import java.util.Locale;
import net.alpaka.addons.features.viewmodel.SwingTrailFeature;
import net.alpaka.addons.utils.ModVersion;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.inventorybackground.InventoryBackground;
import net.alpaka.addons.features.chat.ChatTabsFeature;
import net.alpaka.addons.features.damagetags.CustomDamageTagFeature;
import net.alpaka.addons.features.etherwarp.EtherwarpOverlayFeature;
import net.alpaka.addons.features.pickaxecooldown.PickaxeCooldownFeature;
import net.alpaka.addons.features.inventoryhud.InventoryHudVisibility;
import net.alpaka.addons.features.cosmetics.AuraFeature;
import net.alpaka.addons.features.nametag.CustomNameTagFeature;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.sound.CustomSoundFeature;
import net.alpaka.addons.features.hideplayers.HidePlayersFeature;
import net.alpaka.addons.features.playerscale.PlayerScaleFeature;
import net.alpaka.addons.features.snow.SnowOverlayRenderer;
import net.alpaka.addons.utils.UpdateChecker;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class AlpakaConfigRegistry {
    private static final List<ConfigOption> OPTIONS = new ArrayList<>();
    private static final String[] CHEST_VALUE_SIDES = {"Left", "Right"};
    private static final String[] PROFIT_SCOPES = {"Session", "All Time"};
    private static final String[] PROFIT_PRICE_SIDES = {"Instant Sell", "Sell Offer"};
    private static final java.util.Map<ConfigCategory, List<ConfigOption>> CATEGORY_CACHE = new java.util.EnumMap<>(ConfigCategory.class);
    private static final String[] BOSS_MAP_MODES = {"Arena Map", "Saved Map", "Both", "Hidden"};
    private static final String[] PLAYER_ICONS = {"Heads", "Upright Heads", "Arrows"};
    private static final String[] MAP_COLORS = {"Alpaka", "Hypixel"};

    /** The version of the build the options were registered by; see {@link #refreshAfterUpdate()}. */
    private static String registeredBy;

    static {
        registerAllOptions();
        registeredBy = ModVersion.mod();
    }

    /**
     * Registers the options anew if another build is running than the one that registered them, which
     * happens when Hotwire swaps a new jar into the running game. Returns whether it did. Should the
     * new list not come together - it may need something only a start sets up - the old one stays.
     */
    static boolean refreshAfterUpdate() {
        String running = ModVersion.reread();
        if (running.equals(registeredBy)) return false;
        // Noted first, so a build whose list fails is tried once and not on every opening.
        registeredBy = running;
        List<ConfigOption> before = List.copyOf(OPTIONS);
        try {
            registerAllOptions();
        } catch (RuntimeException | LinkageError e) {
            net.alpaka.addons.AlpakaAddons.LOGGER.error("Could not rebuild the settings list for {}; it stays as it was until a restart", running, e);
            OPTIONS.clear();
            OPTIONS.addAll(before);
            buildCategoryCache();
            return false;
        } finally {
            SEARCH_CACHE.clear();
            searchCacheQuery = null;
        }
        return true;
    }

    /** The Compact Chat Window value: "Back-to-Back Only", "45 s", "1 min", "2 min 30 s". */
    private static String formatWindow(float value) {
        if (Math.round(value) == 0) return "Back-to-Back Only";
        return formatDuration(value);
    }

    /** A minutes slider whose leftmost step is Off: where its stored 0 sits on the track. */
    private static int offOr(int minutes, int off) {
        return minutes <= 0 ? off : minutes;
    }

    /** The minutes a slider whose leftmost step is Off stores: whole five minutes, 0 for Off. */
    private static int stepOrOff(float value, int off) {
        int minutes = Math.round(value / 5.0f) * 5;
        return minutes <= off ? 0 : minutes;
    }

    /** How such a slider reads: "Off", "45 min", "1 h 30 min". */
    private static String minutesOrOff(float value, int off) {
        int minutes = stepOrOff(value, off);
        return minutes == 0 ? "Off" : net.alpaka.addons.features.breakreminder.BreakClock.formatMinutes(minutes * 60_000L);
    }

    /** A slider value in seconds: "45 s", "1 min", "2 min 30 s". */
    private static String formatDuration(float value) {
        int seconds = Math.round(value);
        if (seconds < 60) return seconds + " s";
        int minutes = seconds / 60;
        int rest = seconds % 60;
        return rest == 0 ? minutes + " min" : minutes + " min " + rest + " s";
    }

    private static void registerAllOptions() {
        OPTIONS.clear();

        // The General tab is what opens first, so it holds only what a new player needs before
        // anything else: whether the mod may reach the network at all, how the mod's own menus look
        // and whether they replace vanilla's, the one place HUDs are arranged, and the way back out
        // of everything.
        OPTIONS.add(new ConfigOption("allow_api_calls", "Network Features",
                "Lets the mod go online for the mayor's slayer XP buff, the update check, SkyCofl's price history, the Profile Dashboard and the dungeon route download.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.allowApiCalls,
                v -> { AlpakaConfig.instance.allowApiCalls = v; AlpakaConfig.save(); },
                "api network internet hypixel request mayor election offline privacy allow network features"));

        OPTIONS.add(new ConfigOption("update_notifications", "Update Check",
                "Tells you in chat when a new version is out, with a button to install it. Needs Network Features.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.updateNotificationsEnabled,
                v -> { AlpakaConfig.instance.updateNotificationsEnabled = v; AlpakaConfig.save(); },
                "update new version release github download install notify check outdated update notifications"));

        OPTIONS.add(new ConfigOption("update_stream", "Update Stream",
                "Which versions the update check tells you about: full releases only, or pre-releases as well.",
                ConfigCategory.GENERAL,
                () -> (float) UpdateChecker.stream(),
                v -> { AlpakaConfig.instance.updateStream = Math.round(v); AlpakaConfig.save(); UpdateChecker.streamChanged(); },
                0.0f, (float) (UpdateChecker.STREAM_NAMES.length - 1),
                val -> UpdateChecker.STREAM_NAMES[Math.round(val)],
                "update stream channel release pre-release prerelease beta alpha snapshot test version").choices(UpdateChecker.STREAM_NAMES));

        // Duration, position and a test notice, together as one feature with the test on top.
        OPTIONS.add(new ConfigOption("Notification Customization", ConfigCategory.GENERAL));

        OPTIONS.add(new ConfigOption("notification_test", "Send Test Notification",
                "Shows a sample notification with the duration, position and sound set below.",
                ConfigCategory.GENERAL,
                "Send Test Notification",
                parent -> AlpakaNotifications.send("Test Notification",
                        "This is how a notification looks. It slides away after the duration you set."),
                "notification test preview sample try show notice"));

        OPTIONS.add(new ConfigOption("notification_hold", "Duration",
                "How long a notification stays on screen before sliding away.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.notificationHoldSeconds,
                v -> { AlpakaConfig.instance.notificationHoldSeconds = v; AlpakaConfig.save(); },
                1.0f, 15.0f, val -> String.format(Locale.ROOT, "%.1f s", val),
                "notification duration hold seconds popup toast time linger notice corner"));

        OPTIONS.add(new ConfigOption("notification_corner", "Position",
                "Where notifications appear: a corner or the top center.",
                ConfigCategory.GENERAL,
                () -> (float) AlpakaConfig.instance.notificationCorner,
                v -> { AlpakaConfig.instance.notificationCorner = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (AlpakaNotifications.CORNER_NAMES.length - 1),
                val -> AlpakaNotifications.CORNER_NAMES[Math.round(val)],
                "notification corner position bottom top left right center centre popup toast side notices").choices(AlpakaNotifications.CORNER_NAMES));

        OPTIONS.add(new ConfigOption("notification_sound", "Sound",
                "Plays a soft chime with every notification.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.notificationSound,
                v -> { AlpakaConfig.instance.notificationSound = v; AlpakaConfig.save(); },
                "notification sound chime ding audio alert popup toast notice ping"));

        OPTIONS.add(new ConfigOption("notification_sound_type", "Sound Type",
                "Which sound plays with a notification. Selecting a sound plays a preview.",
                ConfigCategory.GENERAL,
                () -> (float) AlpakaConfig.instance.notificationSoundIndex,
                v -> {
                    int index = Math.round(v);
                    if (index != AlpakaConfig.instance.notificationSoundIndex) {
                        AlpakaConfig.instance.notificationSoundIndex = index;
                        AlpakaConfig.save();
                        CustomSoundFeature.previewNotificationSound();
                    }
                },
                0.0f, (float) (AlpakaNotifications.SOUND_NAMES.length - 1),
                val -> AlpakaNotifications.SOUND_NAMES[Math.clamp(Math.round(val), 0, AlpakaNotifications.SOUND_NAMES.length - 1)],
                "notification sound type chime falling warm chord muted wood drop marimba water dull low soft choose pick")
                .choices(AlpakaNotifications.SOUND_NAMES));

        OPTIONS.add(new ConfigOption("notification_sound_volume", "Sound Volume",
                "How loud the notification chime plays.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.notificationSoundVolume,
                v -> { AlpakaConfig.instance.notificationSoundVolume = v; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                "notification sound chime volume loudness audio quiet loud percent"));


        // The menu's own typeface sits here rather than under Visuals: it changes the screen the
        // player is looking at right now, so it belongs on the tab that screen opens on.
        OPTIONS.add(new ConfigOption("menu_font", "Menu Font",
                "The typeface the Alpaka menus are written in, and the HUDs that use Smooth Font.",
                ConfigCategory.GENERAL,
                () -> (float) GuiFont.selectedIndex(),
                v -> { AlpakaConfig.instance.menuFont = Math.round(v); AlpakaConfig.save(); GuiFont.refreshChat(); },
                0.0f, (float) (GuiFont.NAMES.length - 1),
                val -> GuiFont.NAMES[Math.round(val)],
                "menu font typeface text smooth modern inter poppins varela round outfit nunito minecraft pixel gui bold").choices(GuiFont.NAMES));

        OPTIONS.add(new ConfigOption("menu_theme", "Menu Theme",
                "How the Alpaka menus look: light, dark, pure black for OLED screens, or coffee brown.",
                ConfigCategory.GENERAL,
                () -> (float) java.util.Arrays.asList(AlpakaStyle.Theme.MENU_ORDER).indexOf(AlpakaStyle.Theme.of(AlpakaConfig.instance.menuTheme)),
                v -> { AlpakaConfig.instance.menuTheme = AlpakaStyle.Theme.MENU_ORDER[Math.round(v)].ordinal(); AlpakaConfig.save(); AlpakaConfig.applyMenuTheme(); },
                0.0f, (float) (AlpakaStyle.THEME_NAMES.length - 1),
                val -> AlpakaStyle.THEME_NAMES[Math.round(val)],
                "menu theme look mode dark light white bright oled black amoled night day appearance gui colors alpaka cappuccino coffee brown espresso mocha warm").choices(AlpakaStyle.THEME_NAMES));

        OPTIONS.add(new ConfigOption("menu_animations", "Menu Animations",
                "Smooth transitions in the config and other Alpaka menus: Off snaps immediately, Fast is snappier, Smooth eases gently.",
                ConfigCategory.GENERAL,
                () -> (float) MenuAnimations.Mode.of(AlpakaConfig.instance.menuAnimations).menuIndex(),
                v -> { AlpakaConfig.instance.menuAnimations = MenuAnimations.Mode.MENU_ORDER[Math.round(v)].ordinal(); AlpakaConfig.save(); },
                0.0f, (float) (MenuAnimations.NAMES.length - 1),
                val -> MenuAnimations.NAMES[Math.round(val)],
                "menu animations off fast smooth motion transitions ease slide fade gui config design").choices(MenuAnimations.NAMES));

        // How the HUDs look, chat and scoreboard included: main switches for the blurred panel and
        // the menu font, and the one blur strength they share. Each HUD's own switches sit in its
        // settings; see registerHudStyleToggles.
        OPTIONS.add(new ConfigOption("HUD Style", ConfigCategory.GENERAL));

        OPTIONS.add(new ConfigOption("hud_blur_strength", "Blur Strength",
                "How strongly the world is blurred behind every blurred panel, the command wheel's included.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.chatBlurStrength,
                v -> { AlpakaConfig.instance.chatBlurStrength = v; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> val == 0.0f ? "Off (0%)" : String.format(Locale.ROOT, "%.0f%%", val),
                "blur strength radius amount intensity frosted glass background lighter clearer sharp"));

        OPTIONS.add(new ConfigOption("hud_blur_all", "Blur",
                "Main switch for the blurred panels behind the HUDs, chat and scoreboard included. Each HUD also has its own Blur switch.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.hudBlurAll,
                v -> { AlpakaConfig.instance.hudBlurAll = v; AlpakaConfig.save(); },
                "blur blurred background panel glass frosted rounded shadow hud all main own settings"));

        OPTIONS.add(new ConfigOption("hud_smooth_font_all", "Smooth Font",
                "Main switch for writing the HUDs in the Menu Font. Each HUD also has its own Smooth Font switch.",
                ConfigCategory.GENERAL,
                () -> AlpakaConfig.instance.hudSmoothFontAll,
                v -> { AlpakaConfig.instance.hudSmoothFontAll = v; AlpakaConfig.save(); GuiFont.refreshChat(); },
                "smooth font menu font typeface text nunito hud all main own settings"));

        OPTIONS.add(ConfigOption.color("menu_accent_color", "Menu Accent Color",
                "The highlight color of every Alpaka menu.",
                ConfigCategory.GENERAL,
                c -> c.menuAccentColor,
                v -> { AlpakaConfig.instance.menuAccentColor = v; AlpakaConfig.save(); },
                "menu accent color theme custom picker border highlight gui teal gold cyan red green blue"));

        // Setup & Reset: the onboarding again and the two big switches, one feature with three buttons.
        // Disable All Features stays last: it is the one a player is least likely to want.
        OPTIONS.add(new ConfigOption("Setup & Reset", ConfigCategory.GENERAL));

        OPTIONS.add(new ConfigOption("show_onboarding", "Show Onboarding",
                "Opens the welcome and setup steps again.",
                ConfigCategory.GENERAL,
                "Show Onboarding",
                parent -> {
                    // The onboarding ends in the mod's menu. Pressed in OneConfig's menu, that is a
                    // fresh one, which goes back to OneConfig when it is closed.
                    net.alpaka.addons.client.AlpakaConfigScreen menu =
                            parent instanceof net.alpaka.addons.client.AlpakaConfigScreen own
                                    ? own : new net.alpaka.addons.client.AlpakaConfigScreen(parent);
                    net.minecraft.client.Minecraft.getInstance().gui.setScreen(
                            new net.alpaka.addons.client.onboarding.OnboardingScreen(menu));
                },
                "onboarding welcome setup intro tour start again first time theme animations recommended fresh"));

        OPTIONS.add(new ConfigOption("reset_all_settings", "Reset All Settings",
                "Puts every setting of the mod back to its default, after asking first.",
                ConfigCategory.GENERAL,
                "Reset All Settings",
                parent -> {
                    AlpakaConfig.resetToDefaults();
                    net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.stopAll();
                    net.alpaka.addons.client.AlpakaKeyBinds.applyAll();
                    GuiFont.refreshChat();
                },
                "reset all settings default defaults factory restore clear confirm prompt confirmation")
                .confirm("Reset All Settings",
                        "Puts every setting of Alpaka Addons back to its default, HUD positions, keys, Command Wheel commands and Inventory Buttons included. "
                                + "Slayer stats, terminal best times, viewmodel presets, saved colors, chat filters, aliases, key shortcuts "
                                + "and your SkyKings key are kept. This cannot be undone.",
                        "Reset All", true));

        OPTIONS.add(new ConfigOption("disable_all_features", "Disable All Features",
                "Turns off every feature of the mod, after asking first.",
                ConfigCategory.GENERAL,
                "Disable All Features",
                parent -> {
                    AlpakaConfig.instance.disableAllFeatures();
                    net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.stopAll();
                },
                "disable all features turn off reset everywhere confirm prompt disables confirmation")
                .confirm("Disable All Features",
                        "Turns off every feature of Alpaka Addons. Their settings stay, but which features "
                                + "were on is not remembered. This cannot be undone.",
                        "Disable All", true));

        // --- 1. VISUALS & RENDERING ---

        OPTIONS.add(new ConfigOption("World & Mobs", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("fullbright", "Fullbright",
                "Lights up the whole world at full brightness, no torches needed.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.fullbrightEnabled,
                v -> { AlpakaConfig.instance.fullbrightEnabled = v; AlpakaConfig.save(); },
                "gamma brightness light fullbright vision enables maximum everywhere torches"));

        OPTIONS.add(new ConfigOption("clean_blaze", "Clean Blaze",
                "Hides visual clutter in the Blaze slayer's zones, on SkyBlock only.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.cleanBlazeEnabled,
                v -> { AlpakaConfig.instance.cleanBlazeEnabled = v; AlpakaConfig.save(); },
                "blaze smoke particles fire nametag clear view slayer inferno crimson clears noise zones"));

        OPTIONS.add(new ConfigOption("clean_blaze_parts", "Clean Blaze Parts",
                "Pick what Clean Blaze hides.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Flame, Smoke & Lava Particles",
                                () -> AlpakaConfig.instance.cleanBlazeParticles,
                                v -> { AlpakaConfig.instance.cleanBlazeParticles = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Potion & Magic Particles",
                                () -> AlpakaConfig.instance.cleanBlazeEffectParticles,
                                v -> { AlpakaConfig.instance.cleanBlazeEffectParticles = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Attunement Dust",
                                () -> AlpakaConfig.instance.cleanBlazeAttunementDust,
                                v -> { AlpakaConfig.instance.cleanBlazeAttunementDust = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Wisp Pet Pools",
                                () -> AlpakaConfig.instance.cleanBlazeWispPools,
                                v -> { AlpakaConfig.instance.cleanBlazeWispPools = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Fire on Blazes & Demons",
                                () -> AlpakaConfig.instance.cleanBlazeFire,
                                v -> { AlpakaConfig.instance.cleanBlazeFire = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Fireballs",
                                () -> AlpakaConfig.instance.cleanBlazeFireballs,
                                v -> { AlpakaConfig.instance.cleanBlazeFireballs = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Lightning",
                                () -> AlpakaConfig.instance.cleanBlazeLightning,
                                v -> { AlpakaConfig.instance.cleanBlazeLightning = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Name Tags",
                                () -> AlpakaConfig.instance.cleanBlazeNameTags,
                                v -> { AlpakaConfig.instance.cleanBlazeNameTags = v; AlpakaConfig.save(); })
                ),
                "blaze flame smoke angry villager lava drip particles potion effect swirl enchant enchanting glyph ender portal witch spell attunement dust ashen spirit crystal auric hellion shield wisp pet pool extinguish water cloud trail heal fire burning overlay fireball projectile lightning bolt flash thunder nametag name tag health smoldering miniboss demon clean hide"));

        OPTIONS.add(new ConfigOption("stop_blaze_spinning", "Stop Blaze Spinning",
                "Stops blaze rods from spinning around blaze mobs.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.stopBlazeSpinning,
                v -> { AlpakaConfig.instance.stopBlazeSpinning = v; AlpakaConfig.save(); },
                "blaze rods spin spinning rotation animation stop mob"));

        OPTIONS.add(new ConfigOption("clean_blaze_sounds", "Muted Sounds",
                "Pick what Clean Blaze mutes during a Blaze quest. Menu and mod sounds still play.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Blazes & Demons",
                                () -> AlpakaConfig.instance.cleanBlazeMuteBlazes,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteBlazes = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Fireballs & Ghasts",
                                () -> AlpakaConfig.instance.cleanBlazeMuteFireballs,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteFireballs = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Vanquishers",
                                () -> AlpakaConfig.instance.cleanBlazeMuteVanquishers,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteVanquishers = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Explosions & Flares",
                                () -> AlpakaConfig.instance.cleanBlazeMuteExplosions,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteExplosions = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Ferocity & Hits",
                                () -> AlpakaConfig.instance.cleanBlazeMuteFerocity,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteFerocity = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Fire, Lava & Lightning",
                                () -> AlpakaConfig.instance.cleanBlazeMuteFireLava,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteFireLava = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("All Other World Sounds",
                                () -> AlpakaConfig.instance.cleanBlazeMuteOtherSounds,
                                v -> { AlpakaConfig.instance.cleanBlazeMuteOtherSounds = v; AlpakaConfig.save(); })
                ),
                "mute silence quiet blaze slayer noise audio sound ghast fireball vanquisher wither skull shoot explosion explode pillar ferocity demon quazii typhoeus wither skeleton pigman piglin fire lava lightning thunder flare firework hit crit sweep damage hurt immolate world"));

        OPTIONS.add(new ConfigOption("blaze_fire_pits", "Fire Pit Highlight",
                "Marks the fire pits on the floor with a glowing column during your Blaze slayer boss.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.blazeFirePitsEnabled,
                v -> { AlpakaConfig.instance.blazeFirePitsEnabled = v; AlpakaConfig.save(); },
                "blaze slayer fire pit pits clay terracotta floor flames aura highlight inferno demonlord boss warning"));

        OPTIONS.add(ConfigOption.color("blaze_fire_pit_color", "Fire Pit Color",
                "Color of the fire pit column.",
                ConfigCategory.VISUALS,
                c -> c.blazeFirePitColor,
                v -> { AlpakaConfig.instance.blazeFirePitColor = v; AlpakaConfig.save(); },
                "blaze slayer fire pit pits highlight column aura color colour picker"));

        OPTIONS.add(new ConfigOption("hide_hurt_overlay", "Hide Damage Flash",
                "Hides the red flash on mobs and players when they take a hit.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hideHurtOverlayEnabled,
                v -> { AlpakaConfig.instance.hideHurtOverlayEnabled = v; AlpakaConfig.save(); },
                "hurt damage red flash tint overlay hit mob entity hide"));

        OPTIONS.add(new ConfigOption("hide_mob_deaths", "Hide Mob Deaths",
                "Makes mobs and their name tags vanish the moment they die instead of tipping over first.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hideMobDeathsEnabled,
                v -> { AlpakaConfig.instance.hideMobDeathsEnabled = v; AlpakaConfig.save(); },
                "hide mob death deaths animation tip over fall corpse vanish instant remove"));

        OPTIONS.add(new ConfigOption("hide_mob_death_smoke", "Hide Death Smoke",
                "Removes the puff of smoke a dead mob leaves behind as well.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hideMobDeathSmoke,
                v -> { AlpakaConfig.instance.hideMobDeathSmoke = v; AlpakaConfig.save(); },
                "hide mob death smoke poof particles cloud puff"));

        OPTIONS.add(new ConfigOption("hide_visual_clutter", "Hide Visual Clutter",
                "Hides effects that clutter the screen and cost frames. Each one has its own switch.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hideVisualClutter,
                v -> { AlpakaConfig.instance.hideVisualClutter = v; AlpakaConfig.save(); },
                "hide visual clutter performance fps lag particles effects explosions falling blocks fireworks experience orbs xp dragon arrows lightning fire burning"));
        OPTIONS.add(new ConfigOption("hide_clutter_burning_entities", "Burning Entities",
                "The flames on burning mobs and players, and on yourself in third person.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterBurningEntities,
                v -> { AlpakaConfig.instance.clutterBurningEntities = v; AlpakaConfig.save(); },
                "hide burning entities entity mob player fire flame flames burn on fire overlay boss blaze"));
        OPTIONS.add(new ConfigOption("hide_clutter_explosions", "Explosions",
                "The flash, smoke and debris of explosions, like Hyperion, Bonzo's Staff, TNT and creepers.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterExplosions,
                v -> { AlpakaConfig.instance.clutterExplosions = v; AlpakaConfig.save(); },
                "hide explosion explosions explode tnt creeper hyperion wither impact implosion bonzo particles flash cloud smoke"));
        OPTIONS.add(new ConfigOption("hide_clutter_lightning", "Lightning",
                "Lightning bolts and the flash of the sky they cause, everywhere. The thunder stays.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterLightning,
                v -> { AlpakaConfig.instance.clutterLightning = v; AlpakaConfig.save(); },
                "hide lightning bolt bolts strike thunder flash sky storm blitz"));
        OPTIONS.add(new ConfigOption("hide_clutter_falling_blocks", "Falling Blocks",
                "Blocks flying through the air, like the gold of Molten Wave. What they hit is decided by the server either way.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterFallingBlocks,
                v -> { AlpakaConfig.instance.clutterFallingBlocks = v; AlpakaConfig.save(); },
                "hide falling blocks block entity sand gravel molten wave midas staff seismic wave debris"));
        OPTIONS.add(new ConfigOption("hide_clutter_hit_particles", "Hit Particles",
                "The sparks of critical and enchanted hits, and the sparkle trail behind fully drawn arrows.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterHitParticles,
                v -> { AlpakaConfig.instance.clutterHitParticles = v; AlpakaConfig.save(); },
                "hide hit particles crit critical enchanted sparks magic stars arrow trail terminator"));
        OPTIONS.add(new ConfigOption("hide_clutter_fireworks", "Fireworks",
                "The bursts of firework rockets, with their sound.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterFireworks,
                v -> { AlpakaConfig.instance.clutterFireworks = v; AlpakaConfig.save(); },
                "hide fireworks firework rocket burst explosion stars sparkle"));
        OPTIONS.add(new ConfigOption("hide_clutter_experience_orbs", "Experience Orbs",
                "Experience orbs on the ground, like the ones from Experience Bottles, and their pickup sound. The experience still counts.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterExperienceOrbs,
                v -> { AlpakaConfig.instance.clutterExperienceOrbs = v; AlpakaConfig.save(); },
                "hide experience orbs xp exp bottle orb green ground"));
        OPTIONS.add(new ConfigOption("hide_clutter_dragon_death", "Dragon Death",
                "A dying Ender Dragon with its light rays and explosions, in the End and in Master Mode 7.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterDragonDeath,
                v -> { AlpakaConfig.instance.clutterDragonDeath = v; AlpakaConfig.save(); },
                "hide ender dragon death animation rays beams light explosion end m7 wither king"));
        OPTIONS.add(new ConfigOption("hide_clutter_attached_arrows", "Attached Arrows",
                "Arrows stuck in players and in the ground. Arrows in flight stay.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.clutterAttachedArrows,
                v -> { AlpakaConfig.instance.clutterAttachedArrows = v; AlpakaConfig.save(); },
                "hide attached stuck arrows arrow body player ground wall block bow pincushion"));

        OPTIONS.add(new ConfigOption("hide_players", "Hide Players",
                "Hides other players standing close to you on SkyBlock, or makes them see-through. Only for you; they can still be hit.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hidePlayersEnabled,
                v -> { AlpakaConfig.instance.hidePlayersEnabled = v; AlpakaConfig.save(); },
                "hide players other near nearby close around me crowd invisible vanish odin"));
        OPTIONS.add(new ConfigOption("hide_players_distance", "Distance",
                "How close another player has to be to be hidden, in blocks.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hidePlayersDistance,
                v -> { AlpakaConfig.instance.hidePlayersDistance = HidePlayersFeature.snapDistance(v); AlpakaConfig.save(); },
                HidePlayersFeature.MIN_DISTANCE, HidePlayersFeature.MAX_DISTANCE,
                val -> String.format(Locale.ROOT, "%.1f blocks", val),
                "hide players distance range radius blocks near close"));
        OPTIONS.add(new ConfigOption("hide_players_transparent", "See-Through Instead",
                "Draws those players as a faint ghost instead of hiding them. Their armor and held items are left out.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hidePlayersTransparent,
                v -> { AlpakaConfig.instance.hidePlayersTransparent = v; AlpakaConfig.save(); },
                "hide players transparent translucent see through ghost faint opacity alpha"));
        OPTIONS.add(new ConfigOption("hide_players_opacity", "Opacity",
                "How strongly a see-through player still shows.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hidePlayersOpacity * 100.0f,
                v -> { AlpakaConfig.instance.hidePlayersOpacity = HidePlayersFeature.snapOpacity(v); AlpakaConfig.save(); },
                HidePlayersFeature.MIN_OPACITY * 100.0f, HidePlayersFeature.MAX_OPACITY * 100.0f,
                val -> String.format(Locale.ROOT, "%.0f%%", val),
                "hide players opacity transparency alpha strength ghost"));

        OPTIONS.add(new ConfigOption("Camera", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("render_hand_third_person", "First-Person Hand in F5",
                "Draws your first-person hand and item in the third-person back view too.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.renderHandInThirdPerson,
                v -> { AlpakaConfig.instance.renderHandInThirdPerson = v; AlpakaConfig.save(); },
                "hand view third person render"));

        OPTIONS.add(new ConfigOption("disable_front_perspective", "Disable Front Perspective",
                "Makes F5 skip the front view and switch only between first and third person.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.disableFrontPerspective,
                v -> { AlpakaConfig.instance.disableFrontPerspective = v; AlpakaConfig.save(); },
                "disable front perspective skip view f5 third person first person camera 1st 3rd toggles"));

        OPTIONS.add(new ConfigOption("zoom", "Zoom",
                "Zooms in while you hold the Zoom key, or from one press to the next with Toggle Zoom.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.zoomEnabled,
                v -> { AlpakaConfig.instance.zoomEnabled = v; AlpakaConfig.save(); },
                "zoom optifine spyglass binoculars magnify fov camera scroll hold"));

        OPTIONS.add(ConfigOption.keybind("zoom_key", "Key",
                "The key to hold for zooming. Unbound by default.",
                ConfigCategory.VISUALS,
                () -> net.alpaka.addons.features.zoom.ZoomFeature.ZOOM_KEY,
                "zoom optifine"));

        OPTIONS.add(new ConfigOption("zoom_toggle", "Toggle Zoom",
                "Press the key once to zoom in and again to zoom out, instead of holding it.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.zoomToggleMode,
                v -> { AlpakaConfig.instance.zoomToggleMode = v; AlpakaConfig.save(); },
                "zoom toggle hold press mode sticky"));

        OPTIONS.add(new ConfigOption("zoom_amount", "Zoom Amount",
                "How far the zoom goes in at first.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.zoomAmount,
                v -> { AlpakaConfig.instance.zoomAmount = Math.round(v * 2.0f) / 2.0f; AlpakaConfig.save(); },
                1.5f, 20.0f, val -> String.format(Locale.ROOT, "%.1fx", val),
                "zoom amount factor strength level how far magnification fov"));

        OPTIONS.add(new ConfigOption("zoom_scroll", "Scroll to Zoom",
                "Scrolling while zoomed zooms further in or out instead of changing the hotbar slot.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.zoomScrollEnabled,
                v -> { AlpakaConfig.instance.zoomScrollEnabled = v; AlpakaConfig.save(); },
                "zoom scroll wheel mouse adjust further in out hotbar"));

        OPTIONS.add(new ConfigOption("zoom_animation", "Animation",
                "How the view moves in and out: at once, easing smoothly, or with a little bounce.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.zoomAnimation,
                v -> { AlpakaConfig.instance.zoomAnimation = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.zoom.ZoomFeature.ANIMATIONS.length - 1),
                val -> net.alpaka.addons.features.zoom.ZoomFeature.ANIMATIONS[Math.round(val)],
                "zoom animation effect smooth instant bouncy spring ease transition")
                .choices(net.alpaka.addons.features.zoom.ZoomFeature.ANIMATIONS));

        OPTIONS.add(new ConfigOption("zoom_animation_duration", "Animation Duration",
                "How long zooming in or out takes. Has no effect with the Instant animation.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.zoomAnimationMs,
                v -> { AlpakaConfig.instance.zoomAnimationMs = Math.round(v / 10.0f) * 10; AlpakaConfig.save(); },
                50.0f, 1000.0f, val -> String.format(Locale.ROOT, "%d ms", Math.round(val)),
                "zoom animation duration speed smoothness time ms slow fast"));

        OPTIONS.add(new ConfigOption("zoom_cinematic_camera", "Cinematic Camera",
                "Smooths the mouse while zoomed, like vanilla's cinematic camera.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.zoomCinematicCamera,
                v -> { AlpakaConfig.instance.zoomCinematicCamera = v; AlpakaConfig.save(); },
                "zoom cinematic camera smooth mouse f8 optifine"));

        OPTIONS.add(new ConfigOption("zoom_reduce_sensitivity", "Lower Sensitivity",
                "Slows the mouse down with the zoom, so aiming feels the same zoomed in.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.zoomReduceSensitivity,
                v -> { AlpakaConfig.instance.zoomReduceSensitivity = v; AlpakaConfig.save(); },
                "zoom mouse sensitivity slow aim precise reduce"));

        OPTIONS.add(new ConfigOption("Interfaces", ConfigCategory.VISUALS));

        // Darkening, fade-in and picture are one feature, built from this header (ConfigTree).
        OPTIONS.add(new ConfigOption("Container Background", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("container_bg_opacity", "Darkening",
                "How dark the background behind container menus is. Vanilla is 75%. A chosen picture takes its place.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.containerBgOpacity * 100.0f,
                v -> { AlpakaConfig.instance.containerBgOpacity = v / 100.0f; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> val == 0.0f ? "Off (0%)" : String.format(Locale.ROOT, "%.0f%%", val),
                "container background darkening opacity overlay tint inventory chest GUI darkening guis disabled off"));

        OPTIONS.add(new ConfigOption("container_bg_fade_in", "Fade-In",
                "Fades in the background when a container opens.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.containerBgFadeInEnabled,
                v -> { AlpakaConfig.instance.containerBgFadeInEnabled = v; AlpakaConfig.save(); },
                "container background fade in smooth transition gui smoothly opening guis"));

        OPTIONS.add(new ConfigOption("container_bg_fade_duration", "Fade-In Duration",
                "How long the background takes to fade in.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.containerBgFadeInDurationMs,
                v -> { AlpakaConfig.instance.containerBgFadeInDurationMs = Math.round(v); AlpakaConfig.save(); },
                50.0f, 1000.0f, val -> String.format(Locale.ROOT, "%d ms", Math.round(val)),
                "container background fade speed duration time ms transition container fade speed"));

        OPTIONS.add(new ConfigOption("inventory_background", "Custom Image",
                "Shows a picture of your choice behind your inventory and every other container, in place of the darkening.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryBackgroundEnabled,
                v -> {
                    AlpakaConfig.instance.inventoryBackgroundEnabled = v;
                    AlpakaConfig.save();
                    if (v) InventoryBackground.preload();
                    else InventoryBackground.unload();
                },
                "inventory background image picture wallpaper custom png jpg photo container chest gui backdrop"));

        OPTIONS.add(new ConfigOption("inventory_background_image", "Image",
                "Which picture is shown: one of your saved pictures, or one your resource pack brings.",
                ConfigCategory.VISUALS,
                () -> (float) InventoryBackground.choiceIndex(),
                v -> InventoryBackground.choose(Math.round(v)),
                0.0f, 9999.0f, val -> InventoryBackground.choiceNames()[Math.max(0, Math.min(InventoryBackground.choiceNames().length - 1, Math.round(val)))],
                "inventory background image picture switch select saved resource pack texture pack").choices(InventoryBackground::choiceNames));

        OPTIONS.add(new ConfigOption("inventory_background_add", "Add Image",
                "Pick a PNG or JPG from your computer. A copy is saved, so you can switch back to it later.",
                ConfigCategory.VISUALS,
                "Choose File",
                parent -> InventoryBackground.addImage(),
                "inventory background image picture file choose select browse png jpg upload add"));

        OPTIONS.add(new ConfigOption("inventory_background_remove", "Remove Image",
                "Deletes the selected picture from your saved pictures.",
                ConfigCategory.VISUALS,
                "Remove",
                parent -> InventoryBackground.removeCurrent(),
                "inventory background image picture delete remove")
                .confirm("Remove Image", "Delete the selected picture from your saved pictures?", "Remove", true));

        OPTIONS.add(new ConfigOption("inventory_background_folder", "Saved Pictures Folder",
                "Opens the folder with your saved pictures. PNG and JPG files you put there show up in the list.",
                ConfigCategory.VISUALS,
                "Open Folder",
                parent -> InventoryBackground.openFolder(),
                "inventory background image picture folder directory files open"));

        OPTIONS.add(new ConfigOption("inventory_background_opacity", "Image Opacity",
                "How visible the picture is. Lower lets the game show through.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryBackgroundOpacity * 100.0f,
                v -> { AlpakaConfig.instance.inventoryBackgroundOpacity = v / 100.0f; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> String.format(Locale.ROOT, "%.0f%%", val),
                "inventory background image opacity transparency alpha see through visible"));

        // The id keeps its old name so existing configs and search links still find the option.
        OPTIONS.add(new ConfigOption("inventory_snow", "Inventory Particles",
                "Lets particles drift over container screens, like chests and your inventory.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventorySnowEnabled,
                v -> { AlpakaConfig.instance.inventorySnowEnabled = v; AlpakaConfig.save(); },
                "snow winter effect gui inventory snowflakes particles fireflies ash cherry petals leaves autumn enchanting glyphs rain"));

        OPTIONS.add(new ConfigOption("inventory_particle_type", "Particle Type",
                "Which particles drift over container screens.",
                ConfigCategory.VISUALS,
                () -> (float) SnowOverlayRenderer.clampType(AlpakaConfig.instance.inventoryParticleType),
                v -> { AlpakaConfig.instance.inventoryParticleType = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (SnowOverlayRenderer.TYPE_NAMES.length - 1),
                val -> SnowOverlayRenderer.TYPE_NAMES[SnowOverlayRenderer.clampType(Math.round(val))],
                "inventory particle type kind snowflakes fireflies ash snow embers cherry petals blossom falling leaves autumn fall enchanting glyphs runes enchant rain").choices(SnowOverlayRenderer.TYPE_NAMES));

        OPTIONS.add(new ConfigOption("inventory_snow_speed", "Particle Speed",
                "How fast the particles move.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventorySnowSpeed,
                v -> { AlpakaConfig.instance.inventorySnowSpeed = v; AlpakaConfig.save(); },
                0.1f, 5.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "snow speed animation winter velocity particles snow fall speed"));

        OPTIONS.add(new ConfigOption("inventory_snow_amount", "Particle Amount",
                "How many particles are on screen at once.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventorySnowAmount,
                v -> { AlpakaConfig.instance.inventorySnowAmount = v; AlpakaConfig.save(); },
                SnowOverlayRenderer.MIN_AMOUNT, SnowOverlayRenderer.MAX_AMOUNT,
                val -> String.format(Locale.ROOT, "%.2fx", val),
                "snow amount count density number flakes winter more less particles snowflake amount"));

        OPTIONS.add(new ConfigOption("scrollable_tooltips", "Scrollable Tooltips",
                "Lets the mouse wheel scroll a tooltip that is taller than the screen.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.scrollableTooltipsEnabled,
                v -> { AlpakaConfig.instance.scrollableTooltipsEnabled = v; AlpakaConfig.save(); },
                "tooltip scroll wheel long tall item lore overflow cut off screen"));

        OPTIONS.add(new ConfigOption("scrollable_tooltips_always", "Always Scrollable",
                "Lets the wheel move every tooltip, even one that fits on screen.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.scrollableTooltipsAlways,
                v -> { AlpakaConfig.instance.scrollableTooltipsAlways = v; AlpakaConfig.save(); },
                "tooltip scroll always short fits move wheel"));

        OPTIONS.add(new ConfigOption("scrollable_tooltips_speed", "Scroll Speed",
                "How far one notch of the wheel moves a tooltip.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.scrollableTooltipsSpeed,
                v -> { AlpakaConfig.instance.scrollableTooltipsSpeed = (float) Math.round(v); AlpakaConfig.save(); },
                4.0f, 40.0f, val -> Math.round(val) + " px",
                "tooltip scroll speed step distance wheel fast slow"));

        OPTIONS.add(new ConfigOption("scrollable_tooltips_smooth", "Smooth Scrolling",
                "Makes the tooltip glide instead of jumping.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.scrollableTooltipsSmooth,
                v -> { AlpakaConfig.instance.scrollableTooltipsSmooth = v; AlpakaConfig.save(); },
                "tooltip scroll smooth glide animation glides jumping"));

        OPTIONS.add(new ConfigOption("scrollable_tooltips_invert", "Invert Direction",
                "Makes wheel down move the tooltip down instead of reading further down it.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.scrollableTooltipsInvert,
                v -> { AlpakaConfig.instance.scrollableTooltipsInvert = v; AlpakaConfig.save(); },
                "tooltip scroll invert reverse direction natural"));

        OPTIONS.add(new ConfigOption("persistent_item_name", "Keep Item Name Visible",
                "Keeps the held item's name above the hotbar from fading out.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.persistentItemNameEnabled,
                v -> { AlpakaConfig.instance.persistentItemNameEnabled = v; AlpakaConfig.save(); },
                "item name hotbar held tool highlight fade permanent always show no longer fades"));

        OPTIONS.add(new ConfigOption("old_master_stars", "Old Master Stars",
                "Master stars turn the stars red again, as they used to, instead of a number behind them. In tooltips and above the hotbar.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.oldMasterStarsEnabled,
                v -> { AlpakaConfig.instance.oldMasterStarsEnabled = v; AlpakaConfig.save(); },
                "master stars red dungeon star number revert old item name tooltip hotbar"));

        OPTIONS.add(new ConfigOption("storage_preview", "Storage Preview",
                "Hovering a backpack or ender chest page in the Storage menu shows what is inside. Each one has to be opened once first. With the key below, a preview stays on screen so its items can be hovered.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.storagePreviewEnabled,
                v -> { AlpakaConfig.instance.storagePreviewEnabled = v; AlpakaConfig.save(); },
                "storage preview backpack ender chest enderchest page contents hover tooltip items storage menu"));

        OPTIONS.add(ConfigOption.keybind("storage_preview_freeze_key", "Key",
                "Press it while a preview is shown to keep it on screen, then hover its items to see their tooltips. Press it again to let go. Unbound by default.",
                ConfigCategory.VISUALS,
                () -> net.alpaka.addons.features.storagepreview.StoragePreviewFreeze.KEY,
                "storage preview freeze hold pin lock key hotkey bind tooltip items"));

        OPTIONS.add(new ConfigOption("skyblock_inventory", "SkyBlock Inventory",
                "Makes your inventory fit SkyBlock: your equipment and pet next to your character, and no recipe book or crafting grid. Only on SkyBlock.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.skyblockInventoryEnabled,
                v -> { AlpakaConfig.instance.skyblockInventoryEnabled = v; AlpakaConfig.save(); },
                "skyblock inventory equipment necklace cloak belt gloves bracelet recipe book crafting grid hide skin character"));

        OPTIONS.add(new ConfigOption("skyblock_inventory_equipment", "Show Equipment",
                "Your necklace, cloak, belt and gloves in a column right of your character. Hypixel only shows them in its menus, so this is what Stats & Equipment, Loadouts or the equipment wardrobe last showed, or a right-click that equipped a piece. After a loadout it shows the pieces the Loadouts menu last listed for it. A slot not known shows a question mark; click it to open Stats & Equipment.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.skyblockInventoryShowEquipment,
                v -> { AlpakaConfig.instance.skyblockInventoryShowEquipment = v; AlpakaConfig.save(); },
                "equipment necklace cloak belt gloves bracelet worn column next to character skin stats loadout wardrobe"));

        OPTIONS.add(new ConfigOption("skyblock_inventory_pet_slot", "Replace Offhand with Pet",
                "SkyBlock has no use for the offhand, so the pet you have out takes its slot. Click it to open your pets. The offhand comes back while something is in it.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.skyblockInventoryPetSlot,
                v -> { AlpakaConfig.instance.skyblockInventoryPetSlot = v; AlpakaConfig.save(); },
                "pet offhand off hand shield slot replace active summoned pet head"));

        OPTIONS.add(new ConfigOption("skyblock_inventory_hide_recipe_book", "Hide Recipe Book",
                "Removes the recipe book and its button. Your recipe book setting is kept for everywhere else.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.skyblockInventoryHideRecipeBook,
                v -> { AlpakaConfig.instance.skyblockInventoryHideRecipeBook = v; AlpakaConfig.save(); },
                "recipe book button green hide remove crafting recipes"));


        OPTIONS.add(new ConfigOption("wide_health_bar", "Wide Health Bar",
                "Hides the hunger and armor bars and joins both heart rows into one long row.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.wideHealthBarEnabled,
                v -> { AlpakaConfig.instance.wideHealthBarEnabled = v; AlpakaConfig.save(); },
                "health hearts hunger food armor bar hide long wide single row absorption hotbar skyblock life"));

        OPTIONS.add(new ConfigOption("wide_health_bar_centered", "Center Health Bar",
                "Puts the hearts in one unbroken row over the middle of the hotbar. The level number moves onto the XP bar.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.wideHealthBarCentered,
                v -> { AlpakaConfig.instance.wideHealthBarCentered = v; AlpakaConfig.save(); },
                "center centre health bar hearts middle row unbroken level xp experience"));

        OPTIONS.add(new ConfigOption("wide_health_bar_absorption", "Absorption Hearts",
                "Where absorption hearts go: a row of their own, in gold on the first hearts (used up first), or hidden.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.wideHealthBarAbsorption,
                v -> { AlpakaConfig.instance.wideHealthBarAbsorption = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.healthbar.WideHealthBarFeature.ABSORPTION_NAMES.length - 1),
                val -> net.alpaka.addons.features.healthbar.WideHealthBarFeature.ABSORPTION_NAMES[Math.round(val)],
                "absorption hearts gold golden yellow hide merge health row gold over health on hearts own row")
                .choices(net.alpaka.addons.features.healthbar.WideHealthBarFeature.ABSORPTION_NAMES));

        OPTIONS.add(new ConfigOption("hit_markers", "Hit Markers",
                "A small X flashes around the crosshair when your hit lands: white for a hit, its own color for a crit, red for a kill. Counts your swings, your arrows and your damaging right-click abilities.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitMarkersEnabled,
                v -> { AlpakaConfig.instance.hitMarkersEnabled = v; AlpakaConfig.save(); },
                "hit marker hitmarker crosshair x hit confirm crit critical kill confirm shooter fps combat damage feedback"));

        OPTIONS.add(new ConfigOption("hit_marker_size", "Size",
                "How big the X is. Crits and kills are a pixel bigger.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.hitMarkerSize,
                v -> { AlpakaConfig.instance.hitMarkerSize = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.hitmarker.HitMarkerFeature.SIZE_NAMES.length - 1),
                val -> net.alpaka.addons.features.hitmarker.HitMarkerFeature.SIZE_NAMES[Math.round(val)],
                "hit marker size small normal large huge big scale")
                .choices(net.alpaka.addons.features.hitmarker.HitMarkerFeature.SIZE_NAMES));

        OPTIONS.add(new ConfigOption("hit_marker_duration", "Duration",
                "How long the marker stays after a hit. A kill stays half as long again.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.hitMarkerDurationMs,
                v -> { AlpakaConfig.instance.hitMarkerDurationMs = Math.round(v / 10.0f) * 10; AlpakaConfig.save(); },
                (float) net.alpaka.addons.features.hitmarker.HitMarkerFeature.MIN_DURATION_MS,
                (float) net.alpaka.addons.features.hitmarker.HitMarkerFeature.MAX_DURATION_MS,
                val -> String.format(Locale.ROOT, "%d ms", Math.round(val)),
                "hit marker duration time length fade stay ms short long"));

        OPTIONS.add(ConfigOption.color("hit_marker_normal_color", "Hit Color",
                "The marker's color for a plain hit.",
                ConfigCategory.VISUALS,
                c -> c.hitMarkerNormalColor,
                v -> { AlpakaConfig.instance.hitMarkerNormalColor = v; AlpakaConfig.save(); },
                "hit marker color colour normal hit white"));

        OPTIONS.add(ConfigOption.color("hit_marker_crit_color", "Crit Color",
                "The marker's color for a crit, a hit whose damage number carries the crit stars.",
                ConfigCategory.VISUALS,
                c -> c.hitMarkerCritColor,
                v -> { AlpakaConfig.instance.hitMarkerCritColor = v; AlpakaConfig.save(); },
                "hit marker color colour crit critical gold yellow"));

        OPTIONS.add(ConfigOption.color("hit_marker_kill_color", "Kill Color",
                "The marker's color for a kill, a mob that dies right after your hit.",
                ConfigCategory.VISUALS,
                c -> c.hitMarkerKillColor,
                v -> { AlpakaConfig.instance.hitMarkerKillColor = v; AlpakaConfig.save(); },
                "hit marker color colour kill death red"));

        OPTIONS.add(new ConfigOption("hit_marker_outline", "Dark Outline",
                "A thin dark edge around the marker, so it stays visible against snow and bright sky.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitMarkerOutline,
                v -> { AlpakaConfig.instance.hitMarkerOutline = v; AlpakaConfig.save(); },
                "hit marker outline border edge shadow dark contrast visible"));

        OPTIONS.add(new ConfigOption("hit_marker_abilities", "Ability Hits",
                "Shows the marker when a right-click ability you just used deals damage, once per use. Only items whose description says the ability deals damage count.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitMarkerAbilities,
                v -> { AlpakaConfig.instance.hitMarkerAbilities = v; AlpakaConfig.save(); },
                "hit marker ability abilities right click wither impact hyperion staff magic damage"));

        OPTIONS.add(new ConfigOption("hit_marker_sound", "Sound",
                "Plays a short tick on a hit and a ding on a kill.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitMarkerSound,
                v -> { AlpakaConfig.instance.hitMarkerSound = v; AlpakaConfig.save(); },
                "hit marker sound audio tick ding click kill sound hitsound"));

        OPTIONS.add(new ConfigOption("hit_marker_hit_volume", "Hit Volume",
                "How loud the tick on a hit plays.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitMarkerHitVolume,
                v -> { AlpakaConfig.instance.hitMarkerHitVolume = v; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                "hit marker hit sound volume loudness quiet loud percent"));

        OPTIONS.add(new ConfigOption("hit_marker_kill_volume", "Kill Volume",
                "How loud the ding on a kill plays.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitMarkerKillVolume,
                v -> { AlpakaConfig.instance.hitMarkerKillVolume = v; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                "hit marker kill sound volume loudness quiet loud percent"));

        OPTIONS.add(new ConfigOption("hit_marker_test_sound", "Test Sound",
                "Plays the hit sound and then the kill sound at the volumes set above, even while Sound is off.",
                ConfigCategory.VISUALS,
                "Test Sound",
                parent -> net.alpaka.addons.features.hitmarker.HitMarkerFeature.testSound(),
                "hit marker sound test preview play listen try hear sample"));

        OPTIONS.add(new ConfigOption("hit_direction", "Hit Direction",
                "When you take a hit, an arc around the crosshair points to where it came from, like in a shooter, and fades again. It turns with your view and shows harder hits stronger. Falls, fire and other damage without a direction show nothing.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitDirectionEnabled,
                v -> { AlpakaConfig.instance.hitDirectionEnabled = v; AlpakaConfig.save(); },
                "hit direction damage indicator incoming attack attacker arrow arc ring crosshair hurt where from shooter behind"));

        OPTIONS.add(ConfigOption.color("hit_direction_color", "Color",
                "Color of the arcs. Lighter hits show fainter; the alpha sets how strong the hardest ones are.",
                ConfigCategory.VISUALS,
                c -> c.hitDirectionColor,
                v -> { AlpakaConfig.instance.hitDirectionColor = v; AlpakaConfig.save(); },
                "hit direction color colour arc red opacity alpha"));

        OPTIONS.add(new ConfigOption("hit_direction_radius", "Radius",
                "How far from the crosshair the arcs sit.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitDirectionRadius,
                v -> { AlpakaConfig.instance.hitDirectionRadius = Math.round(v); AlpakaConfig.save(); },
                24.0f, 96.0f, val -> Math.round(val) + " px",
                "hit direction radius size distance ring crosshair big small"));

        OPTIONS.add(new ConfigOption("hit_direction_duration", "Duration",
                "How long an arc stays until it has faded out.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitDirectionDuration,
                v -> { AlpakaConfig.instance.hitDirectionDuration = Math.round(v * 10.0f) / 10.0f; AlpakaConfig.save(); },
                0.4f, 3.0f, val -> String.format(Locale.ROOT, "%.1f s", Math.round(val * 10.0f) / 10.0f),
                "hit direction duration time fade seconds long short stay"));

        OPTIONS.add(new ConfigOption("hit_direction_min_damage", "Minimum Damage",
                "Only hits that take at least this share of your maximum health show an arc.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.hitDirectionMinDamage,
                v -> { AlpakaConfig.instance.hitDirectionMinDamage = Math.round(v); AlpakaConfig.save(); },
                0.0f, 50.0f, val -> Math.round(val) == 0 ? "Every Hit" : Math.round(val) + "% of Health",
                "hit direction minimum damage threshold health percent small hits filter"));

        OPTIONS.add(new ConfigOption("Chat", ConfigCategory.VISUALS));

        // Better Chat: everything that changes how the chat looks, its parts as its settings. The
        // background and font switches are registered with the other HUD style switches below.
        OPTIONS.add(new ConfigOption("better_chat", "Better Chat",
                "Makes the chat look better: it opens smoothly, messages slide in, scrolling glides, a blurred background and the smooth font.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.betterChatEnabled,
                v -> { AlpakaConfig.instance.betterChatEnabled = v; AlpakaConfig.save(); GuiFont.refreshChat(); },
                "better chat look design style smooth blur background font animation scroll opening main switch"));

        OPTIONS.add(new ConfigOption("smooth_chat", "Smooth Chat",
                "Slides and fades new messages in instead of showing them at once.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.smoothChatEnabled,
                v -> { AlpakaConfig.instance.smoothChatEnabled = v; AlpakaConfig.save(); },
                "smooth chat animation slide fade new message appear soft patcher"));

        OPTIONS.add(new ConfigOption("smooth_chat_strength", "Smooth Chat Strength",
                "How long the slide takes. Higher is slower and easier to see.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.smoothChatStrength,
                v -> { AlpakaConfig.instance.smoothChatStrength = Math.round(v); AlpakaConfig.save(); },
                1.0f, 10.0f, v -> Math.round(v) * 60 + " ms",
                "smooth chat strength speed duration animation slow fast slider visible time ms"));

        OPTIONS.add(new ConfigOption("chat_open_animation", "Opening Animation",
                "Opening the chat unrolls it smoothly from the input line instead of showing it at once.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatOpenAnimationEnabled,
                v -> { AlpakaConfig.instance.chatOpenAnimationEnabled = v; AlpakaConfig.save(); },
                "chat opening open animation smooth slide unroll fade appear input"));

        OPTIONS.add(new ConfigOption("chat_smooth_scroll", "Smooth Chat Scrolling",
                "Makes scrolling the chat glide instead of jumping line by line.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatSmoothScrollEnabled,
                v -> { AlpakaConfig.instance.chatSmoothScrollEnabled = v; AlpakaConfig.save(); },
                "smooth chat scroll scrolling wheel glide peek animation"));

        OPTIONS.add(new ConfigOption("chat_scrollbar", "Better Scrollbar",
                "Gives the open chat a wider, rounded scrollbar that you can drag with the mouse.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatScrollbarEnabled,
                v -> { AlpakaConfig.instance.chatScrollbarEnabled = v; AlpakaConfig.save(); },
                "chat scrollbar scroll bar drag thumb wide rounded mouse grab"));

        OPTIONS.add(new ConfigOption("chat_bubbles", "Chat Bubbles",
                "Puts every message in a rounded bubble of its own, like a messenger, so you can see which lines belong together.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatBubblesEnabled,
                v -> { AlpakaConfig.instance.chatBubblesEnabled = v; AlpakaConfig.save(); },
                "chat bubbles bubble messenger signal whatsapp separate messages split gap rounded background"));

        OPTIONS.add(new ConfigOption("chat_bubble_channel_colors", "Channel Colors",
                "Colors each bubble by the chat it came from: Party blue, Guild green, Co-op aqua, private messages pink, NPCs yellow. Needs Chat Bubbles.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatBubbleChannelColors,
                v -> { AlpakaConfig.instance.chatBubbleChannelColors = v; AlpakaConfig.save(); },
                "chat bubbles channel color colour tint party guild coop co-op private pm npc green blue background"));

        OPTIONS.add(new ConfigOption("chat_movable", "Movable Chat",
                "Makes the chat a HUD element, so you can move and resize it in the HUD editor.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatMovable,
                v -> { AlpakaConfig.instance.chatMovable = v; AlpakaConfig.save(); },
                "chat move movable position hud editor drag place resize scale element"));

        OPTIONS.add(new ConfigOption("chat_search", "Chat Search",
                "Filters the chat to messages containing your text. Press Ctrl+F (Cmd+F on macOS) in the chat.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatSearchEnabled,
                v -> { AlpakaConfig.instance.chatSearchEnabled = v; AlpakaConfig.save(); },
                "chat search find filter ctrl f messages history lookup cmd mac macos"));

        OPTIONS.add(new ConfigOption("chat_copy", "Copy Chat",
                "Right-click a message in the open chat to copy its text, Shift+right-click to copy it with its color codes.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatCopyEnabled,
                v -> { AlpakaConfig.instance.chatCopyEnabled = v; AlpakaConfig.save(); },
                "chat copy clipboard message right click text paste shift color codes formatting"));

        OPTIONS.add(new ConfigOption("chat_heads", "Chat Heads",
                "Shows a player's head in front of their messages while they are in your lobby.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatHeadsEnabled,
                v -> { AlpakaConfig.instance.chatHeadsEnabled = v; AlpakaConfig.save(); GuiFont.refreshChat(); },
                "chat heads head face skin avatar player picture icon sender message lobby"));

        OPTIONS.add(new ConfigOption("expand_chat_history", "Expand Chat History",
                "Keeps far more chat than vanilla's 100 lines, even after leaving a server.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.expandChatHistory,
                v -> { AlpakaConfig.instance.expandChatHistory = v; AlpakaConfig.save(); },
                "chat history limit scroll log keep disconnect rejoin server leave"));

        OPTIONS.add(new ConfigOption("chat_history_limit", "History Length",
                "How many lines the chat keeps.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.chatHistoryLimit,
                v -> { AlpakaConfig.instance.chatHistoryLimit = Math.round(v / 500.0f) * 500; AlpakaConfig.save(); },
                500.0f, 5000.0f, val -> String.format(Locale.ROOT, "%,d lines", Math.round(val / 500.0f) * 500),
                "chat history length limit lines messages count slider"));

        OPTIONS.add(new ConfigOption("compact_chat", "Compact Chat",
                "Stacks repeated messages into one line with (x2).",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.compactChatEnabled,
                v -> { AlpakaConfig.instance.compactChatEnabled = v; AlpakaConfig.save(); },
                "compact chat duplicate repeated messages merge counter spam x2 stack"));

        OPTIONS.add(new ConfigOption("compact_chat_window", "Compact Chat Window",
                "How long ago the last identical message may be to still stack.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.compactChatWindowSeconds,
                v -> { AlpakaConfig.instance.compactChatWindowSeconds = Math.round(v); AlpakaConfig.save(); },
                0.0f, 300.0f, AlpakaConfigRegistry::formatWindow,
                "compact chat window time seconds stack repeated between other messages delay gap"));

        OPTIONS.add(new ConfigOption("message_filter", "Message Filter",
                "Hides Hypixel's chat spam. Pick below which messages, or add filters of your own.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.messageFilterEnabled,
                v -> { AlpakaConfig.instance.messageFilterEnabled = v; AlpakaConfig.save(); },
                "message filter hide spam chat block remove clean hypixel skyblock"));

        OPTIONS.add(new ConfigOption("message_filter_custom", "Custom Filters",
                "Your own filters: paste a copied message, then hide it, get a title or a notification with a sound when it arrives, or both.",
                ConfigCategory.VISUALS,
                "Edit Filters",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.client.MessageFilterScreen(parent)),
                "message filter custom own add copied message regex starts with contains equals exact hide block list alert title warning notification notify sound"));

        OPTIONS.add(new ConfigOption("message_filter_types", "Hidden Messages",
                "Which messages the filter hides.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Empty Lines",
                                () -> AlpakaConfig.instance.messageFilterEmpty,
                                v -> { AlpakaConfig.instance.messageFilterEmpty = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Welcome To SkyBlock",
                                () -> AlpakaConfig.instance.messageFilterWelcome,
                                v -> { AlpakaConfig.instance.messageFilterWelcome = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Guild & Event EXP",
                                () -> AlpakaConfig.instance.messageFilterGuildExp,
                                v -> { AlpakaConfig.instance.messageFilterGuildExp = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Kill Combo",
                                () -> AlpakaConfig.instance.messageFilterKillCombo,
                                v -> { AlpakaConfig.instance.messageFilterKillCombo = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Profile Join",
                                () -> AlpakaConfig.instance.messageFilterProfileJoin,
                                v -> { AlpakaConfig.instance.messageFilterProfileJoin = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Reward Bundles",
                                () -> AlpakaConfig.instance.messageFilterRewardBundles,
                                v -> { AlpakaConfig.instance.messageFilterRewardBundles = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Autopet",
                                () -> AlpakaConfig.instance.messageFilterAutopet,
                                v -> { AlpakaConfig.instance.messageFilterAutopet = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Fire Sales",
                                () -> AlpakaConfig.instance.messageFilterFireSale,
                                v -> { AlpakaConfig.instance.messageFilterFireSale = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Watchdog",
                                () -> AlpakaConfig.instance.messageFilterWatchdog,
                                v -> { AlpakaConfig.instance.messageFilterWatchdog = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Stash Reminders",
                                () -> AlpakaConfig.instance.messageFilterStash,
                                v -> { AlpakaConfig.instance.messageFilterStash = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Event Rewards",
                                () -> AlpakaConfig.instance.messageFilterEventRewards,
                                v -> { AlpakaConfig.instance.messageFilterEventRewards = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Sacks",
                                () -> AlpakaConfig.instance.messageFilterSacks,
                                v -> { AlpakaConfig.instance.messageFilterSacks = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Sky Mall",
                                () -> AlpakaConfig.instance.messageFilterSkyMall,
                                v -> { AlpakaConfig.instance.messageFilterSkyMall = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Server Switch",
                                () -> AlpakaConfig.instance.messageFilterServerTransfer,
                                v -> { AlpakaConfig.instance.messageFilterServerTransfer = v; AlpakaConfig.save(); })
                ),
                "message filter hidden empty blank lines welcome guild gexp event exp kill combo grandma wolf profile id join reward bundle seasonal autopet pet rule fire sale community shop watchdog ban announcement stash stashed items materials pick up reminder event rewards unclaimed claim deleted sacks sack items added removed sky mall skymall buff new day hotm mining perk warping warp sending to server switch transfer mini"));

        OPTIONS.add(new ConfigOption("message_filter_dungeon", "Dungeon Messages",
                "Which dungeon messages the filter hides during a Catacombs run.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Preparation",
                                () -> AlpakaConfig.instance.messageFilterDungeonPrepare,
                                v -> { AlpakaConfig.instance.messageFilterDungeonPrepare = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Class Buffs & Mort",
                                () -> AlpakaConfig.instance.messageFilterDungeonStart,
                                v -> { AlpakaConfig.instance.messageFilterDungeonStart = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Ambience",
                                () -> AlpakaConfig.instance.messageFilterDungeonAmbience,
                                v -> { AlpakaConfig.instance.messageFilterDungeonAmbience = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Pickups",
                                () -> AlpakaConfig.instance.messageFilterDungeonPickup,
                                v -> { AlpakaConfig.instance.messageFilterDungeonPickup = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Key Reminders",
                                () -> AlpakaConfig.instance.messageFilterDungeonReminder,
                                v -> { AlpakaConfig.instance.messageFilterDungeonReminder = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Blessings",
                                () -> AlpakaConfig.instance.messageFilterDungeonBlessing,
                                v -> { AlpakaConfig.instance.messageFilterDungeonBlessing = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Not Possible",
                                () -> AlpakaConfig.instance.messageFilterDungeonNotPossible,
                                v -> { AlpakaConfig.instance.messageFilterDungeonNotPossible = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Damage Taken",
                                () -> AlpakaConfig.instance.messageFilterDungeonDamage,
                                v -> { AlpakaConfig.instance.messageFilterDungeonDamage = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Abilities & Healing",
                                () -> AlpakaConfig.instance.messageFilterDungeonAbility,
                                v -> { AlpakaConfig.instance.messageFilterDungeonAbility = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Puzzles & Quiz",
                                () -> AlpakaConfig.instance.messageFilterDungeonPuzzle,
                                v -> { AlpakaConfig.instance.messageFilterDungeonPuzzle = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("End Of Run",
                                () -> AlpakaConfig.instance.messageFilterDungeonEnd,
                                v -> { AlpakaConfig.instance.messageFilterDungeonEnd = v; AlpakaConfig.save(); })
                ),
                "message filter dungeon dungeons catacombs mort ready countdown class buff ambience pickup superboom revive stone wither essence orb fairy key door blessing not possible damage ability abilities heal tether cooldown mana puzzle quiz oruo end run team bonus"));

        OPTIONS.add(new ConfigOption("message_filter_slayer", "Slayer Messages",
                "Which slayer messages the filter hides. The Blaze ones only in the Blaze slayer's zones.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Quest & Boss Slain",
                                () -> AlpakaConfig.instance.messageFilterSlayerQuest,
                                v -> { AlpakaConfig.instance.messageFilterSlayerQuest = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Radio Signal",
                                () -> AlpakaConfig.instance.messageFilterSlayerRadio,
                                v -> { AlpakaConfig.instance.messageFilterSlayerRadio = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Level-Ups",
                                () -> AlpakaConfig.instance.messageFilterSlayerLevelUp,
                                v -> { AlpakaConfig.instance.messageFilterSlayerLevelUp = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Kill Healing",
                                () -> AlpakaConfig.instance.messageFilterSlayerHealing,
                                v -> { AlpakaConfig.instance.messageFilterSlayerHealing = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Sunshade Drop",
                                () -> AlpakaConfig.instance.messageFilterSlayerSunshade,
                                v -> { AlpakaConfig.instance.messageFilterSlayerSunshade = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Blaze Wrong Dagger",
                                () -> AlpakaConfig.instance.messageFilterBlazeWrongDagger,
                                v -> { AlpakaConfig.instance.messageFilterBlazeWrongDagger = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Blaze Damage",
                                () -> AlpakaConfig.instance.messageFilterBlazeDamage,
                                v -> { AlpakaConfig.instance.messageFilterBlazeDamage = v; AlpakaConfig.save(); })
                ),
                "message filter slayer chat spam quest started complete boss slain slay combat xp radio signal enjoyer level up lvl healing heal hp sunshade netherrack rare drop blaze wrong dagger attunement strike damage true damage beam hellion shield reduced hide"));

        OPTIONS.add(new ConfigOption("mention_notification", "Chat Mentions",
                "Slides in a notification when somebody says your name in chat.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.mentionNotificationEnabled,
                v -> { AlpakaConfig.instance.mentionNotificationEnabled = v; AlpakaConfig.save(); },
                "mention notification popup toast chat name ping alert notice"));

        OPTIONS.add(new ConfigOption("mention_ignore_server", "Only From Players",
                "Ignores your name in lines from NPCs, bosses and the server, so only a real player's message notifies you.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.mentionIgnoreServer,
                v -> { AlpakaConfig.instance.mentionIgnoreServer = v; AlpakaConfig.save(); },
                "mention npc server hypixel skyblock boss players only real ignore filter"));

        OPTIONS.add(new ConfigOption("chat_peek", "Chat Peek",
                "Shows the full chat, scrollable, while you hold the Chat Peek key.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatPeekEnabled,
                v -> { AlpakaConfig.instance.chatPeekEnabled = v; AlpakaConfig.save(); },
                "chat peek hold key read scroll history keybind open bigger larger peek chat unbound controls"));

        OPTIONS.add(ConfigOption.keybind("chat_peek_key", "Key",
                "The key to hold for Chat Peek. Unbound by default.",
                ConfigCategory.VISUALS,
                () -> net.alpaka.addons.features.chat.ChatPeekFeature.PEEK_KEY,
                "chat peek"));

        OPTIONS.add(new ConfigOption("chat_peek_in_menus", "Chat Peek in Menus",
                "Lets Chat Peek work while an inventory or menu is open too.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatPeekInMenus,
                v -> { AlpakaConfig.instance.chatPeekInMenus = v; AlpakaConfig.save(); },
                "chat peek menu inventory gui screen container open hold key foreground peek chat"));

        OPTIONS.add(new ConfigOption("chat_in_menus", "Chat in Menus",
                "Lets you open the chat and type while an inventory or menu stays open.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatInMenusEnabled,
                v -> { AlpakaConfig.instance.chatInMenusEnabled = v; AlpakaConfig.save(); },
                "chat in menus inventory gui screen container type write send message command open t slash keep open"));

        OPTIONS.add(new ConfigOption("chat_tabs", "Chat Tabs",
                "Adds All, Party, Guild, Co-op, PMs and NPCs tabs above the chat input.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatTabsEnabled,
                v -> { AlpakaConfig.instance.chatTabsEnabled = v; AlpakaConfig.save(); },
                "chat tabs party guild pm private messages npc npcs filter channel switch"));

        OPTIONS.add(new ConfigOption("chat_tabs_shown", "Shown Chat Tabs",
                "Pick which tabs the row offers. All is always there.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Party",
                                () -> AlpakaConfig.instance.chatTabsShowParty,
                                v -> { AlpakaConfig.instance.chatTabsShowParty = v; AlpakaConfig.save(); ChatTabsFeature.onShownTabsChanged(); }),
                        new ConfigOption.ToggleEntry("Guild",
                                () -> AlpakaConfig.instance.chatTabsShowGuild,
                                v -> { AlpakaConfig.instance.chatTabsShowGuild = v; AlpakaConfig.save(); ChatTabsFeature.onShownTabsChanged(); }),
                        new ConfigOption.ToggleEntry("Co-op",
                                () -> AlpakaConfig.instance.chatTabsShowCoop,
                                v -> { AlpakaConfig.instance.chatTabsShowCoop = v; AlpakaConfig.save(); ChatTabsFeature.onShownTabsChanged(); }),
                        new ConfigOption.ToggleEntry("PMs",
                                () -> AlpakaConfig.instance.chatTabsShowPrivate,
                                v -> { AlpakaConfig.instance.chatTabsShowPrivate = v; AlpakaConfig.save(); ChatTabsFeature.onShownTabsChanged(); }),
                        new ConfigOption.ToggleEntry("NPCs",
                                () -> AlpakaConfig.instance.chatTabsShowNpc,
                                v -> { AlpakaConfig.instance.chatTabsShowNpc = v; AlpakaConfig.save(); ChatTabsFeature.onShownTabsChanged(); })
                ),
                "chat tabs shown visible hide pick choose select party guild coop co-op pm private messages npc npcs"));

        OPTIONS.add(new ConfigOption("chat_tabs_show_count", "Show Count",
                "Shows how many unread messages a tab has next to its name.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatTabsShowCount,
                v -> { AlpakaConfig.instance.chatTabsShowCount = v; AlpakaConfig.save(); },
                "chat tabs show count unread number badge new messages"));

        OPTIONS.add(new ConfigOption("chat_tabs_send_to_channel", "Send to Tab Channel",
                "Sends what you type on a channel tab to that channel.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatTabsSendToChannel,
                v -> { AlpakaConfig.instance.chatTabsSendToChannel = v; AlpakaConfig.save(); },
                "chat tabs send channel prefix party guild coop reply pc gc cc r messages typed"));

        OPTIONS.add(new ConfigOption("chat_tabs_tab_key", "Tabs While Peeking & Tab Key",
                "Shows the tabs while peeking. Tab on an empty line, or Ctrl+Tab, cycles them.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatTabsTabKey,
                v -> { AlpakaConfig.instance.chatTabsTabKey = v; AlpakaConfig.save(); },
                "chat tabs tab key cycle switch next peek player list tablist"));

        OPTIONS.add(new ConfigOption("chat_tabs_keep_after_close", "Keep Tab After Closing Chat",
                "Keeps the in-game chat filtered to the chosen tab. When off, it goes back to All.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatTabsKeepAfterClose,
                v -> { AlpakaConfig.instance.chatTabsKeepAfterClose = v; AlpakaConfig.save(); },
                "chat tabs keep remember filter hud close stay"));

        OPTIONS.add(new ConfigOption("chat_tabs_guild_only", "Guild Chat Only in Guild Tab",
                "Guild messages show on the Guild tab only, not on All.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.chatTabsGuildOnlyInGuildTab,
                v -> { AlpakaConfig.instance.chatTabsGuildOnlyInGuildTab = v; AlpakaConfig.save(); ChatTabsFeature.onFilterChanged(); },
                "chat tabs guild only separate hide all filter gc"));

        // Player model and inventory HUD lived on their own Custom HUD tab; they are overlays like
        // everything else here, and one tab fewer is one fewer place to look.

        OPTIONS.add(new ConfigOption("Player Model", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("player_model_enabled", "Player Model HUD",
                "Shows a small 3D model of your player on the HUD.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelEnabled,
                v -> { AlpakaConfig.instance.playerModelEnabled = v; AlpakaConfig.save(); },
                "player model hud avatar skin 3d display preview miniature displays"));

        OPTIONS.add(new ConfigOption("player_model_only_actions", "Only Show on Action",
                "Only shows the avatar while you sprint, fly or swing.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelOnlyActions,
                v -> { AlpakaConfig.instance.playerModelOnlyActions = v; AlpakaConfig.save(); },
                "only action sprint fly swing dynamic hide avatar"));

        OPTIONS.add(new ConfigOption("player_model_disable_movement", "Disable Movement Sway",
                "Keeps the avatar still instead of swaying as you walk or swim.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelDisableMovement,
                v -> { AlpakaConfig.instance.playerModelDisableMovement = v; AlpakaConfig.save(); },
                "disable movement sway steady static hud player model swim swimming"));

        OPTIONS.add(new ConfigOption("player_model_show_name_tag", "Show Name Tag",
                "Draws your name tag above the HUD avatar.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelShowNameTag,
                v -> { AlpakaConfig.instance.playerModelShowNameTag = v; AlpakaConfig.save(); },
                "player model hud avatar name tag label hide show"));

        OPTIONS.add(new ConfigOption("player_model_show_pet", "Show Pet",
                "Shows your active SkyBlock pet floating beside the avatar. Read from the tab list's Pet widget and the pet messages in chat.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelShowPet,
                v -> { AlpakaConfig.instance.playerModelShowPet = v; AlpakaConfig.save(); },
                "player model hud avatar pet active current equipped autopet companion head floating skyblock"));

        OPTIONS.add(new ConfigOption("player_model_show_pet_name_tag", "Show Pet Name Tag",
                "Draws the pet's name tag, such as \"[Lv100] Golden Dragon\", above the pet. Needs Show Pet.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelShowPetNameTag,
                v -> { AlpakaConfig.instance.playerModelShowPetNameTag = v; AlpakaConfig.save(); },
                "player model hud avatar pet name tag label level rarity above"));

        OPTIONS.add(new ConfigOption("player_model_show_equipment", "Show Equipment",
                "Shows your SkyBlock equipment (necklace, cloak, belt, gloves) beside the avatar. Learned from Stats & Equipment, Loadouts and Equipment Sets, and when you right-click a piece to equip it; open /equipment once so it knows yours. After a loadout it shows the pieces the Loadouts menu last listed for it.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelShowEquipment,
                v -> { AlpakaConfig.instance.playerModelShowEquipment = v; AlpakaConfig.save(); },
                "player model hud avatar equipment necklace cloak belt gloves bracelet slots skyblock worn"));

        OPTIONS.add(new ConfigOption("player_model_hide_armor", "Hide Armor on Model",
                "Hides your armor on the player model.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelHideArmor,
                v -> { AlpakaConfig.instance.playerModelHideArmor = v; AlpakaConfig.save(); },
                "player model hide armor helmet chestplate leggings boots overlay pieces rendering"));

        OPTIONS.add(new ConfigOption("player_model_show_in_guis", "Show in Menus",
                "Keeps the avatar on screen while a container or menu is open.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.playerModelShowInGuis,
                v -> { AlpakaConfig.instance.playerModelShowInGuis = v; AlpakaConfig.save(); },
                "player model show in guis menus screen open container inventory HUD show in guis / menus"));

        OPTIONS.add(new ConfigOption("Performance HUD", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("performance_hud_enabled", "Performance HUD",
                "Shows the server's day, your FPS, your ping and the server's TPS on the HUD.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.performanceHudEnabled,
                v -> { AlpakaConfig.instance.performanceHudEnabled = v; AlpakaConfig.save(); },
                "performance hud fps frames ping latency ms tps ticks server lag day world age"));

        OPTIONS.add(new ConfigOption("performance_hud_values", "Shown Values",
                "Pick which values the HUD shows. The day is the server's world age: green below 25, orange to 30, red above. "
                        + "The ping is measured with one small ping every 5 seconds while shown, none while F3 or another mod "
                        + "already measures it. TPS is counted from packets the server sends anyway; 20 is full speed.",
                ConfigCategory.VISUALS,
                java.util.List.of(
                        toggle("Day", c -> c.performanceHudShowDay, (c, v) -> c.performanceHudShowDay = v),
                        toggle("FPS", c -> c.performanceHudShowFps, (c, v) -> c.performanceHudShowFps = v),
                        toggle("Ping", c -> c.performanceHudShowPing, (c, v) -> c.performanceHudShowPing = v),
                        toggle("TPS", c -> c.performanceHudShowTps, (c, v) -> c.performanceHudShowTps = v)
                ),
                "performance hud pick which show day world age server days time skyblock fps frames per second framerate "
                        + "ping latency ms connection delay tps ticks lag"));

        OPTIONS.add(new ConfigOption("performance_hud_vertical", "Vertical Layout",
                "Puts the values under each other instead of next to each other on one line.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.performanceHudVertical,
                v -> { AlpakaConfig.instance.performanceHudVertical = v; AlpakaConfig.save(); },
                "performance hud vertical horizontal layout orientation stacked column list lines rows"));

        OPTIONS.add(new ConfigOption("performance_hud_animate", "Animate Changes",
                "When a number changes, its digits roll out and fade while the new ones roll in, like a flip clock.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.performanceHudAnimate,
                v -> { AlpakaConfig.instance.performanceHudAnimate = v; AlpakaConfig.save(); },
                "performance hud animate animation roll flip clock slide fade numbers digits"));

        OPTIONS.add(new ConfigOption("Dungeon Map", ConfigCategory.DUNGEON));
        OPTIONS.add(new ConfigOption("dungeon_map_enabled", "Enable Dungeon Map",
                "Shows the dungeon map during the clear and a map of the boss arena. Move and resize it in the HUD editor.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapEnabled,
                v -> { AlpakaConfig.instance.dungeonMapEnabled = v; AlpakaConfig.save(); },
                "dungeon map minimap catacombs overlay hud boss"));

        OPTIONS.add(new ConfigOption("dungeon_map_position", "Edit Map Position",
                "Move the map, and scroll over it to resize it.", ConfigCategory.DUNGEON,
                "Open HUD Editor", parent -> Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.client.hud.HudEditorScreen(parent)),
                "dungeon map hud editor move position size scale"));

        OPTIONS.add(new ConfigOption("dungeon_map_boss_mode", "In Boss Room",
                "Arena Map draws the boss room around you from above, in the blocks' own colors. Saved Map keeps the clear map. Both shows them side by side.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapShowBoss ? (float) AlpakaConfig.instance.dungeonMapBossMode : 3.0f,
                v -> {
                    int mode = Math.round(v);
                    AlpakaConfig.instance.dungeonMapShowBoss = mode < 3;
                    if (mode < 3) AlpakaConfig.instance.dungeonMapBossMode = mode;
                    AlpakaConfig.save();
                },
                0.0f, 3.0f, val -> BOSS_MAP_MODES[Math.round(val)],
                "dungeon map boss room arena clear saved both hidden").choices(BOSS_MAP_MODES));

        OPTIONS.add(new ConfigOption("dungeon_map_boss_range", "Arena Map Range",
                "Width of the arena map in blocks. North stays at the top.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapBossRange,
                v -> { AlpakaConfig.instance.dungeonMapBossRange = v; AlpakaConfig.save(); },
                32.0f, 192.0f, val -> String.format(Locale.ROOT, "%.0f Blocks", val),
                "dungeon map boss arena range"));

        OPTIONS.add(new ConfigOption("dungeon_map_current_room", "Show Current Room",
                "Shows the room you are in above the map, with its secrets, and the boss's name in the boss room.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapCurrentRoom,
                v -> { AlpakaConfig.instance.dungeonMapCurrentRoom = v; AlpakaConfig.save(); },
                "dungeon map current room name title header"));

        OPTIONS.add(new ConfigOption("dungeon_map_room_names", "Show Room Names",
                "Writes each room's name on the map once it is recognized from the loaded world. Entrance, blood and fairy rooms are left out.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapRoomNames,
                v -> { AlpakaConfig.instance.dungeonMapRoomNames = v; AlpakaConfig.save(); },
                "dungeon map room names labels"));

        OPTIONS.add(new ConfigOption("dungeon_map_room_secrets", "Show Room Secrets",
                "Shows found and total secrets per room, like 3/5, colored by the room's checkmark, which they replace. The found count comes from the action bar once you have been in the room; until then it shows ?.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapRoomSecrets,
                v -> { AlpakaConfig.instance.dungeonMapRoomSecrets = v; AlpakaConfig.save(); },
                "dungeon map room secrets found count labels checkmarks"));

        OPTIONS.add(new ConfigOption("dungeon_map_room_label_scale", "Room Label Size",
                "Text size of room names and secret counts.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapRoomLabelScale,
                v -> { AlpakaConfig.instance.dungeonMapRoomLabelScale = v; AlpakaConfig.save(); },
                0.3f, 1.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "dungeon map room label size scale text"));

        OPTIONS.add(new ConfigOption("dungeon_map_players", "Show Players",
                "Draws your team on the map during the clear, and nearby players on your level in the boss arena.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapPlayers,
                v -> { AlpakaConfig.instance.dungeonMapPlayers = v; AlpakaConfig.save(); },
                "dungeon map players"));

        OPTIONS.add(new ConfigOption("dungeon_map_player_icons", "Player Icons",
                "Heads turn with the player. Upright Heads stay upright with an arrow circling them. Arrows draws arrows only. Teammates are framed in their class's color, like in the Leap Menu.", ConfigCategory.DUNGEON,
                () -> !AlpakaConfig.instance.dungeonMapPlayerHeads ? 2.0f : AlpakaConfig.instance.dungeonMapRotateHeads ? 0.0f : 1.0f,
                v -> {
                    int icons = Math.round(v);
                    AlpakaConfig.instance.dungeonMapPlayerHeads = icons < 2;
                    if (icons < 2) AlpakaConfig.instance.dungeonMapRotateHeads = icons == 0;
                    AlpakaConfig.save();
                },
                0.0f, 2.0f, val -> PLAYER_ICONS[Math.round(val)],
                "dungeon map player heads skin face arrows rotate upright direction").choices(PLAYER_ICONS));

        OPTIONS.add(new ConfigOption("dungeon_map_smooth_markers", "Smooth Movement",
                "Glides players between map updates and follows those in render distance live. Off shows Hypixel's markers exactly as they arrive.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapSmoothMarkers,
                v -> { AlpakaConfig.instance.dungeonMapSmoothMarkers = v; AlpakaConfig.save(); },
                "dungeon map smooth movement interpolation marker lag"));

        OPTIONS.add(new ConfigOption("dungeon_map_names", "Show Player Names",
                "Shows names under the players.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapNames,
                v -> { AlpakaConfig.instance.dungeonMapNames = v; AlpakaConfig.save(); },
                "dungeon map names"));

        OPTIONS.add(new ConfigOption("dungeon_map_marker_scale", "Player Icon Size",
                "Size of player heads and arrows without changing the map size.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapMarkerScale,
                v -> { AlpakaConfig.instance.dungeonMapMarkerScale = v; AlpakaConfig.save(); },
                0.5f, 2.5f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "dungeon map marker icon head arrow scale size"));

        OPTIONS.add(new ConfigOption("dungeon_map_colors", "Map Colors",
                "Alpaka redraws rooms and doors in its own colors, made to read well on any background. Hypixel keeps the map's own colors.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapCustomColors ? 0.0f : 1.0f,
                v -> { AlpakaConfig.instance.dungeonMapCustomColors = Math.round(v) == 0; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> MAP_COLORS[Math.round(val)],
                "dungeon map colors palette rooms doors hypixel").choices(MAP_COLORS));

        OPTIONS.add(ConfigOption.color("dungeon_map_self_color", "Your Color",
                "Border of your head, and your arrow.", ConfigCategory.DUNGEON,
                c -> c.dungeonMapSelfColor,
                v -> { AlpakaConfig.instance.dungeonMapSelfColor = v; AlpakaConfig.save(); },
                "dungeon map color self marker head border arrow"));

        OPTIONS.add(ConfigOption.color("dungeon_map_text_color", "Text Color",
                "Color of the current room, player names and the labels of rooms nobody has cleared yet.", ConfigCategory.DUNGEON,
                c -> c.dungeonMapTextColor,
                v -> { AlpakaConfig.instance.dungeonMapTextColor = v; AlpakaConfig.save(); },
                "dungeon map color text"));

        OPTIONS.add(new ConfigOption("dungeon_map_background", "Show Background",
                "A panel behind the map. Off leaves it fully transparent.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapBackground,
                v -> { AlpakaConfig.instance.dungeonMapBackground = v; AlpakaConfig.save(); },
                "dungeon map background"));

        OPTIONS.add(ConfigOption.color("dungeon_map_background_color", "Background Color",
                "Tint of the background panel; its alpha sets how see-through it is.", ConfigCategory.DUNGEON,
                c -> c.dungeonMapBackgroundTint,
                v -> { AlpakaConfig.instance.dungeonMapBackgroundTint = v; AlpakaConfig.save(); },
                "dungeon map color background opacity"));

        OPTIONS.add(new ConfigOption("dungeon_map_frame", "Show Frame",
                "Draws a two-color gradient frame, like the Inventory HUD.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonMapFrame,
                v -> { AlpakaConfig.instance.dungeonMapFrame = v; AlpakaConfig.save(); },
                "dungeon map frame border"));

        OPTIONS.add(ConfigOption.color("dungeon_map_frame_start", "Frame Start Color",
                "Top-left color of the frame.", ConfigCategory.DUNGEON,
                c -> c.dungeonMapFrameStart,
                v -> { AlpakaConfig.instance.dungeonMapFrameStart = v; AlpakaConfig.save(); },
                "dungeon map color frame start"));

        OPTIONS.add(ConfigOption.color("dungeon_map_frame_end", "Frame End Color",
                "Bottom-right color of the frame.", ConfigCategory.DUNGEON,
                c -> c.dungeonMapFrameEnd,
                v -> { AlpakaConfig.instance.dungeonMapFrameEnd = v; AlpakaConfig.save(); },
                "dungeon map color frame end"));

        OPTIONS.add(new ConfigOption("Door Highlight", ConfigCategory.DUNGEON));
        OPTIONS.add(new ConfigOption("dungeon_door_highlight", "Door Highlight",
                "Marks wither and blood doors during the clear: red while nobody has the key, green once your team has one. Shown through walls.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonDoorHighlight,
                v -> { AlpakaConfig.instance.dungeonDoorHighlight = v; AlpakaConfig.save(); },
                "dungeon door highlight wither blood key door esp"));

        OPTIONS.add(ConfigOption.color("dungeon_door_locked_color", "Locked Door Color",
                "Color of a door nobody has the key for. Its alpha sets how strongly the door is filled.", ConfigCategory.DUNGEON,
                c -> c.dungeonDoorLockedColor,
                v -> { AlpakaConfig.instance.dungeonDoorLockedColor = v; AlpakaConfig.save(); },
                "dungeon door highlight color locked"));

        OPTIONS.add(ConfigOption.color("dungeon_door_openable_color", "Openable Door Color",
                "Color of a door your team has the key for.", ConfigCategory.DUNGEON,
                c -> c.dungeonDoorOpenableColor,
                v -> { AlpakaConfig.instance.dungeonDoorOpenableColor = v; AlpakaConfig.save(); },
                "dungeon door highlight color openable key"));

        OPTIONS.add(new ConfigOption("Dungeon Secrets", ConfigCategory.DUNGEON));
        OPTIONS.add(new ConfigOption("dungeon_secrets", "Dungeon Secrets",
                "Marks a dungeon room's secrets by kind, or leads you from one to the next along a route. The secrets come from a pack: download routes and the list of all secrets under Secret Packs, or import your own. The marks show through walls.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsEnabled,
                v -> { AlpakaConfig.instance.dungeonSecretsEnabled = v; AlpakaConfig.save(); },
                "dungeon secrets secret routes route waypoints chest bat item essence lever superboom etherwarp pearl import json odin dungeon rooms mod"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_packs", "Secret Packs",
                "The packs your secrets and routes come from: download the FlameOfWar or 3ppopka routes and the list of all secrets, import a pack from the clipboard, switch one on or off, or delete it. If several have a route for a room, the top one counts. Reads the files of Secret Routes Mod, Dungeon Rooms Mod, Skyblocker and Odin.", ConfigCategory.DUNGEON,
                "Manage Packs",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.client.SecretPacksScreen(parent)),
                "dungeon secrets packs import download flameofwar flame of war fow 3ppopka popka json clipboard file folder routes manage"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_routes", "Follow Routes",
                "Shows a room's route step by step if a pack has one, and moves on once a secret is found. Secrets the route leaves out follow at its end if a pack lists them. Off shows every secret of the room at once.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsRoutes,
                v -> { AlpakaConfig.instance.dungeonSecretsRoutes = v; AlpakaConfig.save(); },
                "dungeon secrets route follow steps"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_after_clear", "Only in Cleared Rooms",
                "Shows a room's route or secrets only once the room is cleared, which is when the dungeon map gives it a checkmark. Trap rooms show theirs at once.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsAfterClear,
                v -> { AlpakaConfig.instance.dungeonSecretsAfterClear = v; AlpakaConfig.save(); },
                "dungeon secrets route after clear cleared room mobs checkmark hide until"));

        OPTIONS.add(ConfigOption.keybind("dungeon_secrets_next_key", "Next Step Key",
                "Skips to the route's next step. Unbound by default.", ConfigCategory.DUNGEON,
                () -> net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.NEXT_KEY,
                "dungeon secrets route skip next step"));

        OPTIONS.add(ConfigOption.keybind("dungeon_secrets_previous_key", "Step Back Key",
                "Goes back to the route's step before. Unbound by default.", ConfigCategory.DUNGEON,
                () -> net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.PREVIOUS_KEY,
                "dungeon secrets route back previous step"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_steps_ahead", "Steps Ahead",
                "How many of the next secrets a route shows besides the current one, dimmed.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsStepsAhead,
                v -> { AlpakaConfig.instance.dungeonSecretsStepsAhead = Math.round(v); AlpakaConfig.save(); },
                0.0f, 3.0f, val -> String.format(Locale.ROOT, "%d", Math.round(val)),
                "dungeon secrets route steps ahead look ahead"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_path", "Show Path",
                "Draws the way to a step's secret as a line, with the parts to etherwarp in the Etherwarp Color.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsPath,
                v -> { AlpakaConfig.instance.dungeonSecretsPath = v; AlpakaConfig.save(); },
                "dungeon secrets route path line way"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_guide", "Guide Line",
                "Draws a line from your crosshair to the next point of the route. The path goes on from there.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsGuide,
                v -> { AlpakaConfig.instance.dungeonSecretsGuide = v; AlpakaConfig.save(); },
                "dungeon secrets route guide line tracer next where"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_kinds", "Shown Marks",
                "Which kinds of marks are shown. A route always shows the secret it leads to.", ConfigCategory.DUNGEON,
                java.util.List.of(
                        toggle("Chests", c -> c.dungeonSecretsShowChests, (c, v) -> c.dungeonSecretsShowChests = v),
                        toggle("Items", c -> c.dungeonSecretsShowItems, (c, v) -> c.dungeonSecretsShowItems = v),
                        toggle("Bats", c -> c.dungeonSecretsShowBats, (c, v) -> c.dungeonSecretsShowBats = v),
                        toggle("Wither Essence and Keys", c -> c.dungeonSecretsShowEssences, (c, v) -> c.dungeonSecretsShowEssences = v),
                        toggle("Other Secrets", c -> c.dungeonSecretsShowOthers, (c, v) -> c.dungeonSecretsShowOthers = v),
                        toggle("Levers", c -> c.dungeonSecretsShowLevers, (c, v) -> c.dungeonSecretsShowLevers = v),
                        toggle("Entrances", c -> c.dungeonSecretsShowEntrances, (c, v) -> c.dungeonSecretsShowEntrances = v),
                        toggle("Superbooms", c -> c.dungeonSecretsShowSuperbooms, (c, v) -> c.dungeonSecretsShowSuperbooms = v),
                        toggle("Blocks to Mine", c -> c.dungeonSecretsShowMines, (c, v) -> c.dungeonSecretsShowMines = v),
                        toggle("Etherwarps", c -> c.dungeonSecretsShowEtherwarps, (c, v) -> c.dungeonSecretsShowEtherwarps = v),
                        toggle("Pearls", c -> c.dungeonSecretsShowPearls, (c, v) -> c.dungeonSecretsShowPearls = v),
                        toggle("Fairy Souls", c -> c.dungeonSecretsShowFairySouls, (c, v) -> c.dungeonSecretsShowFairySouls = v)),
                "dungeon secrets kinds types show hide"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_labels", "Show Labels",
                "Writes above a mark what it is.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsLabels,
                v -> { AlpakaConfig.instance.dungeonSecretsLabels = v; AlpakaConfig.save(); },
                "dungeon secrets label name text"));

        OPTIONS.add(new ConfigOption("dungeon_secrets_label_scale", "Label Size",
                "How large the labels are.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonSecretsLabelScale,
                v -> { AlpakaConfig.instance.dungeonSecretsLabelScale = v; AlpakaConfig.save(); },
                0.5f, 3.0f, val -> String.format(Locale.ROOT, "%.1fx", val),
                "dungeon secrets label size scale"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_chest_color", "Chest Color",
                "Color of chests.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsChestColor,
                v -> { AlpakaConfig.instance.dungeonSecretsChestColor = v; AlpakaConfig.save(); },
                "dungeon secrets color chest"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_item_color", "Item Color",
                "Color of items lying around.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsItemColor,
                v -> { AlpakaConfig.instance.dungeonSecretsItemColor = v; AlpakaConfig.save(); },
                "dungeon secrets color item"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_bat_color", "Bat Color",
                "Color of the places bats come out.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsBatColor,
                v -> { AlpakaConfig.instance.dungeonSecretsBatColor = v; AlpakaConfig.save(); },
                "dungeon secrets color bat"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_essence_color", "Essence Color",
                "Color of wither essences and redstone keys.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsEssenceColor,
                v -> { AlpakaConfig.instance.dungeonSecretsEssenceColor = v; AlpakaConfig.save(); },
                "dungeon secrets color essence"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_other_color", "Other Secret Color",
                "Color of secrets whose kind the pack leaves open.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsOtherColor,
                v -> { AlpakaConfig.instance.dungeonSecretsOtherColor = v; AlpakaConfig.save(); },
                "dungeon secrets color other"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_lever_color", "Lever Color",
                "Color of levers.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsLeverColor,
                v -> { AlpakaConfig.instance.dungeonSecretsLeverColor = v; AlpakaConfig.save(); },
                "dungeon secrets color lever"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_superboom_color", "Superboom Color",
                "Color of walls and crypts to blow up.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsSuperboomColor,
                v -> { AlpakaConfig.instance.dungeonSecretsSuperboomColor = v; AlpakaConfig.save(); },
                "dungeon secrets color superboom"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_etherwarp_color", "Etherwarp Color",
                "Color of the blocks to etherwarp to.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsEtherwarpColor,
                v -> { AlpakaConfig.instance.dungeonSecretsEtherwarpColor = v; AlpakaConfig.save(); },
                "dungeon secrets color etherwarp"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_helper_color", "Helper Color",
                "Color of entrances, blocks to mine, pearl spots and exits.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsHelperColor,
                v -> { AlpakaConfig.instance.dungeonSecretsHelperColor = v; AlpakaConfig.save(); },
                "dungeon secrets color helper"));

        OPTIONS.add(ConfigOption.color("dungeon_secrets_path_color", "Path Color",
                "Color of a route's way.", ConfigCategory.DUNGEON,
                c -> c.dungeonSecretsPathColor,
                v -> { AlpakaConfig.instance.dungeonSecretsPathColor = v; AlpakaConfig.save(); },
                "dungeon secrets color path"));

        OPTIONS.add(new ConfigOption("Leap Menu", ConfigCategory.DUNGEON));
        OPTIONS.add(new ConfigOption("leap_menu_enabled", "Enable Leap Menu",
                "Shows the Spirit Leap menu as one big button per teammate, with their head, name and class, colored by class. One click leaps.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.leapMenuEnabled,
                v -> { AlpakaConfig.instance.leapMenuEnabled = v; AlpakaConfig.save(); },
                "leap menu spirit leap infinileap teleport teammate custom gui class"));

        OPTIONS.add(new ConfigOption("leap_menu_show_map", "Show Dungeon Map",
                "Shows the dungeon map next to the buttons during the clear. Click a player on the map to leap to them.", ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.leapMenuShowMap,
                v -> { AlpakaConfig.instance.leapMenuShowMap = v; AlpakaConfig.save(); },
                "leap menu map dungeon map click player"));

        OPTIONS.add(new ConfigOption("Starred Mobs Highlight", ConfigCategory.DUNGEON));

        OPTIONS.add(new ConfigOption("starred_mobs_highlight", "Starred Mobs Highlight",
                "Highlights the starred mobs a room needs killed, and the minibosses, during the dungeon clear. Only mobs in plain sight, never through walls.",
                ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.starredMobsHighlightEnabled,
                v -> { AlpakaConfig.instance.starredMobsHighlightEnabled = v; AlpakaConfig.save(); },
                "dungeon starred star mobs highlight glow outline hitbox box overlay esp clear miniboss catacombs"));

        OPTIONS.add(new ConfigOption("starred_mobs_highlight_style", "Highlight Style",
                "Outline glows around the mob, Hitbox draws a box around it, Overlay tints its model.",
                ConfigCategory.DUNGEON,
                () -> (float) AlpakaConfig.instance.starredMobsHighlightStyle,
                v -> { AlpakaConfig.instance.starredMobsHighlightStyle = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.utils.EntityHighlight.STYLE_NAMES.length - 1),
                val -> net.alpaka.addons.utils.EntityHighlight.STYLE_NAMES[Math.round(val)],
                "dungeon starred mobs highlight style mode outline glow hitbox box overlay tint").choices(net.alpaka.addons.utils.EntityHighlight.STYLE_NAMES));

        OPTIONS.add(ConfigOption.color("starred_mobs_highlight_color", "Highlight Color",
                "Color of the starred mob highlight.",
                ConfigCategory.DUNGEON,
                c -> c.starredMobsHighlightColor,
                v -> { AlpakaConfig.instance.starredMobsHighlightColor = v; AlpakaConfig.save(); },
                "dungeon starred mobs highlight color colour picker"));

        OPTIONS.add(new ConfigOption("starred_mobs_hide_names", "Hide Non-Starred Name Tags",
                "Hides the name tags of mobs without a star during the clear. Minibosses and the Mimic keep theirs.",
                ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.starredMobsHideNames,
                v -> { AlpakaConfig.instance.starredMobsHideNames = v; AlpakaConfig.save(); },
                "dungeon hide non starred mobs name tags nametags names health clutter clear"));

        OPTIONS.add(new ConfigOption("Teammate Class Glow", ConfigCategory.DUNGEON));

        OPTIONS.add(new ConfigOption("teammate_class_glow", "Teammate Class Glow",
                "Colors the glow Hypixel gives your dungeon teammates by their class instead of their rank: Archer orange, "
                        + "Berserk red, Healer pink, Mage aqua, Tank green. It only recolors that glow and adds none.",
                ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.teammateClassGlowEnabled,
                v -> { AlpakaConfig.instance.teammateClassGlowEnabled = v; AlpakaConfig.save(); },
                "dungeon teammate teammates team party class classes glow outline color colour archer berserk healer mage tank rank"));

        OPTIONS.add(new ConfigOption("Dungeon Run Timeline", ConfigCategory.DUNGEON));

        OPTIONS.add(new ConfigOption("dungeon_run_timeline", "Dungeon Run Timeline",
                "Records every Catacombs run from its chat lines: blood room, puzzles, deaths, the boss and its phases. Afterwards "
                        + "it shows the run as a timeline, every split against your best run on the floor.",
                ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonRunTimelineEnabled,
                v -> { AlpakaConfig.instance.dungeonRunTimelineEnabled = v; AlpakaConfig.save(); },
                "dungeon dungeons catacombs run runs timeline splits split pb personal best record history time timer blood watcher boss phase death deaths puzzle terminals compare"));

        OPTIONS.add(ConfigOption.keybind("dungeon_run_timeline_key", "Key",
                "Opens the timeline of your latest run. Unbound by default.",
                ConfigCategory.DUNGEON,
                () -> net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.KEY,
                "dungeon run timeline open"));

        OPTIONS.add(new ConfigOption("dungeon_run_timeline_open", "Run Timeline",
                "Your recorded runs, floor by floor, where a run can also be deleted. Also opens with /alpakaruns.",
                ConfigCategory.DUNGEON,
                "Open",
                parent -> Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.features.dungeonrun.RunTimelineScreen(parent, null, null)),
                "dungeon run timeline open history runs list delete"));

        OPTIONS.add(new ConfigOption("dungeon_run_timeline_chat_hint", "Chat Hint at Run End",
                "A line in your own chat when a run ends, with its time and how it compares to your best. Click it to open the timeline.",
                ConfigCategory.DUNGEON,
                () -> AlpakaConfig.instance.dungeonRunTimelineChatHint,
                v -> { AlpakaConfig.instance.dungeonRunTimelineChatHint = v; AlpakaConfig.save(); },
                "dungeon run timeline chat hint message line click end"));

        OPTIONS.add(new ConfigOption("dungeon_run_timeline_keep", "Runs Kept per Floor",
                "How many of the latest runs each floor keeps. Your best run on a floor is always kept.",
                ConfigCategory.DUNGEON,
                () -> (float) AlpakaConfig.instance.dungeonRunTimelineKeep,
                v -> { AlpakaConfig.instance.dungeonRunTimelineKeep = Math.round(v); AlpakaConfig.save(); },
                5.0f, 50.0f, val -> String.valueOf(Math.round(val)),
                "dungeon run timeline keep history limit count number"));

        OPTIONS.add(new ConfigOption("RPG HUD", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("rpg_hud_enabled", "RPG HUD",
                "Turns the bottom of the screen into one tidy block of glass panels: Health, Mana and Experience as smooth bars over the hotbar instead of hearts and the experience bar, armor and pet beside it, and a card with the held item, its name and the rest of the action bar. An Inventory HUD that is attached to the hotbar joins the block, and the panels take its Background Opacity and Frame. Only on SkyBlock.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudEnabled,
                v -> { AlpakaConfig.instance.rpgHudEnabled = v; AlpakaConfig.save(); },
                "rpg mmo hud health mana bar bars status fancy hearts intelligence action bar actionbar held item name card glass smooth animated skyblock"));

        OPTIONS.add(new ConfigOption("rpg_hud_hide_action_bar", "Hide Action Bar",
                "Removes the action bar's line of text. What it said is in the bars and on the held item's card; anything unknown shows as a line there.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudHideActionBar,
                v -> { AlpakaConfig.instance.rpgHudHideActionBar = v; AlpakaConfig.save(); },
                "rpg hud action bar actionbar hide remove text line overlay message"));

        OPTIONS.add(new ConfigOption("rpg_hud_show_ability", "Show Ability Used",
                "Shows the ability you just used and its mana cost on the held item's card.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudShowAbility,
                v -> { AlpakaConfig.instance.rpgHudShowAbility = v; AlpakaConfig.save(); },
                "rpg hud ability used mana cost line card cast wither impact instant transmission"));

        OPTIONS.add(new ConfigOption("rpg_hud_show_skill_xp", "Show Skill XP",
                "Shows skill XP gains on the held item's card.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudShowSkillXp,
                v -> { AlpakaConfig.instance.rpgHudShowSkillXp = v; AlpakaConfig.save(); },
                "rpg hud skill xp experience gain line card farming combat mining skyhanni"));

        OPTIONS.add(new ConfigOption("rpg_hud_show_defense", "Show Defense",
                "Shows your Defense on the held item's card.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudShowDefense,
                v -> { AlpakaConfig.instance.rpgHudShowDefense = v; AlpakaConfig.save(); },
                "rpg hud defense defence line card stat"));

        OPTIONS.add(new ConfigOption("rpg_hud_hotbar", "Restyle Hotbar",
                "Draws the hotbar on the block's glass panel instead of the vanilla texture.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudHotbar,
                v -> { AlpakaConfig.instance.rpgHudHotbar = v; AlpakaConfig.save(); },
                "rpg hud hotbar restyle panel texture vanilla slots selection"));

        OPTIONS.add(new ConfigOption("rpg_hud_show_armor", "Show Armor",
                "Shows the armor you wear in four slots beside the block.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudShowArmor,
                v -> { AlpakaConfig.instance.rpgHudShowArmor = v; AlpakaConfig.save(); },
                "rpg hud armor armour helmet chestplate leggings boots slots worn equipment"));

        OPTIONS.add(new ConfigOption("rpg_hud_show_pet", "Show Pet",
                "Shows your active pet in a slot beside the block.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudShowPet,
                v -> { AlpakaConfig.instance.rpgHudShowPet = v; AlpakaConfig.save(); },
                "rpg hud pet active summoned slot head"));

        OPTIONS.add(new ConfigOption("rpg_hud_show_held_item", "Show Held Item",
                "Shows the item you hold on a card by the block, with its name on the card instead of over the hotbar.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudShowHeldItem,
                v -> { AlpakaConfig.instance.rpgHudShowHeldItem = v; AlpakaConfig.save(); },
                "rpg hud held item hand name picture card selected tool highlight"));

        OPTIONS.add(ConfigOption.color("rpg_hud_health_color", "Health Color",
                "The Health bar's color.",
                ConfigCategory.VISUALS,
                c -> c.rpgHudHealthColor,
                v -> { AlpakaConfig.instance.rpgHudHealthColor = v; AlpakaConfig.save(); },
                "rpg hud health bar color red picker"));

        OPTIONS.add(ConfigOption.color("rpg_hud_mana_color", "Mana Color",
                "The Mana bar's color.",
                ConfigCategory.VISUALS,
                c -> c.rpgHudManaColor,
                v -> { AlpakaConfig.instance.rpgHudManaColor = v; AlpakaConfig.save(); },
                "rpg hud mana bar color blue picker intelligence"));

        OPTIONS.add(ConfigOption.color("rpg_hud_xp_color", "Experience Color",
                "The Experience bar's color.",
                ConfigCategory.VISUALS,
                c -> c.rpgHudXpColor,
                v -> { AlpakaConfig.instance.rpgHudXpColor = v; AlpakaConfig.save(); },
                "rpg hud experience xp level bar color green picker"));

        OPTIONS.add(new ConfigOption("rpg_hud_reduce_motion", "Reduce Motion",
                "Turns off the loss trail, the low health pulse, the shake and the sliding selection, and lets the bars jump to their value.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudReduceMotion,
                v -> { AlpakaConfig.instance.rpgHudReduceMotion = v; AlpakaConfig.save(); },
                "rpg hud reduce motion animation animations trail pulse shake smooth off static"));

        OPTIONS.add(new ConfigOption("Inventory HUD", ConfigCategory.VISUALS));

        OPTIONS.add(new ConfigOption("inventory_hud_enabled", "Inventory HUD",
                "Shows your 27 inventory slots on screen without opening the inventory.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryHudEnabled,
                v -> { AlpakaConfig.instance.inventoryHudEnabled = v; AlpakaConfig.save(); },
                "inventory hud overlay slots items show always screen backpack"));

        OPTIONS.add(new ConfigOption("inventory_hud_attach", "Attach Above Hotbar",
                "Centers the inventory just above the hotbar. When off, it stays where you put it in the HUD Editor.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryHudAttachToHotbar,
                v -> { AlpakaConfig.instance.inventoryHudAttachToHotbar = v; AlpakaConfig.save(); },
                "inventory hud hotbar attach above merge dock position free center centre off: free position"));

        OPTIONS.add(new ConfigOption("inventory_hud_visibility", "Visibility",
                "When the inventory shows: always, briefly when an item is picked up or dropped, or only when you press the Inventory HUD key.",
                ConfigCategory.VISUALS,
                () -> (float) AlpakaConfig.instance.inventoryHudVisibility,
                v -> { AlpakaConfig.instance.inventoryHudVisibility = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (InventoryHudVisibility.NAMES.length - 1),
                val -> InventoryHudVisibility.NAMES[Math.round(val)],
                "inventory hud always visible permanent show on pickup drop item change peek temporary keybind key press toggle hidden unbound controls mode")
                .choices(InventoryHudVisibility.NAMES));

        OPTIONS.add(ConfigOption.keybind("inventory_hud_key", "Key",
                "Shows or hides the inventory. Only works while Visibility is set to On Key Press. Unbound by default.",
                ConfigCategory.VISUALS,
                () -> net.alpaka.addons.features.inventoryhud.InventoryHudFeature.TOGGLE_KEY,
                "inventory hud toggle show hide"));

        OPTIONS.add(new ConfigOption("inventory_hud_vanilla_texture", "Chest Style",
                "Draws the panel as a three-row chest, using your resource pack.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryHudVanillaTexture,
                v -> { AlpakaConfig.instance.inventoryHudVanillaTexture = v; AlpakaConfig.save(); },
                "inventory texture resource pack vanilla slots real look skin"));

        OPTIONS.add(new ConfigOption("inventory_hud_frame", "Show Frame",
                "Draws the gradient frame around the flat panel.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryHudFrame,
                v -> { AlpakaConfig.instance.inventoryHudFrame = v; AlpakaConfig.save(); },
                "inventory hud frame border outline gradient rahmen hide remove flat panel"));

        OPTIONS.add(ConfigOption.color("inventory_hud_frame_start_color", "Frame Start Color",
                "The frame gradient's start color.",
                ConfigCategory.VISUALS,
                c -> c.inventoryHudFrameStart,
                v -> { AlpakaConfig.instance.inventoryHudFrameStart = v; AlpakaConfig.save(); },
                "inventory hud frame border outline gradient color start first picker flat panel's"));

        OPTIONS.add(ConfigOption.color("inventory_hud_frame_end_color", "Frame End Color",
                "The frame gradient's end color.",
                ConfigCategory.VISUALS,
                c -> c.inventoryHudFrameEnd,
                v -> { AlpakaConfig.instance.inventoryHudFrameEnd = v; AlpakaConfig.save(); },
                "inventory hud frame border outline gradient color end second picker flat panel's"));

        OPTIONS.add(new ConfigOption("inventory_hud_bg_opacity", "Background Opacity",
                "How dark the backdrop behind the slots is. 0% leaves only the frame.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryHudBackgroundOpacity,
                v -> { AlpakaConfig.instance.inventoryHudBackgroundOpacity = v; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> val == 0.0f ? "Off (0%)" : String.format(Locale.ROOT, "%.0f%%", val),
                "inventory hud background opacity transparent blur tint backdrop strength tint off"));


        // --- 2. ITEM VIEWMODEL ---

        OPTIONS.add(new ConfigOption("item_size_feature", "Viewmodel Modifiers",
                "Adjusts the size, position and rotation of your hand and held item.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSizeFeatureEnabled,
                v -> { AlpakaConfig.instance.itemSizeFeatureEnabled = v; AlpakaConfig.save(); },
                "viewmodel item size scale enable custom hand"));

        OPTIONS.add(new ConfigOption("Viewmodel Adjustments", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("item_scale", "Item Scale",
                "How big the held item is drawn. 1.00x is vanilla.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemScale,
                v -> { AlpakaConfig.instance.itemScale = v; AlpakaConfig.save(); },
                0.2f, 2.5f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "scale size item hand viewmodel big small item scale (size) multiplier"));

        OPTIONS.add(new ConfigOption("item_x_offset", "X Offset (Left/Right)",
                "Moves the hand left or right.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemXOffset,
                v -> { AlpakaConfig.instance.itemXOffset = v; AlpakaConfig.save(); },
                -1.5f, 1.5f, val -> String.format(Locale.ROOT, "%.2f", val),
                "position x offset left right hand horizontal"));

        OPTIONS.add(new ConfigOption("item_y_offset", "Y Offset (Up/Down)",
                "Moves the hand up or down.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemYOffset,
                v -> { AlpakaConfig.instance.itemYOffset = v; AlpakaConfig.save(); },
                -1.5f, 1.5f, val -> String.format(Locale.ROOT, "%.2f", val),
                "position y offset up down height hand vertical"));

        OPTIONS.add(new ConfigOption("item_z_offset", "Z Offset (Forward/Back)",
                "Moves the hand forward or back.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemZOffset,
                v -> { AlpakaConfig.instance.itemZOffset = v; AlpakaConfig.save(); },
                -1.5f, 1.5f, val -> String.format(Locale.ROOT, "%.2f", val),
                "position z offset forward back depth hand backward"));

        OPTIONS.add(new ConfigOption("item_rotation_x", "Rotation Pitch (X)",
                "Tilts the hand forward or back.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemRotationX,
                v -> { AlpakaConfig.instance.itemRotationX = v; AlpakaConfig.save(); },
                -180.0f, 180.0f, val -> String.format(Locale.ROOT, "%.0f°", val),
                "rotation pitch x angle tilt backward"));

        OPTIONS.add(new ConfigOption("item_rotation_y", "Rotation Yaw (Y)",
                "Turns the hand left or right.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemRotationY,
                v -> { AlpakaConfig.instance.itemRotationY = v; AlpakaConfig.save(); },
                -180.0f, 180.0f, val -> String.format(Locale.ROOT, "%.0f°", val),
                "rotation yaw y angle turn side to side"));

        OPTIONS.add(new ConfigOption("item_rotation_z", "Rotation Roll (Z)",
                "Rolls the hand to either side.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemRotationZ,
                v -> { AlpakaConfig.instance.itemRotationZ = v; AlpakaConfig.save(); },
                -180.0f, 180.0f, val -> String.format(Locale.ROOT, "%.0f°", val),
                "rotation roll z angle side tilt side to side"));

        OPTIONS.add(new ConfigOption("item_sway_disabled", "Disable Hand Sway",
                "Stops the hand from swaying when you turn the camera.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwayDisabled,
                v -> { AlpakaConfig.instance.itemSwayDisabled = v; AlpakaConfig.save(); },
                "sway hand motion movement camera steady disables"));

        OPTIONS.add(new ConfigOption("item_lighting_disabled", "Disable Item Lighting",
                "Removes the directional shading on the held item so it stays evenly lit while moving or turning.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemLightingDisabled,
                v -> { AlpakaConfig.instance.itemLightingDisabled = v; AlpakaConfig.save(); },
                "lighting light shading shadow flat unlit held item hand flicker"));

        OPTIONS.add(new ConfigOption("item_no_equip", "Disable Re-equip Animation",
                "Keeps the hand from dipping when the held item changes or after an attack. With Equip Animation on, switching slots still plays it.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemNoEquipEnabled,
                v -> { AlpakaConfig.instance.itemNoEquipEnabled = v; AlpakaConfig.save(); },
                "no equip reequip animation slot switch instant"));

        OPTIONS.add(new ConfigOption("item_ignore_empty_hand", "Ignore Empty Hand",
                "Applies the viewmodel changes only while you hold an item. Off, your empty hand takes the position, scale and swing settings but keeps its normal angle.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemIgnoreEmptyHandEnabled,
                v -> { AlpakaConfig.instance.itemIgnoreEmptyHandEnabled = v; AlpakaConfig.save(); },
                "ignore empty hand fist bare item only holding"));

        OPTIONS.add(new ConfigOption("Swing Customizations", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("swing_test", "Test Swing",
                "Swings the item in your hand once, only on your screen: no hit, nothing sent to the server.",
                ConfigCategory.VIEWMODEL,
                "Test Swing",
                parent -> net.alpaka.addons.features.viewmodel.SwingPreview.swing(),
                "swing test preview try animation hand item"));

        OPTIONS.add(new ConfigOption("item_swing_speed", "Swing Speed",
                "How fast the swing animation plays. 1.00x is vanilla.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwingSpeed,
                v -> { AlpakaConfig.instance.itemSwingSpeed = v; AlpakaConfig.save(); },
                0.1f, 1.5f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "swing speed attack animation fast slow multiplier"));

        OPTIONS.add(new ConfigOption("swing_drift_x", "Swing Drift X",
                "How far the item drifts sideways during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swingDriftX,
                v -> { AlpakaConfig.instance.swingDriftX = v; AlpakaConfig.save(); },
                -100.0f, 100.0f, val -> String.format(Locale.ROOT, "%.1f", val),
                "swing drift x lateral motion displacement"));

        OPTIONS.add(new ConfigOption("swing_drift_y", "Swing Drift Y",
                "How far the item drifts up or down during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swingDriftY,
                v -> { AlpakaConfig.instance.swingDriftY = v; AlpakaConfig.save(); },
                -100.0f, 100.0f, val -> String.format(Locale.ROOT, "%.1f", val),
                "swing drift y vertical motion displacement"));

        OPTIONS.add(new ConfigOption("swing_drift_z", "Swing Drift Z",
                "How far the item drifts forward or back during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swingDriftZ,
                v -> { AlpakaConfig.instance.swingDriftZ = v; AlpakaConfig.save(); },
                -100.0f, 100.0f, val -> String.format(Locale.ROOT, "%.1f", val),
                "swing drift z depth motion displacement"));

        OPTIONS.add(new ConfigOption("swing_arc_x", "Swing Arc Pitch",
                "Extra tilt forward or back during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swingArcX,
                v -> { AlpakaConfig.instance.swingArcX = v; AlpakaConfig.save(); },
                -180.0f, 180.0f, val -> String.format(Locale.ROOT, "%.0f°", val),
                "swing arc pitch angle rot additional rotation axis"));

        OPTIONS.add(new ConfigOption("swing_arc_y", "Swing Arc Yaw",
                "Extra turn left or right during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swingArcY,
                v -> { AlpakaConfig.instance.swingArcY = v; AlpakaConfig.save(); },
                -180.0f, 180.0f, val -> String.format(Locale.ROOT, "%.0f°", val),
                "swing arc yaw angle rot additional rotation axis"));

        OPTIONS.add(new ConfigOption("swing_arc_z", "Swing Arc Roll",
                "Extra roll to either side during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swingArcZ,
                v -> { AlpakaConfig.instance.swingArcZ = v; AlpakaConfig.save(); },
                -180.0f, 180.0f, val -> String.format(Locale.ROOT, "%.0f°", val),
                "swing arc roll angle rot additional rotation axis"));

        OPTIONS.add(new ConfigOption("item_swing_trans_disable", "Disable Swing Translation",
                "Keeps the item from shifting position during a swing.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwingTranslationDisabled,
                v -> { AlpakaConfig.instance.itemSwingTranslationDisabled = v; AlpakaConfig.save(); },
                "disable swing translation movement offset shift disables position translation swings"));

        OPTIONS.add(new ConfigOption("item_swing_always_finish", "Always Finish Swing",
                "Finishes every swing and chains held attacks without a pause.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwingAlwaysFinishEnabled,
                v -> { AlpakaConfig.instance.itemSwingAlwaysFinishEnabled = v; AlpakaConfig.save(); },
                "always finish swing complete attack animation"));

        OPTIONS.add(new ConfigOption("Equip Animation", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("item_equip_animation", "Equip Animation",
                "Animates the held item when you switch slots, in one of several styles. Works together with Disable Re-equip Animation.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemEquipAnimationEnabled,
                v -> { AlpakaConfig.instance.itemEquipAnimationEnabled = v; AlpakaConfig.save(); },
                "equip animation switch slot swap hotbar scroll reequip spin pop swoosh sweep rise"));

        OPTIONS.add(new ConfigOption("item_equip_animation_test", "Test Animation",
                "Plays the animation once on the item in your hand, only on your screen.",
                ConfigCategory.VIEWMODEL,
                "Test Animation",
                parent -> net.alpaka.addons.features.viewmodel.EquipAnimation.preview(),
                "equip animation test preview try play switch"));

        OPTIONS.add(new ConfigOption("item_equip_animation_style", "Style",
                "How the old item leaves and the new one arrives.",
                ConfigCategory.VIEWMODEL,
                () -> (float) AlpakaConfig.instance.itemEquipAnimationStyle,
                v -> { AlpakaConfig.instance.itemEquipAnimationStyle = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.viewmodel.EquipAnimation.STYLE_NAMES.length - 1),
                val -> net.alpaka.addons.features.viewmodel.EquipAnimation.STYLE_NAMES[Math.round(val)],
                "equip animation style vanilla rise spin pop swoosh sweep")
                .choices(net.alpaka.addons.features.viewmodel.EquipAnimation.STYLE_NAMES));

        OPTIONS.add(new ConfigOption("item_equip_animation_intensity", "Intensity",
                "How far the item moves. 0% swaps it instantly, 200% doubles the motion.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemEquipAnimationIntensity,
                v -> { AlpakaConfig.instance.itemEquipAnimationIntensity = (float) Math.round(v); AlpakaConfig.save(); },
                0.0f, 200.0f, val -> val == 0.0f ? "Instant (0%)" : String.format(Locale.ROOT, "%.0f%%", val),
                "equip animation intensity strength amount percent distance instant"));

        OPTIONS.add(new ConfigOption("item_equip_animation_speed", "Speed",
                "How fast the switch plays. 100% is vanilla's pace, lower values slow it down so the motion is easier to see.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemEquipAnimationSpeed,
                v -> { AlpakaConfig.instance.itemEquipAnimationSpeed = (float) Math.round(v); AlpakaConfig.save(); },
                20.0f, 200.0f, val -> String.format(Locale.ROOT, "%.0f%%", val),
                "equip animation speed fast slow duration time pace percent"));

        OPTIONS.add(new ConfigOption("Enchant Glow", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("item_enchant_glow", "Enchant Glow",
                "Draws an outline around the held item, in place of the enchantment glint.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemGlowEnabled,
                v -> { AlpakaConfig.instance.itemGlowEnabled = v; AlpakaConfig.save(); },
                "enchant glow enchanted outline halo aura shine glint runes glyphs held item hand sword effect"));

        OPTIONS.add(new ConfigOption("item_enchant_glow_mode", "Shown On",
                "Every held item, or only items with an enchantment glint.",
                ConfigCategory.VIEWMODEL,
                () -> (float) AlpakaConfig.instance.itemGlowMode,
                v -> { AlpakaConfig.instance.itemGlowMode = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.viewmodel.HandItemGlowFeature.MODE_NAMES.length - 1),
                val -> net.alpaka.addons.features.viewmodel.HandItemGlowFeature.MODE_NAMES[Math.round(val)],
                "enchant glow mode enchanted only every item glint")
                .choices(net.alpaka.addons.features.viewmodel.HandItemGlowFeature.MODE_NAMES));

        OPTIONS.add(new ConfigOption("item_enchant_glow_rarity", "Rarity Color",
                "Colors the outline like the item's SkyBlock rarity, gold for Legendary for example. Items without a rarity use the color below.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemGlowRarityColor,
                v -> { AlpakaConfig.instance.itemGlowRarityColor = v; AlpakaConfig.save(); },
                "enchant glow rarity color tier common uncommon rare epic legendary mythic divine special skyblock automatic"));

        OPTIONS.add(ConfigOption.color("item_enchant_glow_outline_color", "Outline Color",
                "The color of the outline and its glow. Switch on Chroma in the picker for a rainbow.",
                ConfigCategory.VIEWMODEL,
                c -> c.itemGlowOutlineColor,
                v -> { AlpakaConfig.instance.itemGlowOutlineColor = v; AlpakaConfig.save(); },
                "enchant glow outline border edge halo color purple rainbow chroma")
                .withChroma(c -> c.itemGlowOutlineChroma, true));

        OPTIONS.add(new ConfigOption("item_enchant_glow_outline_width", "Outline Width",
                "How thick the outline is, in the item's own pixels, so it grows with the item.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemGlowOutlineThickness,
                v -> { AlpakaConfig.instance.itemGlowOutlineThickness = Math.round(v * 20.0f) / 20.0f; AlpakaConfig.save(); },
                0.05f, 1.5f, val -> {
                    float w = Math.round(val * 20.0f) / 20.0f;
                    return new java.math.BigDecimal(String.format(Locale.ROOT, "%.2f", w)).stripTrailingZeros().toPlainString()
                            + (w == 1.0f ? " Item Pixel" : " Item Pixels");
                },
                "enchant glow outline width thickness size border"));

        OPTIONS.add(new ConfigOption("item_enchant_glow_size", "Glow",
                "How far a soft glow reaches out from the outline.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemGlowSize,
                v -> { AlpakaConfig.instance.itemGlowSize = (float) Math.round(v); AlpakaConfig.save(); },
                0.0f, 64.0f, val -> val == 0.0f ? "Off" : String.format(Locale.ROOT, "%.0f", val),
                "enchant glow size radius reach spread halo bloom"));

        OPTIONS.add(new ConfigOption("item_enchant_glow_shimmer", "Shimmer",
                "A band of light runs over the item and its outline every few seconds.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemGlowShimmerEnabled,
                v -> { AlpakaConfig.instance.itemGlowShimmerEnabled = v; AlpakaConfig.save(); },
                "enchant glow shimmer sheen shine sweep band light animation"));

        OPTIONS.add(new ConfigOption("item_enchant_glow_runes", "Enchant Runes",
                "Glyphs of the enchanting table drift up around the item and fade away.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemGlowRunesEnabled,
                v -> { AlpakaConfig.instance.itemGlowRunesEnabled = v; AlpakaConfig.save(); },
                "enchant glow runes glyphs letters galactic alphabet enchanting table particles"));

        OPTIONS.add(new ConfigOption("Swing Trail", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("item_swing_trail", "Swing Trail",
                "Draws a solid sweep behind the tip of the held item when you strike, like the sweep attack particle.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwingTrailEnabled,
                v -> { AlpakaConfig.instance.itemSwingTrailEnabled = v; AlpakaConfig.save(); },
                "swing trail sweep slash streak swoosh arc crescent particle sword tip strike attack hit effect"));

        OPTIONS.add(ConfigOption.color("item_swing_trail_color", "Trail Color",
                "The color of the sweep.",
                ConfigCategory.VIEWMODEL,
                c -> c.itemSwingTrailColor,
                v -> { AlpakaConfig.instance.itemSwingTrailColor = v; AlpakaConfig.save(); },
                "swing trail sweep slash color white tint"));

        OPTIONS.add(new ConfigOption("item_swing_trail_duration", "Trail Length",
                "How long the sweep stays in the air. Longer also means more of the strike is drawn.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwingTrailDuration,
                v -> { AlpakaConfig.instance.itemSwingTrailDuration = (float) Math.round(v / 25.0f) * 25.0f; AlpakaConfig.save(); },
                SwingTrailFeature.MIN_LENGTH_MS, SwingTrailFeature.MAX_LENGTH_MS,
                val -> String.format(Locale.ROOT, "%.0f ms", val),
                "swing trail sweep slash length duration time long short lingers lifetime"));

        OPTIONS.add(new ConfigOption("item_swing_trail_width", "Trail Width",
                "How thick the sweep is.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemSwingTrailWidth,
                v -> { AlpakaConfig.instance.itemSwingTrailWidth = Math.round(v * 20.0f) / 20.0f; AlpakaConfig.save(); },
                SwingTrailFeature.MIN_WIDTH, SwingTrailFeature.MAX_WIDTH,
                val -> String.format(Locale.ROOT, "%.0f%%", val * 100.0f),
                "swing trail sweep slash width thick thin wide narrow size"));

        OPTIONS.add(new ConfigOption("Inspect Animation", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("item_inspect", "Inspect Animation",
                "Shows off the held item when you press the key, like a weapon inspect in shooters. Swords, tools, bows, blocks and other items each have their own animation. Only on your screen.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemInspectEnabled,
                v -> { AlpakaConfig.instance.itemInspectEnabled = v; AlpakaConfig.save(); },
                "inspect animation look item weapon show off twirl spin flip csgo valorant knife hand"));

        OPTIONS.add(ConfigOption.keybind("item_inspect_key", "Key",
                "The key that starts the inspect. Unbound by default.",
                ConfigCategory.VIEWMODEL,
                () -> net.alpaka.addons.features.viewmodel.ItemInspectFeature.INSPECT_KEY,
                "inspect animation key hotkey bind"));

        OPTIONS.add(new ConfigOption("item_inspect_speed", "Speed",
                "How fast the inspect plays. 1.00x is its normal pace.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.itemInspectSpeed,
                v -> { AlpakaConfig.instance.itemInspectSpeed = Math.round(v * 100.0f) / 100.0f; AlpakaConfig.save(); },
                0.5f, 2.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "inspect animation speed fast slow duration pace multiplier"));

        OPTIONS.add(new ConfigOption("Sword Blocking", ConfigCategory.VIEWMODEL));

        OPTIONS.add(new ConfigOption("item_sword_block", "Sword Blocking",
                "Holds a sword in the old 1.8 blocking pose while you hold the use key. Only on your screen: nothing is sent for it.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swordBlockEnabled,
                v -> { AlpakaConfig.instance.swordBlockEnabled = v; AlpakaConfig.save(); },
                "sword block blocking blockhit block hit 1.7 1.8 1.8.9 old animations right click pvp legacy"));

        OPTIONS.add(new ConfigOption("item_sword_block_hit", "1.7 Block-Hit",
                "Swings the sword in its blocking pose when you attack while blocking, as in 1.7. Off, it holds still as in 1.8.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swordBlockHit,
                v -> { AlpakaConfig.instance.swordBlockHit = v; AlpakaConfig.save(); },
                "sword block hit blockhit 1.7 swing attack while blocking old animations"));

        OPTIONS.add(new ConfigOption("item_sword_block_transition", "Transition",
                "How long the sword takes to move into and out of the blocking pose. Instant snaps there, as in 1.8.",
                ConfigCategory.VIEWMODEL,
                () -> AlpakaConfig.instance.swordBlockTransition,
                v -> { AlpakaConfig.instance.swordBlockTransition = (float) (Math.round(v / 10.0f) * 10); AlpakaConfig.save(); },
                0.0f, 300.0f, val -> val == 0.0f ? "Instant" : String.format(Locale.ROOT, "%.0f ms", val),
                "sword block transition smooth animation speed time duration instant snap fade ease"));

        OPTIONS.add(new ConfigOption("item_viewmodel_reset", "Reset Viewmodel Settings",
                "Resets every viewmodel and swing value, Enchant Glow, Swing Trail and Equip Animation included. Presets are kept.",
                ConfigCategory.VIEWMODEL,
                "Reset Viewmodel Settings",
                parent -> AlpakaConfig.instance.resetItemViewmodel(),
                "reset viewmodel default defaults revert restore clear hand item size offset rotation swing enchant glow trail")
                .confirm("Reset Viewmodel Settings",
                        "Puts every viewmodel and swing value back to its default and turns Enchant Glow, Swing Trail and Equip Animation off. "
                                + "Viewmodel Modifiers stays as it is, and saved presets are kept. This cannot be undone.",
                        "Reset", true));

        OPTIONS.add(new ConfigOption("Viewmodel Presets", ConfigCategory.VIEWMODEL));

        OPTIONS.add(ConfigOption.presets("viewmodel_presets", "Presets", ConfigCategory.VIEWMODEL,
                "preset presets load save delete name new slot viewmodel hand size offset swing"));


        // --- 3. BLOCK OVERLAY ---

        OPTIONS.add(new ConfigOption("block_overlay_enabled", "Block Overlay",
                "Replaces the highlight on the block you aim at with a custom one.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockOverlayEnabled,
                v -> { AlpakaConfig.instance.blockOverlayEnabled = v; AlpakaConfig.save(); },
                "block overlay outline highlight render custom enable"));

        OPTIONS.add(new ConfigOption("Outline", ConfigCategory.BLOCK_OVERLAY));

        OPTIONS.add(new ConfigOption("block_outline_enabled", "Outline",
                "Draws an outline around the block you aim at.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockOutlineEnabled,
                v -> { AlpakaConfig.instance.blockOutlineEnabled = v; AlpakaConfig.save(); },
                "block outline border edge line draw block outline targeted borders"));

        OPTIONS.add(new ConfigOption("block_outline_thickness", "Outline Thickness",
                "How thick the outline is.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockOutlineThickness,
                v -> { AlpakaConfig.instance.blockOutlineThickness = v; AlpakaConfig.save(); },
                0.5f, 10.0f, val -> String.format(Locale.ROOT, "%.1f px", val),
                "outline thickness line width border size frame"));

        OPTIONS.add(ConfigOption.color("block_outline_color", "Outline Color",
                "The outline color. Switch on Chroma in the picker to cycle it through the rainbow.",
                ConfigCategory.BLOCK_OVERLAY,
                c -> c.blockOutlineColor,
                v -> { AlpakaConfig.instance.blockOutlineColor = v; AlpakaConfig.save(); },
                "block outline color picker rgb alpha cyan red blue chroma rainbow cycle")
                .withChroma(c -> c.blockOutlineChroma, false));

        OPTIONS.add(new ConfigOption("Fill", ConfigCategory.BLOCK_OVERLAY));

        OPTIONS.add(new ConfigOption("block_fill_enabled", "Fill",
                "Fills the faces of the block you aim at with a translucent color.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockFillEnabled,
                v -> { AlpakaConfig.instance.blockFillEnabled = v; AlpakaConfig.save(); },
                "block fill solid transparent face shading color block fill"));

        OPTIONS.add(ConfigOption.color("block_fill_color", "Fill Color",
                "The fill color, transparency included. Switch on Chroma in the picker to cycle it through the rainbow.",
                ConfigCategory.BLOCK_OVERLAY,
                c -> c.blockFillColor,
                v -> { AlpakaConfig.instance.blockFillColor = v; AlpakaConfig.save(); },
                "block fill color picker rgb alpha transparency tint chroma rainbow cycle")
                .withChroma(c -> c.blockFillChroma, false));

        OPTIONS.add(new ConfigOption("Animation", ConfigCategory.BLOCK_OVERLAY));

        OPTIONS.add(new ConfigOption("block_fade_in", "Smooth Fade-In",
                "Fades the overlay in when you aim at a new block.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockFadeInEnabled,
                v -> { AlpakaConfig.instance.blockFadeInEnabled = v; AlpakaConfig.save(); },
                "block overlay smooth fade in transition animation visuals"));

        OPTIONS.add(new ConfigOption("block_fade_in_duration", "Fade-In Duration",
                "How long the overlay takes to fade in.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> (float) AlpakaConfig.instance.blockFadeInDurationMs,
                v -> { AlpakaConfig.instance.blockFadeInDurationMs = Math.round(v); AlpakaConfig.save(); },
                50.0f, 1000.0f, val -> String.format(Locale.ROOT, "%d ms", Math.round(val)),
                "block fade in duration speed time ms transition overlay fade in duration"));

        OPTIONS.add(new ConfigOption("Filters", ConfigCategory.BLOCK_OVERLAY));

        OPTIONS.add(new ConfigOption("block_ignore_depth", "Show Through Walls",
                "Draws the outline of the block you aim at even when something is in front of it.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockIgnoreDepth,
                v -> { AlpakaConfig.instance.blockIgnoreDepth = v; AlpakaConfig.save(); },
                "ignore depth on top over walls see through blocks outline draw on top over anything only that block"));

        OPTIONS.add(new ConfigOption("block_ignore_plants", "Ignore Plants",
                "Hides the overlay when you aim at plants like grass, flowers or crops.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockIgnorePlants,
                v -> { AlpakaConfig.instance.blockIgnorePlants = v; AlpakaConfig.save(); },
                "ignore plants foliage grass flowers crops outline disable overlay disables block highlighting targeting"));

        OPTIONS.add(new ConfigOption("block_hide_on_etherwarp", "Hide While Aiming Etherwarp",
                "Hides the overlay while sneaking with an Etherwarp item.",
                ConfigCategory.BLOCK_OVERLAY,
                () -> AlpakaConfig.instance.blockHideOnEtherwarp,
                v -> { AlpakaConfig.instance.blockHideOnEtherwarp = v; AlpakaConfig.save(); },
                "etherwarp ether transmission conduit aspect void end teleport sneak hide overlay skyblock"));



        // --- 5. SKYBLOCK ---

        registerDungeonOptions();

        OPTIONS.add(new ConfigOption("waypoints", "Waypoints",
                "Your own waypoints on any island: marked blocks, and routes you walk stop by stop, such as a mining route. Shown through walls. Set them with the Add key or /awp.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsEnabled,
                v -> { AlpakaConfig.instance.waypointsEnabled = v; AlpakaConfig.save(); },
                "waypoints waypoint marker mark location coordinates coords route ordered mining crystal hollows gemstone coleweight skytils soopy import export beacon beam path navigation awp"));

        OPTIONS.add(ConfigOption.keybind("waypoints_key", "Key",
                "Opens the Waypoints menu. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.waypoints.WaypointsFeature.OPEN_KEY,
                "waypoints menu open"));

        OPTIONS.add(new ConfigOption("waypoints_edit", "Waypoints Menu",
                "Every group and route by island: rename, recolor, switch off, edit coordinates, and import or export through the clipboard (Coleweight, Skytils, SoopyV2). Also opens with /awp.",
                ConfigCategory.SKYBLOCK,
                "Edit Waypoints",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.client.WaypointsScreen(parent)),
                "waypoints menu edit list groups routes import export clipboard manage"));

        OPTIONS.add(ConfigOption.keybind("waypoints_add_key", "Add Key",
                "Sets a waypoint on the block you stand on. It goes into the group chosen in the Waypoints menu, or into the island's own group. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.waypoints.WaypointsFeature.ADD_KEY,
                "waypoints add set new here place stop route"));

        OPTIONS.add(new ConfigOption("waypoints_beam", "Beam",
                "A beam of light above every waypoint and above a route's next stop.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsBeam,
                v -> { AlpakaConfig.instance.waypointsBeam = v; AlpakaConfig.save(); },
                "waypoints beam beacon light column"));

        OPTIONS.add(new ConfigOption("waypoints_distance", "Show Distance",
                "Shows how many blocks away a waypoint is, behind its name.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsShowDistance,
                v -> { AlpakaConfig.instance.waypointsShowDistance = v; AlpakaConfig.save(); },
                "waypoints distance blocks meters away label"));

        OPTIONS.add(new ConfigOption("waypoints_label_scale", "Label Size",
                "How large the names of waypoints are.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsLabelScale,
                v -> { AlpakaConfig.instance.waypointsLabelScale = v; AlpakaConfig.save(); },
                0.5f, 3.0f, val -> String.format(Locale.ROOT, "%.1fx", val),
                "waypoints label name text size scale"));

        OPTIONS.add(ConfigOption.keybind("waypoints_next_key", "Next Stop Key",
                "Moves a route on to its next stop without walking there. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.waypoints.WaypointsFeature.NEXT_KEY,
                "waypoints route skip next stop forward"));

        OPTIONS.add(ConfigOption.keybind("waypoints_previous_key", "Previous Stop Key",
                "Moves a route back by one stop. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.waypoints.WaypointsFeature.PREVIOUS_KEY,
                "waypoints route back previous stop unskip"));

        OPTIONS.add(new ConfigOption("waypoints_route_range", "Route Reach",
                "How close you have to come to a route's next stop for the route to move on.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsRouteRange,
                v -> { AlpakaConfig.instance.waypointsRouteRange = Math.round(v * 2.0f) / 2.0f; AlpakaConfig.save(); },
                1.0f, 10.0f, val -> String.format(Locale.ROOT, "%.1f blocks", val),
                "waypoints route range reach distance radius advance next stop"));

        OPTIONS.add(new ConfigOption("waypoints_route_next_count", "Stops Ahead",
                "How many stops after the next one a route shows.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsRouteNextCount,
                v -> { AlpakaConfig.instance.waypointsRouteNextCount = Math.round(v); AlpakaConfig.save(); },
                0.0f, 5.0f, val -> String.format(Locale.ROOT, "%d", Math.round(val)),
                "waypoints route next count ahead look ahead stops shown"));

        OPTIONS.add(new ConfigOption("waypoints_route_line", "Line to Next Stop",
                "Draws a line from the crosshair to a route's next stop.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsLineToTarget,
                v -> { AlpakaConfig.instance.waypointsLineToTarget = v; AlpakaConfig.save(); },
                "waypoints route line tracer crosshair next stop"));

        OPTIONS.add(new ConfigOption("waypoints_route_show_all", "Show Whole Route",
                "Shows every stop of a route at once, joined by lines, instead of only the next ones. For building a route.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waypointsRouteShowAll,
                v -> { AlpakaConfig.instance.waypointsRouteShowAll = v; AlpakaConfig.save(); },
                "waypoints route show all whole setup mode build edit every stop"));

        OPTIONS.add(ConfigOption.color("waypoints_route_current_color", "Next Stop Color",
                "Color of the stop a route sends you to.",
                ConfigCategory.SKYBLOCK,
                c -> c.waypointsRouteCurrentColor,
                v -> { AlpakaConfig.instance.waypointsRouteCurrentColor = v; AlpakaConfig.save(); },
                "waypoints route color current next stop"));

        OPTIONS.add(ConfigOption.color("waypoints_route_next_color", "Stops Ahead Color",
                "Color of the stops after the next one, and of the lines between them.",
                ConfigCategory.SKYBLOCK,
                c -> c.waypointsRouteNextColor,
                v -> { AlpakaConfig.instance.waypointsRouteNextColor = v; AlpakaConfig.save(); },
                "waypoints route color ahead following"));

        OPTIONS.add(ConfigOption.color("waypoints_route_previous_color", "Previous Stop Color",
                "Color of the stop you just came from.",
                ConfigCategory.SKYBLOCK,
                c -> c.waypointsRoutePreviousColor,
                v -> { AlpakaConfig.instance.waypointsRoutePreviousColor = v; AlpakaConfig.save(); },
                "waypoints route color previous last"));

        registerIslandMinimapOptions();

        OPTIONS.add(new ConfigOption("Etherwarp Overlay", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("etherwarp_overlay", "Etherwarp Overlay",
                "Marks the block you will land on while sneaking with an Etherwarp item.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpOverlayEnabled,
                v -> { AlpakaConfig.instance.etherwarpOverlayEnabled = v; AlpakaConfig.save(); },
                "etherwarp ether transmission conduit aspect void teleport target block highlight overlay guess"));

        OPTIONS.add(ConfigOption.color("etherwarp_overlay_color", "Target Color",
                "The box color when the warp will work.",
                ConfigCategory.SKYBLOCK,
                c -> c.etherwarpOverlayColor,
                v -> { AlpakaConfig.instance.etherwarpOverlayColor = v; AlpakaConfig.save(); },
                "etherwarp color target box gold"));

        OPTIONS.add(new ConfigOption("etherwarp_show_fail", "Show Blocked Targets",
                "Marks a target with no room to stand too, in the blocked color.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpOverlayShowFail,
                v -> { AlpakaConfig.instance.etherwarpOverlayShowFail = v; AlpakaConfig.save(); },
                "etherwarp fail blocked invalid red no space fail color"));

        OPTIONS.add(ConfigOption.color("etherwarp_fail_color", "Blocked Color",
                "The box color when the warp will be refused.",
                ConfigCategory.SKYBLOCK,
                c -> c.etherwarpOverlayFailColor,
                v -> { AlpakaConfig.instance.etherwarpOverlayFailColor = v; AlpakaConfig.save(); },
                "etherwarp fail color red blocked fail color"));

        OPTIONS.add(new ConfigOption("etherwarp_fill", "Fill Target Block",
                "Fills the box translucently instead of drawing only its edges.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpOverlayFill,
                v -> { AlpakaConfig.instance.etherwarpOverlayFill = v; AlpakaConfig.save(); },
                "etherwarp fill filled box solid"));

        OPTIONS.add(new ConfigOption("etherwarp_thickness", "Outline Thickness",
                "How thick the target box's edges are.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpOverlayThickness,
                v -> { AlpakaConfig.instance.etherwarpOverlayThickness = v; AlpakaConfig.save(); },
                0.5f, 6.0f, val -> String.format(Locale.ROOT, "%.1f px", val),
                "etherwarp outline thickness width line edge px pixels"));

        OPTIONS.add(new ConfigOption("etherwarp_through_walls", "Show Through Walls",
                "Draws the box even when terrain is in front of it.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpOverlayThroughWalls,
                v -> { AlpakaConfig.instance.etherwarpOverlayThroughWalls = v; AlpakaConfig.save(); },
                "etherwarp through walls depth on top see"));

        OPTIONS.add(new ConfigOption("etherwarp_line", "Line to Target",
                "Draws a line from your feet to the target block.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpLineEnabled,
                v -> { AlpakaConfig.instance.etherwarpLineEnabled = v; AlpakaConfig.save(); },
                "etherwarp line tracer path feet target"));

        OPTIONS.add(new ConfigOption("etherwarp_line_width", "Line Thickness",
                "How thick the line to the target is.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.etherwarpLineWidth,
                v -> { AlpakaConfig.instance.etherwarpLineWidth = v; AlpakaConfig.save(); },
                1.0f, 12.0f, val -> String.format(Locale.ROOT, "%.0f px", val),
                "etherwarp line thickness width thin thick px pixels"));


        OPTIONS.add(new ConfigOption("Profit Tracker", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("profit_tracker", "Profit Tracker",
                "Counts what you earn and keeps each activity apart: every slayer boss, fishing, Diana, pests, farming, "
                        + "dragons, dungeons, and each island for everything else. Saved per profile, also as CSV files.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.profitTrackerEnabled,
                v -> { AlpakaConfig.instance.profitTrackerEnabled = v; AlpakaConfig.save(); },
                "profit tracker money coins per hour loot drops slayer fishing diana mythological pests farming dragon dungeon csv export session"));

        OPTIONS.add(ConfigOption.keybind("profit_tracker_key", "Key",
                "Shows or hides the Profit Tracker, also in your inventory or a menu. It keeps counting while hidden. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.profittracker.ProfitTracker.TOGGLE_KEY,
                "profit tracker toggle show hide"));

        OPTIONS.add(new ConfigOption("profit_tracker_only_in_inventory", "Only in Inventory",
                "Shows the tracker only while your inventory or a menu is open, not while you play. Click an item there to hide it.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.profitTrackerOnlyInInventory,
                v -> { AlpakaConfig.instance.profitTrackerOnlyInInventory = v; AlpakaConfig.save(); },
                "profit tracker only inventory menu container open hide outside playing hud"));

        OPTIONS.add(new ConfigOption("profit_tracker_scope", "Show",
                "This session's figures, or everything since you started tracking. Both are always saved.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.profitTrackerSessionOnly ? 0.0f : 1.0f,
                v -> { AlpakaConfig.instance.profitTrackerSessionOnly = Math.round(v) == 0; AlpakaConfig.save(); },
                0.0f, 1.0f,
                val -> PROFIT_SCOPES[Math.round(val)],
                "profit tracker session total all time scope display mode")
                .choices(PROFIT_SCOPES));

        OPTIONS.add(new ConfigOption("profit_tracker_price_side", "Bazaar Price",
                "What Bazaar items are worth: what you get selling them instantly, or with a sell offer.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.profitTrackerPriceSide,
                v -> { AlpakaConfig.instance.profitTrackerPriceSide = Math.round(v); AlpakaConfig.save(); },
                0.0f, 1.0f,
                val -> PROFIT_PRICE_SIDES[Math.round(val)],
                "profit tracker bazaar price instant sell offer buy order source")
                .choices(PROFIT_PRICE_SIDES));

        OPTIONS.add(new ConfigOption("profit_tracker_prefer_npc", "Prefer NPC Price",
                "Counts an item at what an NPC pays wherever that is more than the market price.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.profitTrackerPreferNpc,
                v -> { AlpakaConfig.instance.profitTrackerPreferNpc = v; AlpakaConfig.save(); },
                "profit tracker npc sell price merchant"));

        OPTIONS.add(new ConfigOption("profit_tracker_max_lines", "Item Lines",
                "How many items are listed; the rest are summed up in one line.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.profitTrackerMaxLines,
                v -> { AlpakaConfig.instance.profitTrackerMaxLines = Math.round(v); AlpakaConfig.save(); },
                3.0f, 20.0f,
                val -> Integer.toString(Math.round(val)),
                "profit tracker item lines rows count max limit"));

        OPTIONS.add(new ConfigOption("profit_tracker_open_folder", "CSV Files",
                "Opens the folder with profit-log.csv (every gain as it happened) and profit-summary.csv (the totals per activity).",
                ConfigCategory.SKYBLOCK,
                "Open Folder",
                parent -> net.alpaka.addons.features.profittracker.ProfitCommands.openFolder(),
                "profit tracker csv export excel spreadsheet file folder log summary"));

        OPTIONS.add(new ConfigOption("profit_tracker_reset_session", "Reset Session",
                "Clears this session's figures of the activity the tracker shows. All-time figures and the CSV log stay.",
                ConfigCategory.SKYBLOCK,
                "Reset Session",
                parent -> net.alpaka.addons.features.profittracker.ProfitTracker.INSTANCE.reset(false, false),
                "profit tracker reset session clear restart")
                .confirm("Reset Session", "Clear this session's figures of the activity the Profit Tracker shows?", "Reset", false));
        OPTIONS.add(new ConfigOption("Slayer Tracking", ConfigCategory.SKYBLOCK));


        OPTIONS.add(new ConfigOption("slayer_drop_tracker", "Slayer Drop Tracker",
                "Tracks your slayer bosses' kills and loot drops.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerDropTrackerEnabled,
                v -> { AlpakaConfig.instance.slayerDropTrackerEnabled = v; AlpakaConfig.save(); },
                "slayer drop tracker hypixel loot boss kill stats counter skyblock automatically"));


        OPTIONS.add(new ConfigOption("hide_hypixel_drop_message", "Hide Hypixel Drop Line",
                "Hides Hypixel's own drop message when the tracker reports that drop.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.hideHypixelDropMessage,
                v -> { AlpakaConfig.instance.hideHypixelDropMessage = v; AlpakaConfig.save(); },
                "hide hypixel drop message duplicate chat slayer very rare clean"));


        OPTIONS.add(new ConfigOption("slayer_rng_drop_guild_chat", "Share Buttons on RNG Drops",
                "Adds Guild and Party share buttons to a slayer's RNG drop. They fill your chat box; nothing is sent until you press Enter.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerRngDropGuildChatEnabled,
                v -> { AlpakaConfig.instance.slayerRngDropGuildChatEnabled = v; AlpakaConfig.save(); },
                "guild party chat gc pc announce share button rng drop rare dice judgement core warden heart flex top drops rarest"));

        OPTIONS.add(new ConfigOption("slayer_share_message", "Shared Message",
                "What the buttons put in your chat box: the tracker's line with the boss count, or Hypixel's drop message.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.slayerShareMessage,
                v -> { AlpakaConfig.instance.slayerShareMessage = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.slayer.SlayerDropTracker.SHARE_MESSAGE_NAMES.length - 1),
                val -> net.alpaka.addons.features.slayer.SlayerDropTracker.SHARE_MESSAGE_NAMES[Math.round(val)],
                "share message hypixel tracker line drop text guild party post").choices(net.alpaka.addons.features.slayer.SlayerDropTracker.SHARE_MESSAGE_NAMES));



        OPTIONS.add(new ConfigOption("Slayer Boss Timer", ConfigCategory.SKYBLOCK));


        OPTIONS.add(new ConfigOption("boss_spawn_alert", "Boss Spawn Alert",
                "Slides in a notification the moment your slayer boss spawns.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.bossSpawnAlertEnabled,
                v -> { AlpakaConfig.instance.bossSpawnAlertEnabled = v; AlpakaConfig.save(); },
                "boss spawn alert notification slayer popup toast warning notice"));

        // A setting of Boss Spawn Alert, not a feature of its own: it is the same nudge, a few
        // seconds earlier, while the cocooned boss hatches.
        OPTIONS.add(new ConfigOption("boss_cocoon_alert", "Cocoon Alert",
                "Also slides in a notice when your slayer boss spawns in a cocoon.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.bossCocoonAlertEnabled,
                v -> { AlpakaConfig.instance.bossCocoonAlertEnabled = v; AlpakaConfig.save(); },
                "boss cocoon cocooned alert notification slayer popup toast warning hatch"));

        OPTIONS.add(new ConfigOption("miniboss_alert", "Miniboss Alert",
                "Shows the name of a slayer miniboss under your crosshair when you spawn one.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.minibossAlertEnabled,
                v -> { AlpakaConfig.instance.minibossAlertEnabled = v; AlpakaConfig.save(); },
                "miniboss mini boss mini-boss alert title crosshair slayer spawn spawned name warning notice sven alpha follower soul primal atoned revenant primordial voidling demon"));

        OPTIONS.add(new ConfigOption("miniboss_alert_others", "Other Players' Minibosses",
                "Also shows minibosses other players spawn close to you.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.minibossAlertOthers,
                v -> { AlpakaConfig.instance.minibossAlertOthers = v; AlpakaConfig.save(); },
                "miniboss mini boss alert other others players nearby someone else spawn"));

        OPTIONS.add(new ConfigOption("slayer_timer", "Slayer Boss Timer",
                "Times each slayer boss fight, from the boss spawning until it dies.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerTimerEnabled,
                v -> { AlpakaConfig.instance.slayerTimerEnabled = v; AlpakaConfig.save(); },
                "slayer boss timer time fight duration personal best pb"));


        OPTIONS.add(new ConfigOption("slayer_timer_chat", "Boss Time in Chat",
                "Shows each boss's time in your chat, and calls out a new personal best.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerTimerChatEnabled,
                v -> { AlpakaConfig.instance.slayerTimerChatEnabled = v; AlpakaConfig.save(); },
                "slayer boss timer chat message announce personal best posts"));


        OPTIONS.add(new ConfigOption("slayer_timer_hud", "Boss Timer HUD",
                "Shows the running boss time on screen while the boss is up.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerTimerHudEnabled,
                v -> { AlpakaConfig.instance.slayerTimerHudEnabled = v; AlpakaConfig.save(); },
                "slayer boss timer hud live overlay screen"));

        OPTIONS.add(new ConfigOption("Sven Alpha Chief Solver", ConfigCategory.SKYBLOCK));


        OPTIONS.add(new ConfigOption("sven_alpha_chief_solver", "Sven Alpha Chief Solver",
                "On Sven Packmaster V, highlights the Alpha Chief the boss is possessing, or the boss while it is visible.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.svenAlphaChiefSolver,
                v -> { AlpakaConfig.instance.svenAlphaChiefSolver = v; AlpakaConfig.save(); },
                "sven packmaster soul wolf slayer tier 5 v t5 alpha chief council possessed solver highlight warrior ranger howling explosive"));

        OPTIONS.add(new ConfigOption("sven_alpha_chief_solver_line", "Alpha Chief Line",
                "Draws a line from your crosshair to the wolf the solver marks.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.svenAlphaChiefSolverLine,
                v -> { AlpakaConfig.instance.svenAlphaChiefSolverLine = v; AlpakaConfig.save(); },
                "sven alpha chief solver line tracer crosshair"));

        OPTIONS.add(ConfigOption.color("sven_alpha_chief_solver_color", "Alpha Chief Color",
                "Color of the solver's highlight and line.",
                ConfigCategory.SKYBLOCK,
                c -> c.svenAlphaChiefSolverColor,
                v -> { AlpakaConfig.instance.svenAlphaChiefSolverColor = v; AlpakaConfig.save(); },
                "sven alpha chief solver color colour"));

        OPTIONS.add(new ConfigOption("Slayer Session HUD", ConfigCategory.SKYBLOCK));


        OPTIONS.add(new ConfigOption("slayer_hud_enabled", "Slayer Session HUD",
                "Shows live session stats while a slayer quest is active.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerHudEnabled,
                v -> { AlpakaConfig.instance.slayerHudEnabled = v; AlpakaConfig.save(); },
                "slayer session hud stats xp bosses per hour timer rng dry streak skyblock"));


        OPTIONS.add(new ConfigOption("slayer_hud_lines", "Shown Lines",
                "Pick which lines the HUD shows.",
                ConfigCategory.SKYBLOCK,
                java.util.List.of(
                        new ConfigOption.ToggleEntry("Slayer Name",
                                () -> AlpakaConfig.instance.slayerHudShowTitle,
                                v -> { AlpakaConfig.instance.slayerHudShowTitle = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Total Slayer XP",
                                () -> AlpakaConfig.instance.slayerHudShowTotalXp,
                                v -> { AlpakaConfig.instance.slayerHudShowTotalXp = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Session XP",
                                () -> AlpakaConfig.instance.slayerHudShowSessionXp,
                                v -> { AlpakaConfig.instance.slayerHudShowSessionXp = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Slayer XP per Hour",
                                () -> AlpakaConfig.instance.slayerHudShowXpPerHour,
                                v -> { AlpakaConfig.instance.slayerHudShowXpPerHour = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Boss Count",
                                () -> AlpakaConfig.instance.slayerHudShowBossCount,
                                v -> { AlpakaConfig.instance.slayerHudShowBossCount = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Average Boss Time",
                                () -> AlpakaConfig.instance.slayerHudShowAvgBossTime,
                                v -> { AlpakaConfig.instance.slayerHudShowAvgBossTime = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Bosses per Hour",
                                () -> AlpakaConfig.instance.slayerHudShowBossesPerHour,
                                v -> { AlpakaConfig.instance.slayerHudShowBossesPerHour = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Session Time",
                                () -> AlpakaConfig.instance.slayerHudShowSessionTime,
                                v -> { AlpakaConfig.instance.slayerHudShowSessionTime = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Bosses Since RNG Drop",
                                () -> AlpakaConfig.instance.slayerHudShowSinceRngDrop,
                                v -> { AlpakaConfig.instance.slayerHudShowSinceRngDrop = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Polar Bear Effect",
                                () -> AlpakaConfig.instance.slayerHudShowBear,
                                v -> { AlpakaConfig.instance.slayerHudShowBear = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Ham Radio (Blaze)",
                                () -> AlpakaConfig.instance.slayerHudShowRadio,
                                v -> { AlpakaConfig.instance.slayerHudShowRadio = v; AlpakaConfig.save(); }),
                        new ConfigOption.ToggleEntry("Burning Vengeance (Blaze)",
                                () -> AlpakaConfig.instance.slayerHudShowVengeance,
                                v -> { AlpakaConfig.instance.slayerHudShowVengeance = v; AlpakaConfig.save(); })
                ),
                "slayer hud lines toggle show hide xp bosses per hour session time rng dry streak average bear gummy polar smoldering polarization effect slayer hud lines name total count session time ham radio blazetekk channel enjoyers burning vengeance dagger firedust kindlebane pyrochaos hellion shield attunement timer"));

        OPTIONS.add(new ConfigOption("slayer_hud_bear_blaze_only", "Bear Line Only on Blaze",
                "Shows the polar bear effect only on the Blaze HUD instead of on every slayer.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerHudBearBlazeOnly,
                v -> { AlpakaConfig.instance.slayerHudBearBlazeOnly = v; AlpakaConfig.save(); },
                "slayer hud bear polar gummy smoldering polarization blaze only inferno"));

        OPTIONS.add(new ConfigOption("slayer_hud_bear_messages", "Bear Chat Messages",
                "Warns in chat before the polar bear effect runs out, reminds you once it has, and says when it can't be told whether it is active.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerHudBearMessages,
                v -> { AlpakaConfig.instance.slayerHudBearMessages = v; AlpakaConfig.save(); },
                "slayer hud bear polar gummy smoldering polarization chat message countdown warning reminder ran out expired inactive unclear unknown effect"));


        OPTIONS.add(new ConfigOption("slayer_hud_only_in_areas", "Only in Slayer Areas",
                "Shows the HUD only where that slayer is run, like SkyHanni's profit tracker.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerHudOnlyInSlayerAreas,
                v -> { AlpakaConfig.instance.slayerHudOnlyInSlayerAreas = v; AlpakaConfig.save(); },
                "slayer hud area island restrict show everywhere anywhere zone slayer hud only in slayer areas"));


        OPTIONS.add(new ConfigOption("slayer_hud_afk_pause", "Pause After Idle",
                "How long you can stand still before the session timer pauses.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerHudAfkPauseSeconds,
                v -> { AlpakaConfig.instance.slayerHudAfkPauseSeconds = v; AlpakaConfig.save(); },
                5.0f, 300.0f, AlpakaConfigRegistry::formatDuration,
                "slayer session timer pause afk idle stand still seconds duration threshold session pause after standing still idle time"));


        OPTIONS.add(new ConfigOption("slayer_hud_pause_outside_area", "Pause Outside Slayer Area",
                "Pauses the session timer once you leave the slayer's area.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.slayerHudPauseOutsideArea,
                v -> { AlpakaConfig.instance.slayerHudPauseOutsideArea = v; AlpakaConfig.save(); },
                "slayer session pause outside area zone leave region timer stop pause session outside slayer area"));

        OPTIONS.add(new ConfigOption("Party", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("player_requests", "Player Requests",
                "Shows what other players ask of you as a notification: Y accepts, N dismisses it without answering.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerRequestsEnabled,
                v -> { AlpakaConfig.instance.playerRequestsEnabled = v; AlpakaConfig.save(); },
                "player requests party invite prompt trade friend guild duel accept join decline y n key popup hypixel"));

        OPTIONS.add(new ConfigOption("player_requests_party", "Party Invites",
                "Y joins the party you were invited to.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerRequestsParty,
                v -> { AlpakaConfig.instance.playerRequestsParty = v; AlpakaConfig.save(); },
                "player requests party invite prompt accept join"));

        OPTIONS.add(new ConfigOption("player_requests_trade", "Trade Requests",
                "Y accepts a trade request.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerRequestsTrade,
                v -> { AlpakaConfig.instance.playerRequestsTrade = v; AlpakaConfig.save(); },
                "player requests trade request accept"));

        OPTIONS.add(new ConfigOption("player_requests_friend", "Friend Requests",
                "Y accepts a friend request.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerRequestsFriend,
                v -> { AlpakaConfig.instance.playerRequestsFriend = v; AlpakaConfig.save(); },
                "player requests friend request accept"));

        OPTIONS.add(new ConfigOption("player_requests_guild", "Guild Invites",
                "Y joins the guild you were invited to.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerRequestsGuild,
                v -> { AlpakaConfig.instance.playerRequestsGuild = v; AlpakaConfig.save(); },
                "player requests guild invite accept join"));

        OPTIONS.add(new ConfigOption("player_requests_duel", "Duel Invites",
                "Y accepts a duel invite.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerRequestsDuel,
                v -> { AlpakaConfig.instance.playerRequestsDuel = v; AlpakaConfig.save(); },
                "player requests duel invite accept"));

        OPTIONS.add(new ConfigOption("npc_prompts", "NPC Prompts",
                "Shows what an NPC asks in chat as a notification you answer with a key instead of clicking the chat line: Y and N, or 1 to 5 when there are more than two choices.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.npcPromptsEnabled,
                v -> { AlpakaConfig.instance.npcPromptsEnabled = v; AlpakaConfig.save(); },
                "npc prompts dialog dialogue option select yes no y n key answer accept chat click overlay popup hypixel"));

        OPTIONS.add(new ConfigOption("npc_prompts_dialogs", "NPC Dialogs",
                "The choices an NPC offers, such as Yes and No. While more than two are shown, the keys 1 to 5 answer instead of changing the hotbar slot.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.npcPromptsDialogs,
                v -> { AlpakaConfig.instance.npcPromptsDialogs = v; AlpakaConfig.save(); },
                "npc prompts dialog dialogue option select an option yes no trapper trevor hoppity choices"));

        OPTIONS.add(new ConfigOption("npc_prompts_abiphone", "Abiphone Calls",
                "Y picks up an incoming call.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.npcPromptsAbiphone,
                v -> { AlpakaConfig.instance.npcPromptsAbiphone = v; AlpakaConfig.save(); },
                "npc prompts abiphone call ring pick up phone"));

        OPTIONS.add(new ConfigOption("npc_prompts_requeue", "Dungeon Re-Queue",
                "Y queues for the same floor again after a run.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.npcPromptsRequeue,
                v -> { AlpakaConfig.instance.npcPromptsRequeue = v; AlpakaConfig.save(); },
                "npc prompts dungeon catacombs requeue re-queue instancerequeue again floor"));

        OPTIONS.add(new ConfigOption("npc_prompts_gg", "Rare Drop GG",
                "Y says gg when Hypixel offers it under a rare drop announcement.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.npcPromptsGg,
                v -> { AlpakaConfig.instance.npcPromptsGg = v; AlpakaConfig.save(); },
                "npc prompts gg good game rare drop congratulate trophy fish"));

        OPTIONS.add(new ConfigOption("player_notes", "Player Notes",
                "Your own tags and notes on other players, such as Good Healer or Toxic: shown on Party Finder groups, in the tab list, over names in chat and when the player joins your party. Right-click a name in chat to write one, or use /anote. Kept on your computer only.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerNotesEnabled,
                v -> { AlpakaConfig.instance.playerNotesEnabled = v; AlpakaConfig.save(); GuiFont.refreshChat(); },
                "player notes note tag tags mark remember label good healer carry toxic friend leaver scammer blacklist party finder tab list chat hover anote"));

        OPTIONS.add(ConfigOption.keybind("player_notes_key", "Key",
                "Over a Party Finder group, opens the notes on its members; anywhere else, the list of all notes. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.playernotes.PlayerNotesFeature.KEY,
                "player notes open list party finder group"));

        OPTIONS.add(new ConfigOption("player_notes_list", "All Notes",
                "Every note with a search, and your list of tags: rename, recolor, reorder or delete them. Also opens with /anote.",
                ConfigCategory.SKYBLOCK,
                "Open Notes",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.features.playernotes.PlayerNotesScreen(parent, "", false)),
                "player notes list all search tags edit manage delete"));

        OPTIONS.add(new ConfigOption("player_notes_party_finder", "Party Finder",
                "A tag symbol on groups with a noted member, in the color of its first tag, and the notes under the members in the tooltip.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerNotesPartyFinder,
                v -> { AlpakaConfig.instance.playerNotesPartyFinder = v; AlpakaConfig.save(); },
                "player notes party finder group dungeon tooltip symbol"));

        OPTIONS.add(new ConfigOption("player_notes_tab_list", "Tab List",
                "A tag symbol after noted players in the tab list.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerNotesTabList,
                v -> { AlpakaConfig.instance.playerNotesTabList = v; AlpakaConfig.save(); },
                "player notes tab list player list symbol"));

        OPTIONS.add(new ConfigOption("player_notes_chat", "Chat Hover",
                "Your note in the text shown when hovering over a noted player's name in chat.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerNotesChat,
                v -> { AlpakaConfig.instance.playerNotesChat = v; AlpakaConfig.save(); GuiFont.refreshChat(); },
                "player notes chat hover name tooltip"));

        OPTIONS.add(new ConfigOption("player_notes_party_notice", "Party Join Notice",
                "A notification with your note when a noted player joins your party.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.playerNotesPartyNotice,
                v -> { AlpakaConfig.instance.playerNotesPartyNotice = v; AlpakaConfig.save(); },
                "player notes party join joined notification notice alert"));

        OPTIONS.add(new ConfigOption("party_commands", "Party Commands",
                "When a party member writes a command like !warp, !tps or !pt in party chat, a Y/N prompt offers to run it for them.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.partyCommandsEnabled,
                v -> { AlpakaConfig.instance.partyCommandsEnabled = v; AlpakaConfig.save(); },
                "party commands chat !warp !w !tps !ping !fps !pt !transfer !allinvite !coords !kick !f7 !m7 odin skyhanni prompt y n"));

        OPTIONS.add(new ConfigOption("party_commands_auto_answer", "Auto Answer",
                "Info and fun commands like !tps, !ping or !dice are answered in party chat right away, without the Y/N prompt: the mod then sends party chat on its own. Leader commands like !warp or !kick always ask.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.partyCommandsAutoAnswer,
                v -> { AlpakaConfig.instance.partyCommandsAutoAnswer = v; AlpakaConfig.save(); },
                "party commands auto answer reply automatic direct without confirmation prompt instant tps ping fps"));

        for (net.alpaka.addons.features.party.PartyCommand.Group group : net.alpaka.addons.features.party.PartyCommand.Group.values()) {
            java.util.List<ConfigOption.ToggleEntry> entries = new java.util.ArrayList<>();
            for (net.alpaka.addons.features.party.PartyCommand command : net.alpaka.addons.features.party.PartyCommand.values()) {
                if (command.group() != group) continue;
                entries.add(new ConfigOption.ToggleEntry(command.label(),
                        () -> net.alpaka.addons.features.party.PartyCommandsFeature.isCommandEnabled(command),
                        v -> net.alpaka.addons.features.party.PartyCommandsFeature.setCommandEnabled(command, v)));
            }
            String[] text = switch (group) {
                case LEADER -> new String[]{"party_commands_leader", "Leader Commands",
                        "Commands that need you to be the party leader. Kick, transfer, promote and demote start off."};
                case INFO -> new String[]{"party_commands_info", "Info Commands",
                        "Commands that post something about you in party chat, like your TPS or coordinates."};
                case FUN -> new String[]{"party_commands_fun", "Fun Commands",
                        "Dice, coin flip and the Magic 8-Ball, answered in party chat."};
            };
            OPTIONS.add(new ConfigOption(text[0], text[1], text[2], ConfigCategory.SKYBLOCK, entries,
                    "party commands pick which " + text[1].toLowerCase(java.util.Locale.ROOT)));
        }

        OPTIONS.add(new ConfigOption("vanguard_helper", "Vanguard Helper",
                "Alerts you to Vanguard calls in guild or party chat. Press Y to reply \"inv\" or N to dismiss.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.vanguardHelperEnabled,
                v -> { AlpakaConfig.instance.vanguardHelperEnabled = v; AlpakaConfig.save(); },
                "vanguard helper vang found own share host mineshaft glacite corpse guild party chat inv invite warp gambling prompt y n key mining"));

        OPTIONS.add(new ConfigOption("vanguard_share_own", "Share Own Finds",
                "When you find a Vanguard yourself, offers to call it out in guild or party chat, then to invite whoever answers.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.vanguardShareOwn,
                v -> { AlpakaConfig.instance.vanguardShareOwn = v; AlpakaConfig.save(); },
                "vanguard share own found find call out announce guild party chat invite warp host"));

        OPTIONS.add(new ConfigOption("vanguard_missing_key_warning", "Missing Key Warning",
                "Warns in the prompt and for up to five seconds after joining if you have no Skeleton Key in your inventory or hotbar.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.vanguardMissingKeyWarning,
                v -> { AlpakaConfig.instance.vanguardMissingKeyWarning = v; AlpakaConfig.save(); },
                "vanguard skeleton key warning inventory hotbar"));

        OPTIONS.add(new ConfigOption("vanguard_warning_sound", "Warning Sound",
                "Plays a short tone when the Missing Key Warning appears after you press Y.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.vanguardWarningSound,
                v -> { AlpakaConfig.instance.vanguardWarningSound = v; AlpakaConfig.save(); },
                "vanguard skeleton key warning sound alert"));

        OPTIONS.add(new ConfigOption("Commands", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("ignore_filler_panes", "Ignore Filler Panes",
                "Clicks on the empty glass panes in SkyBlock menus do nothing, so a missed click doesn't pick one up. Covers the black ones everywhere and the colored ones in menus like the Bazaar, the Auction House and the anvils.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.ignoreFillerPanesEnabled,
                v -> { AlpakaConfig.instance.ignoreFillerPanesEnabled = v; AlpakaConfig.save(); },
                "ignore filler glass pane black colored pink bazaar auction empty menu click misclick pick up gui inventory skyblock"));

        OPTIONS.add(new ConfigOption("item_protection", "Item Protection",
                "Press the Item Protection key over an item in a menu to protect it. A protected item can't be dropped, sold to an NPC shop, traded in, salvaged or put up for auction by accident. Press the key over it again to remove the protection. Works for items with an id of their own: weapons, armor, tools, accessories and pets.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.itemProtectionEnabled,
                v -> { AlpakaConfig.instance.itemProtectionEnabled = v; AlpakaConfig.save(); },
                "item protection protect lock locked favorite favourite safe drop sell salvage trade auction accident misclick keep slot hotkey key unbound"));

        OPTIONS.add(ConfigOption.keybind("item_protection_key", "Key",
                "The key to press over an item in a menu to protect it or remove its protection. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.itemprotection.ItemProtectionFeature.KEY,
                "item protection protect lock key"));

        OPTIONS.add(new ConfigOption("item_protection_dungeon_abilities", "Allow Dungeon Abilities",
                "Lets the drop key through while you hold a protected item in a dungeon run, where it uses your class ability instead of dropping the item. Dropping it out of a menu stays blocked.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.itemProtectionDungeonAbilities,
                v -> { AlpakaConfig.instance.itemProtectionDungeonAbilities = v; AlpakaConfig.save(); },
                "item protection dungeon catacombs class ability ultimate drop key q ctrl allow"));

        OPTIONS.add(new ConfigOption("item_protection_show_lock", "Show Lock",
                "Draws a small padlock on the slot of a protected item.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.itemProtectionShowLock,
                v -> { AlpakaConfig.instance.itemProtectionShowLock = v; AlpakaConfig.save(); },
                "item protection lock padlock icon mark slot show"));

        OPTIONS.add(new ConfigOption("Resource Pack", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("cache_resource_pack", "Cache Resource Pack",
                "Keeps Hypixel's resource pack loaded, so joining SkyBlock skips the loading screen.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.cacheResourcePackEnabled,
                v -> { AlpakaConfig.instance.cacheResourcePackEnabled = v; AlpakaConfig.save(); },
                "cache resource pack server pack texture loading screen reload join hypixel skyblock fast"));

        OPTIONS.add(new ConfigOption("original_textures", "Original Textures",
                "Hides Hypixel's resource pack: items, tooltips and text colors look like vanilla or your own resource pack. Items that never had another look keep Hypixel's. Switching reloads the resources once.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.originalTextures,
                v -> { AlpakaConfig.instance.originalTextures = v; AlpakaConfig.save(); },
                "original vanilla textures disable hide remove turn off hypixel server resource pack texture pack own custom old items legacy skyblock"));

        OPTIONS.add(new ConfigOption("Markets", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("market_price_history", "Price History",
                "Shows the price history from SkyCofl in the Item Value popup. Needs Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.marketPriceHistoryEnabled,
                v -> { AlpakaConfig.instance.marketPriceHistoryEnabled = v; AlpakaConfig.save(); },
                "price history graph chart coflnet skycofl bazaar auction trend range day week month"));

        OPTIONS.add(new ConfigOption("market_price_history_range", "Default Range",
                "How far back the graph goes when the popup opens. The range picked on the graph is remembered here.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.marketPriceHistoryRange,
                v -> { AlpakaConfig.instance.marketPriceHistoryRange = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.market.PriceHistory.Range.LABELS.length - 1),
                val -> net.alpaka.addons.features.market.PriceHistory.Range.LABELS[Math.round(val)],
                "price history range time span day week month all").choices(net.alpaka.addons.features.market.PriceHistory.Range.LABELS));

        OPTIONS.add(new ConfigOption("price_guard", "Price Guard",
                "Catches typos in a price: one for a Bazaar order or a BIN auction that would cost you dearly, such as 1.27 instead of 1.27m, has to be confirmed twice. Works on Hypixel's sign and with Custom Sign Input. BIN auctions need Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.priceGuardEnabled,
                v -> { AlpakaConfig.instance.priceGuardEnabled = v; AlpakaConfig.save(); },
                "price guard typo mistake warning confirm protect scam loss sell offer buy order bazaar auction bin sign"));

        OPTIONS.add(new ConfigOption("custom_sign_input", "Custom Sign Input",
                "Replaces Hypixel's sign for searches, prices and amounts with an input bar that shows what an amount like 1.5m means.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.customSignInputEnabled,
                v -> { AlpakaConfig.instance.customSignInputEnabled = v; AlpakaConfig.save(); },
                "sign input search price amount bid query text field bar auction bazaar"));

        OPTIONS.add(new ConfigOption("item_value", "Item Value",
                "Press the Item Value key over an item to see what it is worth, broken down into its enchantments, stars, gemstones and upgrades at current prices. Needs Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.itemValueEnabled,
                v -> { AlpakaConfig.instance.itemValueEnabled = v; AlpakaConfig.save(); },
                "item value worth price networth net worth estimate breakdown enchantments stars gemstones upgrades hotkey key popup lowest bin bazaar graph unbound controls"));

        OPTIONS.add(ConfigOption.keybind("item_value_key", "Key",
                "The key to press over an item in a menu. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.itemvalue.ItemValueFeature.KEY,
                "item value worth price"));

        OPTIONS.add(new ConfigOption("item_value_bazaar_price", "Bazaar Prices",
                "Whether parts sold on the Bazaar count at what they cost to buy now or at what they would sell for now.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.itemValueBazaarPrice,
                v -> { AlpakaConfig.instance.itemValueBazaarPrice = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.itemvalue.ItemPrices.SIDES.length - 1),
                val -> net.alpaka.addons.features.itemvalue.ItemPrices.SIDES[Math.round(val)],
                "item value bazaar price instant buy sell side order offer").choices(net.alpaka.addons.features.itemvalue.ItemPrices.SIDES));

        OPTIONS.add(new ConfigOption("chest_value", "Chest Value",
                "Press the Chest Value key in a chest, backpack, Ender Chest or your inventory to show what everything in it is worth: every item with its price and share of the total. It stays shown in every menu until you press the key again. Needs Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.chestValueEnabled,
                v -> { AlpakaConfig.instance.chestValueEnabled = v; AlpakaConfig.save(); },
                "chest value worth price networth net worth total inventory backpack ender chest storage container hotkey key panel overlay share lowest bin bazaar unbound controls"));

        OPTIONS.add(ConfigOption.keybind("chest_value_key", "Key",
                "The key to press in a menu, or anywhere else, to show or hide the panel. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.chestvalue.ChestValueFeature.KEY,
                "chest value worth price panel"));

        OPTIONS.add(new ConfigOption("chest_value_side", "Panel Side",
                "Which side of the menu the panel sits on. Left keeps it clear of item list mods such as NEU, REI and Skyblocker, which use the right.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.chestValueSide,
                v -> { AlpakaConfig.instance.chestValueSide = Math.round(v); AlpakaConfig.save(); },
                0.0f, 1.0f,
                val -> CHEST_VALUE_SIDES[Math.round(val)],
                "chest value side left right position place").choices(CHEST_VALUE_SIDES));

        OPTIONS.add(new ConfigOption("price_tooltip", "Price Tooltip",
                "Writes what a SkyBlock item costs under its tooltip: its lowest BIN and average price on the Auction House, its Bazaar buy and sell price, and its Item Value. Prices from Hypixel and SkyCofl; needs Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.priceTooltipEnabled,
                v -> { AlpakaConfig.instance.priceTooltipEnabled = v; AlpakaConfig.save(); },
                "price tooltip lore lowest bin lbin average avg median bazaar buy sell instant item value worth coins auction hotkey hold shift"));

        OPTIONS.add(ConfigOption.keybind("price_tooltip_key", "Key",
                "The key that shows the prices while held, or switches them on and off, as Show says. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.itemvalue.PriceTooltipFeature.KEY,
                "price tooltip key hold toggle"));

        OPTIONS.add(new ConfigOption("price_tooltip_mode", "Show",
                "Whether the prices are always in the tooltip, only while the key is held, or switched on and off with the key.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.priceTooltipMode,
                v -> { AlpakaConfig.instance.priceTooltipMode = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.itemvalue.PriceTooltipFeature.MODES.length - 1),
                val -> net.alpaka.addons.features.itemvalue.PriceTooltipFeature.MODES[Math.round(val)],
                "price tooltip show always hold held toggle key mode").choices(net.alpaka.addons.features.itemvalue.PriceTooltipFeature.MODES));

        OPTIONS.add(new ConfigOption("price_tooltip_lowest_bin", "Lowest BIN",
                "The cheapest Buy It Now of the item on the Auction House right now.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.priceTooltipLowestBin,
                v -> { AlpakaConfig.instance.priceTooltipLowestBin = v; AlpakaConfig.save(); },
                "price tooltip lowest bin lbin cheapest auction"));

        OPTIONS.add(new ConfigOption("price_tooltip_average", "Average Price",
                "What the item sold for on the Auction House over the last day, on average.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.priceTooltipAverage,
                v -> { AlpakaConfig.instance.priceTooltipAverage = v; AlpakaConfig.save(); },
                "price tooltip average avg mean sold auction day"));

        OPTIONS.add(new ConfigOption("price_tooltip_bazaar", "Bazaar Prices",
                "The instant buy and instant sell price of a Bazaar product.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.priceTooltipBazaar,
                v -> { AlpakaConfig.instance.priceTooltipBazaar = v; AlpakaConfig.save(); },
                "price tooltip bazaar buy sell instant"));

        OPTIONS.add(new ConfigOption("price_tooltip_item_value", "Item Value",
                "What the item is worth with its enchantments, stars, gemstones and upgrades, where they add to it.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.priceTooltipItemValue,
                v -> { AlpakaConfig.instance.priceTooltipItemValue = v; AlpakaConfig.save(); },
                "price tooltip item value worth networth enchantments stars gemstones upgrades"));

        OPTIONS.add(new ConfigOption("Profile", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("profile_dashboard", "Profile Dashboard",
                "/alpakaprofile opens a dashboard of your SkyBlock profile: networth, skills, dungeons, slayers, pets and collections, with graphs of your progress. /alpakaprofile <name> shows another player. Data from Hypixel's API; needs Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.profileDashboardEnabled,
                v -> { AlpakaConfig.instance.profileDashboardEnabled = v; AlpakaConfig.save(); },
                "profile dashboard stats statistics networth skills dungeons catacombs slayer pets collections graph progress history viewer pv command"));

        OPTIONS.add(new ConfigOption("profile_dashboard_open", "Open Dashboard",
                "Opens the dashboard on your own profile, as /alpakaprofile does.",
                ConfigCategory.SKYBLOCK,
                "Open Dashboard",
                parent -> net.alpaka.addons.features.profile.ProfileDashboardScreen.open(null, parent),
                "profile dashboard open show"));

        OPTIONS.add(new ConfigOption("profile_dashboard_skykings_key", "SkyKings API Key",
                "Needed for the dashboard's graphs: SkyKings records most players about once a day. Make a free key on skykings.net (log in with Discord, Dashboard › API Keys) and paste it here. Only sent to SkyKings, kept on this computer.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.skykingsApiKey,
                v -> { AlpakaConfig.instance.skykingsApiKey = v.trim(); },
                "sk_...",
                "skykings api key token history graph profile dashboard").secret(64));

        OPTIONS.add(new ConfigOption("drop_gallery", "Drop Gallery",
                "Takes a picture by itself when a rare drop comes, you beat a personal best or level up, and keeps them all in a gallery. Open it with the key, /alpakagallery or the button below.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryEnabled,
                v -> { AlpakaConfig.instance.dropGalleryEnabled = v; AlpakaConfig.save(); },
                "drop gallery screenshot picture photo auto automatic capture rare drop rng personal best pb record level up skill catacombs album"));

        OPTIONS.add(ConfigOption.keybind("drop_gallery_key", "Key",
                "Opens the gallery. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.gallery.DropGallery.OPEN_KEY,
                "drop gallery open key screenshots pictures"));

        OPTIONS.add(new ConfigOption("drop_gallery_open", "Gallery",
                "Every picture taken so far, by kind, island and date. Also opens with /alpakagallery.",
                ConfigCategory.SKYBLOCK,
                "Open Gallery",
                parent -> net.alpaka.addons.features.gallery.DropGallery.open(parent),
                "drop gallery open show pictures screenshots album"));

        OPTIONS.add(new ConfigOption("drop_gallery_drops", "Rare Drops",
                "A picture of rare drops, your own dyes and the RNG meter's item. A slayer's best drop is always kept.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryDrops,
                v -> { AlpakaConfig.instance.dropGalleryDrops = v; AlpakaConfig.save(); },
                "drop gallery rare drop very rare crazy rare pray to rngesus rng meter slayer pet dye"));

        OPTIONS.add(new ConfigOption("drop_gallery_lowest_drop", "Lowest Drop",
                "The least rare drop that gets a picture, by Hypixel's heading: \"RARE DROP!\" and up, or only the rarer ones.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dropGalleryLowestDrop,
                v -> { AlpakaConfig.instance.dropGalleryLowestDrop = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.gallery.DropGallery.LOWEST_DROP_NAMES.length - 1),
                val -> net.alpaka.addons.features.gallery.DropGallery.LOWEST_DROP_NAMES[Math.round(val)],
                "drop gallery lowest tier rarity rare very crazy rngesus minimum").choices(net.alpaka.addons.features.gallery.DropGallery.LOWEST_DROP_NAMES));

        OPTIONS.add(new ConfigOption("drop_gallery_min_value", "Minimum Value",
                "What a drop has to be worth for a picture, in coins. A drop without a known price still gets one. Needs Network Features for prices.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryMinValue,
                v -> { AlpakaConfig.instance.dropGalleryMinValue = Math.round(v * 2f) / 2f; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> val < 0.25f ? "Off" : String.format(Locale.ROOT, "%.1fM", Math.round(val * 2f) / 2f),
                "drop gallery minimum value price worth coins threshold"));

        OPTIONS.add(new ConfigOption("drop_gallery_bests", "Personal Bests",
                "A picture of a slayer boss killed faster than ever (needs the Slayer Timer) and of a dungeon floor's new record time.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryBests,
                v -> { AlpakaConfig.instance.dropGalleryBests = v; AlpakaConfig.save(); },
                "drop gallery personal best pb record fastest slayer boss time dungeon floor"));

        OPTIONS.add(new ConfigOption("drop_gallery_skills", "Skill Level Ups",
                "A picture when a skill levels up.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGallerySkills,
                v -> { AlpakaConfig.instance.dropGallerySkills = v; AlpakaConfig.save(); },
                "drop gallery skill level up combat mining farming foraging fishing enchanting alchemy taming"));

        OPTIONS.add(new ConfigOption("drop_gallery_catacombs", "Catacombs Level Ups",
                "A picture when your Catacombs level goes up.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryCatacombs,
                v -> { AlpakaConfig.instance.dropGalleryCatacombs = v; AlpakaConfig.save(); },
                "drop gallery catacombs dungeon level up"));

        OPTIONS.add(new ConfigOption("drop_gallery_hide_hud", "Hide HUD",
                "Takes the pictures without the HUD: the world and your hand, without chat, hotbar or the drop animation.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryHideHud,
                v -> { AlpakaConfig.instance.dropGalleryHideHud = v; AlpakaConfig.save(); },
                "drop gallery hide hud clean picture without interface f1"));

        OPTIONS.add(new ConfigOption("drop_gallery_notify", "Notification",
                "A notification once a picture is saved.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dropGalleryNotify,
                v -> { AlpakaConfig.instance.dropGalleryNotify = v; AlpakaConfig.save(); },
                "drop gallery notification notice saved toast"));

        OPTIONS.add(new ConfigOption("session_recap", "Session Recap",
                "A recap of every SkyBlock session when you leave Hypixel: time per island, coins made, skill XP, rare drops, slayer bosses and dungeon runs, compared with the session before. Read from the sidebar, tab list and chat; drop prices need Network Features.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.sessionRecapEnabled,
                v -> { AlpakaConfig.instance.sessionRecapEnabled = v; AlpakaConfig.save(); },
                "session recap summary playtime play time coins per hour profit skill xp rare drops history compare"));

        OPTIONS.add(ConfigOption.keybind("session_recap_key", "Key",
                "Opens the recap of the session so far.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.sessionrecap.SessionRecorder.OPEN_KEY,
                "session recap key open so far"));

        OPTIONS.add(new ConfigOption("session_recap_open", "Open Recap",
                "Opens the recap of the session being played, or of the last one, with the ones before it a click away.",
                ConfigCategory.SKYBLOCK,
                "Open Recap",
                parent -> net.alpaka.addons.features.sessionrecap.SessionRecorder.open(Minecraft.getInstance(), parent),
                "session recap open history last"));

        OPTIONS.add(new ConfigOption("session_recap_show_after_leaving", "Show After Leaving",
                "Opens the recap by itself in the first menu after you leave Hypixel. Without it, the key or the button shows it.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.sessionRecapShowAfterLeaving,
                v -> { AlpakaConfig.instance.sessionRecapShowAfterLeaving = v; AlpakaConfig.save(); },
                "session recap show open automatically after leaving logout disconnect"));

        OPTIONS.add(new ConfigOption("Guild Chat", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("guild_prefix", "Custom Guild Tag",
                "Shows your own tag instead of \"Guild >\". Works with Chat Tabs.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.guildPrefixEnabled,
                v -> { AlpakaConfig.instance.guildPrefixEnabled = v; AlpakaConfig.save(); },
                "guild chat prefix tag name replace custom color"));

        OPTIONS.add(new ConfigOption("guild_prefix_text", "Guild Tag",
                "Shown instead of \"Guild >\". Write color codes with &, as in \"&eLEMAN >\".",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.guildPrefixText,
                v -> { AlpakaConfig.instance.guildPrefixText = v; },
                "&eLEMAN >",
                "guild tag text prefix color code ampersand"));


        OPTIONS.add(new ConfigOption("bridge_bot_formatter", "Bridge Bot Formatter",
                "Shows relayed Discord messages as [Discord] instead of the bot's name and rank.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.bridgeBotFormatterEnabled,
                v -> { AlpakaConfig.instance.bridgeBotFormatterEnabled = v; AlpakaConfig.save(); },
                "bridge bot discord guild chat relay formatter format author webhook"));

        OPTIONS.add(new ConfigOption("bridge_bot_name", "Bridge Bot Name",
                "The relay account's in-game name.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.bridgeBotName,
                v -> { AlpakaConfig.instance.bridgeBotName = v; },
                "e.g. VultureGround",
                "bridge bot name account discord guild relay username set"));

        OPTIONS.add(new ConfigOption("Abilities", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("ragnarock", "Ragnarock",
                "Shows the Ragnarock's cast countdown under your crosshair instead of in the action bar, then \"Ragnarock\" or \"Cancelled\".",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.ragnarockEnabled,
                v -> { AlpakaConfig.instance.ragnarockEnabled = v; AlpakaConfig.save(); },
                "ragnarock ragnarok rag axe sword cast casting countdown timer crosshair action bar ability strength"));

        OPTIONS.add(new ConfigOption("ragnarock_strength_message", "Strength Message",
                "Shows how much Strength a cast gave you as a chat message only you can see.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.ragnarockStrengthMessage,
                v -> { AlpakaConfig.instance.ragnarockStrengthMessage = v; AlpakaConfig.save(); },
                "ragnarock ragnarok rag axe strength gained buff chat message"));

        OPTIONS.add(new ConfigOption("pickaxe_cooldown", "Pickaxe Cooldown",
                "Shows your pickaxe ability's cooldown at the crosshair: full when it is ready, filling up again after you use it.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.pickaxeCooldownEnabled,
                v -> { AlpakaConfig.instance.pickaxeCooldownEnabled = v; AlpakaConfig.save(); },
                "pickaxe ability cooldown mining speed boost pickobulus maniac miner gemstone infusion sheer force anomalous desire hotm heart of the mountain drill gauntlet timer ring circle bar crosshair"));

        OPTIONS.add(new ConfigOption("pickaxe_cooldown_style", "Style",
                "A ring around the crosshair, or a short bar under it.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.pickaxeCooldownStyle,
                v -> { AlpakaConfig.instance.pickaxeCooldownStyle = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (PickaxeCooldownFeature.STYLE_NAMES.length - 1),
                val -> PickaxeCooldownFeature.STYLE_NAMES[Math.round(val)],
                "pickaxe cooldown style ring circle bar progress shape").choices(PickaxeCooldownFeature.STYLE_NAMES));

        OPTIONS.add(ConfigOption.color("pickaxe_cooldown_color", "Cooldown Color",
                "The color of the ring or bar while it fills up.",
                ConfigCategory.SKYBLOCK,
                c -> c.pickaxeCooldownColor,
                v -> { AlpakaConfig.instance.pickaxeCooldownColor = v; AlpakaConfig.save(); },
                "pickaxe cooldown color ring bar filling"));

        OPTIONS.add(ConfigOption.color("pickaxe_cooldown_ready_color", "Ready Color",
                "The color of the full ring or bar, once the ability can be used.",
                ConfigCategory.SKYBLOCK,
                c -> c.pickaxeCooldownReadyColor,
                v -> { AlpakaConfig.instance.pickaxeCooldownReadyColor = v; AlpakaConfig.save(); },
                "pickaxe cooldown ready color full available green ring bar"));

        OPTIONS.add(new ConfigOption("pickaxe_cooldown_thickness", "Thickness",
                "How thick the ring or bar is.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.pickaxeCooldownThickness,
                v -> { AlpakaConfig.instance.pickaxeCooldownThickness = v; AlpakaConfig.save(); },
                PickaxeCooldownFeature.MIN_THICKNESS, PickaxeCooldownFeature.MAX_THICKNESS,
                val -> String.format(Locale.ROOT, "%.1f px", val),
                "pickaxe cooldown thickness width size ring bar px pixels"));

        OPTIONS.add(new ConfigOption("pickaxe_cooldown_only_holding", "Only While Holding a Tool",
                "Shows it only while a pickaxe, drill or gauntlet is in your hand.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.pickaxeCooldownOnlyHolding,
                v -> { AlpakaConfig.instance.pickaxeCooldownOnlyHolding = v; AlpakaConfig.save(); },
                "pickaxe cooldown holding hand tool drill gauntlet hide"));

        OPTIONS.add(new ConfigOption("pickaxe_cooldown_notify", "Notify When Ready",
                "Sends a notification the moment the ability can be used again.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.pickaxeCooldownNotify,
                v -> { AlpakaConfig.instance.pickaxeCooldownNotify = v; AlpakaConfig.save(); },
                "pickaxe cooldown notification notify ready available alert"));

        OPTIONS.add(new ConfigOption("dopamine_mining", "Dopamine Mining",
                "Makes mining feel good: coins burst out of the block on every Pristine proc, and a combo with a rank counts the blocks you break in a row.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineMiningEnabled,
                v -> { AlpakaConfig.instance.dopamineMiningEnabled = v; AlpakaConfig.save(); },
                "dopamine mining pristine proc coins gemstone combo streak rank style fun effect glacite crystal hollows dwarven mines juice"));

        OPTIONS.add(new ConfigOption("dopamine_test", "Test Effects",
                "Closes the menu and plays a few seconds of made-up mining, from a normal proc to one worth five.",
                ConfigCategory.SKYBLOCK,
                "Test Effects",
                parent -> {
                    net.alpaka.addons.features.dopamine.DopaminePreview.start();
                    // On the title screen there is nothing behind the menu to see.
                    if (Minecraft.getInstance().level != null) parent.onClose();
                },
                "dopamine mining test preview try demo sample"));

        OPTIONS.add(new ConfigOption("dopamine_coins", "Pristine Coins",
                "Throws coins out of the block on a Pristine proc. Two or more blocks at once throw more, and gemstones with them.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineCoins,
                v -> { AlpakaConfig.instance.dopamineCoins = v; AlpakaConfig.save(); },
                "dopamine mining pristine coins burst explosion particles gemstones proc"));

        OPTIONS.add(new ConfigOption("dopamine_coin_text", "Coin Value",
                "Shows over the coins what the proc is worth, at the price an NPC pays.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineCoinText,
                v -> { AlpakaConfig.instance.dopamineCoinText = v; AlpakaConfig.save(); },
                "dopamine mining pristine coins value worth price npc text number"));

        OPTIONS.add(new ConfigOption("dopamine_coin_amount", "Coin Amount",
                "How many coins fly.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineCoinAmount,
                v -> { AlpakaConfig.instance.dopamineCoinAmount = Math.round(v * 20.0f) / 20.0f; AlpakaConfig.save(); },
                0.25f, 2.0f, val -> Math.round(val * 100) + "%",
                "dopamine mining coins amount count density more less particles"));

        OPTIONS.add(new ConfigOption("dopamine_combo_hud", "Mining Combo",
                "Counts the blocks you break in a row on the HUD, those Mining Spread takes with them included.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineComboHud,
                v -> { AlpakaConfig.instance.dopamineComboHud = v; AlpakaConfig.save(); },
                "dopamine mining combo hud streak counter blocks row spread"));

        OPTIONS.add(new ConfigOption("dopamine_combo_parts", "Shown on the HUD",
                "The rank goes from D to SSS with quick, clean breaks. Efficiency compares the last minute with your own "
                        + "fastest breaks and switches. The feed lists what just happened.",
                ConfigCategory.SKYBLOCK,
                java.util.List.of(
                        toggle("Rank", c -> c.dopamineShowRank, (c, v) -> c.dopamineShowRank = v),
                        toggle("Efficiency", c -> c.dopamineShowEfficiency, (c, v) -> c.dopamineShowEfficiency = v),
                        toggle("Feed", c -> c.dopamineShowFeed, (c, v) -> c.dopamineShowFeed = v),
                        toggle("Best Combo", c -> c.dopamineShowBest, (c, v) -> c.dopamineShowBest = v)
                ),
                "dopamine mining combo hud rank style grade efficiency percent feed list best record pick show"));

        OPTIONS.add(new ConfigOption("dopamine_combo_position", "Edit Combo Position",
                "Move the combo, and scroll over it to resize it.", ConfigCategory.SKYBLOCK,
                "Open HUD Editor", parent -> Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.client.hud.HudEditorScreen(parent)),
                "dopamine mining combo hud editor move position size scale"));

        OPTIONS.add(new ConfigOption("dopamine_combo_blocks", "Counted Blocks",
                "Pick which blocks count for the combo.",
                ConfigCategory.SKYBLOCK,
                java.util.List.of(
                        toggle("Gemstones", c -> c.dopamineGemstones, (c, v) -> c.dopamineGemstones = v),
                        toggle("Mithril and Titanium", c -> c.dopamineMithril, (c, v) -> c.dopamineMithril = v),
                        toggle("Glacite, Umber and Tungsten", c -> c.dopamineGlacite, (c, v) -> c.dopamineGlacite = v),
                        toggle("Ores", c -> c.dopamineOres, (c, v) -> c.dopamineOres = v),
                        toggle("Hard Stone", c -> c.dopamineHardStone, (c, v) -> c.dopamineHardStone = v)
                ),
                "dopamine mining combo blocks gemstones mithril titanium glacite umber tungsten ores hard stone pick"));

        OPTIONS.add(new ConfigOption("dopamine_combo_time", "Combo Time",
                "How long you can go without breaking a block before the combo ends.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineComboSeconds,
                v -> { AlpakaConfig.instance.dopamineComboSeconds = Math.round(v); AlpakaConfig.save(); },
                3.0f, 20.0f, val -> Math.round(val) + " s",
                "dopamine mining combo time timeout seconds duration length"));

        OPTIONS.add(new ConfigOption("dopamine_milestones", "Milestones",
                "Confetti and a chime for every 50 blocks of a combo.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineMilestones,
                v -> { AlpakaConfig.instance.dopamineMilestones = v; AlpakaConfig.save(); },
                "dopamine mining combo milestone confetti celebration 50 100"));

        OPTIONS.add(new ConfigOption("dopamine_sounds", "Sounds",
                "Chimes for procs, ranks and a new best combo. Procs close together climb the scale.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineSounds,
                v -> { AlpakaConfig.instance.dopamineSounds = v; AlpakaConfig.save(); },
                "dopamine mining sounds chime bell pitch scale audio"));

        OPTIONS.add(new ConfigOption("dopamine_sound_volume", "Sound Volume",
                "How loud these sounds are.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dopamineSoundVolume,
                v -> { AlpakaConfig.instance.dopamineSoundVolume = v; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                "dopamine mining sound volume loudness quiet loud"));

        OPTIONS.add(new ConfigOption("dopamine_reset_best", "Reset Best Combo",
                "Forgets your longest combo, so the next one counts as the best again.",
                ConfigCategory.SKYBLOCK,
                "Reset",
                parent -> { AlpakaConfig.instance.dopamineBestCombo = 0; AlpakaConfig.save(); },
                "dopamine mining combo best record reset clear")
                .confirm("Reset Best Combo", "Forget your longest mining combo?", "Reset", true));

        OPTIONS.add(new ConfigOption("Damage Display", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("only_crit_damage", "Only Show Crit Damage",
                "Hides non-crit, fire, poison and ability damage tags on SkyBlock.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.onlyCritDamageEnabled,
                v -> { AlpakaConfig.instance.onlyCritDamageEnabled = v; AlpakaConfig.save(); },
                "damage indicator tags numbers hide non-crit fire poison abilities crit skyblock"));

        registerDpsMeterOptions();



        // --- 6. COSMETICS ---

        OPTIONS.add(new ConfigOption("Own Name Tag", ConfigCategory.COSMETICS));

        OPTIONS.add(new ConfigOption("custom_name_tag", "Custom Name Tag",
                "Shows your own name tag in third person, drawn with effects. Only you can see it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customNameTagEnabled,
                v -> { AlpakaConfig.instance.customNameTagEnabled = v; AlpakaConfig.save(); },
                "name tag nametag own player third person f5 cosmetic animation norisk"));

        OPTIONS.add(new ConfigOption("name_tag_color_mode", "Color Effect",
                "Vanilla keeps Hypixel's colors. Custom uses Name Tag Color, one color, a gradient or a rainbow as set in its picker. Pulse makes the letters throb.",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.nameTagColorEffect,
                v -> { AlpakaConfig.instance.nameTagColorEffect = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (CustomNameTagFeature.COLOR_MODE_NAMES.length - 1),
                val -> CustomNameTagFeature.COLOR_MODE_NAMES[Math.round(val)],
                "name tag color rainbow chroma gradient custom solid pulse effect mode").choices(CustomNameTagFeature.COLOR_MODE_NAMES));

        OPTIONS.add(new ConfigOption("name_tag_motion_mode", "Letter Motion",
                "Wave makes the letters bob one after another, Bounce hops the whole tag, Shake jitters.",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.nameTagMotionMode,
                v -> { AlpakaConfig.instance.nameTagMotionMode = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (CustomNameTagFeature.MOTION_MODE_NAMES.length - 1),
                val -> CustomNameTagFeature.MOTION_MODE_NAMES[Math.round(val)],
                "name tag motion wave wobble bounce jump shake jitter letters animation").choices(CustomNameTagFeature.MOTION_MODE_NAMES));

        OPTIONS.add(new ConfigOption("name_tag_speed", "Animation Speed",
                "How fast the colors move and the letters bob.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagAnimationSpeed,
                v -> { AlpakaConfig.instance.nameTagAnimationSpeed = v; AlpakaConfig.save(); },
                0.2f, 3.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "name tag animation speed fast slow"));

        OPTIONS.add(new ConfigOption("name_tag_scale", "Name Tag Size",
                "How big the tag is. 1.00x is vanilla.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagScale,
                v -> { AlpakaConfig.instance.nameTagScale = v; AlpakaConfig.save(); },
                0.5f, 2.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "name tag size scale big small relative"));

        OPTIONS.add(new ConfigOption("name_tag_height", "Name Tag Height",
                "Raises or lowers the tag from where vanilla would put it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagHeightOffset,
                v -> { AlpakaConfig.instance.nameTagHeightOffset = v; AlpakaConfig.save(); },
                -0.5f, 0.5f, val -> String.format(Locale.ROOT, "%+.2f blocks", val),
                "name tag height offset raise lower position up down"));

        OPTIONS.add(new ConfigOption("name_tag_color_whole", "Color the Rank Too",
                "Applies the color effect to the whole tag, rank prefix included, not just your name.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagColorWholeTag,
                v -> { AlpakaConfig.instance.nameTagColorWholeTag = v; AlpakaConfig.save(); },
                "name tag rank prefix mvp vip color whole tag"));

        OPTIONS.add(new ConfigOption("name_tag_outline", "Text Outline",
                "Draws each letter with a dark outline instead of a shadow.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagOutlineEnabled,
                v -> { AlpakaConfig.instance.nameTagOutlineEnabled = v; AlpakaConfig.save(); },
                "name tag outline border text glow"));

        OPTIONS.add(new ConfigOption("name_tag_shadow", "Text Shadow",
                "Adds the usual Minecraft drop shadow to the letters.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagShadowEnabled,
                v -> { AlpakaConfig.instance.nameTagShadowEnabled = v; AlpakaConfig.save(); },
                "name tag shadow text drop"));

        OPTIONS.add(new ConfigOption("name_tag_chroma_border", "Chroma Frame",
                "Draws a thin rainbow frame around the tag's backdrop.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagChromaBorderEnabled,
                v -> { AlpakaConfig.instance.nameTagChromaBorderEnabled = v; AlpakaConfig.save(); },
                "name tag frame border chroma rainbow backdrop"));

        OPTIONS.add(new ConfigOption("name_tag_background", "Backdrop",
                "Draws the dark box behind the letters. When off, the text floats on its own.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagBackgroundEnabled,
                v -> { AlpakaConfig.instance.nameTagBackgroundEnabled = v; AlpakaConfig.save(); },
                "name tag background backdrop box remove hide off"));

        OPTIONS.add(new ConfigOption("name_tag_bg_opacity", "Backdrop Opacity",
                "How dark the backdrop is. Vanilla is 25%.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.nameTagBackgroundOpacity,
                v -> { AlpakaConfig.instance.nameTagBackgroundOpacity = v; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> val == 0.0f ? "Off (0%)" : String.format(Locale.ROOT, "%.0f%%", val),
                "name tag background backdrop opacity dark box darkening letters"));

        OPTIONS.add(ConfigOption.color("name_tag_color", "Name Tag Color",
                "The color Custom draws the tag in. Its picker makes it one color, a gradient or a moving rainbow.",
                ConfigCategory.COSMETICS,
                c -> c.nameTagGradientStart,
                v -> { AlpakaConfig.instance.nameTagGradientStart = v; AlpakaConfig.save(); },
                "name tag color gradient start end solid picker chroma rainbow")
                .withGradient(c -> c.nameTagGradientEnd, v -> AlpakaConfig.instance.nameTagGradientEnd = v,
                        c -> c.nameTagGradient, v -> AlpakaConfig.instance.nameTagGradient = v)
                .withChroma(c -> c.nameTagChroma, true));

        OPTIONS.add(new ConfigOption("Sensei Hat", ConfigCategory.COSMETICS));

        OPTIONS.add(new ConfigOption("chroma_hat", "Sensei Hat",
                "Puts a translucent straw sensei hat on your own head. Only you can see it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.chromaHatEnabled,
                v -> { AlpakaConfig.instance.chromaHatEnabled = v; AlpakaConfig.save(); },
                "chroma hat sensei samurai kasa jingasa cosmetic head straw"));

        OPTIONS.add(ConfigOption.color("chroma_hat_color", "Hat Color",
                "The hat's color. Switch on Chroma in the picker for rainbow colors sweeping around it, glowing in the dark.",
                ConfigCategory.COSMETICS,
                c -> c.chromaHatColor,
                v -> { AlpakaConfig.instance.chromaHatColor = v; AlpakaConfig.save(); },
                "chroma hat color straw plain picker rainbow glow emissive speed")
                .withChroma(c -> c.chromaHatChroma, false));

        OPTIONS.add(new ConfigOption("chroma_hat_opacity", "Hat Opacity",
                "How solid the hat looks.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.chromaHatOpacity,
                v -> { AlpakaConfig.instance.chromaHatOpacity = v; AlpakaConfig.save(); },
                10.0f, 100.0f, val -> String.format(Locale.ROOT, "%.0f%%", val),
                "chroma hat opacity transparent translucent alpha"));

        OPTIONS.add(new ConfigOption("chroma_hat_size", "Hat Size",
                "How big the hat is, brim width and height.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.chromaHatSize,
                v -> { AlpakaConfig.instance.chromaHatSize = v; AlpakaConfig.save(); },
                0.6f, 1.6f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "chroma hat size scale big small brim"));

        OPTIONS.add(new ConfigOption("chroma_hat_height", "Hat Height",
                "Raises or lowers the hat. At 0 it rests on the head without touching the skin.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.chromaHatHeightOffset,
                v -> { AlpakaConfig.instance.chromaHatHeightOffset = v; AlpakaConfig.save(); },
                -0.3f, 0.3f, val -> String.format(Locale.ROOT, "%+.2f blocks", val),
                "chroma hat height offset raise lower float sit position"));

        OPTIONS.add(new ConfigOption("Aura", ConfigCategory.COSMETICS));

        OPTIONS.add(new ConfigOption("aura", "Aura",
                "Surrounds you with an animated aura of light in third person. Only you can see it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.auraEnabled,
                v -> { AlpakaConfig.instance.auraEnabled = v; AlpakaConfig.save(); },
                "aura effect glow particles orbs matrix digital rain code sigil magic circle fire flames galaxy stars fireflies storm lightning cosmetic third person f5"));

        OPTIONS.add(new ConfigOption("aura_effect", "Effect",
                "Which aura you wear: orbiting spirits, digital rain, a magic circle, flames, a galaxy, fireflies or lightning.",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.auraEffect,
                v -> { AlpakaConfig.instance.auraEffect = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (AuraFeature.EFFECT_NAMES.length - 1),
                val -> AuraFeature.EFFECT_NAMES[Math.round(val)],
                "aura effect type style spirit orbs matrix digital rain code arcane sigil inferno galaxy fireflies storm").choices(AuraFeature.EFFECT_NAMES));

        OPTIONS.add(new ConfigOption("aura_color_mode", "Colors",
                "Effect Colors keeps each effect's own colors. Custom blends between the two colors below.",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.auraColorMode,
                v -> { AlpakaConfig.instance.auraColorMode = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (AuraFeature.COLOR_MODE_NAMES.length - 1),
                val -> AuraFeature.COLOR_MODE_NAMES[Math.round(val)],
                "aura color colors rainbow chroma custom effect palette").choices(AuraFeature.COLOR_MODE_NAMES));

        OPTIONS.add(ConfigOption.color("aura_primary_color", "Primary Color",
                "The first color of the aura in the Custom color mode.",
                ConfigCategory.COSMETICS,
                c -> c.auraPrimaryColor,
                v -> { AlpakaConfig.instance.auraPrimaryColor = v; AlpakaConfig.save(); },
                "aura color primary first custom picker"));

        OPTIONS.add(ConfigOption.color("aura_secondary_color", "Secondary Color",
                "The second color of the aura in the Custom color mode.",
                ConfigCategory.COSMETICS,
                c -> c.auraSecondaryColor,
                v -> { AlpakaConfig.instance.auraSecondaryColor = v; AlpakaConfig.save(); },
                "aura color secondary second custom picker"));

        OPTIONS.add(new ConfigOption("aura_size", "Aura Size",
                "How far the aura reaches out from you.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.auraSize,
                v -> { AlpakaConfig.instance.auraSize = v; AlpakaConfig.save(); },
                0.5f, 2.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "aura size scale big small radius wide"));

        OPTIONS.add(new ConfigOption("aura_speed", "Animation Speed",
                "How fast the aura moves.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.auraSpeed,
                v -> { AlpakaConfig.instance.auraSpeed = v; AlpakaConfig.save(); },
                0.2f, 3.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "aura animation speed fast slow"));

        OPTIONS.add(new ConfigOption("aura_brightness", "Brightness",
                "How strongly the aura glows.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.auraBrightness,
                v -> { AlpakaConfig.instance.auraBrightness = v; AlpakaConfig.save(); },
                10.0f, 100.0f, val -> String.format(Locale.ROOT, "%.0f%%", val),
                "aura brightness glow strength intensity opacity"));

        OPTIONS.add(new ConfigOption("Player Scale", ConfigCategory.COSMETICS));

        OPTIONS.add(new ConfigOption("player_scale", "Player Scale",
                "Stretches or shrinks your model in third person. Purely visual, only you can see it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.playerScaleEnabled,
                v -> { AlpakaConfig.instance.playerScaleEnabled = v; AlpakaConfig.save(); },
                "player scale size model body big small tall wide giant tiny stretch shrink cosmetic third person f5"));

        OPTIONS.add(new ConfigOption("player_scale_x", "Width (X)",
                "How wide your model is, across the shoulders. 1.00x is vanilla.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.playerScaleX,
                v -> { AlpakaConfig.instance.playerScaleX = PlayerScaleFeature.snap(v); AlpakaConfig.save(); },
                PlayerScaleFeature.MIN_SCALE, PlayerScaleFeature.MAX_SCALE, val -> String.format(Locale.ROOT, "%.2fx", val),
                "player scale width x axis wide thin narrow broad side to side"));

        OPTIONS.add(new ConfigOption("player_scale_y", "Height (Y)",
                "How tall your model is. The feet stay on the ground, so it grows upward.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.playerScaleY,
                v -> { AlpakaConfig.instance.playerScaleY = PlayerScaleFeature.snap(v); AlpakaConfig.save(); },
                PlayerScaleFeature.MIN_SCALE, PlayerScaleFeature.MAX_SCALE, val -> String.format(Locale.ROOT, "%.2fx", val),
                "player scale height y axis tall short giant tiny feet to head upwards"));

        OPTIONS.add(new ConfigOption("player_scale_z", "Depth (Z)",
                "How deep your model is, front to back. It turns with the body, whichever way you face.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.playerScaleZ,
                v -> { AlpakaConfig.instance.playerScaleZ = PlayerScaleFeature.snap(v); AlpakaConfig.save(); },
                PlayerScaleFeature.MIN_SCALE, PlayerScaleFeature.MAX_SCALE, val -> String.format(Locale.ROOT, "%.2fx", val),
                "player scale depth z axis thick flat paper thin"));

        OPTIONS.add(new ConfigOption("player_scale_others", "Scale Other Players Too",
                "Scales other real players on SkyBlock too, but only ever shrinks them. Hitboxes are unchanged.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.playerScaleOthers,
                v -> { AlpakaConfig.instance.playerScaleOthers = v; AlpakaConfig.save(); },
                "player scale others other players everyone all everybody shrunk never enlarged"));

        OPTIONS.add(new ConfigOption("player_scale_reset", "Reset Scale",
                "Puts all three axes back to 1.00x. The toggle stays as it is.",
                ConfigCategory.COSMETICS,
                "Reset Scale",
                parent -> {
                    AlpakaConfig.instance.playerScaleX = 1.0f;
                    AlpakaConfig.instance.playerScaleY = 1.0f;
                    AlpakaConfig.instance.playerScaleZ = 1.0f;
                    AlpakaConfig.save();
                },
                "player scale reset default vanilla normal 1.0")
                .confirm("Reset Scale",
                        "Puts all three axes of your player scale back to 1.00x. This cannot be undone.",
                        "Reset", true));

        OPTIONS.add(new ConfigOption("Rare Drop Animation", ConfigCategory.COSMETICS));

        OPTIONS.add(new ConfigOption("rare_drop_animation", "Rare Drop Animation",
                "Shows a rare drop big on your screen, with a white outline, its name and its price. Only you can see it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationEnabled,
                v -> { AlpakaConfig.instance.rareDropAnimationEnabled = v; AlpakaConfig.save(); },
                "rare drop animation rng slayer dye dungeon chest pet archfiend dice warden heart judgement core necron handle white outline name pop price value cosmetic"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_test", "Test Animation",
                "Plays the animation with a sample drop: a slayer drop, a dye, a dungeon reward and a pet in turn. Nothing is sent to the server.",
                ConfigCategory.COSMETICS,
                "Test Animation",
                parent -> net.alpaka.addons.features.cosmetics.RareDropAnimation.test(),
                "rare drop animation test preview try play"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_slayer", "Slayer Drops",
                "Plays for a slayer's rarest drop, like Judgement Core or Warden Heart.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationSlayer,
                v -> { AlpakaConfig.instance.rareDropAnimationSlayer = v; AlpakaConfig.save(); },
                "rare drop animation slayer rng boss drop"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_dyes", "Dyes",
                "Plays when you find a dye.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationDyes,
                v -> { AlpakaConfig.instance.rareDropAnimationDyes = v; AlpakaConfig.save(); },
                "rare drop animation dye wow found"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_dungeon", "Dungeon Rewards",
                "Plays for a dungeon chest's rare reward, like Necron's Handle or a master star.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationDungeon,
                v -> { AlpakaConfig.instance.rareDropAnimationDungeon = v; AlpakaConfig.save(); },
                "rare drop animation dungeon chest reward bedrock necron handle master star"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_valuable", "Other Valuable Drops",
                "Plays for any other drop, pets included, worth at least the minimum value below.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationValuable,
                v -> { AlpakaConfig.instance.rareDropAnimationValuable = v; AlpakaConfig.save(); },
                "rare drop animation valuable expensive crazy rare insane pet drop worth price"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_min_value", "Minimum Value",
                "What another drop has to be worth for the animation. Needs Network Features for prices.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationMinValue,
                v -> { AlpakaConfig.instance.rareDropAnimationMinValue = v; AlpakaConfig.save(); },
                0.5f, 100.0f, val -> String.format(Locale.ROOT, "%.1fM", val),
                "rare drop animation minimum value price worth coins threshold"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_name", "Show Name",
                "Shows the item's name above it, in the color of its rarity.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationName,
                v -> { AlpakaConfig.instance.rareDropAnimationName = v; AlpakaConfig.save(); },
                "rare drop animation name title text rarity color"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_price", "Show Price",
                "Counts up below the item to what it sells for on the Bazaar or as the lowest BIN. Needs Network Features for prices.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationPrice,
                v -> { AlpakaConfig.instance.rareDropAnimationPrice = v; AlpakaConfig.save(); },
                "rare drop animation price value worth coins bazaar lowest bin text"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_size", "Size",
                "How big the item and its texts are.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationSize,
                v -> { AlpakaConfig.instance.rareDropAnimationSize = v; AlpakaConfig.save(); },
                0.5f, 2.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "rare drop animation size scale big small"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_duration", "Duration",
                "How long the drop stays before it fades away.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationDuration,
                v -> { AlpakaConfig.instance.rareDropAnimationDuration = v; AlpakaConfig.save(); },
                3.0f, 12.0f, val -> String.format(Locale.ROOT, "%.1f s", val),
                "rare drop animation duration time long short seconds"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_sound", "Sound",
                "Plays a rising chime as the item appears. Only you hear it.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationSound,
                v -> { AlpakaConfig.instance.rareDropAnimationSound = v; AlpakaConfig.save(); },
                "rare drop animation sound chime bell ding audio"));

        OPTIONS.add(new ConfigOption("rare_drop_animation_effects", "Sparks",
                "Small pixel sparks fly off the item as it appears.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.rareDropAnimationEffects,
                v -> { AlpakaConfig.instance.rareDropAnimationEffects = v; AlpakaConfig.save(); },
                "rare drop animation sparks sparkles particles special effects"));

        OPTIONS.add(new ConfigOption("Damage Tags", ConfigCategory.COSMETICS));

        OPTIONS.add(new ConfigOption("custom_damage_tags", "Custom Damage Tags",
                "Draws the damage numbers in gradients that pop up, float and fade. Visual only.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagsEnabled,
                v -> { AlpakaConfig.instance.customDamageTagsEnabled = v; AlpakaConfig.save(); },
                "damage tags numbers splash custom animated pop fade gradient crit replace hypixel"));

        OPTIONS.add(new ConfigOption("custom_damage_tag_scale", "Damage Tag Size",
                "How big the custom damage numbers are. Crits are drawn a quarter larger.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagScale,
                v -> { AlpakaConfig.instance.customDamageTagScale = v; AlpakaConfig.save(); },
                0.5f, 3.0f, val -> String.format(Locale.ROOT, "%.2fx", val),
                "damage tag size scale big small"));

        OPTIONS.add(new ConfigOption("custom_damage_tag_duration", "Damage Tag Duration",
                "How long a number stays before it has faded out.",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.customDamageTagDurationMs,
                v -> { AlpakaConfig.instance.customDamageTagDurationMs = Math.round(v / 50f) * 50; AlpakaConfig.save(); },
                400.0f, 3000.0f, val -> String.format(Locale.ROOT, "%.2f s", Math.round(val / 50f) * 50 / 1000f),
                "damage tag duration time lifetime fade long short"));

        OPTIONS.add(new ConfigOption("custom_damage_tag_pop", "Pop Strength",
                "How far a number overshoots its size when it appears. 0% just grows in.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagPopStrength * 100f,
                v -> { AlpakaConfig.instance.customDamageTagPopStrength = v / 100f; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> String.format(Locale.ROOT, "%.0f%%", val),
                "damage tag pop bounce overshoot animation"));

        OPTIONS.add(new ConfigOption("custom_damage_tag_rise", "Float Height",
                "How far a number drifts upward while it fades.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagRise,
                v -> { AlpakaConfig.instance.customDamageTagRise = v; AlpakaConfig.save(); },
                0.0f, 2.0f, val -> String.format(Locale.ROOT, "%.2f blocks", val),
                "damage tag float rise up drift height upwards"));

        OPTIONS.add(new ConfigOption("custom_damage_tag_format", "Number Format",
                "Hypixel's own format, shortened (1.2M), or in full with separators (1,234,567).",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.customDamageTagFormat,
                v -> { AlpakaConfig.instance.customDamageTagFormat = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (CustomDamageTagFeature.FORMAT_NAMES.length - 1),
                val -> CustomDamageTagFeature.FORMAT_NAMES[Math.round(val)],
                "damage tag number format compact short million k m b separator as hypixel compact full").choices(CustomDamageTagFeature.FORMAT_NAMES));

        OPTIONS.add(new ConfigOption("custom_damage_tag_flow", "Flowing Gradient",
                "Makes the gradient sway along the digits instead of standing still.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagFlowingGradient,
                v -> { AlpakaConfig.instance.customDamageTagFlowingGradient = v; AlpakaConfig.save(); },
                "damage tag gradient flow animated color shimmer"));


        OPTIONS.add(new ConfigOption("custom_damage_tag_shadow", "Damage Tag Shadow",
                "Draws a drop shadow behind the digits, so they read on bright backgrounds.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagShadow,
                v -> { AlpakaConfig.instance.customDamageTagShadow = v; AlpakaConfig.save(); },
                "damage tag shadow drop text"));


        OPTIONS.add(new ConfigOption("custom_damage_tag_hide_slayer", "Hide Near Slayer Bosses",
                "Hides the custom damage numbers on or right next to a slayer boss, yours or anyone's.",
                ConfigCategory.COSMETICS,
                () -> AlpakaConfig.instance.customDamageTagHideNearSlayerBoss,
                v -> { AlpakaConfig.instance.customDamageTagHideNearSlayerBoss = v; AlpakaConfig.save(); },
                "damage tag hide slayer boss near revenant tarantula sven voidgloom inferno demonlord vampire skyhanni"));

        OPTIONS.add(new ConfigOption("custom_damage_tag_dungeon_mode", "Hide in Dungeons",
                "Hides the custom damage numbers in the dungeon boss room, or for the whole run.",
                ConfigCategory.COSMETICS,
                () -> (float) AlpakaConfig.instance.customDamageTagDungeonMode,
                v -> { AlpakaConfig.instance.customDamageTagDungeonMode = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (CustomDamageTagFeature.DUNGEON_MODE_NAMES.length - 1),
                val -> CustomDamageTagFeature.DUNGEON_MODE_NAMES[Math.round(val)],
                "damage tag dungeon catacombs boss room floor hide master mode damage tags in dungeons show never whole run").choices(CustomDamageTagFeature.DUNGEON_MODE_NAMES));

        OPTIONS.add(ConfigOption.color("custom_damage_tag_normal_color", "Normal Hit Color",
                "The color of a normal hit. Its picker makes it one color, a gradient or a moving rainbow.",
                ConfigCategory.COSMETICS,
                c -> c.customDamageTagNormalStart,
                v -> { AlpakaConfig.instance.customDamageTagNormalStart = v; AlpakaConfig.save(); },
                "damage tag color gradient picker normal start end solid chroma rainbow")
                .withGradient(c -> c.customDamageTagNormalEnd, v -> AlpakaConfig.instance.customDamageTagNormalEnd = v,
                        c -> c.customDamageTagNormalGradient, v -> AlpakaConfig.instance.customDamageTagNormalGradient = v)
                .withChroma(c -> c.customDamageTagNormalChroma, true));

        OPTIONS.add(ConfigOption.color("custom_damage_tag_crit_color", "Crit Color",
                "The color of a crit. Its picker makes it one color, a gradient or a moving rainbow.",
                ConfigCategory.COSMETICS,
                c -> c.customDamageTagCritStart,
                v -> { AlpakaConfig.instance.customDamageTagCritStart = v; AlpakaConfig.save(); },
                "damage tag color gradient picker crit start end solid chroma rainbow")
                .withGradient(c -> c.customDamageTagCritEnd, v -> AlpakaConfig.instance.customDamageTagCritEnd = v,
                        c -> c.customDamageTagCritGradient, v -> AlpakaConfig.instance.customDamageTagCritGradient = v)
                .withChroma(c -> c.customDamageTagCritChroma, true));

        // --- 7. SOUND & UTILITY ---

        // The quick command list is edited far more often than any sound is retuned, so it heads
        // the tab rather than sitting below every sound option.
        OPTIONS.add(new ConfigOption("Utility", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("command_wheel_custom_commands", "Command Wheel",
                "A wheel of your own commands on a key.",
                ConfigCategory.SOUND_MISC,
                "Edit Commands",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.client.CommandWheelConfigScreen(parent)),
                "quick command wheel commands add remove edit custom list menu keybind quick command menu editor entries unbound controls"));

        OPTIONS.add(ConfigOption.keybind("command_wheel_key", "Key",
                "The key that opens the wheel. Unbound by default.",
                ConfigCategory.SOUND_MISC,
                () -> net.alpaka.addons.features.wheel.CommandWheelFeature.COMMAND_WHEEL_KEY,
                "quick command wheel open"));

        OPTIONS.add(new ConfigOption("command_wheel_toggle_mode", "Toggle Command Wheel",
                "Press the key once to open the wheel and click a command, instead of holding the key and releasing it.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.commandWheelToggleMode,
                v -> { AlpakaConfig.instance.commandWheelToggleMode = v; AlpakaConfig.save(); },
                "quick command wheel toggle hold press release click open mode keybind"));

        OPTIONS.add(new ConfigOption("command_wheel_hover_sound", "Hover Sound",
                "Plays the hotbar swap sound when you aim at another command.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.commandWheelHoverSound,
                v -> { AlpakaConfig.instance.commandWheelHoverSound = v; AlpakaConfig.save(); },
                "quick command wheel hover sound click tick hotbar swap select aim audio"));

        OPTIONS.add(new ConfigOption("command_shortcuts", "Command Shortcuts",
                "Short aliases for commands, such as /v for /visit (/v Steve still works), and keys that run a command.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.commandShortcutsEnabled,
                v -> { AlpakaConfig.instance.commandShortcutsEnabled = v; AlpakaConfig.save(); },
                "command shortcuts alias aliases abbreviation short keybind key bind hotkey run command visit warp skyblocker"));

        OPTIONS.add(new ConfigOption("command_shortcuts_edit", "Shortcuts",
                "Add, edit or remove aliases and key shortcuts.",
                ConfigCategory.SOUND_MISC,
                "Edit Shortcuts",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.client.CommandShortcutsConfigScreen(parent)),
                "command shortcuts alias aliases edit add remove keybind key bind hotkey list menu"));

        OPTIONS.add(new ConfigOption("inventory_buttons", "Inventory Buttons",
                "Your own buttons around the inventory and every chest or menu. A click runs their command.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.inventoryButtonsEnabled,
                v -> { AlpakaConfig.instance.inventoryButtonsEnabled = v; AlpakaConfig.save(); },
                "inventory buttons custom command shortcut chest menu gui icon quick storage pets wardrobe"));

        OPTIONS.add(new ConfigOption("inventory_buttons_edit", "Edit Inventory Buttons",
                "Add buttons, pick their command and icon, and drag them to where you want them. "
                        + "The icons of a SkyBlock menu can be picked once you have opened that menu.",
                ConfigCategory.SOUND_MISC,
                "Edit Buttons",
                parent -> Minecraft.getInstance().gui.setScreen(new net.alpaka.addons.client.InventoryButtonsEditorScreen(parent)),
                "inventory buttons edit add remove move place icon head menu command editor"));

        OPTIONS.add(new ConfigOption("inventory_buttons_skyblock_only", "Only on SkyBlock",
                "Show the inventory buttons only while you are on Hypixel SkyBlock.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.inventoryButtonsSkyblockOnly,
                v -> { AlpakaConfig.instance.inventoryButtonsSkyblockOnly = v; AlpakaConfig.save(); },
                "inventory buttons skyblock only hypixel"));

        OPTIONS.add(new ConfigOption("inventory_buttons_style", "Button Style",
                "How the buttons look: the Alpaka menu's dark tiles, vanilla's buttons in gray or dark, or the icon alone.",
                ConfigCategory.SOUND_MISC,
                () -> (float) net.alpaka.addons.features.inventorybuttons.InventoryButtonsFeature.styleIndex(AlpakaConfig.instance.inventoryButtonsStyle),
                v -> { AlpakaConfig.instance.inventoryButtonsStyle = net.alpaka.addons.features.inventorybuttons.InventoryButtonsFeature.STYLE_ORDER[Math.round(v)]; AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.inventorybuttons.InventoryButtonsFeature.STYLE_NAMES.length - 1),
                val -> net.alpaka.addons.features.inventorybuttons.InventoryButtonsFeature.STYLE_NAMES[Math.round(val)],
                "inventory buttons style look design alpaka vanilla dark icon only appearance theme")
                .choices(net.alpaka.addons.features.inventorybuttons.InventoryButtonsFeature.STYLE_NAMES));

        OPTIONS.add(ConfigOption.color("inventory_buttons_color", "Button Color",
                "The tile behind each icon in the Alpaka style.",
                ConfigCategory.SOUND_MISC,
                c -> c.inventoryButtonsColor,
                v -> { AlpakaConfig.instance.inventoryButtonsColor = v; AlpakaConfig.save(); },
                "inventory buttons color colour background tile appearance"));

        OPTIONS.add(new ConfigOption("inventory_buttons_rounding", "Corner Rounding",
                "How round the corners of the Alpaka style's tiles are.",
                ConfigCategory.SOUND_MISC,
                () -> (float) AlpakaConfig.instance.inventoryButtonsRounding,
                v -> { AlpakaConfig.instance.inventoryButtonsRounding = Math.round(v); AlpakaConfig.save(); },
                0.0f, 9.0f,
                val -> Math.round(val) + " px",
                "inventory buttons corner rounding radius round square appearance"));

        OPTIONS.add(new ConfigOption("always_sprint", "Always Sprint",
                "Sprints whenever you walk forward, no sprint key needed.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.alwaysSprintEnabled,
                v -> { AlpakaConfig.instance.alwaysSprintEnabled = v; AlpakaConfig.save(); },
                "always sprint auto run toggle movement key hold forward walking"));

        OPTIONS.add(new ConfigOption("always_sprint_ignore_garden", "Ignore Garden",
                "Always Sprint switches itself off while you are on the Garden.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.alwaysSprintIgnoreGarden,
                v -> { AlpakaConfig.instance.alwaysSprintIgnoreGarden = v; AlpakaConfig.save(); },
                "always sprint garden farming disable ignore off skyblock island"));

        OPTIONS.add(new ConfigOption("keep_cursor_position", "Keep Cursor Position",
                "The cursor stays where it is when one menu follows another, such as backpack pages, instead of jumping back to the middle.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.keepCursorPositionEnabled,
                v -> { AlpakaConfig.instance.keepCursorPositionEnabled = v; AlpakaConfig.save(); },
                "keep cursor position mouse reset center centre middle inventory menu backpack storage page gui no cursor reset"));

        OPTIONS.add(new ConfigOption("hide_inventory_effects", "Hide Effects",
                "Hides the list of active potion effects next to your inventory.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.hideInventoryEffects,
                v -> { AlpakaConfig.instance.hideInventoryEffects = v; AlpakaConfig.save(); },
                "hide effects potion effect status buffs inventory list side absorption night vision haste strength god potion"));

        OPTIONS.add(new ConfigOption("quick_join", "Quick Join",
                "Gets you into the game faster: straight into SkyBlock when you join Hypixel, and onto Hypixel when the game starts.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.quickJoinEnabled,
                v -> { AlpakaConfig.instance.quickJoinEnabled = v; AlpakaConfig.save(); },
                "quick join auto skyblock lobby warp hypixel connect fast start skip"));

        OPTIONS.add(new ConfigOption("quick_join_skyblock", "Join SkyBlock",
                "Sends /skyblock once you have joined Hypixel, unless you already landed in SkyBlock.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.quickJoinSkyblock,
                v -> { AlpakaConfig.instance.quickJoinSkyblock = v; AlpakaConfig.save(); },
                "quick join auto skyblock lobby warp command hypixel"));

        OPTIONS.add(new ConfigOption("quick_join_on_launch", "Join Hypixel on Launch",
                "Connects to Hypixel as soon as the game has started. Hold Shift while it loads to stay in the main menu.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.quickJoinOnLaunch,
                v -> { AlpakaConfig.instance.quickJoinOnLaunch = v; AlpakaConfig.save(); },
                "quick join launch startup start auto connect hypixel server main menu skip"));

        // Break Reminder, as one block so it collides with nothing around it; ConfigTree lists it
        // on the Main page. The intervals are minutes of play, and the leftmost step of Break
        // Every and Drink Every is Off.
        OPTIONS.add(new ConfigOption("break_reminder", "Break Reminder",
                "Reminds you to take a break after a stretch of play, and if you like to rest your eyes or drink. Never during a run, a boss or a fight: a reminder waits for the next quiet moment.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.breakReminderEnabled,
                v -> { AlpakaConfig.instance.breakReminderEnabled = v; AlpakaConfig.save(); },
                "break reminder pause rest health healthy play time playtime session stretch snooze idle afk"));

        OPTIONS.add(ConfigOption.preview("break_reminder_today", "Today", ConfigCategory.SOUND_MISC,
                net.alpaka.addons.features.breakreminder.BreakReminderFeature::statistic));

        OPTIONS.add(new ConfigOption("break_reminder_test", "Send Test Reminder",
                "Shows the break reminder as it looks. Its buttons only close it here.",
                ConfigCategory.SOUND_MISC,
                "Send Test Reminder",
                parent -> net.alpaka.addons.features.breakreminder.BreakReminderFeature.sendTest(),
                "break reminder test preview sample try show notice"));

        OPTIONS.add(new ConfigOption("break_reminder_every", "Break Every",
                "How long you play before a break reminder. Off leaves only the eye and drink reminders.",
                ConfigCategory.SOUND_MISC,
                () -> (float) offOr(AlpakaConfig.instance.breakReminderEveryMinutes, 15),
                v -> { AlpakaConfig.instance.breakReminderEveryMinutes = stepOrOff(v, 15); AlpakaConfig.save(); },
                15.0f, 180.0f, val -> minutesOrOff(val, 15),
                "break reminder interval every minutes hours play time how often long"));

        OPTIONS.add(new ConfigOption("break_reminder_snooze", "Snooze Length",
                "How much longer you play before a snoozed reminder comes back. A reminder left unanswered counts as snoozed.",
                ConfigCategory.SOUND_MISC,
                () -> (float) AlpakaConfig.instance.breakReminderSnoozeMinutes,
                v -> { AlpakaConfig.instance.breakReminderSnoozeMinutes = Math.round(v); AlpakaConfig.save(); },
                5.0f, 30.0f, val -> Math.round(val) + " min",
                "break reminder snooze later postpone delay minutes"));

        OPTIONS.add(new ConfigOption("break_reminder_eyes", "Eye Breaks",
                "Every 20 minutes of play, a reminder to look at something 20 feet away for 20 seconds: the 20-20-20 rule.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.breakReminderEyes,
                v -> { AlpakaConfig.instance.breakReminderEyes = v; AlpakaConfig.save(); },
                "break reminder eyes eye strain rest look away 20-20-20 screen"));

        OPTIONS.add(new ConfigOption("break_reminder_drink", "Drink Every",
                "How often a reminder to drink some water comes, in minutes of play.",
                ConfigCategory.SOUND_MISC,
                () -> (float) offOr(AlpakaConfig.instance.breakReminderDrinkMinutes, 10),
                v -> { AlpakaConfig.instance.breakReminderDrinkMinutes = stepOrOff(v, 10); AlpakaConfig.save(); },
                10.0f, 120.0f, val -> minutesOrOff(val, 10),
                "break reminder drink water hydrate hydration thirst"));

        OPTIONS.add(new ConfigOption("break_reminder_idle", "Idle After",
                "With no key, mouse movement or click for this long, the time stops counting as play, all of it.",
                ConfigCategory.SOUND_MISC,
                () -> (float) AlpakaConfig.instance.breakReminderIdleMinutes,
                v -> { AlpakaConfig.instance.breakReminderIdleMinutes = Math.round(v); AlpakaConfig.save(); },
                1.0f, 10.0f, val -> Math.round(val) + " min",
                "break reminder idle afk away inactive input minutes count"));

        OPTIONS.add(new ConfigOption("break_reminder_shortest_break", "Shortest Break",
                "Idle or in another window for this long counts as a break, and the count starts over.",
                ConfigCategory.SOUND_MISC,
                () -> (float) AlpakaConfig.instance.breakReminderShortestBreakMinutes,
                v -> { AlpakaConfig.instance.breakReminderShortestBreakMinutes = Math.round(v); AlpakaConfig.save(); },
                2.0f, 30.0f, val -> Math.round(val) + " min",
                "break reminder shortest break pause away reset minutes window unfocused"));

        OPTIONS.add(new ConfigOption("Island Soundtrack", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("island_soundtrack", "Island Soundtrack",
                "Plays dedicated music for every SkyBlock island, custom zones, and boss fights with smooth crossfading. Ships with 27 composed tracks and supports local .ogg overrides.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.islandSoundtrackEnabled,
                v -> {
                    AlpakaConfig.instance.islandSoundtrackEnabled = v;
                    AlpakaConfig.save();
                    net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.onConfigChanged();
                },
                "island soundtrack music ogg custom bgm crossfade zone boss ost audio"));

        OPTIONS.add(new ConfigOption("island_soundtrack_volume", "Volume",
                "How loud the Island Soundtrack plays (scaled by Minecraft's Master and Music sliders).",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.islandSoundtrackVolume,
                v -> { AlpakaConfig.instance.islandSoundtrackVolume = v; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                "island soundtrack music volume loudness gain percent"));

        OPTIONS.add(new ConfigOption("island_soundtrack_crossfade", "Crossfade",
                "How long it takes to blend between tracks when changing islands, zones, or entering a boss fight.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.islandSoundtrackCrossfadeSeconds,
                v -> { AlpakaConfig.instance.islandSoundtrackCrossfadeSeconds = Math.round(v * 2.0f) / 2.0f; AlpakaConfig.save(); },
                0.5f, 8.0f, val -> String.format(Locale.ROOT, "%.1fs", Math.round(val * 2.0f) / 2.0f),
                "island soundtrack crossfade fade blend transition seconds"));

        OPTIONS.add(new ConfigOption("island_soundtrack_builtin", "Built-in Soundtrack",
                "Use the mod's 27 composed SkyBlock island and boss tracks whenever no local .ogg file is set.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.islandSoundtrackUseBuiltin,
                v -> {
                    AlpakaConfig.instance.islandSoundtrackUseBuiltin = v;
                    AlpakaConfig.save();
                    net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.onConfigChanged();
                },
                "island soundtrack builtin default composed ost music"));

        OPTIONS.add(new ConfigOption("island_soundtrack_boss_music", "Boss Fight Music",
                "Switch to dedicated battle music during Slayer bosses, Catacombs boss rooms, Dragons, and world bosses.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.islandSoundtrackBossMusic,
                v -> {
                    AlpakaConfig.instance.islandSoundtrackBossMusic = v;
                    AlpakaConfig.save();
                    net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.onConfigChanged();
                },
                "island soundtrack boss fight slayer dungeon dragon music"));

        OPTIONS.add(new ConfigOption("island_soundtrack_now_playing", "Now Playing Notice",
                "Shows a short notice with the track title whenever the soundtrack switches.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.islandSoundtrackNowPlaying,
                v -> { AlpakaConfig.instance.islandSoundtrackNowPlaying = v; AlpakaConfig.save(); },
                "island soundtrack now playing notification toast title"));

        OPTIONS.add(new ConfigOption("island_soundtrack_manage", "Manage Tracks",
                "Preview all 24 islands and boss themes, pick local .ogg overrides, mute specific islands, or add custom zone rules.",
                ConfigCategory.SOUND_MISC,
                "Manage…",
                parent -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.client.IslandSoundtrackScreen(parent)),
                "island soundtrack manage tracks preview ogg local zone override editor"));

        OPTIONS.add(new ConfigOption("island_soundtrack_folder", "Open Soundtrack Folder",
                "Opens config/alpaka-soundtracks/ where you can drop .ogg files such as hub.ogg, crimson_isle.ogg, or boss_slayer.ogg.",
                ConfigCategory.SOUND_MISC,
                "Open Folder",
                parent -> net.alpaka.addons.features.soundtrack.SoundtrackLibrary.openFolder(),
                "island soundtrack folder open directory local ogg files"));

        OPTIONS.add(new ConfigOption("Custom Sounds", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("custom_sounds", "Custom Sounds",
                "Main switch for every custom sound below except Etherwarp Sound. Still a work in progress.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundsEnabled,
                v -> { AlpakaConfig.instance.customSoundsEnabled = v; AlpakaConfig.save(); },
                "custom sounds audio effects click chime notification master master custom sounds"));

        OPTIONS.add(new ConfigOption("custom_sounds_volume", "Volume",
                "How loud the custom sounds play.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundsVolume,
                v -> { AlpakaConfig.instance.customSoundsVolume = v; AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                "custom sounds volume loudness audio gain percent level effects"));

        OPTIONS.add(new ConfigOption("Interface Sounds", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("custom_sound_button_click", "Button Click Sound",
                "Plays a custom chime when you click a button in a menu.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundButtonClick,
                v -> { AlpakaConfig.instance.customSoundButtonClick = v; AlpakaConfig.save(); },
                "button click sound ui audio feedback chime ui button click sound"));

        OPTIONS.add(soundVolume("custom_sound_button_click_volume", "Volume", "button click",
                () -> AlpakaConfig.instance.customSoundButtonClickVolume,
                v -> AlpakaConfig.instance.customSoundButtonClickVolume = v));

        OPTIONS.add(soundTest("custom_sound_button_click_test", "button click",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.BUTTON_CLICK_SOUND, AlpakaConfig.instance.customSoundButtonClickVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_hotbar_scroll", "Hotbar Scroll Sound",
                "Plays a custom sound when you scroll or switch hotbar slots.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundHotbarScroll,
                v -> { AlpakaConfig.instance.customSoundHotbarScroll = v; AlpakaConfig.save(); },
                "hotbar scroll slot equip switch audio sound"));

        OPTIONS.add(soundVolume("custom_sound_hotbar_scroll_volume", "Volume", "hotbar scroll",
                () -> AlpakaConfig.instance.customSoundHotbarScrollVolume,
                v -> AlpakaConfig.instance.customSoundHotbarScrollVolume = v));

        OPTIONS.add(soundTest("custom_sound_hotbar_scroll_test", "hotbar scroll",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.HOTBAR_EQUIP_SOUND, AlpakaConfig.instance.customSoundHotbarScrollVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_inventory_open_close", "Container Open & Close Sound",
                "Plays a custom sound when you open or close a container.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundInventoryOpenClose,
                v -> { AlpakaConfig.instance.customSoundInventoryOpenClose = v; AlpakaConfig.save(); },
                "inventory open close gui container sound audio custom inventory open/close sound"));

        OPTIONS.add(soundVolume("custom_sound_inventory_open_close_volume", "Volume", "open/close",
                () -> AlpakaConfig.instance.customSoundInventoryOpenCloseVolume,
                v -> AlpakaConfig.instance.customSoundInventoryOpenCloseVolume = v));

        OPTIONS.add(soundTest("custom_sound_inventory_open_close_test", "open/close",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.INVENTORY_OPEN_SOUND, AlpakaConfig.instance.customSoundInventoryOpenCloseVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_inventory_click", "Inventory Click Sound",
                "Plays a custom sound when you click an item or pick it up.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundInventoryClick,
                v -> { AlpakaConfig.instance.customSoundInventoryClick = v; AlpakaConfig.save(); },
                "inventory click item pickup container sound audio custom"));

        OPTIONS.add(soundVolume("custom_sound_inventory_click_volume", "Volume", "inventory click",
                () -> AlpakaConfig.instance.customSoundInventoryClickVolume,
                v -> AlpakaConfig.instance.customSoundInventoryClickVolume = v));

        OPTIONS.add(soundTest("custom_sound_inventory_click_test", "inventory click",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.INVENTORY_CLICK_SOUND, AlpakaConfig.instance.customSoundInventoryClickVolume)));

        OPTIONS.add(new ConfigOption("Gameplay Sounds", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("custom_sound_rare_drop", "Rare Drop Sound",
                "Plays a sound when you get a rare slayer drop.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundRareDrop,
                v -> { AlpakaConfig.instance.customSoundRareDrop = v; AlpakaConfig.save(); },
                "rare drop sound slayer loot celebration audio slayer rare drop sound"));

        OPTIONS.add(soundVolume("custom_sound_rare_drop_volume", "Volume", "rare drop",
                () -> AlpakaConfig.instance.customSoundRareDropVolume,
                v -> AlpakaConfig.instance.customSoundRareDropVolume = v));

        OPTIONS.add(soundTest("custom_sound_rare_drop_test", "rare drop",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.RARE_DROP_SOUND, AlpakaConfig.instance.customSoundRareDropVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_notification", "Boss Spawn Sound",
                "Plays a sound when a slayer boss spawns.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundNotification,
                v -> { AlpakaConfig.instance.customSoundNotification = v; AlpakaConfig.save(); },
                "boss spawn sound notification alert audio"));

        OPTIONS.add(soundVolume("custom_sound_notification_volume", "Volume", "boss spawn",
                () -> AlpakaConfig.instance.customSoundNotificationVolume,
                v -> AlpakaConfig.instance.customSoundNotificationVolume = v));

        OPTIONS.add(soundTest("custom_sound_notification_test", "boss spawn",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.BOSS_SPAWN_SOUND, AlpakaConfig.instance.customSoundNotificationVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_player_hurt", "Player Hurt Sound",
                "Plays a custom sound when you take damage.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundPlayerHurt,
                v -> { AlpakaConfig.instance.customSoundPlayerHurt = v; AlpakaConfig.save(); },
                "player hurt sound damage hit audio custom"));

        OPTIONS.add(soundVolume("custom_sound_player_hurt_volume", "Volume", "player hurt",
                () -> AlpakaConfig.instance.customSoundPlayerHurtVolume,
                v -> AlpakaConfig.instance.customSoundPlayerHurtVolume = v));

        OPTIONS.add(soundTest("custom_sound_player_hurt_test", "player hurt",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.DAMAGE_SOUND, AlpakaConfig.instance.customSoundPlayerHurtVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_blaze_death", "Blaze Death Sound",
                "Plays a custom sound when a blaze you fought dies. Other kills are ignored.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundBlazeDeath,
                v -> { AlpakaConfig.instance.customSoundBlazeDeath = v; AlpakaConfig.save(); },
                "blaze death sound kill slayer audio custom own kills"));

        OPTIONS.add(soundVolume("custom_sound_blaze_death_volume", "Volume", "blaze death",
                () -> AlpakaConfig.instance.customSoundBlazeDeathVolume,
                v -> AlpakaConfig.instance.customSoundBlazeDeathVolume = v));

        OPTIONS.add(soundTest("custom_sound_blaze_death_test", "blaze death",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.BLAZE_DEATH_SOUND, AlpakaConfig.instance.customSoundBlazeDeathVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_zombie_remedy", "Zombie Remedy Sound",
                "Plays a custom sound for the zombie villager cure effect.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundZombieRemedy,
                v -> { AlpakaConfig.instance.customSoundZombieRemedy = v; AlpakaConfig.save(); },
                "zombie remedy cure villager sound audio custom"));

        OPTIONS.add(soundVolume("custom_sound_zombie_remedy_volume", "Volume", "zombie remedy",
                () -> AlpakaConfig.instance.customSoundZombieRemedyVolume,
                v -> AlpakaConfig.instance.customSoundZombieRemedyVolume = v));

        OPTIONS.add(soundTest("custom_sound_zombie_remedy_test", "zombie remedy",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.ZOMBIE_REMEDY_SOUND, AlpakaConfig.instance.customSoundZombieRemedyVolume)));

        OPTIONS.add(new ConfigOption("custom_sound_successful_hit", "Successful Hit Sound",
                "Plays a custom sound on a critical or successful hit.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundSuccessfulHit,
                v -> { AlpakaConfig.instance.customSoundSuccessfulHit = v; AlpakaConfig.save(); },
                "successful hit crit critical attack sound audio custom"));

        OPTIONS.add(soundVolume("custom_sound_successful_hit_volume", "Volume", "successful hit",
                () -> AlpakaConfig.instance.customSoundSuccessfulHitVolume,
                v -> AlpakaConfig.instance.customSoundSuccessfulHitVolume = v));

        OPTIONS.add(soundTest("custom_sound_successful_hit_test", "successful hit",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.SUCCESSFUL_HIT_SOUND, AlpakaConfig.instance.customSoundSuccessfulHitVolume)));

        OPTIONS.add(new ConfigOption("Low Health Warning", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("custom_sound_low_hp_heartbeat", "Low Health Heartbeat",
                "Plays a heartbeat when your health drops below the threshold.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.customSoundLowHpHeartbeat,
                v -> { AlpakaConfig.instance.customSoundLowHpHeartbeat = v; AlpakaConfig.save(); },
                "low hp health heartbeat sound survival audio custom lowhp pulse alert low hp heartbeat sound"));

        OPTIONS.add(soundVolume("custom_sound_low_hp_heartbeat_volume", "Volume", "heartbeat",
                () -> AlpakaConfig.instance.customSoundLowHpHeartbeatVolume,
                v -> AlpakaConfig.instance.customSoundLowHpHeartbeatVolume = v));

        OPTIONS.add(soundTest("custom_sound_low_hp_heartbeat_test", "heartbeat",
                () -> CustomSoundFeature.testSound(CustomSoundFeature.HEARTBEAT_SOUND, AlpakaConfig.instance.customSoundLowHpHeartbeatVolume)));

        OPTIONS.add(new ConfigOption("low_hp_heartbeat_threshold", "Heartbeat Threshold",
                "The health percentage at which the heartbeat starts.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.lowHpHeartbeatThreshold * 100.0f,
                v -> { AlpakaConfig.instance.lowHpHeartbeatThreshold = v / 100.0f; AlpakaConfig.save(); },
                5.0f, 80.0f, val -> String.format(Locale.ROOT, "%.0f%%", val),
                "heartbeat low hp health percentage threshold trigger sound volume heartbeat hp threshold"));

        // Last on the page: it has a switch of its own and does not follow Custom Sounds.
        OPTIONS.add(new ConfigOption("Etherwarp Sound", ConfigCategory.SOUND_MISC));

        OPTIONS.add(new ConfigOption("etherwarp_sound", "Etherwarp Sound",
                "Plays the mod's own sound instead of Hypixel's when you Etherwarp. Works without Custom Sounds and the Etherwarp Overlay.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.etherwarpSoundEnabled,
                v -> { AlpakaConfig.instance.etherwarpSoundEnabled = v; AlpakaConfig.save(); },
                "etherwarp sound custom warp sound teleport audio"));

        OPTIONS.add(new ConfigOption("etherwarp_sound_type", "Warp Sound",
                "Which sound plays. Whoosh sweeps down, Pling and Chime ring, Thud is dull and short, Pop is a blip. Plays a preview when changed.",
                ConfigCategory.SOUND_MISC,
                () -> (float) AlpakaConfig.instance.etherwarpSoundIndex,
                v -> {
                    int index = Math.round(v);
                    if (index != AlpakaConfig.instance.etherwarpSoundIndex) {
                        AlpakaConfig.instance.etherwarpSoundIndex = index;
                        AlpakaConfig.save();
                        EtherwarpOverlayFeature.previewWarpSound();
                    }
                },
                0.0f, (float) (EtherwarpOverlayFeature.SOUND_NAMES.length - 1),
                val -> EtherwarpOverlayFeature.SOUND_NAMES[Math.round(val)],
                "etherwarp sound type whoosh pling thud chime pop bell dull").choices(EtherwarpOverlayFeature.SOUND_NAMES));

        OPTIONS.add(new ConfigOption("etherwarp_sound_volume", "Volume",
                "How loud the Etherwarp sound plays.",
                ConfigCategory.SOUND_MISC,
                () -> AlpakaConfig.instance.etherwarpSoundVolume,
                v -> { AlpakaConfig.instance.etherwarpSoundVolume = v; AlpakaConfig.save(); },
                0.1f, 2.0f, val -> String.format(Locale.ROOT, "%.0f%%", val * 100.0f),
                "etherwarp sound volume loud quiet"));

        registerHudStyleToggles();
        buildCategoryCache();
    }

    /** One line of a dropdown, saved on every change. */
    private static ConfigOption.ToggleEntry toggle(String label, java.util.function.Predicate<AlpakaConfig> getter,
                                                   java.util.function.BiConsumer<AlpakaConfig, Boolean> setter) {
        return new ConfigOption.ToggleEntry(label,
                () -> getter.test(AlpakaConfig.instance),
                v -> { setter.accept(AlpakaConfig.instance, v); AlpakaConfig.save(); });
    }

    /**
     * The DPS meter, next to Only Show Crit Damage on the Tools page: one feature, its Blur and
     * Smooth Font registered with the other HUDs' at the end. See features/dps.
     */
    private static void registerDpsMeterOptions() {
        OPTIONS.add(new ConfigOption("dps_meter", "DPS Meter",
                "Shows the damage per second on the mobs you fight, read from Hypixel's damage numbers, "
                        + "and sums up each fight when it ends.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dpsMeterEnabled,
                v -> { AlpakaConfig.instance.dpsMeterEnabled = v; AlpakaConfig.save(); },
                "dps meter damage per second dealt fight combat boss slayer dungeon hud graph average peak total"));

        OPTIONS.add(new ConfigOption("dps_meter_count", "Count",
                "Hypixel shows every player's damage numbers and none says whose it is. Your Targets counts the numbers "
                        + "on mobs you hit or aimed at, anyone's hits on them included. Around You counts every number near you, "
                        + "for abilities and bows when you fight alone.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dpsMeterCount,
                v -> { AlpakaConfig.instance.dpsMeterCount = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.dps.DpsAttribution.COUNT_NAMES.length - 1),
                val -> net.alpaka.addons.features.dps.DpsAttribution.COUNT_NAMES[Math.round(val)],
                "dps meter count whose damage your targets around you nearby solo party others own")
                .choices(net.alpaka.addons.features.dps.DpsAttribution.COUNT_NAMES));

        OPTIONS.add(new ConfigOption("dps_meter_range", "Around You Range",
                "How far from you a damage number counts with Around You.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dpsMeterRange,
                v -> { AlpakaConfig.instance.dpsMeterRange = Math.round(v); AlpakaConfig.save(); },
                4.0f, 32.0f, val -> Math.round(val) + " blocks",
                "dps meter around you range distance radius blocks"));

        OPTIONS.add(new ConfigOption("dps_meter_values", "Shown Values",
                "What the meter shows under the current DPS. The summary after a fight shows the same.",
                ConfigCategory.SKYBLOCK,
                List.of(
                        toggle("Graph", c -> c.dpsMeterShowGraph, (c, v) -> c.dpsMeterShowGraph = v),
                        toggle("Average", c -> c.dpsMeterShowAverage, (c, v) -> c.dpsMeterShowAverage = v),
                        toggle("Peak", c -> c.dpsMeterShowPeak, (c, v) -> c.dpsMeterShowPeak = v),
                        toggle("Total", c -> c.dpsMeterShowTotal, (c, v) -> c.dpsMeterShowTotal = v),
                        toggle("Fight Time", c -> c.dpsMeterShowTime, (c, v) -> c.dpsMeterShowTime = v),
                        toggle("Biggest Hit", c -> c.dpsMeterShowBiggestHit, (c, v) -> c.dpsMeterShowBiggestHit = v)
                ),
                "dps meter shown values lines rows graph sparkline average peak total fight time biggest hit"));

        OPTIONS.add(ConfigOption.color("dps_meter_graph_color", "Graph Color",
                "The color of the graph's bars.",
                ConfigCategory.SKYBLOCK,
                c -> c.dpsMeterGraphColor,
                v -> { AlpakaConfig.instance.dpsMeterGraphColor = v; AlpakaConfig.save(); },
                "dps meter graph sparkline bars color colour"));

        OPTIONS.add(new ConfigOption("dps_meter_window", "Window",
                "The current DPS is the damage of this many seconds back. Peak is the fight's best stretch of this length.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dpsMeterWindowSec,
                v -> { AlpakaConfig.instance.dpsMeterWindowSec = Math.round(v); AlpakaConfig.save(); },
                1.0f, 10.0f, val -> Math.round(val) + "s",
                "dps meter window seconds current peak sliding rolling smoothing"));

        OPTIONS.add(new ConfigOption("dps_meter_fight_end", "Fight Ends After",
                "A fight ends when no damage has counted for this long.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dpsMeterFightEndSec,
                v -> { AlpakaConfig.instance.dpsMeterFightEndSec = Math.round(v); AlpakaConfig.save(); },
                2.0f, 20.0f, val -> Math.round(val) + "s",
                "dps meter fight end timeout idle seconds combat over"));

        OPTIONS.add(new ConfigOption("dps_meter_summary", "Summary Time",
                "How long the meter shows a finished fight's summary.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dpsMeterSummarySec,
                v -> { AlpakaConfig.instance.dpsMeterSummarySec = Math.round(v); AlpakaConfig.save(); },
                0.0f, 30.0f, val -> Math.round(val) == 0 ? "Off" : Math.round(val) + "s",
                "dps meter summary last fight result seconds show after"));

        OPTIONS.add(new ConfigOption("dps_meter_summary_chat", "Summary in Chat",
                "Also writes each fight of five seconds or more into your chat, only for you.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dpsMeterSummaryChat,
                v -> { AlpakaConfig.instance.dpsMeterSummaryChat = v; AlpakaConfig.save(); },
                "dps meter summary chat message line fight result"));

        OPTIONS.add(new ConfigOption("dps_meter_position", "Edit Meter Position",
                "Move the meter, and scroll over it to resize it.",
                ConfigCategory.SKYBLOCK,
                "Open HUD Editor", parent -> Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.client.hud.HudEditorScreen(parent)),
                "dps meter hud editor move position size scale"));
    }

    /**
     * The Dungeon section: the puzzle solvers, the F7/M7 terminal solvers with their own custom
     * window, and the F7/M7 device solvers. All of it only draws or refuses the player's own click;
     * see features/dungeon/DungeonSolvers. Four masters, each a feature row of its own (ConfigTree).
     */
    private static void registerDungeonOptions() {
        OPTIONS.add(new ConfigOption("Dungeon", ConfigCategory.SKYBLOCK));

        OPTIONS.add(new ConfigOption("dungeon_solvers", "Solvers",
                "Shows the solution of every Catacombs puzzle as boxes, lines and labels in the room you are in. "
                        + "It only draws, and walls hide it like any block.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dungeonSolversEnabled,
                v -> { AlpakaConfig.instance.dungeonSolversEnabled = v; AlpakaConfig.save(); },
                "dungeon dungeons catacombs puzzle puzzles solver solvers solution helper room f1 f2 f3 f4 f5 f6 f7 m7 "
                        + "master mode three weirdos chests quiz trivia oruo tic tac toe higher or lower blaze creeper beams "
                        + "lanterns teleport maze tp pads water board levers boulder boxes ice fill ice path silverfish"));

        OPTIONS.add(new ConfigOption("dungeon_solver_puzzles", "Puzzles",
                "Pick which puzzles are solved.",
                ConfigCategory.SKYBLOCK,
                java.util.List.of(
                        toggle("Three Weirdos", c -> c.solveThreeWeirdos, (c, v) -> c.solveThreeWeirdos = v),
                        toggle("Quiz", c -> c.solveQuiz, (c, v) -> c.solveQuiz = v),
                        toggle("Tic Tac Toe", c -> c.solveTicTacToe, (c, v) -> c.solveTicTacToe = v),
                        toggle("Higher or Lower", c -> c.solveHigherOrLower, (c, v) -> c.solveHigherOrLower = v),
                        toggle("Creeper Beams", c -> c.solveCreeperBeams, (c, v) -> c.solveCreeperBeams = v),
                        toggle("Teleport Maze", c -> c.solveTeleportMaze, (c, v) -> c.solveTeleportMaze = v),
                        toggle("Water Board", c -> c.solveWaterBoard, (c, v) -> c.solveWaterBoard = v),
                        toggle("Boulder", c -> c.solveBoulder, (c, v) -> c.solveBoulder = v),
                        toggle("Ice Fill", c -> c.solveIceFill, (c, v) -> c.solveIceFill = v),
                        toggle("Ice Path", c -> c.solveIcePath, (c, v) -> c.solveIcePath = v)
                ),
                "dungeon puzzle puzzles pick which weirdos quiz trivia tic tac toe blaze creeper beams teleport maze "
                        + "water board boulder ice fill path silverfish"));

        OPTIONS.add(new ConfigOption("water_board_fast_solutions", "Water Board: Fast Solutions",
                "Uses quicker Water Board solutions with flips closer together. They need tighter timing; "
                        + "off uses the standard solutions.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waterBoardFastSolutions,
                v -> { AlpakaConfig.instance.waterBoardFastSolutions = v; AlpakaConfig.save(); },
                "dungeon water board levers fast quick quicker faster solutions timing"));

        OPTIONS.add(new ConfigOption("water_board_line_to_lever", "Water Board: Line to Next Lever",
                "Draws a line from your crosshair to the next lever, so you find it without looking around. "
                        + "Only in the Water Board room, and walls hide it like any block.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.waterBoardLineToLever,
                v -> { AlpakaConfig.instance.waterBoardLineToLever = v; AlpakaConfig.save(); },
                "dungeon water board levers line tracer pointer next lever where find"));

        OPTIONS.add(ConfigOption.color("dungeon_solver_color", "Solution Color",
                "What to do now: the right chest, answer, pad, lever or block. The device solvers use it too, and "
                        + "Creeper Beams colors its pairs from it and the Next Color.",
                ConfigCategory.SKYBLOCK,
                c -> c.dungeonSolverColor,
                v -> { AlpakaConfig.instance.dungeonSolverColor = v; AlpakaConfig.save(); },
                "dungeon solver solution color correct green highlight"));

        OPTIONS.add(ConfigOption.color("dungeon_solver_next_color", "Next Color",
                "What comes after it, such as the next blaze or the next step.",
                ConfigCategory.SKYBLOCK,
                c -> c.dungeonSolverNextColor,
                v -> { AlpakaConfig.instance.dungeonSolverNextColor = v; AlpakaConfig.save(); },
                "dungeon solver next color second step yellow"));

        OPTIONS.add(ConfigOption.color("dungeon_solver_wrong_color", "Wrong Color",
                "Used pads, lying weirdos and wrong answers.",
                ConfigCategory.SKYBLOCK,
                c -> c.dungeonSolverWrongColor,
                v -> { AlpakaConfig.instance.dungeonSolverWrongColor = v; AlpakaConfig.save(); },
                "dungeon solver wrong color red liar used pad"));

        OPTIONS.add(new ConfigOption("dungeon_solver_box_style", "Box Style",
                "How a marked block is drawn: its edges, a translucent fill, or both.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.dungeonSolverBoxStyle,
                v -> {
                    int index = Math.round(v);
                    if (index != AlpakaConfig.instance.dungeonSolverBoxStyle) {
                        AlpakaConfig.instance.dungeonSolverBoxStyle = index;
                        AlpakaConfig.save();
                    }
                },
                0.0f, (float) (net.alpaka.addons.features.dungeon.render.SolverColors.BOX_STYLES.length - 1),
                val -> net.alpaka.addons.features.dungeon.render.SolverColors.boxStyleName(Math.round(val)),
                "dungeon solver box style outline filled fill both edges")
                .choices(net.alpaka.addons.features.dungeon.render.SolverColors.BOX_STYLES));

        OPTIONS.add(new ConfigOption("dungeon_solver_line_width", "Line Thickness",
                "How thick box edges and lines are.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dungeonSolverLineWidth,
                v -> { AlpakaConfig.instance.dungeonSolverLineWidth = Math.round(v * 10.0f) / 10.0f; AlpakaConfig.save(); },
                1.0f, 6.0f, val -> String.format(Locale.ROOT, "%.1f px", val),
                "dungeon solver line thickness width outline px pixels"));

        OPTIONS.add(new ConfigOption("dungeon_solver_labels", "Show Labels",
                "Order numbers, click counts and countdowns next to the marks.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.dungeonSolverLabels,
                v -> { AlpakaConfig.instance.dungeonSolverLabels = v; AlpakaConfig.save(); },
                "dungeon solver labels text numbers order count countdown timer"));

        OPTIONS.add(new ConfigOption("terminal_solvers", "Terminal Solvers",
                "Marks the solution of the F7 and M7 terminals in their chest window. It never clicks for you, but "
                        + "by default it ignores clicks made right after a terminal opens or within 50 ms of the last one, "
                        + "and nothing is sent for those (First Click Protection, Click Rate Guard).",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalSolversEnabled,
                v -> { AlpakaConfig.instance.terminalSolversEnabled = v; AlpakaConfig.save(); },
                "dungeon catacombs f7 m7 floor 7 goldor terminal terminals solver solvers panes rubix color numbers order "
                        + "starts with select all melody chest gui p3"));

        OPTIONS.add(new ConfigOption("terminal_solver_types", "Terminals",
                "Pick which terminals are solved.",
                ConfigCategory.SKYBLOCK,
                java.util.List.of(
                        toggle("Correct All the Panes", c -> c.solvePanesTerminal, (c, v) -> c.solvePanesTerminal = v),
                        toggle("Change All to Same Color", c -> c.solveRubixTerminal, (c, v) -> c.solveRubixTerminal = v),
                        toggle("Click in Order", c -> c.solveNumbersTerminal, (c, v) -> c.solveNumbersTerminal = v),
                        toggle("What Starts With", c -> c.solveStartsWithTerminal, (c, v) -> c.solveStartsWithTerminal = v),
                        toggle("Select All", c -> c.solveSelectAllTerminal, (c, v) -> c.solveSelectAllTerminal = v),
                        toggle("Click the Button on Time", c -> c.solveMelodyTerminal, (c, v) -> c.solveMelodyTerminal = v)
                ),
                "terminal terminals pick which panes rubix same color numbers order starts with select all melody button"));

        OPTIONS.add(new ConfigOption("terminal_hide_other_items", "Hide Other Items",
                "Items that are not part of the solution are not drawn in the chest window and the Minecraft style, "
                        + "and the Flat and Glass styles leave out every cell the solution does not color. "
                        + "Only changes what you see.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalHideOtherItems,
                v -> { AlpakaConfig.instance.terminalHideOtherItems = v; AlpakaConfig.save(); },
                "terminal hide other items wrong clutter clean"));

        OPTIONS.add(new ConfigOption("terminal_predict_clicks", "Predict Clicks",
                "Moves the marks on as soon as you click instead of when the server confirms the click. "
                        + "Off, a clicked cell only shows as pending until the server answers.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalPredictClicks,
                v -> { AlpakaConfig.instance.terminalPredictClicks = v; AlpakaConfig.save(); },
                "terminal predict prediction clicks ping lag pending confirm"));

        OPTIONS.add(new ConfigOption("terminal_block_wrong_clicks", "Block Wrong Clicks",
                "Ignores a click on a cell that is not part of the solution, or with the wrong mouse button. "
                        + "Nothing is sent for a blocked click. Never used for Click the Button on Time. Use at your own risk.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalBlockWrongClicks,
                v -> { AlpakaConfig.instance.terminalBlockWrongClicks = v; AlpakaConfig.save(); },
                "terminal block wrong clicks misclick refuse cancel protect"));

        OPTIONS.add(new ConfigOption("terminal_first_click_guard", "First Click Protection",
                "Hypixel is believed to flag clicks made right after a terminal opens, so these are ignored and nothing "
                        + "is sent for them. Turning this off is at your own risk.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalFirstClickGuard,
                v -> { AlpakaConfig.instance.terminalFirstClickGuard = v; AlpakaConfig.save(); },
                "terminal first click protection guard delay watchdog flag ban lag"));

        OPTIONS.add(new ConfigOption("terminal_first_click_ms", "First Click Delay",
                "How long after a terminal opens clicks are ignored. The server also has to tick once per 50 ms of it, "
                        + "so a lagging server waits longer.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.terminalFirstClickMs,
                v -> { AlpakaConfig.instance.terminalFirstClickMs = Math.round(v / 10.0f) * 10; AlpakaConfig.save(); },
                350.0f, 800.0f, val -> String.format(Locale.ROOT, "%d ms", Math.round(val)),
                "terminal first click delay ms milliseconds ticks protection"));

        OPTIONS.add(new ConfigOption("terminal_rate_guard", "Click Rate Guard",
                "Ignores a click that comes less than one server tick (50 ms) after the last click that went out, "
                        + "and the volley of clicks a shift double click would send to every matching item, "
                        + "which helps keep Hypixel from throttling the terminal. Nothing is sent for an ignored click. "
                        + "Turning this off is at your own risk.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalRateGuard,
                v -> { AlpakaConfig.instance.terminalRateGuard = v; AlpakaConfig.save(); },
                "terminal click rate guard throttle limit fast double click tick warning risk"));

        OPTIONS.add(ConfigOption.color("terminal_solution_color", "Solution Color",
                "The cells to click.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalSolutionColor,
                v -> { AlpakaConfig.instance.terminalSolutionColor = v; AlpakaConfig.save(); },
                "terminal solution color click green"));

        OPTIONS.add(ConfigOption.color("terminal_next_color", "Second Color",
                "Click in Order: the cell after the next one.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalNextColor,
                v -> { AlpakaConfig.instance.terminalNextColor = v; AlpakaConfig.save(); },
                "terminal second next color numbers order"));

        OPTIONS.add(ConfigOption.color("terminal_third_color", "Third Color",
                "Click in Order: the third cell.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalThirdColor,
                v -> { AlpakaConfig.instance.terminalThirdColor = v; AlpakaConfig.save(); },
                "terminal third color numbers order"));

        OPTIONS.add(ConfigOption.color("terminal_rubix_left_color", "Left Click Color",
                "Change All to Same Color: panes that need left clicks.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalRubixLeftColor,
                v -> { AlpakaConfig.instance.terminalRubixLeftColor = v; AlpakaConfig.save(); },
                "terminal rubix same color left click"));

        OPTIONS.add(ConfigOption.color("terminal_rubix_right_color", "Right Click Color",
                "Change All to Same Color: panes that need right clicks.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalRubixRightColor,
                v -> { AlpakaConfig.instance.terminalRubixRightColor = v; AlpakaConfig.save(); },
                "terminal rubix same color right click"));

        OPTIONS.add(ConfigOption.color("terminal_melody_color", "Melody Color",
                "Click the Button on Time: the target column and the moving pane.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalMelodyColor,
                v -> { AlpakaConfig.instance.terminalMelodyColor = v; AlpakaConfig.save(); },
                "terminal melody color button on time column"));

        OPTIONS.add(new ConfigOption("terminal_custom_gui", "Custom Terminal GUI",
                "Shows terminals in a compact window with the solution drawn in, in the style picked below. "
                        + "Needs Terminal Solvers on, "
                        + "and opens only for the terminals ticked under Terminals. Only the clicks you make are sent, "
                        + "unchanged; a click the Terminal Solvers guards ignore is not sent at all. "
                        + "Practice anywhere with /alpakaterminal [terminal] [ping]; nothing is sent while you practice.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalCustomGui,
                v -> { AlpakaConfig.instance.terminalCustomGui = v; AlpakaConfig.save(); },
                "dungeon f7 m7 terminal custom gui window screen bigger larger clean odin grid practice simulator termsim"));

        OPTIONS.add(new ConfigOption("terminal_gui_style", "Style",
                "How the window looks. Flat: plain cells on a solid panel. Glass: the same on a see-through panel "
                        + "that blurs the world behind it (as strongly as Blur Strength under HUD Style). Both use the "
                        + "colors and roundness below. Minecraft: a chest-like "
                        + "window with the real items in fixed vanilla colors: the panes to click as colored glass panes, "
                        + "other items to click on a colored slot.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.terminalGuiStyle,
                v -> { AlpakaConfig.instance.terminalGuiStyle = Math.round(v); AlpakaConfig.save(); },
                0.0f, (float) (net.alpaka.addons.features.dungeon.terminal.TerminalGuiStyle.NAMES.length - 1),
                val -> net.alpaka.addons.features.dungeon.terminal.TerminalGuiStyle.of(Math.round(val)).displayName(),
                "terminal gui style look theme flat glass blur transparent see-through minecraft vanilla chest items")
                .choices(net.alpaka.addons.features.dungeon.terminal.TerminalGuiStyle.NAMES));

        OPTIONS.add(new ConfigOption("terminal_gui_scale", "GUI Size",
                "How large the cells of the custom window are. It shrinks to fit the screen. "
                        + "The Minecraft style goes in whole steps (1x, 2x, 3x), so its items stay sharp.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalGuiScale,
                v -> { AlpakaConfig.instance.terminalGuiScale = Math.round(v * 10.0f) / 10.0f; AlpakaConfig.save(); },
                1.0f, 3.0f, val -> String.format(Locale.ROOT, "%.1fx", val),
                "terminal gui size scale cells bigger larger"));

        OPTIONS.add(ConfigOption.color("terminal_gui_background_color", "Background Color",
                "The window's background in Flat; in Glass the tint over the blur, at about half its strength.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalGuiBackgroundColor,
                v -> { AlpakaConfig.instance.terminalGuiBackgroundColor = v; AlpakaConfig.save(); },
                "terminal gui background color panel"));

        OPTIONS.add(ConfigOption.color("terminal_gui_cell_color", "Cell Color",
                "The cells the solution does not color (done, not part of it, or not known yet), in Flat and Glass.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalGuiCellColor,
                v -> { AlpakaConfig.instance.terminalGuiCellColor = v; AlpakaConfig.save(); },
                "terminal gui cell slot box color empty other done"));

        OPTIONS.add(ConfigOption.color("terminal_gui_text_color", "Text Color",
                "The title and the numbers on uncolored cells, in Flat and Glass. Numbers on colored cells turn dark "
                        + "or light to stay readable.",
                ConfigCategory.SKYBLOCK,
                c -> c.terminalGuiTextColor,
                v -> { AlpakaConfig.instance.terminalGuiTextColor = v; AlpakaConfig.save(); },
                "terminal gui text font title number color"));

        OPTIONS.add(new ConfigOption("terminal_gui_roundness", "Corner Roundness",
                "How round the cells and the window are in Flat and Glass, from square to round cells.",
                ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.terminalGuiRoundness,
                v -> { AlpakaConfig.instance.terminalGuiRoundness = Math.round(v / 5.0f) * 5; AlpakaConfig.save(); },
                0.0f, 100.0f, val -> Math.round(val / 5.0f) * 5 + "%",
                "terminal gui corner roundness rounded radius round square circle"));

        OPTIONS.add(new ConfigOption("terminal_practice_timer", "Practice Timer",
                "In terminal practice (/alpakaterminal), shows the time, your best time and the final time under the window. "
                        + "Your best times are still kept when it is off, and the next terminal opens right after a solve.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.terminalPracticeTimer,
                v -> { AlpakaConfig.instance.terminalPracticeTimer = v; AlpakaConfig.save(); },
                "terminal practice timer time best record stopwatch hide show strip"));

        OPTIONS.add(new ConfigOption("device_solvers", "Device Solvers",
                "Marks what to do at the F7 and M7 devices in the Goldor phase, in the Solvers colors. It only draws, "
                        + "and walls hide it like any block.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.deviceSolversEnabled,
                v -> { AlpakaConfig.instance.deviceSolversEnabled = v; AlpakaConfig.save(); },
                "dungeon catacombs f7 m7 floor 7 goldor p3 device devices solver simon says arrow align item frames "
                        + "lights levers sharpshooter target practice shoot"));

        OPTIONS.add(new ConfigOption("device_solver_types", "Devices",
                "Pick which devices are solved.",
                ConfigCategory.SKYBLOCK,
                java.util.List.of(
                        toggle("Simon Says", c -> c.solveSimonSays, (c, v) -> c.solveSimonSays = v),
                        toggle("Arrow Align", c -> c.solveArrowAlign, (c, v) -> c.solveArrowAlign = v),
                        toggle("Lights", c -> c.solveLightsDevice, (c, v) -> c.solveLightsDevice = v),
                        toggle("Sharpshooter", c -> c.solveSharpshooter, (c, v) -> c.solveSharpshooter = v)
                ),
                "device devices pick which simon says arrow align lights levers sharpshooter"));
    }

    /**
     * Each HUD's own Blur and Smooth Font switches. Registered last and placed in the
     * HUD's feature by ConfigTree's parents(), so they come after its other settings. Chat and the
     * scoreboard have no feature of their own to go into, so they get one each.
     */
    private static void registerHudStyleToggles() {
        styleToggle("slayer_hud_blur", "Blur", ConfigCategory.SKYBLOCK, true,
                () -> AlpakaConfig.instance.slayerHudBlur, v -> AlpakaConfig.instance.slayerHudBlur = v);
        styleToggle("slayer_hud_smooth_font", "Smooth Font", ConfigCategory.SKYBLOCK, false,
                () -> AlpakaConfig.instance.slayerHudSmoothFont, v -> AlpakaConfig.instance.slayerHudSmoothFont = v);
        styleToggle("profit_tracker_blur", "Blur", ConfigCategory.SKYBLOCK, true,
                () -> AlpakaConfig.instance.profitTrackerBlur, v -> AlpakaConfig.instance.profitTrackerBlur = v);
        styleToggle("profit_tracker_smooth_font", "Smooth Font", ConfigCategory.SKYBLOCK, false,
                () -> AlpakaConfig.instance.profitTrackerSmoothFont, v -> AlpakaConfig.instance.profitTrackerSmoothFont = v);
        styleToggle("slayer_timer_blur", "Blur", ConfigCategory.SKYBLOCK, true,
                () -> AlpakaConfig.instance.slayerTimerHudBlur, v -> AlpakaConfig.instance.slayerTimerHudBlur = v);
        styleToggle("slayer_timer_smooth_font", "Smooth Font", ConfigCategory.SKYBLOCK, false,
                () -> AlpakaConfig.instance.slayerTimerHudSmoothFont, v -> AlpakaConfig.instance.slayerTimerHudSmoothFont = v);
        styleToggle("performance_hud_blur", "Blur", ConfigCategory.VISUALS, true,
                () -> AlpakaConfig.instance.performanceHudBlur, v -> AlpakaConfig.instance.performanceHudBlur = v);
        styleToggle("performance_hud_smooth_font", "Smooth Font", ConfigCategory.VISUALS, false,
                () -> AlpakaConfig.instance.performanceHudSmoothFont, v -> AlpakaConfig.instance.performanceHudSmoothFont = v);
        OPTIONS.add(new ConfigOption("inventory_hud_blur", "Blur",
                "Puts a blurred panel behind it, in the flat style. Needs Blur on under Design → HUD Style.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.inventoryHudBlur,
                v -> { AlpakaConfig.instance.inventoryHudBlur = v; AlpakaConfig.save(); },
                "blur blurred background panel inventory hud flat design > hud style"));
        OPTIONS.add(new ConfigOption("rpg_hud_blur", "Blur",
                "Blurs the world behind the block's panels; without it they are plain tinted. Needs Blur on under Design → HUD Style.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.rpgHudBlur,
                v -> { AlpakaConfig.instance.rpgHudBlur = v; AlpakaConfig.save(); },
                "blur blurred background panel glass frosted rpg hud design > hud style"));
        styleToggle("rpg_hud_smooth_font", "Smooth Font", ConfigCategory.VISUALS, false,
                () -> AlpakaConfig.instance.rpgHudSmoothFont, v -> AlpakaConfig.instance.rpgHudSmoothFont = v);
        styleToggle("notification_blur", "Blur", ConfigCategory.GENERAL, true,
                () -> AlpakaConfig.instance.notificationBlur, v -> AlpakaConfig.instance.notificationBlur = v);
        styleToggle("notification_smooth_font", "Smooth Font", ConfigCategory.GENERAL, false,
                () -> AlpakaConfig.instance.notificationSmoothFont, v -> AlpakaConfig.instance.notificationSmoothFont = v);
        styleToggle("mining_combo_blur", "Blur", ConfigCategory.SKYBLOCK, true,
                () -> AlpakaConfig.instance.dopamineBlur, v -> AlpakaConfig.instance.dopamineBlur = v);
        styleToggle("mining_combo_smooth_font", "Smooth Font", ConfigCategory.SKYBLOCK, false,
                () -> AlpakaConfig.instance.dopamineSmoothFont, v -> AlpakaConfig.instance.dopamineSmoothFont = v);
        styleToggle("dungeon_map_blur", "Blur", ConfigCategory.DUNGEON, true,
                () -> AlpakaConfig.instance.dungeonMapBlur, v -> AlpakaConfig.instance.dungeonMapBlur = v);
        styleToggle("dungeon_map_smooth_font", "Smooth Font", ConfigCategory.DUNGEON, false,
                () -> AlpakaConfig.instance.dungeonMapSmoothFont, v -> AlpakaConfig.instance.dungeonMapSmoothFont = v);
        styleToggle("island_minimap_blur", "Blur", ConfigCategory.SKYBLOCK, true,
                () -> AlpakaConfig.instance.islandMinimapBlur, v -> AlpakaConfig.instance.islandMinimapBlur = v);
        styleToggle("island_minimap_smooth_font", "Smooth Font", ConfigCategory.SKYBLOCK, false,
                () -> AlpakaConfig.instance.islandMinimapSmoothFont, v -> AlpakaConfig.instance.islandMinimapSmoothFont = v);
        styleToggle("dps_meter_blur", "Blur", ConfigCategory.SKYBLOCK, true,
                () -> AlpakaConfig.instance.dpsMeterHudBlur, v -> AlpakaConfig.instance.dpsMeterHudBlur = v);
        styleToggle("dps_meter_smooth_font", "Smooth Font", ConfigCategory.SKYBLOCK, false,
                () -> AlpakaConfig.instance.dpsMeterHudSmoothFont, v -> AlpakaConfig.instance.dpsMeterHudSmoothFont = v);

        styleToggle("chat_blur", "Blur", ConfigCategory.VISUALS, true,
                () -> AlpakaConfig.instance.chatBlurEnabled, v -> AlpakaConfig.instance.chatBlurEnabled = v);
        styleToggle("chat_smooth_font", "Smooth Font", ConfigCategory.VISUALS, false,
                () -> AlpakaConfig.instance.menuFontInChat, v -> { AlpakaConfig.instance.menuFontInChat = v; GuiFont.refreshChat(); });

        OPTIONS.add(new ConfigOption("Scoreboard", ConfigCategory.VISUALS));
        OPTIONS.add(new ConfigOption("scoreboard_alpaka_footer", "AlpakaAddons Footer",
                "Replaces www.hypixel.net at the bottom of the scoreboard with AlpakaAddons in a gradient.",
                ConfigCategory.VISUALS,
                () -> AlpakaConfig.instance.scoreboardAlpakaFooter,
                v -> { AlpakaConfig.instance.scoreboardAlpakaFooter = v; AlpakaConfig.save(); },
                "scoreboard sidebar footer bottom line hypixel.net www address gradient alpakaaddons branding"));
        styleToggle("scoreboard_blur", "Blur", ConfigCategory.VISUALS, true,
                () -> AlpakaConfig.instance.scoreboardBlurEnabled, v -> AlpakaConfig.instance.scoreboardBlurEnabled = v);
        styleToggle("scoreboard_smooth_font", "Smooth Font", ConfigCategory.VISUALS, false,
                () -> AlpakaConfig.instance.menuFontInScoreboard, v -> AlpakaConfig.instance.menuFontInScoreboard = v);
    }

    private static final String[] ISLAND_MINIMAP_SHAPES = {"Circle", "Square"};

    /** Island Minimap, after the Waypoints it shows; its Blur and Smooth Font come with the other HUDs' at the end. */
    private static void registerIslandMinimapOptions() {
        OPTIONS.add(new ConfigOption("island_minimap", "Island Minimap",
                "A map of the island around you: the terrain, your waypoints and routes, and no players or mobs. The full map shows the island in 3D and leads you to its NPCs. Most islands are there as a whole from the start, the others are remembered as you walk them. Not in dungeons, which have the Dungeon Map.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapEnabled,
                v -> { AlpakaConfig.instance.islandMinimapEnabled = v; AlpakaConfig.save(); },
                "island minimap mini map map radar overview terrain hub mines crystal hollows navigation compass hud full map world map 3d voxel npc"));

        OPTIONS.add(ConfigOption.keybind("island_minimap_key", "Key",
                "Opens the full map of the island: drag to move it, right-drag to turn it, scroll to zoom. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.minimap.IslandMinimap.MAP_KEY,
                "island minimap full map big map world map open"));

        OPTIONS.add(ConfigOption.keybind("island_minimap_zoom_key", "Zoom Key",
                "Steps the minimap through its ranges, and back to the closest after the farthest. Unbound by default.",
                ConfigCategory.SKYBLOCK,
                () -> net.alpaka.addons.features.minimap.IslandMinimap.ZOOM_KEY,
                "island minimap zoom in out range key"));

        OPTIONS.add(new ConfigOption("island_minimap_position", "Edit Map Position",
                "Move the map, and scroll over it to resize it.", ConfigCategory.SKYBLOCK,
                "Open HUD Editor", parent -> Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.client.hud.HudEditorScreen(parent)),
                "island minimap hud editor move position size scale"));

        OPTIONS.add(new ConfigOption("island_minimap_shape", "Shape",
                "A round map, or a square one.", ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.islandMinimapShape,
                v -> { AlpakaConfig.instance.islandMinimapShape = Math.round(v); AlpakaConfig.save(); },
                0.0f, 1.0f, val -> ISLAND_MINIMAP_SHAPES[Math.round(val)],
                "island minimap shape round circle square").choices(ISLAND_MINIMAP_SHAPES));

        OPTIONS.add(new ConfigOption("island_minimap_rotate", "Rotate With View",
                "Turns the map so the way you look points up. Off keeps north at the top.", ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapRotate,
                v -> { AlpakaConfig.instance.islandMinimapRotate = v; AlpakaConfig.save(); },
                "island minimap rotate rotation turn north up fixed view facing"));

        String[] ranges = new String[net.alpaka.addons.features.minimap.MapGeometry.ZOOM_RADII.length];
        for (int i = 0; i < ranges.length; i++) ranges[i] = net.alpaka.addons.features.minimap.MapGeometry.ZOOM_RADII[i] + " Blocks";
        OPTIONS.add(new ConfigOption("island_minimap_zoom", "Range",
                "How far the map reaches from its middle to its edge. The Zoom Key steps through these.", ConfigCategory.SKYBLOCK,
                () -> (float) AlpakaConfig.instance.islandMinimapZoom,
                v -> { AlpakaConfig.instance.islandMinimapZoom = Math.round(v); AlpakaConfig.save(); },
                0.0f, ranges.length - 1.0f, val -> ranges[Math.round(val)],
                "island minimap zoom range radius distance blocks").choices(ranges));

        OPTIONS.add(new ConfigOption("island_minimap_underground", "Underground View",
                "Under a roof, as in the Dwarven Mines or the Crystal Hollows, shows the level you stand on instead of the roof. Walls show as plain rock: nothing inside the rock is shown.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapUnderground,
                v -> { AlpakaConfig.instance.islandMinimapUnderground = v; AlpakaConfig.save(); },
                "island minimap underground cave mines dwarven crystal hollows tunnels roof indoors"));

        OPTIONS.add(new ConfigOption("island_minimap_waypoints", "Show Waypoints",
                "Your waypoints and routes, while Waypoints is on. A route's next stop stays on the rim when it is off the map.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapWaypoints,
                v -> { AlpakaConfig.instance.islandMinimapWaypoints = v; AlpakaConfig.save(); },
                "island minimap waypoints routes stops markers"));

        OPTIONS.add(new ConfigOption("island_minimap_3d", "Full Map in 3D",
                "Shows the full map as a model of the island you can turn. Off, it is flat like the minimap; a button on the map switches too.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapFull3d,
                v -> { AlpakaConfig.instance.islandMinimapFull3d = v; AlpakaConfig.save(); },
                "island minimap 3d voxel full map model blocks turn rotate flat"));

        OPTIONS.add(new ConfigOption("island_minimap_npcs", "Show NPCs on Full Map",
                "The heads of the island's NPCs where they stand. Click one to be led there, or find it by name with the search on the map. They come from a list, so an NPC that moved or is new can be missing.",
                ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapNpcs,
                v -> { AlpakaConfig.instance.islandMinimapNpcs = v; AlpakaConfig.save(); },
                "island minimap npc npcs characters villagers locations names heads faces skins full map search find navigate guide lead way"));

        OPTIONS.add(new ConfigOption("island_minimap_directions", "Show Directions",
                "N, E, S and W on the map's rim.", ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapDirections,
                v -> { AlpakaConfig.instance.islandMinimapDirections = v; AlpakaConfig.save(); },
                "island minimap compass directions north east south west cardinal"));

        OPTIONS.add(new ConfigOption("island_minimap_location", "Show Location",
                "The island and the zone you are in, under the map.", ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapLocation,
                v -> { AlpakaConfig.instance.islandMinimapLocation = v; AlpakaConfig.save(); },
                "island minimap location zone area name label"));

        OPTIONS.add(ConfigOption.color("island_minimap_arrow_color", "Arrow Color",
                "Color of your arrow in the middle of the map.", ConfigCategory.SKYBLOCK,
                c -> c.islandMinimapArrowColor,
                v -> { AlpakaConfig.instance.islandMinimapArrowColor = v; AlpakaConfig.save(); },
                "island minimap color arrow player marker"));

        OPTIONS.add(new ConfigOption("island_minimap_frame", "Show Frame",
                "Draws a two-color gradient frame, like the Inventory HUD.", ConfigCategory.SKYBLOCK,
                () -> AlpakaConfig.instance.islandMinimapFrame,
                v -> { AlpakaConfig.instance.islandMinimapFrame = v; AlpakaConfig.save(); },
                "island minimap frame border"));

        OPTIONS.add(ConfigOption.color("island_minimap_frame_start", "Frame Start Color",
                "Top-left color of the frame.", ConfigCategory.SKYBLOCK,
                c -> c.islandMinimapFrameStart,
                v -> { AlpakaConfig.instance.islandMinimapFrameStart = v; AlpakaConfig.save(); },
                "island minimap color frame start"));

        OPTIONS.add(ConfigOption.color("island_minimap_frame_end", "Frame End Color",
                "Bottom-right color of the frame.", ConfigCategory.SKYBLOCK,
                c -> c.islandMinimapFrameEnd,
                v -> { AlpakaConfig.instance.islandMinimapFrameEnd = v; AlpakaConfig.save(); },
                "island minimap color frame end"));
    }

    private static void styleToggle(String id, String title, ConfigCategory category, boolean blur,
                                    java.util.function.Supplier<Boolean> getter, java.util.function.Consumer<Boolean> setter) {
        String description = blur
                ? "Puts a rounded, blurred panel behind it. Needs Blur on under Design → HUD Style."
                : "Uses the Menu Font here instead of Minecraft's pixel font. Needs Smooth Font on under Design → HUD Style.";
        String keywords = blur ? "blur blurred background panel glass frosted rounded" : "smooth font menu font typeface text nunito";
        OPTIONS.add(new ConfigOption(id, title, description, category, getter,
                v -> { setter.accept(v); AlpakaConfig.save(); }, keywords));
    }

    /** A 0-100% volume slider for one custom sound, on top of the shared custom sounds volume. */
    private static ConfigOption soundVolume(String id, String title, String sound,
                                            Supplier<Float> getter, Consumer<Float> setter) {
        return new ConfigOption(id, title,
                "How loud this sound plays, on top of the custom sounds volume.",
                ConfigCategory.SOUND_MISC,
                getter,
                v -> { setter.accept(v); AlpakaConfig.save(); },
                0.0f, 1.0f, val -> String.format(Locale.ROOT, "%d%%", Math.round(val * 100)),
                sound + " sound volume loudness audio quiet loud percent");
    }

    /**
     * A button that plays the sound once at its set volume, so it can be heard without waiting for
     * it in game. It plays even while the sound is switched off.
     */
    private static ConfigOption soundTest(String id, String sound, Runnable play) {
        return new ConfigOption(id, "Test Sound",
                "Plays the " + sound + " sound once at the volume set above.",
                ConfigCategory.SOUND_MISC,
                "Test Sound",
                parent -> play.run(),
                sound + " sound test preview play listen try hear sample");
    }

    private static void buildCategoryCache() {
        CATEGORY_CACHE.clear();
        for (ConfigCategory cat : ConfigCategory.values()) {
            List<ConfigOption> list = OPTIONS.stream()
                    .filter(opt -> opt.getCategory() == cat)
                    .collect(Collectors.toList());
            CATEGORY_CACHE.put(cat, java.util.Collections.unmodifiableList(list));
        }
    }

    /**
     * The filtered result of the last search term, per category.
     *
     * The config screen asks for this several times per frame - once to decide which categories have
     * any hits, once per category for its badge, once for the list it draws - and every one of those
     * used to re-filter the whole option list from scratch. The term only changes on a keystroke, so
     * the answer is worked out once per term and handed back afterwards.
     */
    private static final java.util.Map<ConfigCategory, List<ConfigOption>> SEARCH_CACHE =
            new java.util.EnumMap<>(ConfigCategory.class);
    private static String searchCacheQuery = null;

    public static List<ConfigOption> getOptions(ConfigCategory category, String searchQuery) {
        String normalized = ConfigOption.normalizeQuery(searchQuery);
        if (normalized.isEmpty()) {
            return CATEGORY_CACHE.getOrDefault(category, java.util.Collections.emptyList());
        }

        if (!normalized.equals(searchCacheQuery)) {
            SEARCH_CACHE.clear();
            searchCacheQuery = normalized;
        }

        List<ConfigOption> cached = SEARCH_CACHE.get(category);
        if (cached != null) return cached;

        List<ConfigOption> filtered = new ArrayList<>();
        for (ConfigOption option : CATEGORY_CACHE.getOrDefault(category, java.util.Collections.emptyList())) {
            if (option.matchesNormalized(normalized)) filtered.add(option);
        }
        List<ConfigOption> result = java.util.Collections.unmodifiableList(filtered);
        SEARCH_CACHE.put(category, result);
        return result;
    }

    /**
     * Brings every slider's stored value back into the slider's range, with one save for all of
     * them. A hand edit or an old file can hold a value the slider never offers - an index past the
     * end of a choice list, a negative size - and the features read the field, not the slider.
     *
     * Run once the game has started rather than while the settings load: a setter may act on the
     * game as well, and Warp Sound plays its preview. Returns how many values changed.
     */
    public static int clampStoredValues() {
        int changed = 0;
        AlpakaConfig.beginDeferredSaves();
        try {
            for (ConfigOption option : OPTIONS) {
                if (option.clampStoredValue()) changed++;
            }
        } finally {
            AlpakaConfig.endDeferredSaves();
        }
        if (changed > 0) {
            net.alpaka.addons.AlpakaAddons.LOGGER.warn("Brought {} setting(s) back into their slider's range", changed);
        }
        return changed;
    }
}
