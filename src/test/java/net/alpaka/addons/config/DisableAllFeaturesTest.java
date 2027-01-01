package net.alpaka.addons.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What Disable All Features switches off, read from the source of AlpakaConfig.disableAllFeatures.
 *
 * It has to switch off every feature and nothing else. A feature's settings, and every font, color
 * and slider, stay as they are, so that a feature switched back on is the way it was. The method
 * used to switch the settings off and reset values as well, and the backup made that stick after
 * the next start: Block Overlay came back without its outline.
 * AlpakaConfig itself cannot be initialized outside the game, hence the source.
 */
class DisableAllFeaturesTest {
    private static final Path SOURCE = Path.of("src/main/java/net/alpaka/addons/config/AlpakaConfig.java");
    private static final Pattern ASSIGNMENT = Pattern.compile("this\\.(\\w+)\\s*=\\s*([^;]+);");

    /**
     * Every feature's own switch, and the lone switches that belong to no feature. A new feature puts
     * its switch both here and in the method. Every custom sound is a feature of its own here, as
     * ConfigTree.masters() has it.
     */
    private static final Set<String> SWITCHES = Set.of(
            // General
            "allowApiCalls", "updateNotificationsEnabled",
            // Visuals
            "fullbrightEnabled", "cleanBlazeEnabled", "blazeFirePitsEnabled", "stopBlazeSpinning",
            "hideHurtOverlayEnabled", "hideMobDeathsEnabled", "hideVisualClutter",
            "renderHandInThirdPerson",
            "disableFrontPerspective", "zoomEnabled", "containerBgFadeInEnabled", "inventorySnowEnabled",
            "scrollableTooltipsEnabled", "persistentItemNameEnabled", "oldMasterStarsEnabled", "skyblockInventoryEnabled",
            "hitDirectionEnabled",
            "wideHealthBarEnabled", "betterChatEnabled", "chatSearchEnabled", "chatCopyEnabled", "expandChatHistory",
            "hitMarkersEnabled",
            "compactChatEnabled", "mentionNotificationEnabled", "chatPeekEnabled", "chatInMenusEnabled", "chatTabsEnabled",
            "playerModelEnabled", "performanceHudEnabled", "rpgHudEnabled",
            "inventoryHudEnabled", "scoreboardBlurEnabled", "scoreboardAlpakaFooter",
            "itemSizeFeatureEnabled", "itemGlowEnabled", "itemSwingTrailEnabled", "itemEquipAnimationEnabled", "blockOverlayEnabled",
            "etherwarpOverlayEnabled", "etherwarpSoundEnabled",
            // SkyBlock
            "slayerDropTrackerEnabled", "slayerRngDropGuildChatEnabled",
            "bossSpawnAlertEnabled", "minibossAlertEnabled", "slayerTimerEnabled",
            "slayerHudEnabled", "playerRequestsEnabled", "npcPromptsEnabled", "vanguardHelperEnabled",
            "cacheResourcePackEnabled", "priceGuardEnabled", "guildPrefixEnabled", "bridgeBotFormatterEnabled", "ragnarockEnabled", "pickaxeCooldownEnabled", "dopamineMiningEnabled",
            "onlyCritDamageEnabled", "ignoreFillerPanesEnabled", "dungeonMapEnabled", "leapMenuEnabled",
            "dpsMeterEnabled",
            "marketPriceHistoryEnabled", "customSignInputEnabled", "chestValueEnabled",
            "starredMobsHighlightEnabled", "teammateClassGlowEnabled",
            "dropGalleryEnabled",
            "dungeonSolversEnabled", "terminalSolversEnabled", "terminalCustomGui", "deviceSolversEnabled",
            "dungeonDoorHighlight", "playerNotesEnabled", "sessionRecapEnabled", "dungeonRunTimelineEnabled", "islandMinimapEnabled", "dungeonSecretsEnabled",
            // Cosmetics
            "customNameTagEnabled", "chromaHatEnabled", "playerScaleEnabled", "customDamageTagsEnabled",
            "rareDropAnimationEnabled",
            // Utility and sounds
            "alwaysSprintEnabled", "keepCursorPositionEnabled", "commandShortcutsEnabled", "inventoryButtonsEnabled", "customSoundsEnabled", "breakReminderEnabled",
            "customSoundButtonClick", "customSoundHotbarScroll", "customSoundInventoryOpenClose",
            "customSoundInventoryClick", "customSoundRareDrop", "customSoundNotification",
            "customSoundPlayerHurt", "customSoundBlazeDeath", "customSoundZombieRemedy",
            "customSoundSuccessfulHit", "customSoundLowHpHeartbeat",
            "islandSoundtrackEnabled"
    );

