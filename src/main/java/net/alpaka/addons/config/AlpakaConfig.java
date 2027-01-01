package net.alpaka.addons.config;


import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.IOException;

import net.alpaka.addons.features.slayer.SlayerType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AlpakaConfig {
    /**
     * Where the settings are kept: the file, and the last file that loaded cleanly, copied aside at
     * start-up (see {@link #load()}).
     */
    record ConfigStore(File file, File backup) {
        /** alpaka.json in Fabric's config folder. */
        static ConfigStore inConfigDir() {
            java.nio.file.Path dir = FabricLoader.getInstance().getConfigDir();
            return new ConfigStore(dir.resolve("alpaka.json").toFile(), dir.resolve("alpaka.json.bak").toFile());
        }
    }

    /**
     * Looked up on first use rather than when the class loads: asking Fabric for its config folder
     * then kept the class - and loading and migrating with it - from being used outside the game.
     */
    private static ConfigStore store;

    private static ConfigStore store() {
        if (store == null) store = ConfigStore.inConfigDir();
        return store;
    }

    // NaN and infinite floats are written as such rather than refused. One in the file loaded
    // without complaint, and every save after it threw - quietly, so no setting was written again.
    // sanitize() puts such a value back to its default on load; this keeps one that slips in later
    // from blocking the file.
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create();

    public static AlpakaConfig instance = new AlpakaConfig();

    /** The settings layout the file was written in; 0 for files from before the field. See {@link #migrate()}. */
    public int configVersion = 0;

    /**
     * Draws the first-person hand over the third-person back view. Off for fresh installs: a
     * floating arm in F5 surprised players who never asked for it.
     */
    public boolean renderHandInThirdPerson = false;

    public boolean slayerDropTrackerEnabled = false;
    /**
     * Keeps Hypixel's own drop line out of the chat log when the tracker reports that same drop,
     * so a slayer drop is announced once rather than twice.
     */
    public boolean hideHypixelDropMessage = false;
    /**
     * Adds "Share: [Guild] [Party]" buttons to the tracker's line for a slayer's headline RNG drop -
     * the one the slayer HUD counts a dry streak against, e.g. High Class Archfiend Dice for Inferno.
     *
     * A click only fills the chat box; the player sends it with Enter. This used to post to guild
     * chat by itself, which sent a message without any action from the player. The key keeps its old
     * name so the setting carries over for players who had turned the announcement on.
     */
    public boolean slayerRngDropGuildChatEnabled = false;
    /** What those share buttons post: 0 the tracker's own line, 1 Hypixel's drop message as it came. */
    public int slayerShareMessage = 0;
    public boolean fullbrightEnabled = false;

    // Cosmetics. All are drawn by this client for this client only - nothing is sent, nobody else
    // sees them - and both apply to the player's own model in third person.
    /** Draw the player's own name tag with effects instead of vanilla's (which never shows it). */
    public boolean customNameTagEnabled = false;
    /** Index into {@code CustomNameTagFeature.COLOR_MODE_NAMES}: vanilla, gradient, pulse. */
    public int nameTagColorEffect = 1;
    /** The Gradient effect as a moving rainbow instead of its two colors; set in their pickers. */
    public Chroma nameTagChroma = new Chroma(true, 0.25f, 13.0f, 85.0f);
    /**
     * Legacy, from when Rainbow was a color effect of its own (0 vanilla, 1 rainbow, 2 gradient,
     * 3 pulse); it is Gradient with Chroma now. Read once by {@link #migrateChroma} and then cleared.
     */
    public Integer nameTagColorMode = null;
    /** Index into {@code CustomNameTagFeature.MOTION_MODE_NAMES}: none, wave, bounce, shake. */
    public int nameTagMotionMode = 1;
    /** Apply the color effect to the rank prefix as well, not only to the name itself. */
    public boolean nameTagColorWholeTag = false;
    public boolean nameTagOutlineEnabled = false;
    public boolean nameTagShadowEnabled = false;
    /** A thin frame around the backdrop whose colors sweep along it. */
    public boolean nameTagChromaBorderEnabled = true;
    /** Whether the dark box behind the letters is drawn at all. */
    public boolean nameTagBackgroundEnabled = true;
    /** Backdrop darkness in percent. Vanilla's default text background is 25. */
    public float nameTagBackgroundOpacity = 25.0f;
    public float nameTagScale = 1.0f;
    /** Extra height above vanilla's position, in blocks. Negative brings the tag down. */
    public float nameTagHeightOffset = 0.0f;
    public float nameTagAnimationSpeed = 1.0f;
    /** The name tag's color: one color, or a gradient from start to end when nameTagGradient is on. */
    public int nameTagGradientStart = 0xFF55FFFF;
    public int nameTagGradientEnd = 0xFFFF55FF;
    /** Gradient or Solid in the Name Tag Color picker; Solid uses the start color alone. */
    public boolean nameTagGradient = true;

    /** A translucent sensei hat on the player's own head. Plain straw by default; see chromaHatChroma. */
    public boolean chromaHatEnabled = false;
    /** Rainbow colors sweeping around the hat, self-lit, instead of the plain color; set in its picker. */
    public Chroma chromaHatChroma = new Chroma(false, 0.5f, 30.0f, 90.0f);
    /** Legacy, before the chroma moved into the hat color's picker. Read once by {@link #migrateChroma} and then cleared. */
    public Boolean chromaHatRainbow = null;
    /** Color of the plain hat. Default: straw. */
    public int chromaHatColor = 0xFFC8A65A;
    /** Hat opacity in percent. */
    public float chromaHatOpacity = 55.0f;
    public float chromaHatSize = 1.0f;
    /** Legacy, see {@link #chromaHatRainbow}. */
    public Float chromaHatSpeed = null;
    /** Raises (positive) or lowers the hat from where it rests on the head, in blocks. */
    public float chromaHatHeightOffset = 0.0f;

    /** An animated aura of light around the player's own model in third person. */
    public boolean auraEnabled = false;
    /** Index into {@code AuraFeature.EFFECT_NAMES}: spirit orbs, matrix, sigil, inferno, galaxy, fireflies, storm. */
    public int auraEffect = 0;
    /** Index into {@code AuraFeature.COLOR_MODE_NAMES}: the effect's own colors, rainbow, or the two below. */
    public int auraColorMode = 0;
    /** The two ends of the aura's gradient in the Custom color mode. */
    public int auraPrimaryColor = 0xFF55FFFF;
    public int auraSecondaryColor = 0xFFFF55FF;
    /** How far the aura reaches out from the player, as a factor. */
    public float auraSize = 1.0f;
    public float auraSpeed = 1.0f;
    /** How strongly the aura glows, in percent. */
    public float auraBrightness = 80.0f;
    /**
     * A rare drop pops up on the screen as a big item with a white outline, its name and its price.
     * Drawn by this client only. Off by default while it is being tried out.
     */
    public boolean rareDropAnimationEnabled = false;
    /** Plays for a slayer's rarest drop (Judgement Core, Warden Heart, ...). */
    public boolean rareDropAnimationSlayer = true;
    /** Plays for a dye the player finds. */
    public boolean rareDropAnimationDyes = true;
    /** Plays for a dungeon chest's rare reward (Necron's Handle, master stars, ...). */
    public boolean rareDropAnimationDungeon = true;
    /**
     * Plays for any other drop that is crazy rare or better, a pet, or worth at least
     * {@link #rareDropAnimationMinValue}.
     */
    public boolean rareDropAnimationValuable = true;
    /** What another drop has to be worth for the animation, in millions of coins. */
    public float rareDropAnimationMinValue = 5.0f;
    /** How big the item and its texts are, as a factor. */
    public float rareDropAnimationSize = 1.0f;
    /** How long the animation stays, in seconds. */
    public float rareDropAnimationDuration = 6.0f;
    /** A rising chime as the item comes in, heard only by this client. */
    public boolean rareDropAnimationSound = true;
    /** The item's name over it, in its rarity's color. */
    public boolean rareDropAnimationName = true;
    /** What the item sells for, counting up under it. Needs the network features for the price. */
    public boolean rareDropAnimationPrice = true;
    /** The small pixel sparks the item throws off as it comes in. */
    public boolean rareDropAnimationEffects = true;

    // Player scale. The model is drawn stretched or shrunk per axis, in the world only; the hitbox,
    // eye height, camera and reach are untouched, and nothing is sent, so nobody else sees it.
    public boolean playerScaleEnabled = false;
    /** Width across the shoulders, as a factor of vanilla. */
    public float playerScaleX = 1.0f;
    /** Height, feet to head. The feet stay on the ground. */
    public float playerScaleY = 1.0f;
    /** Depth, front to back. */
    public float playerScaleZ = 1.0f;
    /** Draw every other player at the same scale too, not only the player's own model. */
    public boolean playerScaleOthers = false;
    /**
     * Whether a notice slides in when somebody says the player's name in chat.
     *
     * On by default, unlike most of what the mod adds: it changes nothing about how the game looks
     * until the moment somebody actually addresses the player, which is a moment worth not missing.
     */
    public boolean mentionNotificationEnabled = false;
    /** Only mentions from real players: lines from NPCs, bosses and the server itself are ignored. */
    public boolean mentionIgnoreServer = true;
    /**
     * How long a notification stays on screen, in seconds, before it slides back out.
     *
     * Counts the still part only. The two slides are the same length whatever this is set to, since
     * they are how the notice arrives and leaves rather than part of how long it is readable.
     */
    public float notificationHoldSeconds = 4.5f;
    /**
     * Which screen corner notices slide in at. Index into {@code AlpakaNotifications.CORNER_NAMES}:
     * bottom right, bottom left, top right, top left.
     */
    public int notificationCorner = 0;
    /** A soft chime with every notification, whichever feature raised it. */
    public boolean notificationSound = true;
    /** Index into {@code AlpakaNotifications.SOUND_NAMES}: falling, warm, chord, muted, wood, drop. */
    public int notificationSoundIndex = 0;
    /** How loud the chime plays, 0 to 1. */
    public float notificationSoundVolume = 0.7f;
    /**
     * Whether a notice slides in when a slayer boss spawns.
     *
     * Separate from the boss timer even though the same moment drives both: one is a clock, this is
     * a nudge for somebody who was looking elsewhere while the quest finished spawning.
     */
    public boolean bossSpawnAlertEnabled = false;
    /**
     * Whether Boss Spawn Alert also slides in a notice when the slayer boss spawns inside a cocoon.
     * A setting of that feature, so it only acts while the spawn alert is on.
     *
     * The cocoon takes a few seconds to hatch, so this comes first and the spawn alert follows once
     * the boss is actually up.
     */
    public boolean bossCocoonAlertEnabled = false;
    /** Whether a slayer miniboss's name shows under the crosshair when it spawns. */
    public boolean minibossAlertEnabled = false;
    /** Whether {@link #minibossAlertEnabled} also names minibosses other players spawn nearby. */
    public boolean minibossAlertOthers = false;
    /** Snow over container screens. Off for fresh installs; it is seasonal decoration. */
    public boolean inventorySnowEnabled = false;
    public float inventorySnowSpeed = 1.0f;
    /** Multiplier on the number of flakes; 1 is the original 105. */
    public float inventorySnowAmount = 1.0f;
    /** Which Inventory Particles are shown, an index into SnowOverlayRenderer.TYPE_NAMES; 0 is snow. */
    public int inventoryParticleType = 0;
    public float containerBgOpacity = 0.75f;
    public boolean containerBgFadeInEnabled = true;
    public int containerBgFadeInDurationMs = 250;
    /** Inventory Background: the player's own picture behind container screens instead of the tint. */
    public boolean inventoryBackgroundEnabled = false;
    public float inventoryBackgroundOpacity = 0.8f;
    /** The picture in use: a file in config/alpaka-backgrounds, or "@pack" for the resource pack's. */
    public String inventoryBackgroundFileName = "";
    /** Hides the potion effect list vanilla draws next to the inventory. */
    public boolean hideInventoryEffects = false;
    /**
     * Clean Blaze, only on SkyBlock in the Blaze slayer's zones. The fields after it pick what it
     * hides.
     */
    public boolean cleanBlazeEnabled = false;
    public boolean cleanBlazeParticles = true;
    /** The potion swirls, enchanting glyphs and ender particles around the boss and its demons. */
    public boolean cleanBlazeEffectParticles = true;
    /** The dust in the Hellion Shield attunement's colour around the boss and its demons. */
    public boolean cleanBlazeAttunementDust = true;
    /** The pools of a Wisp pet's Extinguish and the trail leading to them. Off by default: standing in one heals. */
    public boolean cleanBlazeWispPools = false;
    public boolean cleanBlazeFire = true;
    public boolean cleanBlazeFireballs = true;
    public boolean cleanBlazeLightning = true;
    /** What Clean Blaze mutes during a Blaze quest; which sounds each covers is in {@code CleanBlazeSounds}. */
    public boolean cleanBlazeMuteBlazes = false;
    public boolean cleanBlazeMuteFireballs = false;
    public boolean cleanBlazeMuteVanquishers = false;
    public boolean cleanBlazeMuteExplosions = false;
    public boolean cleanBlazeMuteFerocity = false;
    public boolean cleanBlazeMuteFireLava = false;
    /** Every world sound without a switch above. The UI, master, voice and music channels never are. */
    public boolean cleanBlazeMuteOtherSounds = false;
    /** Off by default: the health on blaze name tags is what a grinder watches. */
    public boolean cleanBlazeNameTags = false;
    /** Legacy, before the Message Filter took over the Blaze chat lines. Read once by {@link #migrateTo3} and then cleared. */
    public Boolean cleanBlazeWrongDaggerChat = null;
    public Boolean cleanBlazeDamageChat = null;
    /** During the player's own Blaze slayer boss, a glowing column over each fire pit block. */
    public boolean blazeFirePitsEnabled = false;
    /** ARGB color of the fire pit column; its alpha scales the column's own fade. Default hot red-orange. */
    public int blazeFirePitColor = 0xFFFF4714;
    /**
     * Legacy, from when Hide Slayer Chat Spam was a feature of its own; its groups are the Message
     * Filter's Slayer Messages now. Read once by {@link #migrateTo3} and then cleared.
     */
    public Boolean hideSlayerChatMessages = null;
    public Boolean hideSlayerChatQuest = null;
    public Boolean hideSlayerChatRadio = null;
    public Boolean hideSlayerChatLevelUp = null;
    public Boolean hideSlayerChatHealing = null;
    public Boolean hideSlayerChatSunshade = null;
    public boolean stopBlazeSpinning = true;
    /** Hides the red hurt flash on mobs and players. Cosmetic only, the hit itself is untouched. */
    public boolean hideHurtOverlayEnabled = false;
    /** Stops drawing a mob the moment it dies, skipping vanilla's tip-over. Cosmetic only. */
    public boolean hideMobDeathsEnabled = false;
    /** With Hide Mob Deaths: also no puff of smoke when the server removes the body. */
    public boolean hideMobDeathSmoke = false;
    /**
     * Hide Visual Clutter, the master switch over the effects below. It was Hide Explosions, so an
     * older file's value still turns it on, and {@link #migrateTo4} keeps such a file to explosions.
     * Cosmetic only.
     */
    @SerializedName(value = "hideVisualClutter", alternate = "hideExplosions")
    public boolean hideVisualClutter = false;
    /** Explosion particles from the server, and the flash and debris of explode packets. */
    public boolean clutterExplosions = true;
    /** Falling block entities are never added. */
    public boolean clutterFallingBlocks = true;
    /** Critical and enchanted hit sparks, and the crit trail of arrows. */
    public boolean clutterHitParticles = true;
    /** Firework rocket bursts. */
    public boolean clutterFireworks = true;
    /** Experience orbs are never added. */
    public boolean clutterExperienceOrbs = true;
    /** A dying Ender Dragon, its light rays and its death explosions. */
    public boolean clutterDragonDeath = true;
    /** Arrows stuck in players and in blocks. */
    public boolean clutterAttachedArrows = true;
    /** Lightning bolts and the sky flash they cause. */
    public boolean clutterLightning = true;
    /** The flames on burning mobs and players, and on yourself in third person. */
    public boolean clutterBurningEntities = true;
    /** Hide Players: other players within {@link #hidePlayersDistance} blocks are not drawn. */
    public boolean hidePlayersEnabled = false;
    /** How close, in blocks, another player has to be to be hidden. */
    public float hidePlayersDistance = 3.0f;
    /** Draw those players see-through instead of hiding them. */
    public boolean hidePlayersTransparent = false;
    /** Opacity of a see-through player, 0..1. */
    public float hidePlayersOpacity = 0.25f;
    public boolean disableFrontPerspective = false;
    public boolean customSoundsEnabled = false;
    public float customSoundsVolume = 1.0f;
    public boolean islandSoundtrackEnabled = false;
    public float islandSoundtrackVolume = 0.70f;
    public float islandSoundtrackCrossfadeSeconds = 2.5f;
    public boolean islandSoundtrackUseBuiltin = true;
    public boolean islandSoundtrackBossMusic = true;
    public boolean islandSoundtrackNowPlaying = true;
    /** Track overrides: catalog slug or {@code "zone:<Name>"} -> local .ogg filename, {@code "@muted"}, or {@code "@builtin"}. */
    public java.util.Map<String, String> islandSoundtrackOverrides = new java.util.LinkedHashMap<>();
    public boolean customSoundButtonClick = true;
    public boolean customSoundHotbarScroll = true;
    public boolean customSoundRareDrop = true;
    public boolean customSoundNotification = true;
    public boolean customSoundPlayerHurt = true;
    public boolean customSoundInventoryOpenClose = true;
    public boolean customSoundLowHpHeartbeat = true;
    public boolean customSoundBlazeDeath = true;
    public boolean customSoundInventoryClick = true;
    public boolean customSoundZombieRemedy = true;
    public boolean customSoundSuccessfulHit = true;
    /** Per-sound volumes, multiplied with customSoundsVolume. Shared toggles share one volume. */
    public float customSoundButtonClickVolume = 1.0f;
    public float customSoundHotbarScrollVolume = 1.0f;
    public float customSoundInventoryOpenCloseVolume = 1.0f;
    public float customSoundInventoryClickVolume = 1.0f;
    public float customSoundRareDropVolume = 1.0f;
    public float customSoundNotificationVolume = 1.0f;
    public float customSoundPlayerHurtVolume = 1.0f;
    public float customSoundBlazeDeathVolume = 1.0f;
    public float customSoundZombieRemedyVolume = 1.0f;
    public float customSoundSuccessfulHitVolume = 1.0f;
    public float customSoundLowHpHeartbeatVolume = 1.0f;
    /**
     * Legacy, before Clean Blaze's Muted Sounds had a switch per sound: the fight's own noise, or
     * with the second one every world sound. Read once by {@link #migrateBlazeMute} and then cleared.
     */
    public Boolean muteVanillaSoundsInBlazeSlayer = null;
    public Boolean blazeMuteAllWorldAudio = null;
    public float lowHpHeartbeatThreshold = 0.30f;
    public int menuAccentColor = 0xFF29B6B2; // Default teal
    /** Index into {@code AlpakaStyle.Theme}: how the Alpaka menus look. 0 is the dark default. */
    public int menuTheme = 0;
    /** Index into {@code MenuAnimations.Mode}: Off (0), Smooth (1) or Fast (2). */
    public int menuAnimations = 1;
    /** The player's own presets in the color picker, ARGB, oldest first; shared by every color option. */
    public java.util.List<Integer> customColorPresets = new java.util.ArrayList<>();
    /** The player's own gradient presets, shown in pickers set to Gradient; oldest first. */
    public java.util.List<GradientPreset> customGradientPresets = new java.util.ArrayList<>();
    /** The player's own rainbow presets (speed, size, saturation), shown in pickers set to Chroma. */
    public java.util.List<Chroma> customChromaPresets = new java.util.ArrayList<>();
    /**
     * Index into {@code GuiFont.NAMES}: the typeface the Alpaka menus are written in. 0 is the
     * vanilla pixel font; the default is Poppins.
     */
    public int menuFont = 2;
    /** Set once a config still on the old default font (Inter) has been moved to the new default. */
    public boolean menuFontNunitoApplied = false;
    /**
     * Whether the loaded file was written by 1.3.1 or later, told by chatHistoryLimit, which first
     * appeared in 1.3.1. Not saved; true for a config that came from no file.
     */
    transient boolean savedBy131OrLater = true;
    /** Chat messages in the menu font rather than the pixel font. */
    public boolean menuFontInChat = false;
    /** The scoreboard sidebar in the menu font rather than the pixel font. */
    public boolean menuFontInScoreboard = false;
    /**
     * The mod's own HUDs: each on a blurred panel like the chat's, and each in the menu font, both
     * per HUD. See HudPanel.
     */
    public boolean slayerHudBlur = true;
    public boolean slayerTimerHudBlur = true;
    public boolean performanceHudBlur = true;
    public boolean notificationBlur = true;
    public boolean slayerHudSmoothFont = true;
    public boolean slayerTimerHudSmoothFont = true;
    public boolean performanceHudSmoothFont = true;
    public boolean notificationSmoothFont = true;
    /** The small player model on the HUD. Off for fresh installs. */
    public boolean playerModelEnabled = false;
    public boolean playerModelOnlyActions = true;
    public int playerModelScale = 30;
    public int playerModelX = net.alpaka.addons.client.hud.HudDefaults.PLAYER_MODEL_X;
    public int playerModelY = net.alpaka.addons.client.hud.HudDefaults.PLAYER_MODEL_Y;
    public boolean playerModelDisableMovement = false;
    public boolean playerModelHideArmor = false;
    /** The name tag above the HUD avatar. */
    public boolean playerModelShowNameTag = true;
    /** The active SkyBlock pet, floating beside the HUD avatar. */
    public boolean playerModelShowPet = false;
    /** The pet's name tag, "[Lv100] Golden Dragon", above the pet beside the HUD avatar. */
    public boolean playerModelShowPetNameTag = false;
    /** The SkyBlock equipment (necklace, cloak, belt, gloves) in a column beside the HUD avatar. */
    public boolean playerModelShowEquipment = false;
    public boolean playerModelShowInGuis = false;

    /**
     * Legacy, from the World Age HUD, which became the Performance HUD's Show Day. Read once by
     * {@link #migrateWorldAgeHud} and then cleared.
     */
    public Boolean worldAgeHudEnabled = null;
    public Integer worldAgeHudX = null;
    public Integer worldAgeHudY = null;
    public Float worldAgeHudScale = null;
    public Boolean worldAgeHudBlur = null;
    public Boolean worldAgeHudSmoothFont = null;

    /** Performance HUD: the day, FPS, ping and the server's TPS; see PerformanceStats. */
    public boolean performanceHudEnabled = false;
    public boolean performanceHudShowDay = true;
    public boolean performanceHudShowFps = true;
    public boolean performanceHudShowPing = true;
    public boolean performanceHudShowTps = true;
    /** One value per line instead of all of them on one. */
    public boolean performanceHudVertical = false;
    public boolean performanceHudAnimate = false;
    public int performanceHudX = net.alpaka.addons.client.hud.HudDefaults.PERFORMANCE_X;
    public int performanceHudY = net.alpaka.addons.client.hud.HudDefaults.PERFORMANCE_Y;
    public float performanceHudScale = 1.0f;

    // Slayer session HUD. Each line has its own toggle so the HUD can be trimmed to just the
    // numbers being watched; the whole HUD hides unless a slayer quest is active.
    /** The slayer session HUD, the mod's flagship. On for fresh installs. */
    public boolean slayerHudEnabled = false;
    public int slayerHudX = net.alpaka.addons.client.hud.HudDefaults.SLAYER_SESSION_X;
    public int slayerHudY = net.alpaka.addons.client.hud.HudDefaults.SLAYER_SESSION_Y;
    public float slayerHudScale = 1.0f;
    public boolean slayerHudShowTitle = true;
    public boolean slayerHudShowTotalXp = true;
    public boolean slayerHudShowSessionXp = true;
    public boolean slayerHudShowXpPerHour = true;
    public boolean slayerHudShowAvgBossTime = true;
    public boolean slayerHudShowBossCount = true;
    public boolean slayerHudShowBossesPerHour = true;
    public boolean slayerHudShowSessionTime = true;
    public boolean slayerHudShowSinceRngDrop = true;
    /** The "Bear" line: time left on Smoldering Polarization, on every slayer's HUD. */
    public boolean slayerHudShowBear = true;
    /** Keeps the "Bear" line to the Blaze HUD, where the effect matters most. */
    public boolean slayerHudBearBlazeOnly = false;
    /**
     * Counts the end of the polar bear effect down in chat, reminds of it after, and says when it
     * can't be told whether the effect is active.
     */
    public boolean slayerHudBearMessages = true;
    /**
     * Milliseconds left on Smoldering Polarization (Re-heated Gummy Polar Bear), by "account/profile".
     * Kept across restarts, since the effect only runs down on SkyBlock and the tab list often does
     * not name it. 0 once it is over, no entry while nothing is known. See SmolderingPolarization.
     */
    public Map<String, Long> smolderingPolarizationMs = new HashMap<>();
    /** The "Radio" line on the Blaze HUD: players on the Blazetekk Ham Radio's channel. */
    public boolean slayerHudShowRadio = true;
    /** The "Vengeance" line on the Blaze HUD: time until the daggers' Burning Vengeance goes off. */
    public boolean slayerHudShowVengeance = true;
    /** Seconds of standing still before the session clock stops. */
    public float slayerHudAfkPauseSeconds = 60.0f;
    /** Stop the clock the moment the sidebar says the player is no longer in the slayer's zone. */
    public boolean slayerHudPauseOutsideArea = false;
    /**
     * Restrict the HUD to areas the slayer is actually run in, matching where SkyHanni's slayer
     * profit tracker appears. Off shows it wherever a quest is active, island and area regardless.
     */
    public boolean slayerHudOnlyInSlayerAreas = true;


    // Profit Tracker
    public boolean profitTrackerEnabled = false;
    /** Flipped by the Profit Tracker key: whether the HUD is on screen. */
    public boolean profitTrackerHudShown = true;
    public int profitTrackerX = net.alpaka.addons.client.hud.HudDefaults.PROFIT_TRACKER_X;
    public int profitTrackerY = net.alpaka.addons.client.hud.HudDefaults.PROFIT_TRACKER_Y;
    public float profitTrackerScale = 1.0f;
    /** Whether the HUD shows this game's figures (true) or all-time ones. */
    public boolean profitTrackerSessionOnly = true;
    /** The Bazaar side items are priced at: 0 Instant Sell, 1 Sell Offer. */
    public int profitTrackerPriceSide = 0;
    public boolean profitTrackerPreferNpc = false;
    public int profitTrackerMaxLines = 8;
    /** Shows the tracker only over an open inventory or menu, not while playing. */
    public boolean profitTrackerOnlyInInventory = false;
    public boolean profitTrackerBlur = true;
    public boolean profitTrackerSmoothFont = true;
    // Slayer boss timer. Times a single boss fight over the boss entity's own lifetime - the way
    // SkyHanni does - and remembers the fastest ever per slayer. The sidebar is only the fallback
    // for a fight where the boss entity could not be watched, so there is no setting for it.
    /**
     * Whether the mod may contact anything over the network ("Network Features").
     *
     * Everything else in this mod works from what the client already has. This is the one setting
     * that lets it reach outside; the README's "What it contacts" lists every service it is used
     * for (Hypixel's public resources and Bazaar, SkyCofl, the NEU repository, the Profile
     * Dashboard's AlpakaAddons API, Soopy and SkyKings, GitHub releases). Off
     * means no request is made and nothing derived from one is used. The JSON key keeps its old
     * name.
     */
    public boolean allowApiCalls = false;
    /** A chat line on joining a world when a newer release is on GitHub. Needs allowApiCalls. */
    public boolean updateNotificationsEnabled = true;
    /** Which releases the update check offers: 0 full releases only, 1 pre-releases as well (UpdateChecker.STREAM_NAMES). */
    public int updateStream = 0;

    /**
     * Folder holding the slayer record, or empty for this machine's shared default.
     *
     * Point it at a folder a cloud client keeps in sync and the record follows the player to another
     * PC - the file is already keyed by account and Skyblock profile, so two machines writing to it
     * describe the same history rather than competing ones. No server and no account of this mod's
     * own is involved; the sync is whatever the player already uses.
     *
     * Kept with the per-instance settings on purpose, and never inside the record itself: it is a
     * fact about this machine, and the path to the same synced folder differs on the next one.
     */
    public String statsDirectory = "";
    /**
     * Whether the record has been read from or written to {@link #statsDirectory} before.
     *
     * A chosen folder that is there but no longer holds the file it once held is most likely a
     * cloud folder still syncing, so the record waits for the file instead of starting from zero and
     * then writing that over the real one. Reset whenever the folder setting changes.
     */
    public boolean statsDirectoryHadFile = false;
    /**
     * The mod version that last ran with this config, so an update can say once what changed.
     * Empty in a config written before this field existed. See StartupNotices.
     */
    public String lastSeenVersion = "";
    /**
     * The newest onboarding the player has been through (OnboardingScreen.VERSION). 0 in a new
     * config and in one written before the onboarding existed, so both a fresh install and an
     * update see it once when the config menu first opens.
     */
    public int onboardingVersion = 0;
    public boolean slayerTimerEnabled = false;
    /** Announce each boss's time in chat once it dies. */
    public boolean slayerTimerChatEnabled = true;
    /** Show the running time on screen while the boss is up. */
    public boolean slayerTimerHudEnabled = true;
    /**
     * Legacy, from Boss Highlight, which Hypixel does itself since SkyBlock 0.28. Read once by
     * {@link #migrateBossHighlight} and then cleared.
     */
    public Boolean slayerBossHighlightEnabled = null;
    /** Sven Packmaster V: mark the Alpha Chief the boss is possessing (or the boss itself). */
    public boolean svenAlphaChiefSolver = false;
    /** Draw a line from the crosshair to that wolf. */
    public boolean svenAlphaChiefSolverLine = true;
    public int svenAlphaChiefSolverColor = 0xFF55FF55;
    /** The Ragnarock's cast countdown under the crosshair instead of in the action bar. */
    // Saved as ragAxeCountdownEnabled before the feature was renamed; read that too so the setting carries over.
    @SerializedName(value = "ragnarockEnabled", alternate = "ragAxeCountdownEnabled")
    public boolean ragnarockEnabled = false;
    /** When the cast goes off, a line in the player's own chat with the Strength it gave. */
    public boolean ragnarockStrengthMessage = true;
    /** The pickaxe ability's cooldown as a ring around the crosshair or a bar under it; see PickaxeCooldownFeature. */
    public boolean pickaxeCooldownEnabled = false;
    /** 0 = ring around the crosshair, 1 = bar under it. */
    public int pickaxeCooldownStyle = 0;
    /** While the cooldown runs. */
    public int pickaxeCooldownColor = 0xFF55FFFF;
    /** Once the ability is ready and the ring or bar is full. */
    public int pickaxeCooldownReadyColor = 0xFF55FF55;
    /** How thick the ring or bar is, in GUI pixels. */
    public float pickaxeCooldownThickness = 1.5f;
    /** Only while a pickaxe, drill or gauntlet is in hand. */
    public boolean pickaxeCooldownOnlyHolding = true;
    /** A notice the moment the ability is ready again. */
    public boolean pickaxeCooldownNotify = false;

    /** Coins out of the block on a Pristine proc and a combo with a rank while mining; see DopamineMining. */
    public boolean dopamineMiningEnabled = false;
    public boolean dopamineCoins = true;
    /** What the proc is worth, floating over the coins. */
    public boolean dopamineCoinText = true;
    /** How many coins fly, 1 being the normal amount. */
    public float dopamineCoinAmount = 1.0f;
    public boolean dopamineComboHud = true;
    public boolean dopamineShowRank = true;
    public boolean dopamineShowEfficiency = true;
    public boolean dopamineShowFeed = true;
    public boolean dopamineShowBest = true;
    /** The blocks that count for the combo. */
    public boolean dopamineGemstones = true;
    public boolean dopamineMithril = true;
    public boolean dopamineGlacite = true;
    public boolean dopamineOres = true;
    public boolean dopamineHardStone = false;
    /** How long a combo lasts without a block, in seconds. */
    public float dopamineComboSeconds = 8.0f;
    public boolean dopamineMilestones = true;
    public boolean dopamineSounds = true;
    public float dopamineSoundVolume = 0.7f;
    /** The longest combo so far. */
    public int dopamineBestCombo = 0;
    public int dopamineHudX = net.alpaka.addons.client.hud.HudDefaults.MINING_COMBO_X;
    public int dopamineHudY = net.alpaka.addons.client.hud.HudDefaults.MINING_COMBO_Y;
    public float dopamineHudScale = 1.0f;
    public boolean dopamineBlur = true;
    public boolean dopamineSmoothFont = true;

    public int slayerTimerHudX = net.alpaka.addons.client.hud.HudDefaults.SLAYER_TIMER_X;
    public int slayerTimerHudY = net.alpaka.addons.client.hud.HudDefaults.SLAYER_TIMER_Y;
    public float slayerTimerHudScale = 1.0f;
    public boolean onlyCritDamageEnabled = false;
    /** The DPS meter on the HUD, from Hypixel's damage numbers; see features/dps. */
    public boolean dpsMeterEnabled = false;
    /** Whose numbers count, a DpsAttribution.COUNT_* index: on your targets, or everything around you. */
    public int dpsMeterCount = 0;
    /** How far from you a number counts in Around You, in blocks. */
    public int dpsMeterRange = 16;
    /** How many seconds back the current DPS looks; also the length of the peak's stretch. */
    public int dpsMeterWindowSec = 3;
    /** A fight ends after this many seconds without a number that counts. */
    public int dpsMeterFightEndSec = 5;
    /** How long the HUD shows a finished fight's summary; 0 for not at all. */
    public int dpsMeterSummarySec = 10;
    public boolean dpsMeterSummaryChat = false;
    public boolean dpsMeterShowGraph = true;
    public boolean dpsMeterShowAverage = true;
    public boolean dpsMeterShowPeak = true;
    public boolean dpsMeterShowTotal = true;
    public boolean dpsMeterShowTime = true;
    public boolean dpsMeterShowBiggestHit = false;
    public int dpsMeterGraphColor = 0xFFFFAA00;
    public int dpsMeterHudX = net.alpaka.addons.client.hud.HudDefaults.DPS_METER_X;
    public int dpsMeterHudY = net.alpaka.addons.client.hud.HudDefaults.DPS_METER_Y;
    public float dpsMeterHudScale = 1.0f;
    public boolean dpsMeterHudBlur = true;
    public boolean dpsMeterHudSmoothFont = true;
    /** Clicks on the nameless glass panes that fill SkyBlock menus are ignored; see FillerPaneClicks. */
    public boolean ignoreFillerPanesEnabled = true;
    /**
     * Items protected with the Item Protection key can't be dropped, sold or salvaged; see
     * ItemProtectionFeature. The protected items themselves are kept in alpaka-protected-items.json.
     */
    public boolean itemProtectionEnabled = true;
    /** A small padlock on a protected item's slot. */
    public boolean itemProtectionShowLock = true;
    /** In a dungeon run the drop key uses the class ability instead of dropping, so it stays free there. */
    public boolean itemProtectionDungeonAbilities = true;
    /**
     * The mod draws damage splashes itself, animated and in gradients, in place of Hypixel's.
     * Off by default while it is being tried out.
     */
    public boolean customDamageTagsEnabled = false;
    public float customDamageTagScale = 1.5f;
    public int customDamageTagDurationMs = 1100;
    /** 0..1: how far the tag overshoots its size when it pops up. */
    public float customDamageTagPopStrength = 0.6f;
    /** Blocks the tag drifts upwards over its lifetime. */
    public float customDamageTagRise = 0.6f;
    /** One of CustomDamageTagFeature.FORMAT_*. */
    public int customDamageTagFormat = 0;
    public boolean customDamageTagFlowingGradient = true;
    public boolean customDamageTagShadow = true;
    /** No custom tag for a splash next to a slayer boss, any player's, like SkyHanni's option. */
    public boolean customDamageTagHideNearSlayerBoss = false;
    /** One of CustomDamageTagFeature.DUNGEON_*. */
    public int customDamageTagDungeonMode = 0;
    public int customDamageTagNormalStart = 0xFFFFFFFF;
    public int customDamageTagNormalEnd = 0xFF9FB4D0;
    public int customDamageTagCritStart = 0xFFFFE15A;
    public int customDamageTagCritEnd = 0xFFFF4A3A;
    /** Gradient or Solid in the hit colors' pickers; Solid uses the start color alone. */
    public boolean customDamageTagNormalGradient = true;
    public boolean customDamageTagCritGradient = true;
    /** Normal hits and crits as a moving rainbow instead of their colors; set in their pickers. */
    public Chroma customDamageTagNormalChroma = new Chroma(false, 1.0f, 10.0f, 80.0f);
    public Chroma customDamageTagCritChroma = new Chroma(false, 1.0f, 10.0f, 80.0f);

    // Block Overlay options
    public boolean blockOverlayEnabled = false;
    public boolean blockFadeInEnabled = true;
    public int blockFadeInDurationMs = 450;
    public boolean blockOutlineEnabled = true;
    public float blockOutlineThickness = 2.0f;
    public int blockOutlineColor = 0xFF0000FF; // Default blue
    /** The outline and the fill as a moving rainbow instead of their colors; set in their pickers. */
    public Chroma blockOutlineChroma = new Chroma(false, 1.0f, 30.0f, 100.0f);
    public Chroma blockFillChroma = new Chroma(false, 1.0f, 30.0f, 100.0f);
    /** Legacy, from when one Chroma switch and speed covered both. Read once by {@link #migrateChroma} and then cleared. */
    public Boolean blockChromaEnabled = null;
    public Float blockChromaSpeed = null;
    public boolean blockIgnoreDepth = false;
    public boolean blockIgnorePlants = false;
    public boolean blockFillEnabled = false;
    public int blockFillColor = 0x440000FF; // Default semi-transparent blue
    public boolean blockHideOnEtherwarp = false;

    // Etherwarp overlay. Marks the block an Etherwarp teleport would land on while it is aimed.
    // Display only - the ray is worked out the way the server does it, nothing is sent.
    public boolean etherwarpOverlayEnabled = false;
    /** Box color when the warp will succeed. Default: translucent gold. */
    public int etherwarpOverlayColor = 0xD9FFAA00;
    /** Also mark a target the warp will refuse (no room to stand), in the fail color. */
    public boolean etherwarpOverlayShowFail = true;
    public int etherwarpOverlayFailColor = 0xD9FF5555;
    public boolean etherwarpOverlayFill = false;
    public float etherwarpOverlayThickness = 2.0f;
    public boolean etherwarpOverlayThroughWalls = false;
    /** A line from the player's feet to the target block. Always drawn on top, so it never vanishes into terrain. */
    public boolean etherwarpLineEnabled = false;
    public float etherwarpLineWidth = 5.0f;
    /** Replace Hypixel's warp sound with the mod's own. Independent of the Custom Sounds toggle. */
    public boolean etherwarpSoundEnabled = false;
    /** Index into {@code EtherwarpOverlayFeature.SOUND_NAMES}: whoosh, pling, thud, chime, pop. */
    public int etherwarpSoundIndex = 0;
    public float etherwarpSoundVolume = 1.0f;

    // Dungeon Map: screen position is edited in the HUD editor.
    /** Highlight the starred mobs and minibosses during a dungeon clear. */
    public boolean starredMobsHighlightEnabled = false;
    /** How starred mobs are highlighted, an index into EntityHighlight.STYLE_NAMES. */
    public int starredMobsHighlightStyle = 0;
    public int starredMobsHighlightColor = 0xFFFFAA00;
    /** During the clear, hide the name tags of mobs without a star. */
    public boolean starredMobsHideNames = false;
    /** Color the glow Hypixel gives dungeon teammates by their class instead of their rank. */
    public boolean teammateClassGlowEnabled = false;
    /** Record every dungeon run as a timeline under config/alpaka-dungeon-runs. */
    public boolean dungeonRunTimelineEnabled = false;
    /** A clickable line in chat at the end of a run that opens its timeline. */
    public boolean dungeonRunTimelineChatHint = true;
    /** How many of the latest runs each floor keeps, its best run aside. */
    public int dungeonRunTimelineKeep = 20;
    public boolean dungeonMapEnabled = false;
    public int dungeonMapX = net.alpaka.addons.client.hud.HudDefaults.DUNGEON_MAP_X;
    public int dungeonMapY = net.alpaka.addons.client.hud.HudDefaults.DUNGEON_MAP_Y;
    public float dungeonMapScale = 1.0f;
    /** In the boss room: whether the map shows at all, and then 0 arena, 1 saved clear map, 2 both. */
    public boolean dungeonMapShowBoss = true;
    public int dungeonMapBossMode = 0;
    public float dungeonMapBossRange = 96.0f;
    /** The room the player is in, above the map; the boss's name in the boss room. */
    public boolean dungeonMapCurrentRoom = true;
    public boolean dungeonMapRoomNames = false;
    public boolean dungeonMapRoomSecrets = false;
    public float dungeonMapRoomLabelScale = 0.5f;
    public boolean dungeonMapPlayers = true;
    /** Heads instead of arrows, and whether they turn with the player (Player Icons in the menu). */
    public boolean dungeonMapPlayerHeads = true;
    public boolean dungeonMapRotateHeads = true;
    public boolean dungeonMapSmoothMarkers = true;
    public boolean dungeonMapNames = false;
    public float dungeonMapMarkerScale = 1.0f;
    /** The mod's room and terrain colors; off keeps Hypixel's map colors and the blocks' own. */
    public boolean dungeonMapCustomColors = true;
    public int dungeonMapSelfColor = 0xFFFFFFFF;
    public int dungeonMapTextColor = 0xFFE8EEEE;
    public boolean dungeonMapSmoothFont = true;
    public boolean dungeonMapBackground = true;
    /** Background tint; its alpha is the opacity. */
    public int dungeonMapBackgroundTint = 0xA6191919;
    public boolean dungeonMapBlur = true;
    public boolean dungeonMapFrame = true;
    public int dungeonMapFrameStart = 0xFF29B6B2;
    public int dungeonMapFrameEnd = 0xFFB04FFF;

    // Door Highlight: wither and blood doors during the clear; the color's alpha is the fill's.
    public boolean dungeonDoorHighlight = false;
    public int dungeonDoorLockedColor = 0x50E04848;
    public int dungeonDoorOpenableColor = 0x5055E68B;

    // Dungeon Secrets; see features/dungeonsecrets. The packs are files in config/alpaka-secret-packs.
    public boolean dungeonSecretsEnabled = false;
    /** The packs switched off, by file name; a file the player puts there is on at once. */
    public java.util.List<String> dungeonSecretsDisabledPacks = new java.util.ArrayList<>();
    /** A route step by step where a pack has one, rather than every secret of the room at once. */
    public boolean dungeonSecretsRoutes = true;
    /** Nothing is shown in a room before the dungeon map has given it a checkmark. */
    public boolean dungeonSecretsAfterClear = false;
    public float dungeonSecretsStepsAhead = 1.0f;
    public boolean dungeonSecretsPath = true;
    public boolean dungeonSecretsGuide = true;
    public boolean dungeonSecretsLabels = true;
    public float dungeonSecretsLabelScale = 1.0f;
    // Which marks are shown. A route always shows the secret it leads to.
    public boolean dungeonSecretsShowChests = true;
    public boolean dungeonSecretsShowItems = true;
    public boolean dungeonSecretsShowBats = true;
    public boolean dungeonSecretsShowEssences = true;
    public boolean dungeonSecretsShowOthers = true;
    public boolean dungeonSecretsShowLevers = true;
    public boolean dungeonSecretsShowEntrances = true;
    public boolean dungeonSecretsShowSuperbooms = true;
    public boolean dungeonSecretsShowMines = true;
    public boolean dungeonSecretsShowEtherwarps = true;
    public boolean dungeonSecretsShowPearls = true;
    public boolean dungeonSecretsShowFairySouls = false;
    public int dungeonSecretsChestColor = 0xFFFFB13B;
    public int dungeonSecretsItemColor = 0xFF55AAFF;
    public int dungeonSecretsBatColor = 0xFFB57BFF;
    public int dungeonSecretsEssenceColor = 0xFFFF5C8A;
    public int dungeonSecretsOtherColor = 0xFF55E68B;
    public int dungeonSecretsLeverColor = 0xFFFFE45C;
    public int dungeonSecretsSuperboomColor = 0xFFFF6B4A;
    public int dungeonSecretsEtherwarpColor = 0xFF5CE8F0;
    /** Entrances, mined blocks, pearls and whatever else only helps on the way. */
    public int dungeonSecretsHelperColor = 0xFFD0D4DA;
    public int dungeonSecretsPathColor = 0xFF55E68B;

    // Leap Menu: Hypixel's Spirit Leap chest drawn as one button per teammate.
    public boolean leapMenuEnabled = false;
    public boolean leapMenuShowMap = true;

    // Dungeon solvers. Visual help in the Catacombs: puzzles, F7/M7 terminals and devices. Nothing is
    // sent; the custom terminal GUI clicks only what the player clicks, through Outbound.menuClick.
    // Ranged values are clamped where they are read, so a hand-edited file cannot push them out.
    /** Master switch of the puzzle solvers ("Solvers"). */
    public boolean dungeonSolversEnabled = false;
    public boolean solveThreeWeirdos = true;
    public boolean solveQuiz = true;
    public boolean solveTicTacToe = true;
    public boolean solveHigherOrLower = true;
    public boolean solveCreeperBeams = true;
    public boolean solveTeleportMaze = true;
    public boolean solveWaterBoard = true;
    public boolean solveBoulder = true;
    public boolean solveIceFill = true;
    public boolean solveIcePath = true;
    /** Water Board: Odin's quicker solutions, with flips closer together. */
    public boolean waterBoardFastSolutions = false;
    /** Water Board: a line from the crosshair to the next lever. */
    public boolean waterBoardLineToLever = true;
    /** The thing to do now. Also used by the device solvers. */
    public int dungeonSolverColor = 0xCC55FF55;
    /** What comes after it. */
    public int dungeonSolverNextColor = 0xCCFFD24D;
    /** Used pads, liars, wrong answers. */
    public int dungeonSolverWrongColor = 0xCCFF5555;
    /** 0 outline, 1 filled, 2 both; see {@code SolverColors}. */
    public int dungeonSolverBoxStyle = 2;
    /** Outline and line thickness in screen pixels, 1..6. */
    public float dungeonSolverLineWidth = 2.5f;
    /** Order numbers, click counts and countdowns in the world. */
    public boolean dungeonSolverLabels = true;

    /** Master switch of the F7/M7 terminal solvers ("Terminal Solvers"). */
    public boolean terminalSolversEnabled = false;
    public boolean solvePanesTerminal = true;
    public boolean solveRubixTerminal = true;
    public boolean solveNumbersTerminal = true;
    public boolean solveStartsWithTerminal = true;
    public boolean solveSelectAllTerminal = true;
    public boolean solveMelodyTerminal = true;
    /** Master of its own feature row ("Custom Terminal GUI"); only acts while the terminal solvers are on. */
    public boolean terminalCustomGui = false;
    /** Custom terminal GUI look: 0 Flat, 1 Glass, 2 Minecraft (TerminalGuiStyle). */
    public int terminalGuiStyle = 0;
    /** 1.0..3.0; a cell is round(18 * scale) GUI pixels, shrunk to fit the window. */
    public float terminalGuiScale = 1.5f;
    /** Vanilla chest: items that are not part of the solution are not drawn (display only). */
    public boolean terminalHideOtherItems = false;
    /** Advance the highlights before the server confirms a click (display only). */
    public boolean terminalPredictClicks = false;
    /** Refuse a wrong click: nothing is sent for it. Never for Melody. */
    public boolean terminalBlockWrongClicks = false;
    /** Refuse clicks right after a terminal opens: nothing is sent for them. */
    public boolean terminalFirstClickGuard = true;
    /** 350..800 ms; the server ticks required are ceil(ms / 50). */
    public int terminalFirstClickMs = 500;
    /** Refuse a click less than one server tick (50 ms) after the previous accepted one. */
    public boolean terminalRateGuard = true;
    /** Click this. */
    public int terminalSolutionColor = 0xFF55FF55;
    /** Click in Order: the second. */
    public int terminalNextColor = 0xFF3FA8FF;
    /** Click in Order: the third. */
    public int terminalThirdColor = 0xFF8E6BFF;
    /** Change All to Same Color: panes that need left clicks. */
    public int terminalRubixLeftColor = 0xFF55FF55;
    /** Change All to Same Color: panes that need right clicks. */
    public int terminalRubixRightColor = 0xFFFF7A55;
    /** Click the Button on Time: the target column and the moving pane. */
    public int terminalMelodyColor = 0xFFFF55FF;
    /** Background of the custom terminal GUI. */
    public int terminalGuiBackgroundColor = 0xE0101014;
    /** Custom terminal GUI: the cells that are not part of the solution; see-through so they suit any background. */
    public int terminalGuiCellColor = 0x1FFFFFFF;
    /** Custom terminal GUI: the title and the numbers on plain cells. */
    public int terminalGuiTextColor = 0xFFEDEDED;
    /** Custom terminal GUI: 0 square cells .. 100 round ones, in percent of half a cell. */
    public int terminalGuiRoundness = 30;
    /** Terminal practice: the time and best time in a strip under the window. */
    public boolean terminalPracticeTimer = true;
    /** Terminal practice: best time per terminal in ms, keyed "PANES", or "PANES@150" with a simulated ping. */
    public Map<String, Long> terminalPracticeBestMs = new HashMap<>();

    /** Master switch of the F7/M7 device solvers ("Device Solvers"); they use the Solvers colors. */
    public boolean deviceSolversEnabled = false;
    public boolean solveSimonSays = true;
    public boolean solveArrowAlign = true;
    public boolean solveLightsDevice = true;
    public boolean solveSharpshooter = true;

    // RPG HUD. Health and Mana as bars and Hypixel's action bar as chips over them, on SkyBlock only.
    public boolean rpgHudEnabled = false;
    /** Centered above the hotbar; off once it is dragged in the HUD editor, on again by its Reset. */
    public boolean rpgHudDocked = true;
    public int rpgHudX = net.alpaka.addons.client.hud.HudDefaults.RPG_HUD_X;
    public int rpgHudY = net.alpaka.addons.client.hud.HudDefaults.RPG_HUD_Y;
    public float rpgHudScale = 1.0f;
    /** Vanilla's action bar line goes; everything it said is in the bars and chips. */
    public boolean rpgHudHideActionBar = true;
    /** Chips for parts of the action bar that are left out unless asked for. */
    public boolean rpgHudShowAbility = false;
    public boolean rpgHudShowSkillXp = false;
    public boolean rpgHudShowDefense = false;
    /** No loss trail, pulse or shake, and fills that jump instead of flowing. */
    public boolean rpgHudReduceMotion = false;
    public int rpgHudHealthColor = 0xFFD42A3A;
    public int rpgHudManaColor = 0xFF2A7FEE;
    public int rpgHudXpColor = 0xFF5FB336;
    /** The block around the hotbar: its panel in place of vanilla's texture, and the slots beside it. */
    public boolean rpgHudHotbar = true;
    public boolean rpgHudShowArmor = true;
    public boolean rpgHudShowPet = true;
    public boolean rpgHudShowHeldItem = true;
    public boolean rpgHudBlur = true;
    public boolean rpgHudSmoothFont = true;

    // Inventory HUD. Shows the 27 main-inventory slots on screen; position and scale are set in
    // the HUD editor, or it can ride directly above the hotbar.
    public boolean inventoryHudEnabled = false;
    public int inventoryHudX = net.alpaka.addons.client.hud.HudDefaults.INVENTORY_X;
    public int inventoryHudY = net.alpaka.addons.client.hud.HudDefaults.INVENTORY_Y;
    public float inventoryHudScale = 1.0f;
    public boolean inventoryHudAttachToHotbar = true;
    /**
     * When the panel shows: always, briefly on an item change, or only on the toggle key (see
     * {@code InventoryHudVisibility}). Key press for fresh installs: attached above
     * the hotbar, an always-open panel sits where the player looks for health and the action bar.
     */
    public int inventoryHudVisibility = net.alpaka.addons.features.inventoryhud.InventoryHudVisibility.KEY_PRESS;
    /** Legacy, before the visibility choice. Read once by {@link #migrateInventoryHudVisibility} and then cleared. */
    public Boolean inventoryHudAlwaysVisible = null;
    public Boolean inventoryHudShowOnItemChange = null;
    /** Backdrop strength behind the slots, in percent. 0 leaves only the gradient frame. */
    public float inventoryHudBackgroundOpacity = 70.0f;
    /**
     * Whether the panel is drawn from Minecraft's own inventory texture instead of a flat backdrop.
     *
     * The point is that a resource pack reaches the HUD: the slots are cut out of
     * textures/gui/container/inventory.png, the same file the inventory screen uses, so whatever
     * pack is loaded paints them.
     *
     * Off restores the flat panel with the gradient frame.
     */
    public boolean inventoryHudVanillaTexture = false;
    /** Flat style only: the panel shows the world behind it blurred, like the chat's background. */
    public boolean inventoryHudBlur = true;
    /** Flat style only: the gradient frame around the panel. Off leaves the backdrop on its own. */
    public boolean inventoryHudFrame = true;
    /** The two ends of the flat panel's frame gradient, top left to bottom right. */
    public int inventoryHudFrameStart = 0xFF29B6B2;
    public int inventoryHudFrameEnd = 0xFFB04FFF;

    // Guild bridge-bot chat formatting. The name is the in-game account that relays Discord.
    public boolean bridgeBotFormatterEnabled = false;
    public String bridgeBotName = "";

    /**
     * Replace Hypixel's "Guild >" marker with the guild's own tag.
     *
     * The text may carry `&`-style color codes, which are translated to section signs when the
     * line is drawn - `§` cannot be typed on a keyboard, so `&` is the convention every Hypixel mod
     * uses for this.
     */
    public boolean guildPrefixEnabled = false;
    public String guildPrefixText = "";

    // Chat options
    /**
     * Better Chat: the main switch over everything that changes how the chat looks - Smooth Chat,
     * the opening animation, the smooth scrolling, the blurred background and the smooth font. Each keeps its own switch
     * under it.
     */
    public boolean betterChatEnabled = false;
    /** A new message slides up into the chat and fades in instead of appearing at once. */
    public boolean smoothChatEnabled = true;
    /** How long the slide takes, 1 (quick) to 10 (slow); each step is 60 ms. */
    public int smoothChatStrength = 5;
    /** Opening the chat unrolls it upwards and slides the input line in instead of showing it at once. */
    public boolean chatOpenAnimationEnabled = true;
    /**
     * HUD Style's main switches: off, no HUD gets the blurred panel or the smooth font, whatever its
     * own switch says. Each HUD's own switch sits in that feature's settings.
     */
    public boolean hudBlurAll = true;
    public boolean hudSmoothFontAll = true;

    /** A HUD's own blur switch, as far as the main switch lets it through. */
    public boolean blurOn(boolean own) {
        return hudBlurAll && own;
    }

    /** A HUD's own smooth font switch, as far as the main switch lets it through. */
    public boolean smoothOn(boolean own) {
        return hudSmoothFontAll && own;
    }

    /** One rounded, padded panel behind the chat that shows the world blurred through it. */
    public boolean chatBlurEnabled = true;
    /**
     * How strongly the world is blurred behind the chat, in percent of the full radius. 0 leaves
     * the world sharp behind the tint. The inventory HUD and the command wheel share the chat's
     * blurred copy of the frame, so they follow it.
     */
    public float chatBlurStrength = 100.0f;
    /** One rounded, blurred panel with a soft shadow behind the scoreboard sidebar; see ScoreboardBlurFeature. */
    public boolean scoreboardBlurEnabled = false;
    /** Writes "AlpakaAddons" in a gradient over Hypixel's www.hypixel.net line; see ScoreboardFooterFeature. */
    public boolean scoreboardAlpakaFooter = false;
    /** Ctrl+F in the chat turns the input line into a search that filters the visible messages. */
    public boolean chatSearchEnabled = true;
    /** Right-clicking a message in the open chat copies its text; see ChatCopyFeature. */
    public boolean chatCopyEnabled = true;
    /** A message a player in the lobby wrote starts with their head; see ChatHeadsFeature. */
    public boolean chatHeadsEnabled = false;
    /** Scrolling the chat glides the lines into place instead of jumping a line per notch. */
    public boolean chatSmoothScrollEnabled = true;
    /** The open chat's scrollbar is a wider, rounded bar that can be dragged with the mouse. */
    public boolean chatScrollbarEnabled = true;
    /** Every message in a rounded bubble of its own, with a little room between messages; see ChatBubbles. */
    public boolean chatBubblesEnabled = false;
    /** Chat Bubbles in their channel's color: Guild green, Party blue, and so on; see ChatBubbles.tint. */
    public boolean chatBubbleChannelColors = true;
    /** The chat is a HUD element: the HUD editor can move it and resize it. */
    public boolean chatMovable = false;
    /**
     * Where the moved chat sits, as an offset from vanilla's place (its bottom-left corner, 40 GUI
     * pixels above the screen's bottom), so it stays put relative to the bottom when the window or
     * the GUI scale changes.
     */
    public int chatOffsetX = 0;
    public int chatOffsetY = 0;
    /** Moving forward sprints on its own, without holding the sprint key. */
    /** Off for fresh installs. Vanilla's own toggle-sprint option already does this for most players. */
    public boolean alwaysSprintEnabled = false;
    /** Always sprint stays off on the Garden, where farming wants walking speed. */
    public boolean alwaysSprintIgnoreGarden = false;
    /** The cursor stays put when Hypixel swaps one menu for the next (backpack pages and the like). */
    public boolean keepCursorPositionEnabled = true;
    /** Every server and world counts as SkyBlock, for testing where the detection says no. */
    public boolean alwaysSkyblockEnabled = false;
    /** Quick Join's main switch. Off for fresh installs: it sends a command nobody typed. */
    public boolean quickJoinEnabled = false;
    /** Quick Join sends /skyblock once after joining Hypixel. */
    public boolean quickJoinSkyblock = true;
    /** Quick Join also connects to Hypixel as soon as the game has started. */
    public boolean quickJoinOnLaunch = false;
    /** Break Reminder: reminds you to take a break, held back during runs, bosses and fights. */
    public boolean breakReminderEnabled = false;
    /** Minutes of play before a break reminder; 0 leaves only the eye and drink reminders. */
    public int breakReminderEveryMinutes = 60;
    /** How many minutes of play Snooze puts the break reminder off by. */
    public int breakReminderSnoozeMinutes = 10;
    /** The 20-20-20 eye reminder: every 20 minutes of play, look 20 feet away for 20 seconds. */
    public boolean breakReminderEyes = false;
    /** Minutes of play between drink reminders; 0 switches them off. */
    public int breakReminderDrinkMinutes = 0;
    /** Minutes without input after which time stops counting as play. */
    public int breakReminderIdleMinutes = 3;
    /** Minutes away (idle or in another window) that count as a break and start the count over. */
    public int breakReminderShortestBreakMinutes = 5;
    public boolean expandChatHistory = true;
    /** How many chat lines Expand Chat History keeps; vanilla keeps 100. */
    public int chatHistoryLimit = 1000;

    /**
     * How much history the chat keeps right now: the limit above while Expand Chat History is on,
     * else vanilla's 100. Capped at the slider's 5000 too, for a hand-edited config.
     */
    public int chatHistoryLength() {
        return expandChatHistory ? Math.max(100, Math.min(5000, chatHistoryLimit)) : 100;
    }
    /** Hold the Chat Peek key to see the whole chat, scrollable, without opening it. */
    public boolean chatPeekEnabled = true;
    /** Chat Peek also works with an inventory or another menu open, drawn on top of it. */
    public boolean chatPeekInMenus = true;
    /** The chat and command keys open the chat over an open menu, which stays open while typing. */
    public boolean chatInMenusEnabled = true;
    /** A message repeated right after itself becomes one line with (x2), (x3)... */
    public boolean compactChatEnabled = false;
    /** Seconds since the last identical message within which a repeat still stacks; 0 = back-to-back only. */
    public int compactChatWindowSeconds = 30;
    /** Hides Hypixel chat spam; which kinds is up to the switches below. */
    public boolean messageFilterEnabled = false;
    public boolean messageFilterEmpty = true;
    public boolean messageFilterWelcome = true;
    public boolean messageFilterGuildExp = true;
    public boolean messageFilterKillCombo = true;
    public boolean messageFilterProfileJoin = true;
    public boolean messageFilterRewardBundles = true;
    public boolean messageFilterAutopet = true;
    public boolean messageFilterFireSale = true;
    public boolean messageFilterWatchdog = true;
    public boolean messageFilterStash = true;
    public boolean messageFilterEventRewards = true;
    public boolean messageFilterSacks = true;
    public boolean messageFilterSkyMall = true;
    /** "Warping..." and "Sending to server ..." while changing servers. */
    public boolean messageFilterServerTransfer = true;
    /** Dungeon chatter, only hidden inside a Catacombs run; one switch per group. */
    public boolean messageFilterDungeonPrepare = true;
    public boolean messageFilterDungeonStart = true;
    public boolean messageFilterDungeonAmbience = true;
    public boolean messageFilterDungeonPickup = true;
    public boolean messageFilterDungeonReminder = true;
    public boolean messageFilterDungeonBlessing = true;
    public boolean messageFilterDungeonNotPossible = true;
    public boolean messageFilterDungeonDamage = true;
    public boolean messageFilterDungeonAbility = true;
    public boolean messageFilterDungeonPuzzle = true;
    public boolean messageFilterDungeonEnd = true;
    /**
     * Slayer chatter; one switch per group. Hidden from the chat log only, after every listener has
     * read it, since the slayer tracking needs the same lines (see SlayerChatFilter).
     */
    public boolean messageFilterSlayerQuest = true;
    public boolean messageFilterSlayerRadio = true;
    public boolean messageFilterSlayerLevelUp = true;
    public boolean messageFilterSlayerHealing = true;
    public boolean messageFilterSlayerSunshade = true;
    /** "Strike using the ... attunement on your dagger!", only in the Blaze zones. */
    public boolean messageFilterBlazeWrongDagger = true;
    /** "Your hit was reduced by Hellion Shield!" and "You took ... damage from ...", only in the Blaze zones. */
    public boolean messageFilterBlazeDamage = true;
    /** The player's own filters, made in the Message Filter's sub menu. */
    public java.util.List<net.alpaka.addons.features.chat.CustomMessageFilter> messageFilterCustom = new java.util.ArrayList<>();
    /** All / Party / Guild / PMs tabs above the chat input. */
    public boolean chatTabsEnabled = false;
    /** With chat tabs: a plain message typed on a channel tab goes to that channel (/pc, /gc, /r). */
    public boolean chatTabsSendToChannel = false;
    /** With chat tabs: the row also shows while peeking, and Tab cycles the tabs in chat and while peeking. */
    public boolean chatTabsTabKey = true;
    /** Keep the chosen chat tab, and so the filtered HUD chat, after the chat closes. Off: back to All. */
    public boolean chatTabsKeepAfterClose = false;
    /** With chat tabs: guild messages show only on the Guild tab, not on All. Ignored while that tab is hidden. */
    public boolean chatTabsGuildOnlyInGuildTab = false;
    /** Which channel tabs the row offers. All is always there; a hidden channel's lines stay on All. */
    public boolean chatTabsShowParty = true;
    public boolean chatTabsShowGuild = true;
    public boolean chatTabsShowCoop = true;
    public boolean chatTabsShowPrivate = true;
    public boolean chatTabsShowNpc = true;
    /** With chat tabs: a tab shows how many messages arrived on it since it was last up. */
    public boolean chatTabsShowCount = true;

    // Interface options
    /** The mouse wheel scrolls a tooltip that is taller than the screen. */
    public boolean scrollableTooltipsEnabled = true;
    /** The wheel moves every tooltip, not only one taller than the screen. */
    public boolean scrollableTooltipsAlways = false;
    /** GUI pixels one wheel notch moves a tooltip. */
    public float scrollableTooltipsSpeed = 12.0f;
    /** The tooltip glides to where the wheel sends it instead of jumping. */
    public boolean scrollableTooltipsSmooth = true;
    /** Wheel down moves the tooltip down instead of reading further down it. */
    public boolean scrollableTooltipsInvert = false;
    /** The held item's name above the hotbar stays up instead of fading out. */
    public boolean persistentItemNameEnabled = false;
    /** Master stars show as red stars, as they used to, instead of a number behind the gold ones. */
    public boolean oldMasterStarsEnabled = false;
    /** Hovering a backpack or ender chest page in the Storage menu shows what was last seen inside. */
    public boolean storagePreviewEnabled = true;
    /**
     * SkyBlock Inventory: the player's own inventory made for SkyBlock. Its parts are the settings
     * below; off SkyBlock the inventory stays vanilla.
     */
    public boolean skyblockInventoryEnabled = true;
    /** The worn SkyBlock equipment in a column right of the player, as the menus last showed it. */
    public boolean skyblockInventoryShowEquipment = true;
    /** The pet that is out in the offhand slot's place, while the offhand is empty. */
    public boolean skyblockInventoryPetSlot = true;
    /** No recipe book and no button for it: SkyBlock crafts in its own menu. */
    public boolean skyblockInventoryHideRecipeBook = true;
    /**
     * One long row of twenty hearts in place of the two short ones, the hunger bar and the armor bar,
     * neither of which SkyBlock needs; absorption hearts sit on the row above it.
     */
    public boolean wideHealthBarEnabled = false;
    /** The row of twenty in one piece, centred over the hotbar; the level number moves onto the XP bar. */
    public boolean wideHealthBarCentered = false;
    /** Absorption hearts: 0 a row of their own, 1 gold over the first hearts, 2 hidden. */
    public int wideHealthBarAbsorption = 0;

    /** A small X around the crosshair when one of the player's hits lands; see HitMarkerFeature. */
    public boolean hitMarkersEnabled = false;
    /** The marker's color for a plain hit, a crit and a kill. */
    public int hitMarkerNormalColor = 0xFFFFFFFF;
    public int hitMarkerCritColor = 0xFFFFC23A;
    public int hitMarkerKillColor = 0xFFFF3B3B;
    /** An index into HitMarkerFeature.SIZE_NAMES. */
    public int hitMarkerSize = 1;
    /** How long a plain hit's marker stays, in milliseconds; a kill's stays half as long again. */
    public int hitMarkerDurationMs = 300;
    /** A thin dark ring around the marker, so it shows on snow and sky as well. */
    public boolean hitMarkerOutline = true;
    /** Damage numbers right after a right-click ability count as hits. */
    public boolean hitMarkerAbilities = true;
    /** The marker's own hit and kill sounds, and how loud they play. */
    public boolean hitMarkerSound = false;
    public float hitMarkerHitVolume = 0.5f;
    public float hitMarkerKillVolume = 0.7f;

    // Hit Direction: an arc on a ring around the crosshair points to where a hit came from.
    // Ranged values are clamped where they are read.
    public boolean hitDirectionEnabled = false;
    /** The arcs' color; its alpha is how strong the hardest hits show. */
    public int hitDirectionColor = 0xF0FF4136;
    /** How far the ring is from the crosshair, in GUI pixels. */
    public float hitDirectionRadius = 42.0f;
    /** How long an arc lasts until it has faded, in seconds. */
    public float hitDirectionDuration = 1.0f;
    /** The share of the maximum health, in percent, a hit has to take to show; 0 shows every hit. */
    public float hitDirectionMinDamage = 0.0f;

    /**
     * A party invite or a trade, friend, guild or duel request raises a notification: Y accepts,
     * N dismisses. Was the Party Invite Prompt's switch before the other requests joined it.
     */
    @SerializedName(value = "playerRequestsEnabled", alternate = "partyInvitePromptEnabled")
    public boolean playerRequestsEnabled = false;
    /** Which requests are raised; see PartyInviteFeature and ChatPromptsFeature. */
    public boolean playerRequestsParty = true;
    public boolean playerRequestsTrade = true;
    public boolean playerRequestsFriend = true;
    public boolean playerRequestsGuild = true;
    public boolean playerRequestsDuel = true;

    /** What an NPC or Hypixel itself asks in chat raises a notification with keys; see ChatPromptsFeature. */
    public boolean npcPromptsEnabled = false;
    /** Which kinds of prompt are raised. */
    public boolean npcPromptsDialogs = true;
    public boolean npcPromptsAbiphone = true;
    public boolean npcPromptsRequeue = true;
    public boolean npcPromptsGg = true;

    /** A party member's "!warp", "!tps"... raises a Y/N prompt to answer it; see PartyCommandsFeature. */
    public boolean partyCommandsEnabled = false;
    /** Info and fun party commands are answered without the Y/N prompt. */
    public boolean partyCommandsAutoAnswer = false;
    /** The party commands not offered, by PartyCommand name. The ones that can hurt a party start off. */
    public java.util.List<String> partyCommandsDisabled = new java.util.ArrayList<>(java.util.List.of(
            "TRANSFER", "KICK", "KICK_OFFLINE", "PROMOTE", "DEMOTE"));

    /** "vang" in guild or party chat raises a Y/N prompt that answers "inv" there; see VanguardHelper. */
    public boolean vanguardHelperEnabled = false;
    /** Offers to call out a Vanguard mineshaft the player found, and to invite whoever answers; see VanguardHost. */
    public boolean vanguardShareOwn = true;
    public boolean vanguardMissingKeyWarning = true;
    public boolean vanguardWarningSound = true;

    /** Keeps Hypixel's server resource pack loaded between joins; see ServerPackCache. */
    public boolean cacheResourcePackEnabled = false;
    /** Vanilla's or the player's own textures instead of the pack's; see OriginalTextures. */
    public boolean originalTextures = false;

    /** Holds back a typed price that is far off the market until it is confirmed again; see PriceGuard. */
    public boolean priceGuardEnabled = false;

    /** Hypixel's sign prompts - a search, a price, an amount - as an input bar; see MarketInputScreen. */
    public boolean customSignInputEnabled = false;
    /** SkyCofl's price history in the Item Value popup; see PriceGraph. Needs allowApiCalls. */
    public boolean marketPriceHistoryEnabled = false;
    /** How far back it goes, an index into PriceHistory.Range: day, week, month, all time. */
    public int marketPriceHistoryRange = 1;
    /** The Item Value key shows what the hovered item is worth, part by part; see ItemValuePopup. Needs allowApiCalls. */
    public boolean itemValueEnabled = false;
    /** Which Bazaar price the parts count at: 0 what they cost to buy now, 1 what they sell for now. */
    public int itemValueBazaarPrice = 0;
    /** The Chest Value panel beside a menu: what everything in it is worth; see ChestValuePanel. Needs allowApiCalls. */
    public boolean chestValueEnabled = false;
    /** Price Tooltip: prices written under SkyBlock items' tooltips; see PriceTooltipFeature. Needs allowApiCalls. */
    public boolean priceTooltipEnabled = false;
    /** When they show, an index into PriceTooltipFeature.MODES: always, while its key is held, switched by its key. */
    public int priceTooltipMode = 0;
    /** Whether they are switched on, for the toggle mode. */
    public boolean priceTooltipShown = true;
    /** Which lines the tooltip gets. */
    public boolean priceTooltipLowestBin = true;
    public boolean priceTooltipAverage = true;
    public boolean priceTooltipBazaar = true;
    public boolean priceTooltipItemValue = true;
    /** Whether the panel is showing: its key switches it, and it stays so from menu to menu until pressed again. */
    public boolean chestValueShown = false;
    /** Whether a chest's panel counts the player's own inventory below it too. */
    public boolean chestValueIncludeInventory = false;
    /** Which side of the menu the panel sits on: 0 left, 1 right (where the item list mods usually are). */
    public int chestValueSide = 0;
    /** How its list is ordered, an index into ChestValue.Sort: value, price each, amount. */
    public int chestValueSort = 0;
    /** Where the panel was moved to, as a share of the screen's width and height; -1 beside the menu. */
    public float chestValueX = -1f;
    public float chestValueY = -1f;
    /** /alpakaprofile opens the Profile Dashboard; see ProfileDashboardScreen. Needs allowApiCalls. */
    public boolean profileDashboardEnabled = true;
    /** The dashboard's sidebar folded down to its icons; flipped from the sidebar itself, not an option of the menu. */
    public boolean profileSidebarCollapsed = false;
    /**
     * The player's own SkyKings API key, for SkyKings' daily history in the dashboard's graphs.
     * Empty for none. Each player makes their own; the mod never ships one (SkyKings asks that keys
     * stay with their owner), and it is only ever sent to api.skykings.net.
     */
    public String skykingsApiKey = "";

    // Command Wheel options
    /**
     * The quick command wheel, one list per page. Null until CommandWheelPages first folds the
     * legacy flat list below into pages; from then on this is the record and the flat list is null.
     */
    public java.util.List<java.util.List<String>> commandWheelPages = null;

    /**
     * Wheels of single Skyblock profiles, keyed "account uuid:profile", pages as above. A profile
     * listed here opens its own wheel; every other one opens {@link #commandWheelPages}.
     */
    public java.util.Map<String, java.util.List<java.util.List<String>>> commandWheelProfilePages = new java.util.HashMap<>();

    /**
     * The Skyblock profile each account last played, by account uuid. Hypixel only names the profile
     * a moment after joining Skyblock; until then the wheel opens for this one. Main Hypixel only.
     */
    public Map<String, String> lastSkyblockProfiles = new HashMap<>();

    /**
     * Off: hold the wheel key to open the wheel, release it to run the aimed command. On: one press
     * opens it, a click runs a command, and pressing the key again closes it.
     */
    public boolean commandWheelToggleMode = false;

    /** Plays the hotbar swap sound whenever the aim moves onto another command of the wheel. */
    public boolean commandWheelHoverSound = true;

    /**
     * The mod's keys, by key mapping name ("key.alpaka.zoom") to the bound key's name
     * ("key.keyboard.c"). A key left out is on its default. They are set in the config menu and kept
     * here rather than in options.txt; see AlpakaKeyBinds.
     */
    public Map<String, String> keyBinds = new HashMap<>();
    /** Whether keys bound in vanilla's Controls before have been taken over from options.txt. */
    public boolean keyBindsImported = false;

    /** Holding the Zoom key zooms in; scrolling while holding it zooms further. */
    public boolean zoomEnabled = false;
    /** Off: zoom while the key is held. On: one press zooms in, the next zooms back out. */
    public boolean zoomToggleMode = false;
    /** How far the zoom goes in, as a factor of the normal view. */
    public float zoomAmount = 4.0f;
    /** Scrolling while zoomed changes the zoom instead of the hotbar slot. */
    public boolean zoomScrollEnabled = true;
    /** How the zoom moves in and out: an index into ZoomFeature.ANIMATIONS. */
    public int zoomAnimation = 1;
    /** How long the zoom animation takes, in milliseconds. */
    public int zoomAnimationMs = 250;
    /** Turns on vanilla's cinematic camera while zoomed. */
    public boolean zoomCinematicCamera = false;
    /** Turns the mouse down by the zoom factor, so aiming feels the same zoomed in. */
    public boolean zoomReduceSensitivity = true;

    /** Legacy, pre-pages. Read once by CommandWheelPages and then cleared. */
    public java.util.List<String> commandWheelCommands = new java.util.ArrayList<>(java.util.List.of(
            "/hub",
            "/island",
            "/warp dh",
            "/wardrobe",
            "/pets",
            "/pv"
    ));

    // Session Recap; see features/sessionrecap. The sessions themselves are in alpaka-session-recap/.
    public boolean sessionRecapEnabled = false;
    /** Opens the recap by itself in the first menu after leaving Hypixel. */
    public boolean sessionRecapShowAfterLeaving = true;

    // Waypoints; see features/waypoints. The waypoints themselves are in alpaka-waypoints.json.
    public boolean waypointsEnabled = false;
    /** A beam above every waypoint and above a route's next stop. */
    public boolean waypointsBeam = true;
    public boolean waypointsShowDistance = true;
    public float waypointsLabelScale = 1.0f;
    /** A line from the crosshair to the route's next stop. */
    public boolean waypointsLineToTarget = true;
    /** Every stop of a route at once, for building one. */
    public boolean waypointsRouteShowAll = false;
    /** How many stops after the next one are shown. */
    public float waypointsRouteNextCount = 2.0f;
    /** How close, in blocks, counts as having reached a stop. */
    public float waypointsRouteRange = 3.0f;
    public int waypointsRouteCurrentColor = 0xFF55FF55;
    public int waypointsRouteNextColor = 0xFFFFD54F;
    public int waypointsRoutePreviousColor = 0xFF9E9E9E;

    // Island Minimap; see features/minimap.
    public boolean islandMinimapEnabled = false;
    public int islandMinimapX = net.alpaka.addons.client.hud.HudDefaults.ISLAND_MINIMAP_X;
    public int islandMinimapY = net.alpaka.addons.client.hud.HudDefaults.ISLAND_MINIMAP_Y;
    public float islandMinimapScale = 1.0f;
    /** 0 a circle, 1 a square. */
    public int islandMinimapShape = 0;
    /** The way the player looks points up; off keeps north up. */
    public boolean islandMinimapRotate = true;
    /** The zoom level: a place in MapGeometry.ZOOM_RADII, which the Zoom key steps through. */
    public int islandMinimapZoom = 2;
    /** Under a roof, the level the player stands on instead of the roof. */
    public boolean islandMinimapUnderground = true;
    public boolean islandMinimapWaypoints = true;
    /** The full map in 3D; off, it is flat like the minimap. */
    public boolean islandMinimapFull3d = true;
    /** NPCs on the full map. */
    public boolean islandMinimapNpcs = true;
    public boolean islandMinimapDirections = true;
    /** The island and zone under the map. */
    public boolean islandMinimapLocation = true;
    public int islandMinimapArrowColor = 0xFFFFFFFF;
    public boolean islandMinimapFrame = true;
    public int islandMinimapFrameStart = 0xFF29B6B2;
    public int islandMinimapFrameEnd = 0xFFB04FFF;
    public boolean islandMinimapBlur = true;
    public boolean islandMinimapSmoothFont = true;

    // Drop Gallery; see features/gallery. The pictures are in screenshots/alpaka/gallery.
    /** Off by default: it writes a picture to disk for every moment it keeps. */
    public boolean dropGalleryEnabled = false;
    public boolean dropGalleryDrops = true;
    /** The lowest drop kept, an index into DropGallery.LOWEST_DROP_NAMES: Rare to Pray to RNGesus. */
    public int dropGalleryLowestDrop = 2;
    /** What a drop has to be worth, in millions of coins; 0 for any. A drop without a price is kept. */
    public float dropGalleryMinValue = 0f;
    public boolean dropGalleryBests = true;
    public boolean dropGallerySkills = true;
    public boolean dropGalleryCatacombs = true;
    /** The picture without the HUD (and so without the chat line and the drop animation). */
    public boolean dropGalleryHideHud = false;
    /** A notification once a picture is saved. */
    public boolean dropGalleryNotify = true;

    // Player Notes; see features/playernotes. The notes themselves are in alpaka-player-notes/notes.json.
    public boolean playerNotesEnabled = false;
    /** The tag symbol on Party Finder groups with a noted member, and the notes in their tooltips. */
    public boolean playerNotesPartyFinder = true;
    /** The tag symbol after noted players in the tab list. */
    public boolean playerNotesTabList = true;
    /** The note in the hover text of a noted player's name in chat. */
    public boolean playerNotesChat = true;
    /** A notification when a noted player joins your party. */
    public boolean playerNotesPartyNotice = true;

    // Command Shortcuts; see CommandShortcuts.
    public boolean commandShortcutsEnabled = false;
    /** Typed aliases: "/v Steve" goes out as "/visit Steve". */
    public java.util.List<CommandAlias> commandAliases = new java.util.ArrayList<>();
    /** Keys that run a command with no screen open: Y for "/sb menu". */
    public java.util.List<KeyShortcut> commandKeyShortcuts = new java.util.ArrayList<>();

    /** One alias, both sides without their slash: "v" stands for "visit". */
    public static class CommandAlias {
        public String alias = "";
        public String command = "";

        public CommandAlias() {}

        public CommandAlias(String alias, String command) {
            this.alias = alias;
            this.command = command;
        }
    }

    /**
     * One key shortcut: the key by its InputConstants name ("key.keyboard.y"), the modifier keys
     * held with it (CommandShortcuts.SHIFT, CONTROL, ALT, SUPER bits), and the command
     * without its slash. An empty key is not bound yet.
     */
    public static class KeyShortcut {
        public String key = "";
        public int modifiers = 0;
        public String command = "";

        public KeyShortcut() {}

        public KeyShortcut(String key, int modifiers, String command) {
            this.key = key;
            this.modifiers = modifiers;
            this.command = command;
        }
    }

    // Inventory Buttons: the player's own buttons around inventories and menus; see InventoryButtonsFeature.
    public boolean inventoryButtonsEnabled = false;
    /** Shows them only on Hypixel SkyBlock, where their commands mean something. */
    public boolean inventoryButtonsSkyblockOnly = true;
    /** How the buttons look: 0 Alpaka (the config menu's look), 1 Vanilla, 2 Icon Only, 3 Vanilla Dark. */
    public int inventoryButtonsStyle = 0;
    /** The tile behind each button's icon in the Alpaka style. */
    public int inventoryButtonsColor = 0xE6131313;
    /** How round the tile's corners are, in GUI pixels. */
    public int inventoryButtonsRounding = 4;
    /** The buttons, in the order the editor lists them. */
    public java.util.List<InventoryButton> inventoryButtons = InventoryButton.defaults();

    /**
     * One inventory button: what it runs, what it shows, and where it sits.
     *
     * The position is kept against the edge of the container's panel the button is nearest to,
     * not against the screen: a chest of six rows is taller than the inventory, and a button beside
     * the player's own slots should stay beside them in both (see InventoryButtonLayout).
     */
    public static class InventoryButton {
        /** Shows in every container screen. */
        public static final int SHOW_ALL = 0;
        /** Shows only in the player's own inventory. */
        public static final int SHOW_INVENTORY = 1;
        /** Shows only in chests and the server's menus. */
        public static final int SHOW_CONTAINERS = 2;

        /** A button's width and height in GUI pixels, in every style. */
        public static final int SIZE = 22;

        /** The command with its slash, as the player typed it. */
        public String command = "/";
        /** The tooltip's title; the command is shown when this is empty. */
        public String label = "";
        /** The item drawn on the button, by its id. */
        public String icon = "minecraft:chest";
        /** Offset from the panel edge named by {@link #anchorRight}/{@link #anchorBottom}, in GUI pixels. */
        public int x = -SIZE - 4;
        public int y = 0;
        public boolean anchorRight = false;
        public boolean anchorBottom = false;
        /** Where it shows: {@link #SHOW_ALL}, {@link #SHOW_INVENTORY} or {@link #SHOW_CONTAINERS}. */
        public int showIn = SHOW_ALL;
        /** Whether the command only runs on a second click right after the first, against a warp by mistake. */
        public boolean doubleClick = false;
        /**
         * The button size the position was laid out for: 18 for files from before every style had a
         * common size (they leave it out), then 22, briefly 26. InventoryButtonLayout.migrate reads
         * it to move a button from an older {@link #layout}.
         */
        public int grid = 18;
        /**
         * The grid the position was laid out on: 0 for files from before the field,
         * {@link #LAYOUT} for today's. InventoryButtonLayout.migrate moves anything older once.
         */
        public int layout = 0;

        /** Today's grid: 22 px buttons, seven evenly spread across the panel, 2 px apart down it. */
        public static final int LAYOUT = 2;

        public InventoryButton() {}

        public InventoryButton(String command, String label, String icon, int x, int y) {
            this.command = command;
            this.label = label;
            this.icon = icon;
            this.x = x;
            this.y = y;
            this.grid = SIZE;
            this.layout = LAYOUT;
        }

        /** A column of common SkyBlock menus down the left of the panel, for a first start. */
        public static java.util.List<InventoryButton> defaults() {
            java.util.List<InventoryButton> list = new java.util.ArrayList<>();
            // The editor's grid: 4 px beside the panel, 2 px between buttons stacked (InventoryButtonLayout).
            int x = -SIZE - 4;
            int step = SIZE + 2;
            list.add(new InventoryButton("/storage", "Storage", "minecraft:chest", x, 0));
            list.add(new InventoryButton("/ec", "Ender Chest", "minecraft:ender_chest", x, step));
            list.add(new InventoryButton("/pets", "Pets", "minecraft:bone", x, 2 * step));
            list.add(new InventoryButton("/wardrobe", "Wardrobe", "minecraft:leather_chestplate", x, 3 * step));
            list.add(new InventoryButton("/sbmenu", "SkyBlock Menu", "minecraft:nether_star", x, 4 * step));
            return list;
        }
    }

    // Item viewmodel options
    public boolean itemSizeFeatureEnabled = false;
    public float itemScale = 1.0f;
    public float itemXOffset = 0.0f;
    public float itemYOffset = 0.0f;
    public float itemZOffset = 0.0f;
    public float itemRotationX = 0.0f;
    public float itemRotationY = 0.0f;
    public float itemRotationZ = 0.0f;
    public float itemSwingSpeed = 1.0f;

    /**
     * The swing speed inside the slider's 0.1x to 1.5x. A hand-edited config or an old preset can
     * hold 0 or less, and the swing would then never end.
     */
    public static float clampSwingSpeed(float speed) {
        if (Float.isNaN(speed)) return 1.0f;
        return Math.max(0.1f, Math.min(1.5f, speed));
    }
    public boolean itemSwayDisabled = false;
    /** Drops the directional shading from the first-person held item; see HandItemLightingFeature. */
    public boolean itemLightingDisabled = false;
    public boolean itemSwingTranslationDisabled = false;
    public boolean itemNoEquipEnabled = false;
    public boolean itemSwingAlwaysFinishEnabled = false;
    public boolean itemIgnoreEmptyHandEnabled = false;

    // Enchant Glow: an outline around the first-person held item, with a glow and a shimmer; see HandItemGlowFeature.
    public boolean itemGlowEnabled = false;
    /** 0: every held item. 1: only items with an enchantment glint. */
    public int itemGlowMode = 0;
    /** Items with a SkyBlock rarity take its color instead of the one below. */
    public boolean itemGlowRarityColor = true;
    /** The color of the outline, and of the glow and the runes with it. */
    public int itemGlowOutlineColor = 0xFFD7B4FF;
    public Chroma itemGlowOutlineChroma = new Chroma(false, 0.5f, 40.0f, 70.0f);
    /** Outline width in the item's own pixels (a sixteenth of the item), 0.05..1.5. */
    public float itemGlowOutlineThickness = 0.3f;
    /** How much of the glow reaches far out, 0..64; 0 draws none. */
    public float itemGlowSize = 24.0f;
    /** A band of light that runs over the item and its outline every few seconds. */
    public boolean itemGlowShimmerEnabled = true;
    /** Glyphs of the enchanting table drifting up around the item. */
    public boolean itemGlowRunesEnabled = false;

    // Swing trail: the tip of the held item draws a sweep in the air while it strikes; see SwingTrailFeature.
    public boolean itemSwingTrailEnabled = false;
    public int itemSwingTrailColor = 0xFFFFFFFF;
    /** How long the sweep stays after it was drawn, in milliseconds. */
    public float itemSwingTrailDuration = 250.0f;
    /** How thick the sweep is, 1.0 its usual thickness: a fifth of the item's length. */
    public float itemSwingTrailWidth = 1.0f;

    // Equip animation: how the held item leaves and arrives when you switch slots; see EquipAnimation.
    public boolean itemEquipAnimationEnabled = false;
    /** Index into EquipAnimation.Style. */
    public int itemEquipAnimationStyle = 1;
    /** How far the item moves, in percent: 0 swaps instantly, 100 is the style as designed, 200 doubles it. */
    public float itemEquipAnimationIntensity = 100.0f;
    /** Percent of vanilla's re-equip pace; below 100 the switch takes longer, so the path can be seen. */
    public float itemEquipAnimationSpeed = 50.0f;

    // Inspect Animation: the hand shows off the held item on a key press; see ItemInspectFeature.
    public boolean itemInspectEnabled = false;
    /** How fast the inspect plays, 1.0 the animation's own length. */
    public float itemInspectSpeed = 1.0f;

    // Sword Blocking: 1.8's blocking pose while the use key is held with a sword; see SwordBlockAnimation.
    public boolean swordBlockEnabled = false;
    /** Whether an attack while blocking swings the sword in its blocking pose, as 1.7 did. */
    public boolean swordBlockHit = true;
    /** How long the sword takes into and out of the blocking pose, in milliseconds; 0 snaps as 1.8 did. */
    public float swordBlockTransition = 100.0f;

    // Swing Animation Customizations
    public float swingDriftX = 0.0f;
    public float swingDriftY = 0.0f;
    public float swingDriftZ = 0.0f;
    public float swingArcX = 0.0f;
    public float swingArcY = 0.0f;
    public float swingArcZ = 0.0f;

    public static class ItemPreset {
        public float scale = 1.0f;
        public float xOffset = 0.0f;
        public float yOffset = 0.0f;
        public float zOffset = 0.0f;
        public float rotationX = 0.0f;
        public float rotationY = 0.0f;
        public float rotationZ = 0.0f;
        public float swingSpeed = 1.0f;
        public boolean swayDisabled = false;
        public boolean swingTranslationDisabled = false;
        public boolean noEquipEnabled = false;
        public boolean swingAlwaysFinishEnabled = false;
        public float swingDriftX = 0.0f;
        public float swingDriftY = 0.0f;
        public float swingDriftZ = 0.0f;
        public float swingArcX = 0.0f;
        public float swingArcY = 0.0f;
        public float swingArcZ = 0.0f;
        // Newer than the constructor below; presets saved before these existed load with the defaults.
        public boolean swingTrailEnabled = false;
        public int swingTrailColor = 0xFFFFFFFF;
        public float swingTrailDuration = 250.0f;
        public float swingTrailWidth = 1.0f;
        public boolean equipAnimationEnabled = false;
        public int equipAnimationStyle = 1;
        public float equipAnimationIntensity = 100.0f;
        public float equipAnimationSpeed = 50.0f;
        /**
         * First-Person Hand in F5. Null in presets saved before it was part of them, so loading
         * one of those leaves the switch as it is instead of turning it off.
         */
        public Boolean renderHandInThirdPerson = null;
        /** What the player called it; empty for none, and it shows as "Preset n" then. */
        public String name = "";

        public ItemPreset() {}

        public ItemPreset(float scale, float xOffset, float yOffset, float zOffset, float rotationX, float rotationY, float rotationZ, float swingSpeed, boolean swayDisabled, boolean swingTranslationDisabled, boolean noEquipEnabled, boolean swingAlwaysFinishEnabled, float swingDriftX, float swingDriftY, float swingDriftZ, float swingArcX, float swingArcY, float swingArcZ) {
            this.scale = scale;
            this.xOffset = xOffset;
            this.yOffset = yOffset;
            this.zOffset = zOffset;
            this.rotationX = rotationX;
            this.rotationY = rotationY;
            this.rotationZ = rotationZ;
            this.swingSpeed = swingSpeed;
            this.swayDisabled = swayDisabled;
            this.swingTranslationDisabled = swingTranslationDisabled;
            this.noEquipEnabled = noEquipEnabled;
            this.swingAlwaysFinishEnabled = swingAlwaysFinishEnabled;
            this.swingDriftX = swingDriftX;
            this.swingDriftY = swingDriftY;
            this.swingDriftZ = swingDriftZ;
            this.swingArcX = swingArcX;
            this.swingArcY = swingArcY;
            this.swingArcZ = swingArcZ;
        }
    }

    /**
     * The saved presets, in the order they were made. As many as the player wants; a config from
     * before presets could be added and deleted had exactly three, and reads in unchanged.
     */
    public List<ItemPreset> itemPresets = new ArrayList<>(List.of(new ItemPreset(), new ItemPreset(), new ItemPreset()));

    /** The preset last loaded or saved, which the menu marks; -1 for none. */
    public int activeItemPresetIndex = 0;

    /** The name a preset goes by: its own, or "Preset n" when it has none. */
    public String presetName(int index) {
        String name = index >= 0 && index < itemPresets.size() ? itemPresets.get(index).name : null;
        return name == null || name.isBlank() ? "Preset " + (index + 1) : name;
    }

    public void loadPreset(int index) {
        if (index >= 0 && index < itemPresets.size()) {
            ItemPreset preset = itemPresets.get(index);
            this.itemScale = preset.scale;
            this.itemXOffset = preset.xOffset;
            this.itemYOffset = preset.yOffset;
            this.itemZOffset = preset.zOffset;
            this.itemRotationX = preset.rotationX;
            this.itemRotationY = preset.rotationY;
            this.itemRotationZ = preset.rotationZ;
            this.itemSwingSpeed = clampSwingSpeed(preset.swingSpeed);
            this.itemSwayDisabled = preset.swayDisabled;
            this.itemSwingTranslationDisabled = preset.swingTranslationDisabled;
            this.itemNoEquipEnabled = preset.noEquipEnabled;
            this.itemSwingAlwaysFinishEnabled = preset.swingAlwaysFinishEnabled;
            this.swingDriftX = preset.swingDriftX;
            this.swingDriftY = preset.swingDriftY;
            this.swingDriftZ = preset.swingDriftZ;
            this.swingArcX = preset.swingArcX;
            this.swingArcY = preset.swingArcY;
            this.swingArcZ = preset.swingArcZ;
            this.itemSwingTrailEnabled = preset.swingTrailEnabled;
            this.itemSwingTrailColor = preset.swingTrailColor;
            this.itemSwingTrailDuration = preset.swingTrailDuration;
            this.itemSwingTrailWidth = preset.swingTrailWidth;
            this.itemEquipAnimationEnabled = preset.equipAnimationEnabled;
            this.itemEquipAnimationStyle = preset.equipAnimationStyle;
            this.itemEquipAnimationIntensity = preset.equipAnimationIntensity;
            this.itemEquipAnimationSpeed = preset.equipAnimationSpeed;
            if (preset.renderHandInThirdPerson != null) this.renderHandInThirdPerson = preset.renderHandInThirdPerson;
            this.activeItemPresetIndex = index;
            save();
        }
    }

    /**
     * Restores the item viewmodel and swing values to their defaults.
     *
     * The saved presets and the active preset index are deliberately left alone, so this is a way
     * back to stock without losing tuned setups - a preset can be re-applied afterwards. The
     * feature's own master toggle ({@link #itemSizeFeatureEnabled}) is also left as-is, since
     * resetting values should not switch a feature back on behind the user's back.
     */
    public void resetItemViewmodel() {
        this.itemScale = 1.0f;
        this.itemXOffset = 0.0f;
        this.itemYOffset = 0.0f;
        this.itemZOffset = 0.0f;
        this.itemRotationX = 0.0f;
        this.itemRotationY = 0.0f;
        this.itemRotationZ = 0.0f;
        this.itemSwingSpeed = 1.0f;
        this.itemSwayDisabled = false;
        this.itemLightingDisabled = false;
        this.itemSwingTranslationDisabled = false;
        this.itemNoEquipEnabled = false;
        this.itemSwingAlwaysFinishEnabled = false;
        this.itemIgnoreEmptyHandEnabled = false;
        AlpakaConfig defaults = new AlpakaConfig();
        this.itemGlowEnabled = false;
        this.itemGlowMode = defaults.itemGlowMode;
        this.itemGlowRarityColor = defaults.itemGlowRarityColor;
        this.itemGlowOutlineColor = defaults.itemGlowOutlineColor;
        this.itemGlowOutlineChroma = defaults.itemGlowOutlineChroma;
        this.itemGlowOutlineThickness = defaults.itemGlowOutlineThickness;
        this.itemGlowSize = defaults.itemGlowSize;
        this.itemGlowShimmerEnabled = defaults.itemGlowShimmerEnabled;
        this.itemGlowRunesEnabled = defaults.itemGlowRunesEnabled;
        this.itemSwingTrailEnabled = false;
        this.itemSwingTrailColor = 0xFFFFFFFF;
        this.itemSwingTrailDuration = 250.0f;
        this.itemSwingTrailWidth = 1.0f;
        this.itemEquipAnimationEnabled = false;
        this.itemEquipAnimationStyle = 1;
        this.itemEquipAnimationIntensity = 100.0f;
        this.itemEquipAnimationSpeed = 50.0f;
        this.itemInspectSpeed = 1.0f;

        this.swingDriftX = 0.0f;
        this.swingDriftY = 0.0f;
        this.swingDriftZ = 0.0f;
        this.swingArcX = 0.0f;
        this.swingArcY = 0.0f;
        this.swingArcZ = 0.0f;

        save();
    }

    public void savePreset(int index) {
        if (index >= 0 && index < itemPresets.size()) {
            ItemPreset preset = currentAsPreset();
            preset.name = itemPresets.get(index).name;
            itemPresets.set(index, preset);
            this.activeItemPresetIndex = index;
            save();
        }
    }

    /** Adds a preset holding the current settings at the end of the list, and makes it the active one. */
    public void addPreset() {
        itemPresets.add(currentAsPreset());
        this.activeItemPresetIndex = itemPresets.size() - 1;
        save();
    }

    /** Deletes a preset; the ones after it move up. The current settings stay as they are. */
    public void deletePreset(int index) {
        if (index < 0 || index >= itemPresets.size()) return;
        itemPresets.remove(index);
        if (activeItemPresetIndex == index) activeItemPresetIndex = -1;
        else if (activeItemPresetIndex > index) activeItemPresetIndex--;
        save();
    }

    private ItemPreset currentAsPreset() {
        ItemPreset preset = new ItemPreset(
                this.itemScale,
                this.itemXOffset,
                this.itemYOffset,
                this.itemZOffset,
                this.itemRotationX,
                this.itemRotationY,
                this.itemRotationZ,
                this.itemSwingSpeed,
                this.itemSwayDisabled,
                this.itemSwingTranslationDisabled,
                this.itemNoEquipEnabled,
                this.itemSwingAlwaysFinishEnabled,
                this.swingDriftX,
                this.swingDriftY,
                this.swingDriftZ,
                this.swingArcX,
                this.swingArcY,
                this.swingArcZ
        );
        preset.swingTrailEnabled = this.itemSwingTrailEnabled;
        preset.swingTrailColor = this.itemSwingTrailColor;
        preset.swingTrailDuration = this.itemSwingTrailDuration;
        preset.swingTrailWidth = this.itemSwingTrailWidth;
        preset.equipAnimationEnabled = this.itemEquipAnimationEnabled;
        preset.equipAnimationStyle = this.itemEquipAnimationStyle;
        preset.equipAnimationIntensity = this.itemEquipAnimationIntensity;
        preset.equipAnimationSpeed = this.itemEquipAnimationSpeed;
        preset.renderHandInThirdPerson = this.renderHandInThirdPerson;
        return preset;
    }

    public Map<SlayerType, SlayerData> slayerBossMap = new HashMap<>();

    public static class SlayerData {
        public int kills = 0;
        public Map<String, Integer> drops = new HashMap<>();

        /**
         * The old single best time per slayer, no longer read.
         *
         * It was kept across every tier, so one quick tier 2 boss stood as the best for tier 5 as
         * well, and it was written by fights the timer had not followed from start to end. Neither
         * can be told apart afterwards, so these figures are dropped rather than carried over; the
         * field stays only so that files which still hold one load without complaint.
         */
        @Deprecated
        public long bestBossMs = -1L;

        /**
         * Fastest boss kill ever recorded for this slayer, in milliseconds, keyed by quest tier 1-5.
         *
         * Per tier because that is what a boss time means: a tier 5 and a tier 3 boss are different
         * fights. All-time rather than per session, since a personal best that resets when the game
         * restarts is not one.
         */
        public Map<Integer, Long> bestBossMsByTier = new HashMap<>();

        /**
         * When each tier's best in {@link #bestBossMsByTier} was set, wall clock, by tier; missing
         * for bests older than this field. Read by the merge with the file, together with
         * {@link #bestsClearedAtMs}.
         */
        public Map<Integer, Long> bestBossAtMsByTier = new HashMap<>();

        /**
         * When this slayer's bests were last cleared ({@code /alpakaslayer reset pb}), wall clock,
         * or 0 when never. The merge with the file drops every best set before it, wherever it is
         * kept: the file, or another instance's memory, would otherwise hand the cleared best back
         * within a second.
         */
        public long bestsClearedAtMs = 0L;

        /**
         * Last known lifetime slayer XP for this slayer, or -1 when it has never been observed.
         *
         * Hypixel does not tell the client this figure during play - the only place it appears is
         * the Slayer menu's own item text - so it is remembered here once seen and the session's
         * own gains are added on top for display.
         */
        public long totalXp = -1L;

        /**
         * When the mod last added a boss kill's XP to {@link #totalXp}, as a wall-clock millisecond
         * timestamp, or 0 when it never has.
         *
         * Persisted because it decides whether a lower figure read from the Slayer menu is a stale
         * leaderboard entry or a real correction, and that question comes up right after relaunching
         * too. See SlayerXpTracker.
         */
        public long lastXpCreditedAtMs = 0L;
        /**
         * XP credited since the run of credits that ended at lastXpCreditedAtMs began, so a lower
         * menu reading can be told apart: lag of about this much is the leaderboard cache, a much
         * larger gap is a total that drifted high and is corrected. See SlayerXpTracker.
         */
        public long recentlyCreditedXp = 0L;

        /**
         * When {@link #totalXp} was last read from the Slayer menu, wall clock, or 0 when never.
         * The merge with the file keeps the newer reading rather than the larger number, so a total
         * corrected down is not taken back by the old one still on the other side.
         */
        public long totalXpObservedAtMs = 0L;

        /** Records a new best time for a tier, and when it was set. */
        public void recordBest(int tier, long ms) {
            if (bestBossMsByTier == null) bestBossMsByTier = new HashMap<>();
            if (bestBossAtMsByTier == null) bestBossAtMsByTier = new HashMap<>();
            bestBossMsByTier.put(tier, ms);
            bestBossAtMsByTier.put(tier, System.currentTimeMillis());
        }

        /** Forgets every best time of this slayer, for good; returns whether there was one. */
        public boolean clearBests() {
            boolean had = bestBossMsByTier != null
                    && bestBossMsByTier.values().stream().anyMatch(best -> best != null && best > 0L);
            if (bestBossMsByTier != null) bestBossMsByTier.clear();
            if (bestBossAtMsByTier != null) bestBossAtMsByTier.clear();
            bestsClearedAtMs = System.currentTimeMillis();
            return had;
        }
    }

    public AlpakaConfig() {
        for (SlayerType type : SlayerType.values()) {
            slayerBossMap.put(type, new SlayerData());
        }
    }

    /**
     * What to tell the player once they are in game, when the file could not be read at start-up.
     * Taken by {@link #takeLoadNotice()}.
     */
    private static String loadNotice = null;
    /** alpaka.json was there but couldn't be read at start; nothing is written over it this session. */
    private static boolean readFailed = false;

    /** Whether this start found an existing settings file, as opposed to a fresh install. */
    private static boolean existedAtStart = false;

    public static boolean existedAtStart() {
        return existedAtStart;
    }

    /**
     * The file was there but neither it nor its backup could be read, so this start runs on the
     * defaults: what the file said, the last version seen included, is not known.
     */
    private static boolean defaultsStandIn = false;

    public static boolean defaultsStandIn() {
        return defaultsStandIn;
    }

    /**
     * Every setting back to its default, after the player confirmed it in the config.
     *
     * What is not a setting stays: slayer kills and drops, the best terminal times, how long the
     * Polar Bear effect still runs, what the player made or typed in themselves and could not get
     * back (viewmodel presets, saved colors, chat filters, aliases, key shortcuts, the SkyKings
     * key), where the stats record is synced to (a fact about this machine - losing it would look
     * like losing the stats), and the bookkeeping of which version last ran and which one-off
     * migrations are done. Command Wheel commands and Inventory Buttons have defaults to go back
     * to, so they are reset; the dialog says so.
     */
    public static void resetToDefaults() {
        AlpakaConfig old = instance;
        AlpakaConfig fresh = new AlpakaConfig();
        fresh.slayerBossMap = old.slayerBossMap;
        fresh.itemPresets = old.itemPresets;
        fresh.terminalPracticeBestMs = old.terminalPracticeBestMs;
        fresh.smolderingPolarizationMs = old.smolderingPolarizationMs;
        fresh.customColorPresets = old.customColorPresets;
        fresh.customGradientPresets = old.customGradientPresets;
        fresh.customChromaPresets = old.customChromaPresets;
        fresh.messageFilterCustom = old.messageFilterCustom;
        fresh.commandAliases = old.commandAliases;
        fresh.commandKeyShortcuts = old.commandKeyShortcuts;
        fresh.skykingsApiKey = old.skykingsApiKey;
        fresh.statsDirectory = old.statsDirectory;
        fresh.statsDirectoryHadFile = old.statsDirectoryHadFile;
        fresh.lastSeenVersion = old.lastSeenVersion;
        fresh.onboardingVersion = old.onboardingVersion;
        fresh.configVersion = old.configVersion;
        fresh.menuFontNunitoApplied = true;
        // The keys go back to their defaults too; options.txt is not read again for the old ones.
        fresh.keyBindsImported = true;
        instance = fresh;
        applyMenuTheme();
        save();
    }

    public static void load() {
        load(store());
    }

    /** Loads the settings from {@code from}, which later saves go to as well. Used directly by tests. */
    static void load(ConfigStore from) {
        store = from;
        readFailed = false;
        defaultsStandIn = false;
        existedAtStart = from.file().exists();
        if (!existedAtStart) {
            instance = new AlpakaConfig();
        } else {
            String json;
            try {
                json = AtomicJsonFile.read(from.file());
            } catch (IOException e) {
                json = null;
                readFailed = true;
                AlpakaAddons.LOGGER.error("Could not read {}; settings are not saved this session", from.file().getAbsolutePath(), e);
            } catch (AtomicJsonFile.Undecodable e) {
                // Bytes that are no UTF-8: damaged, so moved aside and the backup tried, below.
                json = null;
                AlpakaAddons.LOGGER.error("{} is not UTF-8", from.file().getAbsolutePath(), e);
            }
            AlpakaConfig loaded = readFailed ? null : parse(json, from.file());
            if (readFailed) {
                // There but unreadable (locked by a sync tool or a virus scanner, say): it may be
                // perfectly fine, so it is neither moved aside nor written over. The backup, or the
                // defaults, only stand in for this session.
                AlpakaConfig fromBackup = read(from.backup());
                instance = fromBackup != null ? fromBackup : new AlpakaConfig();
                defaultsStandIn = fromBackup == null;
                loadNotice = "§eYour Alpaka Addons settings file couldn't be read, so "
                        + (fromBackup != null ? "the last good copy is used" : "the defaults are used")
                        + " for now. Changes this session aren't saved; restart the game to try again.";
            } else if (loaded != null) {
                instance = loaded;
                // A copy of the last file that loaded, taken once per start rather than on every
                // save: every write is atomic now, so this only has to cover damage from outside.
                AtomicJsonFile.backup(from.file(), from.backup());
            } else {
                recoverUnreadable();
            }
        }

        int sanitized = ConfigSanitizer.sanitize(instance, new AlpakaConfig());
        if (sanitized > 0) {
            AlpakaAddons.LOGGER.warn("Put {} unusable value(s) in alpaka.json back to their defaults", sanitized);
        }
        boolean migrated = instance.migrate();

        // The default font moved from Inter to Poppins with the redesign. Once only, so picking Inter
        // again afterwards sticks. Only 1.2.19 to 1.3.0 had Inter as the default: from 1.3.1 on it
        // was already Poppins, so Inter in a newer file was picked on purpose and stays.
        if (!instance.menuFontNunitoApplied) {
            if (instance.menuFont == 1 && !instance.savedBy131OrLater) instance.menuFont = 2;
            instance.menuFontNunitoApplied = true;
        }

        // Settings that were replaced keep the other pattern: a legacy field, read once and then
        // cleared, so it needs no number.
        instance.migrateBossHighlight();
        boolean chromaMoved = instance.migrateChroma();
        instance.migrateInventoryHudVisibility();
        instance.migrateWorldAgeHud();
        boolean blazeMuteMoved = instance.migrateBlazeMute();
        // Inventory buttons laid out for 18 px move to where they belong at 22 px; each button
        // carries the size it was laid out for, so this needs no number either.
        boolean buttonsMoved = net.alpaka.addons.features.inventorybuttons.InventoryButtonLayout.migrate(instance.inventoryButtons);

        for (SlayerType type : SlayerType.values()) {
            if (!instance.slayerBossMap.containsKey(type)) {
                instance.slayerBossMap.put(type, new SlayerData());
            }
        }

        // Deleting presets is allowed now, so fewer than three is a choice; a hand-edited null entry
        // has already been dropped by the sanitizer.
        if (instance.activeItemPresetIndex >= instance.itemPresets.size()) {
            instance.activeItemPresetIndex = -1;
        }

        if (!existedAtStart || sanitized > 0 || migrated || buttonsMoved || chromaMoved || blazeMuteMoved) save();
        applyMenuTheme();
    }

    /** Puts the saved Menu Theme on every menu. */
    public static void applyMenuTheme() {
        AlpakaStyle.applyTheme(AlpakaStyle.Theme.of(instance.menuTheme));
    }

    /**
     * One-time changes to the settings, in order: the step at index i brings a file from layout i to
     * i + 1. Each runs once per file, the first time a version that has it loads that file, so a
     * value the player picks afterwards is never changed back. They used to run on every start: an
     * accent color set to exactly the old gold turned back into teal each time.
     */
    private static final java.util.List<java.util.function.Consumer<AlpakaConfig>> MIGRATIONS = java.util.List.of(
            AlpakaConfig::migrateTo1,
            AlpakaConfig::migrateTo2,
            AlpakaConfig::migrateTo3,
            AlpakaConfig::migrateTo4,
            AlpakaConfig::migrateTo5
    );

    /** The settings layout this version writes. A file with a lower number gets the steps it has not had. */
    static final int CONFIG_VERSION = MIGRATIONS.size();

    /** Layout 0 to 1: the changes that ran on every start before there was a layout number. */
    private void migrateTo1() {
        // The menu's default accent moved from warm gold to teal. A config still on the exact old
        // default never chose gold, so it follows the new default; any other color is a choice.
        if (menuAccentColor == 0xFFE5B849) {
            menuAccentColor = 0xFF29B6B2;
        }
    }

    /** Layout 1 to 2: the chat history slider ends at 5000 instead of 20000. */
    private void migrateTo2() {
        // A longer history kept tens of megabytes of chat alive and made every re-layout slow.
        if (chatHistoryLimit > 5000) {
            chatHistoryLimit = 5000;
        }
    }

    /**
     * Layout 2 to 3: Hide Slayer Chat Spam and Clean Blaze's two chat switches became the Message
     * Filter's Slayer Messages. A group that was not hidden before stays visible; one that was keeps
     * its switch on; a field missing next to the others was on by default. A fresh install, or a file from before these fields, has none of them and keeps
     * the defaults: Clean Blaze being off by default must not switch the Blaze lines off for it.
     */
    private void migrateTo3() {
        if (hideSlayerChatMessages == null && hideSlayerChatQuest == null && hideSlayerChatRadio == null
                && hideSlayerChatLevelUp == null && hideSlayerChatHealing == null && hideSlayerChatSunshade == null
                && cleanBlazeWrongDaggerChat == null && cleanBlazeDamageChat == null) return;
        boolean slayerOn = !Boolean.FALSE.equals(hideSlayerChatMessages);
        messageFilterSlayerQuest = slayerOn && !Boolean.FALSE.equals(hideSlayerChatQuest);
        messageFilterSlayerRadio = slayerOn && !Boolean.FALSE.equals(hideSlayerChatRadio);
        messageFilterSlayerLevelUp = slayerOn && !Boolean.FALSE.equals(hideSlayerChatLevelUp);
        messageFilterSlayerHealing = slayerOn && !Boolean.FALSE.equals(hideSlayerChatHealing);
        messageFilterSlayerSunshade = slayerOn && !Boolean.FALSE.equals(hideSlayerChatSunshade);
        // Clean Blaze's chat lines only went while Clean Blaze itself was on.
        messageFilterBlazeWrongDagger = cleanBlazeEnabled && !Boolean.FALSE.equals(cleanBlazeWrongDaggerChat);
        messageFilterBlazeDamage = cleanBlazeEnabled && !Boolean.FALSE.equals(cleanBlazeDamageChat);
        hideSlayerChatMessages = null;
        hideSlayerChatQuest = null;
        hideSlayerChatRadio = null;
        hideSlayerChatLevelUp = null;
        hideSlayerChatHealing = null;
        hideSlayerChatSunshade = null;
        cleanBlazeWrongDaggerChat = null;
        cleanBlazeDamageChat = null;
    }

    /**
     * Layout 3 to 4: Hide Explosions became Hide Visual Clutter, with more effects than explosions.
     * Whoever had Hide Explosions on keeps exactly that; the other effects wait to be switched on.
     */
    private void migrateTo4() {
        if (!hideVisualClutter) return;
        clutterExplosions = true;
        clutterFallingBlocks = false;
        clutterHitParticles = false;
        clutterFireworks = false;
        clutterExperienceOrbs = false;
        clutterDragonDeath = false;
        clutterAttachedArrows = false;
        clutterLightning = false;
        clutterBurningEntities = false;
    }

    /** The keys that had a default before every key of the mod started unbound, with that default. */
    private static final Map<String, String> FORMER_DEFAULT_KEYS = Map.of(
            "key.alpaka.zoom", "key.keyboard.c"
    );

    /**
     * Layout 4 to 5: every key of the mod starts unbound. A key on its default is saved as no entry,
     * so an existing file would lose Zoom on C; it gets the old default written
     * down instead. A fresh install has nothing to keep, and a file whose keys were never taken over
     * from options.txt gets them from there.
     */
    private void migrateTo5() {
        if (!existedAtStart || !keyBindsImported) return;
        FORMER_DEFAULT_KEYS.forEach(keyBinds::putIfAbsent);
    }

    /**
     * Runs the steps of {@link #MIGRATIONS} this file has not had. Returns whether the layout number
     * moved. A file from a newer version keeps its higher number and gets no steps.
     */
    boolean migrate() {
        if (configVersion >= CONFIG_VERSION) return false;
        for (int step = Math.max(0, configVersion); step < MIGRATIONS.size(); step++) {
            MIGRATIONS.get(step).accept(this);
        }
        configVersion = CONFIG_VERSION;
        return true;
    }

    /** Hide Name Tag Background became a color; hiding is now zero opacity. */
    /**
     * The chroma switches and speeds that lived beside their colors moved into the color pickers.
     * Each old setting carries over to the same look: the speeds are converted, since the pickers
     * count full rainbows per two seconds. Returns whether anything moved, so the file is written
     * without the old fields.
     */
    private boolean migrateChroma() {
        boolean moved = blockChromaEnabled != null || blockChromaSpeed != null || chromaHatRainbow != null
                || chromaHatSpeed != null || nameTagColorMode != null;
        if (blockChromaEnabled != null || blockChromaSpeed != null) {
            boolean on = Boolean.TRUE.equals(blockChromaEnabled);
            float speed = blockChromaSpeed != null ? blockChromaSpeed : 1.0f;
            for (Chroma c : new Chroma[] {blockOutlineChroma, blockFillChroma}) {
                c.enabled = on;
                c.speed = clampSpeed(speed);
            }
            blockChromaEnabled = null;
            blockChromaSpeed = null;
        }
        if (chromaHatRainbow != null || chromaHatSpeed != null) {
            chromaHatChroma.enabled = Boolean.TRUE.equals(chromaHatRainbow);
            // The hat turned 0.25 rainbows a second at 1x.
            chromaHatChroma.speed = clampSpeed((chromaHatSpeed != null ? chromaHatSpeed : 1.0f) * 0.5f);
            chromaHatRainbow = null;
            chromaHatSpeed = null;
        }
        if (nameTagColorMode != null) {
            switch (nameTagColorMode) {
                case 0 -> nameTagColorEffect = 0;
                case 1 -> {
                    nameTagColorEffect = 1;
                    nameTagChroma.enabled = true;
                    // The rainbow moved 0.12 rainbows a second at 1x Animation Speed.
                    nameTagChroma.speed = clampSpeed(nameTagAnimationSpeed * 0.24f);
                }
                case 2 -> {
                    nameTagColorEffect = 1;
                    nameTagChroma.enabled = false;
                }
                default -> nameTagColorEffect = 2;
            }
            nameTagColorMode = null;
        }
        return moved;
    }

    private static float clampSpeed(float speed) {
        return Math.max(Chroma.MIN_SPEED, Math.min(Chroma.MAX_SPEED, speed));
    }

    /**
     * The file is there but unusable: empty, cut short, or not valid JSON.
     *
     * It is moved aside rather than overwritten, the backup is tried next, and only then does the
     * config fall back to defaults. Either way the player hears about it once in game, instead of
     * finding their settings silently reset. An empty file used to crash every launch, because Gson
     * reads it as null, and a malformed one was replaced with defaults without a word.
     */
    private static void recoverUnreadable() {
        // The backup first: one that is there but can't be read right now (locked by a sync tool,
        // say) may be the last good copy. Then nothing is moved or written, the defaults only stand
        // in for this session, and the next start tries again; saving the defaults would make them
        // the file that loads next time, and that start's backup copy would replace the good one.
        AlpakaConfig fromBackup;
        try {
            fromBackup = parse(AtomicJsonFile.read(store().backup()), store().backup());
        } catch (AtomicJsonFile.Undecodable e) {
            AlpakaAddons.LOGGER.error("Failed to read {}", store().backup().getAbsolutePath(), e);
            fromBackup = null;
        } catch (IOException e) {
            AlpakaAddons.LOGGER.error("alpaka.json is damaged and its backup can't be read; using defaults, nothing saved this session", e);
            readFailed = true;
            instance = new AlpakaConfig();
            defaultsStandIn = true;
            loadNotice = "§eYour Alpaka Addons settings file is damaged and its last good copy can't be read right now, so the defaults"
                    + " are used. Changes this session aren't saved; restart the game to try again.";
            return;
        }
        File aside = AtomicJsonFile.quarantine(store().file());
        // Not even moved aside: still there, the only copy that might be pieced together by hand,
        // so nothing is written over it this session.
        if (aside == null) readFailed = true;
        String where = aside != null ? " The damaged file was kept as " + aside.getName() + "."
                : " It couldn't be moved aside, so changes this session aren't saved.";
        if (fromBackup != null) {
            instance = fromBackup;
            loadNotice = "§eYour Alpaka Addons settings file was damaged, so the last good copy was restored." + where;
            AlpakaAddons.LOGGER.warn("alpaka.json was unreadable; restored the backup.{}", where);
        } else {
            instance = new AlpakaConfig();
            defaultsStandIn = true;
            loadNotice = "§eYour Alpaka Addons settings file was damaged and there was no backup, so the settings were reset." + where;
            AlpakaAddons.LOGGER.warn("alpaka.json was unreadable and no backup could be read; using defaults.{}", where);
        }
        save();
    }

    /** The inventory HUD's two visibility switches became one choice. */
    private void migrateInventoryHudVisibility() {
        if (inventoryHudAlwaysVisible == null && inventoryHudShowOnItemChange == null) return;
        inventoryHudVisibility = net.alpaka.addons.features.inventoryhud.InventoryHudVisibility.fromLegacy(
                inventoryHudAlwaysVisible, inventoryHudShowOnItemChange);
        inventoryHudAlwaysVisible = null;
        inventoryHudShowOnItemChange = null;
    }

    /**
     * Clean Blaze's two mute switches became one per kind of sound; whoever had them on keeps hearing
     * just as little. Returns whether anything moved, so the file is written without the old fields.
     */
    private boolean migrateBlazeMute() {
        if (muteVanillaSoundsInBlazeSlayer == null && blazeMuteAllWorldAudio == null) return false;
        // The second switch only did something while the first was on.
        if (Boolean.TRUE.equals(muteVanillaSoundsInBlazeSlayer)) {
            cleanBlazeMuteBlazes = true;
            cleanBlazeMuteFireballs = true;
            cleanBlazeMuteFireLava = true;
            if (Boolean.TRUE.equals(blazeMuteAllWorldAudio)) {
                cleanBlazeMuteVanquishers = true;
                cleanBlazeMuteExplosions = true;
                cleanBlazeMuteFerocity = true;
                cleanBlazeMuteOtherSounds = true;
            }
        }
        muteVanillaSoundsInBlazeSlayer = null;
        blazeMuteAllWorldAudio = null;
        return true;
    }

    /**
     * The World Age HUD became the Performance HUD's Show Day. Whoever had it on keeps seeing the
     * day where and how it was; if the Performance HUD was off, it comes on with only the day shown,
     * so nothing appears that was not there before.
     */
    private void migrateWorldAgeHud() {
        if (worldAgeHudEnabled == null && worldAgeHudX == null && worldAgeHudY == null && worldAgeHudScale == null
                && worldAgeHudBlur == null && worldAgeHudSmoothFont == null) return;
        if (Boolean.TRUE.equals(worldAgeHudEnabled)) {
            performanceHudShowDay = true;
            if (!performanceHudEnabled) {
                performanceHudEnabled = true;
                performanceHudShowFps = false;
                performanceHudShowPing = false;
                performanceHudShowTps = false;
                if (worldAgeHudX != null) performanceHudX = worldAgeHudX;
                if (worldAgeHudY != null) performanceHudY = worldAgeHudY;
                if (worldAgeHudScale != null) performanceHudScale = worldAgeHudScale;
                if (worldAgeHudBlur != null) performanceHudBlur = worldAgeHudBlur;
                if (worldAgeHudSmoothFont != null) performanceHudSmoothFont = worldAgeHudSmoothFont;
            }
        }
        worldAgeHudEnabled = null;
        worldAgeHudX = null;
        worldAgeHudY = null;
        worldAgeHudScale = null;
        worldAgeHudBlur = null;
        worldAgeHudSmoothFont = null;
    }

    /**
     * Boss Highlight is gone: Hypixel makes your own slayer boss glow since SkyBlock 0.28. The Sven
     * Alpha Chief Solver was one of its settings and only ran while it was on, so with Boss Highlight
     * off it goes off too; nothing appears that was not there before.
     */
    private void migrateBossHighlight() {
        if (slayerBossHighlightEnabled == null) return;
        if (!slayerBossHighlightEnabled) svenAlphaChiefSolver = false;
        slayerBossHighlightEnabled = null;
    }

    /** The config in {@code file}, or null when it is missing, empty, unreadable or cannot be parsed. */
    private static AlpakaConfig read(File file) {
        try {
            return parse(AtomicJsonFile.read(file), file);
        } catch (IOException | AtomicJsonFile.Undecodable e) {
            AlpakaAddons.LOGGER.error("Failed to read {}", file.getAbsolutePath(), e);
            return null;
        }
    }

    /** The config in {@code json} read from {@code file}, or null when it is missing, empty or cannot be parsed. */
    private static AlpakaConfig parse(String json, File file) {
        try {
            if (json == null || json.isBlank()) return null;
            AlpakaConfig config = GSON.fromJson(json, AlpakaConfig.class);
            if (config != null) config.savedBy131OrLater = hasKey(json, "chatHistoryLimit");
            return config;
        } catch (RuntimeException e) {
            AlpakaAddons.LOGGER.error("Failed to parse {}", file.getAbsolutePath(), e);
            return null;
        }
    }

    /**
     * Whether the top level of {@code json} has {@code key}. Gson fills a missing field with its
     * default, so only the raw file shows whether it was there. When that cannot be told, true, so
     * nothing the player chose is changed on a guess.
     */
    private static boolean hasKey(String json, String key) {
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(json);
            return !root.isJsonObject() || root.getAsJsonObject().has(key);
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** The one-time message about a damaged settings file, or null. Cleared once taken. */
    public static String takeLoadNotice() {
        String notice = loadNotice;
        loadNotice = null;
        return notice;
    }

    /** Whether a Better Chat part is on: its own switch and Better Chat's both. */
    public boolean betterChatOn(boolean part) {
        return betterChatEnabled && part;
    }

    /**
     * Switches every feature off: each feature's own switch (every custom sound is a feature of its
     * own here), and the lone switches that belong to no feature (Hide Mob Fire, the scoreboard's
     * blur and footer, ...). Nothing else is touched. A feature's settings, and every font, color,
     * slider, choice and HUD style switch, stay as they are, so a feature switched back on comes back
     * the way it was. This used to switch the settings off and reset values too, and the backup made
     * that stick after the next start: Block Overlay came back with no outline at all.
     *
     * DisableAllFeaturesTest lists the switches this has to cover and the settings it must leave.
     */
    public void disableAllFeatures() {
        this.renderHandInThirdPerson = false;
        this.slayerDropTrackerEnabled = false;
        this.slayerRngDropGuildChatEnabled = false;
        this.customNameTagEnabled = false;
        this.chromaHatEnabled = false;
        this.auraEnabled = false;
        this.rareDropAnimationEnabled = false;
        this.playerScaleEnabled = false;
        this.fullbrightEnabled = false;
        this.inventorySnowEnabled = false;
        this.containerBgFadeInEnabled = false;
        this.inventoryBackgroundEnabled = false;
        this.hideInventoryEffects = false;
        this.cleanBlazeEnabled = false;
        this.blazeFirePitsEnabled = false;
        this.svenAlphaChiefSolver = false;
        this.stopBlazeSpinning = false;
        this.hideHurtOverlayEnabled = false;
        this.hideMobDeathsEnabled = false;
        this.hideVisualClutter = false;
        this.hidePlayersEnabled = false;
        this.wideHealthBarEnabled = false;
        this.hitMarkersEnabled = false;
        this.hitDirectionEnabled = false;
        this.disableFrontPerspective = false;
        this.customSoundsEnabled = false;
        this.islandSoundtrackEnabled = false;
        this.customSoundButtonClick = false;
        this.customSoundHotbarScroll = false;
        this.commandWheelHoverSound = false;
        this.customSoundRareDrop = false;
        this.customSoundNotification = false;
        this.customSoundPlayerHurt = false;
        this.customSoundInventoryOpenClose = false;
        this.customSoundLowHpHeartbeat = false;
        this.customSoundBlazeDeath = false;
        this.customSoundInventoryClick = false;
        this.customSoundZombieRemedy = false;
        this.customSoundSuccessfulHit = false;
        this.playerModelEnabled = false;
        this.performanceHudEnabled = false;
        this.slayerHudEnabled = false;
        this.profitTrackerEnabled = false;
        this.allowApiCalls = false;
        this.slayerTimerEnabled = false;
        this.ragnarockEnabled = false;
        this.priceGuardEnabled = false;
        this.pickaxeCooldownEnabled = false;
        this.dopamineMiningEnabled = false;
        this.breakReminderEnabled = false;
        this.customSignInputEnabled = false;
        this.marketPriceHistoryEnabled = false;
        this.itemValueEnabled = false;
        this.chestValueEnabled = false;
        this.priceTooltipEnabled = false;
        this.profileDashboardEnabled = false;
        this.onlyCritDamageEnabled = false;
        this.dpsMeterEnabled = false;
        this.ignoreFillerPanesEnabled = false;
        this.itemProtectionEnabled = false;
        this.customDamageTagsEnabled = false;
        this.blockOverlayEnabled = false;
        this.etherwarpOverlayEnabled = false;
        this.etherwarpSoundEnabled = false;
        this.betterChatEnabled = false;
        this.scoreboardBlurEnabled = false;
        this.scoreboardAlpakaFooter = false;
        this.chatSearchEnabled = false;
        this.chatCopyEnabled = false;
        this.chatHeadsEnabled = false;
        this.alwaysSprintEnabled = false;
        this.keepCursorPositionEnabled = false;
        this.quickJoinEnabled = false;
        this.alwaysSkyblockEnabled = false;
        this.expandChatHistory = false;
        this.chatPeekEnabled = false;
        this.chatInMenusEnabled = false;
        this.compactChatEnabled = false;
        this.messageFilterEnabled = false;
        this.chatTabsEnabled = false;
        this.inventoryHudEnabled = false;
        this.rpgHudEnabled = false;
        this.dungeonMapEnabled = false;
        this.starredMobsHighlightEnabled = false;
        this.teammateClassGlowEnabled = false;
        this.dungeonRunTimelineEnabled = false;
        this.leapMenuEnabled = false;
        this.dungeonDoorHighlight = false;
        this.dungeonSecretsEnabled = false;
        this.bridgeBotFormatterEnabled = false;
        this.guildPrefixEnabled = false;
        this.itemSizeFeatureEnabled = false;
        this.itemGlowEnabled = false;
        // Features added after the list above was written; the dialog promises every feature.
        this.updateNotificationsEnabled = false;
        this.scrollableTooltipsEnabled = false;
        this.persistentItemNameEnabled = false;
        this.storagePreviewEnabled = false;
        this.skyblockInventoryEnabled = false;
        this.mentionNotificationEnabled = false;
        this.itemSwingTrailEnabled = false;
        this.itemEquipAnimationEnabled = false;
        this.itemInspectEnabled = false;
        this.swordBlockEnabled = false;
        this.bossSpawnAlertEnabled = false;
        this.minibossAlertEnabled = false;
        this.playerRequestsEnabled = false;
        this.npcPromptsEnabled = false;
        this.partyCommandsEnabled = false;
        this.vanguardHelperEnabled = false;
        this.oldMasterStarsEnabled = false;
        this.cacheResourcePackEnabled = false;
        this.zoomEnabled = false;
        this.commandShortcutsEnabled = false;
        this.waypointsEnabled = false;
        this.islandMinimapEnabled = false;
        this.dropGalleryEnabled = false;
        this.playerNotesEnabled = false;
        this.inventoryButtonsEnabled = false;
        this.dungeonSolversEnabled = false;
        this.terminalSolversEnabled = false;
        this.terminalCustomGui = false;
        this.deviceSolversEnabled = false;
        this.sessionRecapEnabled = false;
        save();
    }

    /**
     * The onboarding's "Recommended" start: every feature off, then a set that suits most players
     * switched on - the quiet helpers that are on in a new config, plus the slayer and dungeon
     * basics. Network Features stay as the player had them, and so does every feature's settings.
     *
     * RecommendedFeaturesTest checks that each switch here is one {@link #disableAllFeatures} covers.
     */
    public void applyRecommendedFeatures() {
        boolean network = this.allowApiCalls;
        disableAllFeatures();
        this.allowApiCalls = network;
        // On in a new config.
        this.updateNotificationsEnabled = true;
        this.containerBgFadeInEnabled = true;
        this.stopBlazeSpinning = true;
        this.ignoreFillerPanesEnabled = true;
        this.itemProtectionEnabled = true;
        this.profileDashboardEnabled = true;
        this.chatSearchEnabled = true;
        this.chatCopyEnabled = true;
        this.expandChatHistory = true;
        this.chatPeekEnabled = true;
        this.chatInMenusEnabled = true;
        this.keepCursorPositionEnabled = true;
        this.scrollableTooltipsEnabled = true;
        this.storagePreviewEnabled = true;
        this.skyblockInventoryEnabled = true;
        // The sounds' own switches, so turning Custom Sounds on later brings them all.
        this.customSoundButtonClick = true;
        this.customSoundHotbarScroll = true;
        this.commandWheelHoverSound = true;
        this.customSoundRareDrop = true;
        this.customSoundNotification = true;
        this.customSoundPlayerHurt = true;
        this.customSoundInventoryOpenClose = true;
        this.customSoundLowHpHeartbeat = true;
        this.customSoundBlazeDeath = true;
        this.customSoundInventoryClick = true;
        this.customSoundZombieRemedy = true;
        this.customSoundSuccessfulHit = true;
        // Worth having from the start.
        this.chatHeadsEnabled = true;
        this.persistentItemNameEnabled = true;
        this.mentionNotificationEnabled = true;
        this.rareDropAnimationEnabled = true;
        this.slayerTimerEnabled = true;
        this.svenAlphaChiefSolver = true;
        this.minibossAlertEnabled = true;
        this.dungeonMapEnabled = true;
        this.leapMenuEnabled = true;
        this.dungeonSolversEnabled = true;
        this.terminalSolversEnabled = true;
        save();
    }

    /**
     * While set, {@link #save()} only records that a write is due instead of performing it.
     *
     * Every option setter saves, which is right for a click but wrong for a drag: a slider fires its
     * setter on every mouse-move event, and each one serialised the whole config and wrote it to
     * disk from the render thread. Holding the writes back for the length of the drag turns a few
     * dozen file writes into one.
     */
    private static boolean deferSaves = false;
    private static boolean saveDueAfterDefer = false;

    /** Starts holding writes back. Must be paired with {@link #endDeferredSaves()}. */
    public static void beginDeferredSaves() {
        deferSaves = true;
    }

    /** Stops holding writes back, and performs the pending one if any setting changed meanwhile. */
    public static void endDeferredSaves() {
        deferSaves = false;
        if (saveDueAfterDefer) {
            saveDueAfterDefer = false;
            save();
        }
    }

    /** Synchronized: a save from another thread must not interleave with the render thread's. */
    public static synchronized void save() {
        // The file couldn't be read at start: writing now would replace settings that may be intact.
        if (readFailed) return;
        if (deferSaves) {
            saveDueAfterDefer = true;
            return;
        }
        try {
            AtomicJsonFile.write(store().file(), GSON.toJson(instance));
        } catch (Exception e) {
            AlpakaAddons.LOGGER.error("Failed to save config", e);
        }
    }
}
