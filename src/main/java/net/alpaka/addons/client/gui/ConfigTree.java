package net.alpaka.addons.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;

/**
 * The config options arranged the way the redesigned screen shows them: category, then section,
 * then feature, then the feature's own settings.
 *
 * The registry stays one flat list with headers between the sections. What it cannot say is which
 * options belong together - that "Chat Peek In Menus" is part of Chat Peek - and that is what this
 * adds. {@link #masters()} names the options that stand as features of their own; every other option
 * is a setting of the feature registered right before it in the same section, unless
 * {@link #parents()} says otherwise. A section that opens with a setting rather than a feature - a
 * page of sliders, say - becomes one feature named after the section.
 */
public final class ConfigTree {

    private ConfigTree() {
    }

    /** One feature: the option that switches it (or null for a section of plain settings) and its settings. */
    public static final class Feature {
        public final String title;
        public final String description;
        public final ConfigOption master;
        public final List<ConfigOption> settings = new ArrayList<>();
        /** The sidebar entry it is listed under; set when the layout places it. */
        public Section section;

        public Feature(String title, String description, ConfigOption master) {
            this.title = title;
            this.description = description;
            this.master = master;
        }

        /** Whether the feature has an on/off switch of its own, drawn in the feature list. */
        public boolean hasToggle() {
            return master != null && master.getType() == ConfigOption.Type.BOOLEAN;
        }

        /** Whether it is switched on; a feature without a switch always counts as on. */
        public boolean isOn() {
            return !hasToggle() || master.getBool();
        }

        /**
         * What the details panel lists: the master too unless it is the switch shown in the list.
         * The menu asks for it on every frame, so it is built once; the settings are only added
         * while the tree is built, and a change in their number builds it again.
         */
        public List<ConfigOption> panelOptions() {
            if (panelOptions == null || panelOptionsSize != settings.size()) {
                List<ConfigOption> all = new ArrayList<>(settings.size() + 1);
                if (master != null && !hasToggle()) all.add(master);
                all.addAll(settings);
                panelOptions = Collections.unmodifiableList(all);
                panelOptionsSize = settings.size();
            }
            return panelOptions;
        }

        private List<ConfigOption> panelOptions;
        private int panelOptionsSize = -1;

        /** Whether the feature's own name holds the query, which ranks it above other matches. */
        public boolean matchesName(String normalizedQuery) {
            return normalizedQuery.isEmpty() || title.toLowerCase(Locale.ROOT).contains(normalizedQuery);
        }

        public boolean matches(String normalizedQuery) {
            if (normalizedQuery.isEmpty()) return true;
            if (title.toLowerCase(Locale.ROOT).contains(normalizedQuery)) return true;
            if (master != null && master.matchesNormalized(normalizedQuery)) return true;
            for (ConfigOption option : settings) {
                if (option.matchesNormalized(normalizedQuery)) return true;
            }
            return false;
        }
    }

    /** A sidebar entry: a handful of related features. */
    public static final class Section {
        public final String title;
        public final List<Feature> features = new ArrayList<>();

        public Section(String title) {
            this.title = title;
        }
    }

    /** A sidebar group: a label over its sections. */
    public static final class Group {
        public final String title;
        public final List<Section> sections = new ArrayList<>();

        public Group(String title) {
            this.title = title;
        }
    }

    // The lists below are methods rather than constants so that refresh() reads what the running
    // build has: a swapped-in class keeps the constants of the build it was first loaded from.