    /**
     * Settings that only act while their feature is on, and values. Disable All must leave them, or
     * switching the feature back on brings it back changed.
     */
    private static final Set<String> KEPT = Set.of(
            "dungeonMapShowBoss", "dungeonMapBossMode", "dungeonMapScale", "dungeonMapCurrentRoom",
            "dungeonMapBackground", "dungeonMapBlur", "dungeonMapFrame", "dungeonMapCustomColors",
            "dungeonMapPlayerHeads", "dungeonMapRotateHeads", "dungeonMapSmoothMarkers", "dungeonMapSmoothFont",
            "dungeonMapRoomNames", "dungeonMapRoomSecrets",
            "leapMenuShowMap",
            "dungeonSecretsRoutes", "dungeonSecretsAfterClear", "dungeonSecretsPath", "dungeonSecretsGuide", "dungeonSecretsLabels",
            "dungeonSecretsShowChests", "dungeonSecretsShowItems", "dungeonSecretsShowBats", "dungeonSecretsShowEssences",
            "dungeonSecretsShowOthers", "dungeonSecretsShowLevers", "dungeonSecretsShowEntrances", "dungeonSecretsShowSuperbooms",
            "dungeonSecretsShowMines", "dungeonSecretsShowEtherwarps", "dungeonSecretsShowPearls", "dungeonSecretsShowFairySouls",
            "starredMobsHideNames", "starredMobsHighlightStyle",
            "dungeonRunTimelineChatHint", "dungeonRunTimelineKeep",
            // Block Overlay
            "blockOutlineEnabled", "blockFillEnabled", "blockFadeInEnabled",
            "blockIgnoreDepth", "blockIgnorePlants", "blockHideOnEtherwarp",
            // Better Chat, Chat Peek, Chat Tabs
            "smoothChatEnabled", "chatOpenAnimationEnabled", "chatSmoothScrollEnabled", "chatBlurEnabled",
            "chatScrollbarEnabled", "chatBubblesEnabled", "chatBubbleChannelColors", "chatMovable", "chatPeekInMenus", "chatTabsSendToChannel",
            // Slayer Drop Tracker, Boss Spawn Alert, slayer timer and session HUD
            "originalTextures", "hideHypixelDropMessage", "bossCocoonAlertEnabled",
            "slayerTimerChatEnabled", "slayerTimerHudEnabled", "slayerHudOnlyInSlayerAreas",
            "slayerHudPauseOutsideArea", "minibossAlertOthers",
            // Player Model, Clean Blaze, Etherwarp Overlay, Own Name Tag, Player Scale
            "playerModelOnlyActions", "playerModelDisableMovement", "playerModelHideArmor",
            "playerModelShowInGuis", "playerModelShowNameTag", "cleanBlazeNameTags",
            "cleanBlazeMuteBlazes", "cleanBlazeMuteFireballs", "cleanBlazeMuteVanquishers", "cleanBlazeMuteExplosions", "cleanBlazeMuteFerocity", "cleanBlazeMuteDemons",
            "cleanBlazeMuteFirePillar", "cleanBlazeMuteFireLava", "cleanBlazeMuteLightning", "cleanBlazeMuteFlares",
            "cleanBlazeMuteAttacks", "cleanBlazeMutePlayersHurt", "cleanBlazeMuteOtherSounds",
            "etherwarpLineEnabled",
            "nameTagOutlineEnabled", "nameTagShadowEnabled", "nameTagChromaBorderEnabled", "playerScaleOthers",
            "cleanBlazeWispPools",
            // Viewmodel
            "itemSwayDisabled", "itemLightingDisabled", "itemNoEquipEnabled", "itemIgnoreEmptyHandEnabled",
            "itemSwingTranslationDisabled", "itemSwingAlwaysFinishEnabled",
            // Dopamine Mining
            "dopamineCoins", "dopamineCoinText", "dopamineComboHud", "dopamineShowRank", "dopamineShowEfficiency",
            "dopamineShowFeed", "dopamineShowBest", "dopamineGemstones", "dopamineMithril", "dopamineGlacite",
            "dopamineOres", "dopamineHardStone", "dopamineMilestones", "dopamineSounds", "dopamineBlur", "dopamineSmoothFont",
            // Ragnarock
            "ragnarockStrengthMessage",
            // Wide Health Bar, Always Sprint, Price History
            "wideHealthBarCentered", "wideHealthBarAbsorption", "alwaysSprintIgnoreGarden",
            "marketPriceHistoryRange",
            // Chest Value: whether it shows, and how
            "chestValueShown", "chestValueIncludeInventory", "chestValueSide", "chestValueSort",
            "chestValueX", "chestValueY",
            // Dungeon solvers: each puzzle, terminal and device has its own switch under its master
            "solveThreeWeirdos", "solveQuiz", "solveTicTacToe", "solveHigherOrLower", "solveCreeperBeams",
            "solveTeleportMaze", "solveWaterBoard", "solveBoulder", "solveIceFill", "solveIcePath",
            "waterBoardFastSolutions", "waterBoardLineToLever",
            "dungeonSolverLabels", "solvePanesTerminal", "solveRubixTerminal", "solveNumbersTerminal",
            "solveStartsWithTerminal", "solveSelectAllTerminal", "solveMelodyTerminal", "terminalHideOtherItems",
            "terminalPredictClicks", "terminalBlockWrongClicks", "terminalFirstClickGuard", "terminalRateGuard",
            "solveSimonSays", "solveArrowAlign", "solveLightsDevice", "solveSharpshooter",
            // Player Requests and NPC Prompts: which kinds are raised
            "playerRequestsParty", "playerRequestsTrade", "playerRequestsFriend", "playerRequestsGuild",
            "playerRequestsDuel",
            "npcPromptsDialogs", "npcPromptsAbiphone", "npcPromptsRequeue", "npcPromptsGg",
            // Player Notes: where the notes show
            "playerNotesPartyFinder", "playerNotesTabList", "playerNotesChat", "playerNotesPartyNotice",
            // HUD style: how things look, like the fonts and colors
            "hudBlurAll", "hudSmoothFontAll", "slayerHudBlur", "slayerHudSmoothFont", "slayerTimerHudBlur",
            "slayerTimerHudSmoothFont", "performanceHudBlur", "performanceHudSmoothFont", "inventoryHudBlur",
            "rpgHudSmoothFont", "rpgHudDocked", "rpgHudHideActionBar", "rpgHudShowAbility", "rpgHudShowSkillXp",
            "rpgHudShowDefense", "rpgHudReduceMotion", "rpgHudHotbar", "rpgHudShowArmor", "rpgHudShowPet",
            "rpgHudShowHeldItem", "rpgHudBlur",
            "notificationBlur", "notificationSmoothFont", "menuFontInChat", "menuFontInScoreboard",
            // Notifications: a channel every feature shares, not a feature of its own
            "notificationSound", "notificationSoundIndex", "notificationSoundVolume",
            // Break Reminder: which reminders come, and when
            "breakReminderEyes", "breakReminderEveryMinutes", "breakReminderDrinkMinutes",
            // Island Soundtrack settings (kept when Disable All flips the master switch off)
            "islandSoundtrackVolume", "islandSoundtrackCrossfadeSeconds", "islandSoundtrackUseBuiltin",
            "islandSoundtrackBossMusic", "islandSoundtrackNowPlaying",
            // Values
            "menuFont", "menuAnimations", "menuAccentColor", "containerBgOpacity"
    );

    /** Field name to the value disableAllFeatures assigns it, in source order. */
    private static Map<String, String> assignments() throws IOException {
        String source = Files.readString(SOURCE);
        int start = source.indexOf("public void disableAllFeatures()");
        assertTrue(start >= 0, "disableAllFeatures not found in " + SOURCE);
        int open = source.indexOf('{', start);
        int depth = 0;
        int end = open;
        do {
            char c = source.charAt(end++);
            if (c == '{') depth++;
            else if (c == '}') depth--;
        } while (depth > 0);
        Map<String, String> assigned = new LinkedHashMap<>();
        Matcher matcher = ASSIGNMENT.matcher(source.substring(open, end));
        while (matcher.find()) assigned.put(matcher.group(1), matcher.group(2).trim());
        return assigned;
    }

    @Test
    void everyFeatureIsSwitchedOff() throws IOException {
        Set<String> missing = new TreeSet<>(SWITCHES);
        missing.removeAll(assignments().keySet());
        assertEquals(Set.of(), missing, "Disable All Features leaves these features on");
    }

    @Test
    void settingsAndValuesAreLeftAlone() throws IOException {
        Set<String> touched = new TreeSet<>(assignments().keySet());
        touched.retainAll(KEPT);
        assertEquals(Set.of(), touched, "Disable All Features changes settings that should stay");
    }

    @Test
    void itOnlySwitchesThingsOff() throws IOException {
        Map<String, String> notOff = new LinkedHashMap<>();
        assignments().forEach((field, value) -> {
            if (!value.equals("false")) notOff.put(field, value);
        });
        assertEquals(Map.of(), notOff, "Disable All Features sets values instead of switching features off");
    }

    @Test
    void theListsNameRealFields() throws Exception {
        Class<?> config = Class.forName("net.alpaka.addons.config.AlpakaConfig", false,
                DisableAllFeaturesTest.class.getClassLoader());
        for (String name : SWITCHES) {
            Field field = config.getField(name);
            assertEquals(boolean.class, field.getType(), name + " is not a switch");
        }
        for (String name : KEPT) config.getField(name);
        Set<String> both = new TreeSet<>(SWITCHES);
        both.retainAll(KEPT);
        assertEquals(Set.of(), both, "listed as a switch and as a setting");
    }
}