    /** The options that are features of their own. Everything else is a setting of the one before. */
    private static Set<String> masters() {
        return Set.of(
            // General
            "allow_api_calls", "update_notifications", "menu_font", "menu_theme", "menu_animations", "menu_accent_color",
            // SkyBlock, kept apart from the list below so it does not collide with other changes there
            "sven_alpha_chief_solver",
            // Markets, kept apart the same way
            "price_guard",
            // Dungeon, kept apart the same way
            "starred_mobs_highlight", "teammate_class_glow",
            "dungeon_run_timeline",
            // Waypoints, kept apart the same way
            "waypoints",
            // Island Minimap, kept apart the same way
            "island_minimap",
            // Drop Gallery, kept apart the same way
            "drop_gallery",
            // Session Recap, kept apart the same way
            "session_recap",
            // Hit Markers, kept apart the same way
            "hit_markers",
            // Hit Direction, kept apart the same way
            "hit_direction",
            // DPS Meter, kept apart the same way
            "dps_meter",
            // Break Reminder, kept apart the same way
            "break_reminder",
            // Player Notes, kept apart the same way
            "player_notes",
            // Visuals
            "fullbright", "clean_blaze", "blaze_fire_pits", "hide_hurt_overlay", "hide_mob_deaths",
            "hide_visual_clutter", "hide_players",
            "hide_inventory_effects",
            "render_hand_third_person", "disable_front_perspective", "zoom",
            "inventory_snow", "scrollable_tooltips", "persistent_item_name", "old_master_stars", "storage_preview", "skyblock_inventory", "wide_health_bar",
            "better_chat", "chat_search", "chat_copy", "chat_heads", "expand_chat_history", "compact_chat", "message_filter",
            "mention_notification", "chat_peek", "chat_in_menus", "chat_tabs",
            "player_model_enabled", "performance_hud_enabled", "rpg_hud_enabled", "inventory_hud_enabled", "dungeon_map_enabled", "dungeon_door_highlight", "dungeon_secrets", "leap_menu_enabled",
            // Item viewmodel: the adjustments are the modifiers' own settings
            "item_size_feature", "item_enchant_glow", "item_swing_trail", "item_equip_animation", "item_inspect", "item_sword_block",
            "item_viewmodel_reset",
            // Block overlay: one feature, outline, fill, animation and filters its settings
            "block_overlay_enabled",
            // SkyBlock
            "etherwarp_overlay",
            "slayer_drop_tracker", "slayer_rng_drop_guild_chat",
            "boss_spawn_alert", "miniboss_alert", "slayer_timer", "slayer_hud_enabled",
            "player_requests", "npc_prompts", "party_commands", "vanguard_helper",
            "guild_prefix", "bridge_bot_formatter", "only_crit_damage", "ragnarock", "pickaxe_cooldown", "dopamine_mining", "cache_resource_pack",
            "ignore_filler_panes", "item_protection",
            "market_price_history", "custom_sign_input", "item_value", "chest_value", "price_tooltip", "profit_tracker",
            "profile_dashboard",
            // SkyBlock: dungeon
            "dungeon_solvers", "terminal_solvers", "terminal_custom_gui", "device_solvers",
            // Cosmetics
            "custom_name_tag", "chroma_hat", "aura", "player_scale", "custom_damage_tags", "rare_drop_animation",
            // Sound & utility
            "command_wheel_custom_commands", "command_shortcuts", "inventory_buttons", "always_sprint", "keep_cursor_position", "quick_join", "always_skyblock", "island_soundtrack", "custom_sounds",
            "custom_sound_button_click", "custom_sound_hotbar_scroll", "custom_sound_inventory_open_close",
            "custom_sound_inventory_click", "custom_sound_rare_drop", "custom_sound_notification",
            "custom_sound_player_hurt", "custom_sound_blaze_death", "custom_sound_zombie_remedy",
            "custom_sound_successful_hit", "custom_sound_low_hp_heartbeat", "etherwarp_sound"
        );
    }

    /** Settings registered away from their feature. */
    private static Map<String, String> parents() {
        return Map.ofEntries(
            // The chat's background and font are parts of Better Chat.
            Map.entry("chat_blur", "better_chat"),
            Map.entry("chat_smooth_font", "better_chat"),
            // Each HUD's own style switches, registered at the end and placed in its feature.
            Map.entry("slayer_hud_blur", "slayer_hud_enabled"),
            Map.entry("slayer_hud_smooth_font", "slayer_hud_enabled"),
            Map.entry("profit_tracker_blur", "profit_tracker"),
            Map.entry("profit_tracker_smooth_font", "profit_tracker"),
            Map.entry("slayer_timer_blur", "slayer_timer"),
            Map.entry("slayer_timer_smooth_font", "slayer_timer"),
            Map.entry("performance_hud_blur", "performance_hud_enabled"),
            Map.entry("performance_hud_smooth_font", "performance_hud_enabled"),
            Map.entry("inventory_hud_blur", "inventory_hud_enabled"),
            Map.entry("mining_combo_blur", "dopamine_mining"),
            Map.entry("mining_combo_smooth_font", "dopamine_mining"),
            Map.entry("rpg_hud_blur", "rpg_hud_enabled"),
            Map.entry("rpg_hud_smooth_font", "rpg_hud_enabled"),
            Map.entry("dungeon_map_blur", "dungeon_map_enabled"),
            Map.entry("dungeon_map_smooth_font", "dungeon_map_enabled"),
            Map.entry("island_minimap_blur", "island_minimap"),
            Map.entry("island_minimap_smooth_font", "island_minimap"),
            Map.entry("dps_meter_blur", "dps_meter"),
            Map.entry("dps_meter_smooth_font", "dps_meter"),
            Map.entry("notification_blur", "#Notification Customization"),
            Map.entry("notification_smooth_font", "#Notification Customization")
        );
    }

    /**
     * Registry headers whose settings are a feature of their own rather than more settings of the
     * feature before them, with the name that feature goes by.
     */
    private static Map<String, String> headerFeatures() {
        return Map.of(
            "Swing Customizations", "Swing",
            "Container Background", "Container Background",
            "Viewmodel Presets", "Presets",
            "HUD Style", "HUD Style",
            "Notification Customization", "Notifications",
            "Scoreboard", "Scoreboard Style",
            "Setup & Reset", "Setup & Reset"
        );
    }

    /** What a feature built from a header is about; it has no master option to take it from. */
    private static Map<String, String> headerDescriptions() {
        return Map.of(
            "Swing Customizations", "How the held item moves when you swing: speed, drift, arc and whether the swing always plays out. Needs Viewmodel Modifiers.",
            "Viewmodel Presets", "Save your viewmodel and swing settings to a preset and load them back later.",
            "HUD Style", "Main switches for the blurred panels and the smooth font of every HUD, and how strongly the world is blurred.",
            "Scoreboard", "The sidebar scoreboard's footer, background and font.",
            "Container Background", "What is behind your inventory and every other container: how dark it is, how it fades in, or a picture of your choice.",
            "Notification Customization", "How long notifications stay, where they appear and how they look. Send a test to see the result.",
            "Setup & Reset", "Show the onboarding again, put every setting back to its default, or switch every feature off."
        );
    }

    /**
     * The sidebar: groups, their sections, and which features each section lists, in order. A
     * feature is named by its master option's id, or by "#" and the header it was built from.
     * Anything left out ends up under "Other", so a newly registered option is never lost.
     */
    private static String[][][] layout() {
        return new String[][][] {
            {{"General"},
                    {"Main", "allow_api_calls", "update_notifications", "#Notification Customization",
                            "always_sprint", "keep_cursor_position", "hide_inventory_effects", "quick_join", "always_skyblock", "break_reminder", "#Setup & Reset"},
                    {"Design", "menu_font", "menu_theme", "menu_animations", "#HUD Style", "menu_accent_color"},
                    {"Sounds", "island_soundtrack", "custom_sounds", "custom_sound_button_click", "custom_sound_hotbar_scroll",
                            "custom_sound_inventory_open_close", "custom_sound_inventory_click", "custom_sound_rare_drop",
                            "custom_sound_notification", "custom_sound_player_hurt", "custom_sound_successful_hit",
                            "custom_sound_zombie_remedy", "custom_sound_blaze_death", "custom_sound_low_hp_heartbeat",
                            "etherwarp_sound"}},
            {{"Visuals"},
                    {"World", "fullbright", "block_overlay_enabled", "hide_hurt_overlay", "hide_mob_deaths", "hide_visual_clutter",
                            "hide_players", "disable_front_perspective", "zoom"},
                    {"Interface", "rpg_hud_enabled", "inventory_hud_enabled", "player_model_enabled", "performance_hud_enabled", "hit_direction", "#Container Background",
                            "scrollable_tooltips", "persistent_item_name", "old_master_stars", "storage_preview", "skyblock_inventory", "wide_health_bar", "hit_markers", "#Scoreboard"},
                    {"Chat", "better_chat", "chat_tabs", "chat_search", "chat_copy", "chat_heads", "chat_peek", "chat_in_menus", "compact_chat",
                            "message_filter", "expand_chat_history", "mention_notification"},
                    {"Viewmodel", "item_size_feature", "#Swing Customizations", "item_enchant_glow", "item_swing_trail", "item_equip_animation", "item_inspect",
                            "item_sword_block", "render_hand_third_person", "#Viewmodel Presets", "item_viewmodel_reset"},
                    {"Cosmetics", "custom_name_tag", "custom_damage_tags", "chroma_hat", "aura", "player_scale", "rare_drop_animation", "inventory_snow"}},
            {{"SkyBlock"},
                    {"Dungeon", "dungeon_map_enabled", "dungeon_door_highlight", "dungeon_secrets", "leap_menu_enabled", "starred_mobs_highlight", "teammate_class_glow", "dungeon_solvers", "terminal_solvers", "terminal_custom_gui", "device_solvers", "dungeon_run_timeline"},
                    {"Slayer", "slayer_hud_enabled", "slayer_timer", "boss_spawn_alert", "miniboss_alert", "sven_alpha_chief_solver", "slayer_drop_tracker",
                            "slayer_rng_drop_guild_chat",
                            "clean_blaze", "blaze_fire_pits"},
                    {"Tools", "etherwarp_overlay", "waypoints", "island_minimap", "only_crit_damage", "dps_meter",
                            "ragnarock", "pickaxe_cooldown", "dopamine_mining", "ignore_filler_panes", "item_protection", "cache_resource_pack",
                            "profile_dashboard", "session_recap", "drop_gallery"},
                    {"Markets", "market_price_history", "custom_sign_input", "price_guard", "item_value", "chest_value", "price_tooltip", "profit_tracker"},
                    {"Social", "player_requests", "npc_prompts", "party_commands", "vanguard_helper", "guild_prefix", "bridge_bot_formatter", "player_notes",
                            "command_wheel_custom_commands", "command_shortcuts", "inventory_buttons"}},
        };
    }

    /** "Enable Inventory HUD" reads as "Inventory HUD" in a list of features that each switch on. */
    private static String featureTitle(String title) {
        return title.startsWith("Enable ") ? title.substring("Enable ".length()) : title;
    }

    private static List<Group> cached = null;

    /**
     * Builds the options and the tree again if another build of the mod is running than the one they
     * came from. Hotwire can swap a new jar into the running game, and what a class set up when it
     * was loaded stays as it was then. The menu asks once each time it opens, before it reads the
     * tree; without a swap that is one look at the mod's version.
     */
    public static void refresh() {
        if (AlpakaConfigRegistry.refreshAfterUpdate()) cached = null;
    }

    /** The whole tree, built once from the registry; see {@link #refresh()} for when it is built again. */
    public static List<Group> groups() {
        if (cached == null) cached = Collections.unmodifiableList(build());
        return cached;
    }

    private static List<Group> build() {
        Set<String> masters = masters();
        Map<String, String> parents = parents();
        Map<String, String> headerFeatures = headerFeatures();
        Map<String, String> headerDescriptions = headerDescriptions();

        // Features first, in registry order: a master opens one, every other option joins the one
        // before it, and a header in headerFeatures() opens one of its own.
        Map<String, Feature> byKey = new java.util.LinkedHashMap<>();
        for (ConfigCategory category : ConfigCategory.values()) {
            Feature feature = null;
            String pendingHeader = null;
            for (ConfigOption option : AlpakaConfigRegistry.getOptions(category, "")) {
                if (option.getType() == ConfigOption.Type.HEADER) {
                    pendingHeader = headerFeatures.containsKey(option.getTitle()) ? option.getTitle() : null;
                    continue;
                }
                String parentId = parents.get(option.getId());
                if (parentId != null && byKey.containsKey(parentId)) {
                    byKey.get(parentId).settings.add(option);
                } else if (masters.contains(option.getId())) {
                    feature = new Feature(featureTitle(option.getTitle()), option.getDescription(), option);
                    byKey.put(option.getId(), feature);
                } else {
                    if (pendingHeader != null || feature == null) {
                        String header = pendingHeader != null ? pendingHeader : category.getDisplayName();
                        feature = new Feature(headerFeatures.getOrDefault(header, header),
                                headerDescriptions.getOrDefault(header, ""), null);
                        byKey.put("#" + header, feature);
                    }
                    feature.settings.add(option);
                }
                pendingHeader = null;
            }
        }

        // A feature's key (the keybind titled "Key") always comes first, right under its
        // description, wherever it was registered; the rest keep their registry order (the sort is
        // stable). Keys with titles of their own stay where they were registered, below the switch
        // that turns them on.
        for (Feature feature : byKey.values()) {
            feature.settings.sort(java.util.Comparator.comparing(
                    (ConfigOption option) -> option.getType() != ConfigOption.Type.KEYBIND
                            || !option.getTitle().equals("Key")));
        }

        // Then the sidebar, as layout() has it.
        List<Group> groups = new ArrayList<>();
        Set<String> placed = new java.util.HashSet<>();
        for (String[][] groupSpec : layout()) {
            Group group = new Group(groupSpec[0][0]);
            for (int i = 1; i < groupSpec.length; i++) {
                Section section = new Section(groupSpec[i][0]);
                for (int j = 1; j < groupSpec[i].length; j++) {
                    Feature feature = byKey.get(groupSpec[i][j]);
                    if (feature == null || !placed.add(groupSpec[i][j])) continue;
                    feature.section = section;
                    section.features.add(feature);
                }
                if (!section.features.isEmpty()) group.sections.add(section);
            }
            if (!group.sections.isEmpty()) groups.add(group);
        }
        Section other = new Section("Other");
        for (Map.Entry<String, Feature> entry : byKey.entrySet()) {
            if (placed.contains(entry.getKey())) continue;
            entry.getValue().section = other;
            other.features.add(entry.getValue());
        }
        if (!other.features.isEmpty()) {
            Group last = groups.isEmpty() ? null : groups.get(groups.size() - 1);
            if (last == null) groups.add(last = new Group("More"));
            last.sections.add(other);
        }
        return groups;
    }
}
