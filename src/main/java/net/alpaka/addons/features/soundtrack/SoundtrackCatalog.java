package net.alpaka.addons.features.soundtrack;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every SkyBlock island and boss category that ships with a composed built-in track.
 *
 * The island list mirrors {@code Islands.names} 1:1 so every SkyBlock island has a dedicated
 * built-in soundtrack out of the box and a predictable drop-in filename ({@code <slug>.ogg}).
 */
public final class SoundtrackCatalog {

    public enum Category {
        ISLAND,
        BOSS
    }

    public record TrackDef(
            String slug,
            String displayName,
            String trackTitle,
            Category category,
            String mood
    ) {
        /** Display label for Now Playing notices when playing the built-in composition. */
        public String builtinDisplayTitle() {
            return displayName + " — " + trackTitle;
        }
    }

    public static final String SLUG_BOSS_SLAYER = "boss_slayer";
    public static final String SLUG_BOSS_DUNGEON = "boss_dungeon";
    public static final String SLUG_BOSS_WORLD = "boss_world";

    private static final List<TrackDef> ALL;
    private static final List<TrackDef> ISLANDS;
    private static final List<TrackDef> BOSSES;
    private static final Map<String, TrackDef> BY_SLUG;
    private static final Map<String, TrackDef> BY_ISLAND_NAME;

    /** Built-in sound events, keyed by slug; populated during mod initialization. */
    private static final Map<String, SoundEvent> SOUND_EVENTS = new LinkedHashMap<>();

    static {
        List<TrackDef> islands = List.of(
                new TrackDef("private_island", "Private Island", "Hearth & Sky", Category.ISLAND, "Warm 3/4 piano & harp"),
                new TrackDef("garden", "Garden", "Sunlit Plots", Category.ISLAND, "Pastoral acoustic guitar & flute"),
                new TrackDef("hub", "Hub", "Village Square", Category.ISLAND, "Welcoming RPG town theme"),
                new TrackDef("dark_auction", "Dark Auction", "Velvet Bids", Category.ISLAND, "Mysterious 3/4 celesta & bass"),
                new TrackDef("the_farming_islands", "The Farming Islands", "Golden Harvest", Category.ISLAND, "Lively folk guitar & marimba"),
                new TrackDef("the_park", "The Park", "Canopy Breeze", Category.ISLAND, "Serene forest flute & marimba"),
                new TrackDef("moonglade_marsh", "Moonglade Marsh", "Bioluminescent Mist", Category.ISLAND, "Ethereal bells & twilight pads"),
                new TrackDef("torrhus_canyon", "Torrhus Canyon", "Red Rock Echoes", Category.ISLAND, "Canyon guitar, flute & toms"),
                new TrackDef("spiders_den", "Spider's Den", "Silk & Shadow", Category.ISLAND, "Creeping Phrygian tension"),
                new TrackDef("the_end", "The End", "Void Horizon", Category.ISLAND, "Vast cosmic pads & obsidian bells"),
                new TrackDef("crimson_isle", "Crimson Isle", "Brimstone Reign", Category.ISLAND, "Volcanic horns & war drums"),
                new TrackDef("gold_mine", "Gold Mine", "Pickaxe & Lantern", Category.ISLAND, "Rhythmic delve with anvil clinks"),
                new TrackDef("deep_caverns", "Deep Caverns", "Echoing Shafts", Category.ISLAND, "Resonant cavern marimba & kalimba"),
                new TrackDef("dwarven_mines", "Dwarven Mines", "Halls of Mithril", Category.ISLAND, "Noble dwarven brass & forge anvil"),
                new TrackDef("crystal_hollows", "Crystal Hollows", "Prismatic Depths", Category.ISLAND, "Sparkling FM crystal chimes"),
                new TrackDef("mineshaft", "Mineshaft", "Glacite Silence", Category.ISLAND, "Icy frozen bells & sparse piano"),
                new TrackDef("backwater_bayou", "Backwater Bayou", "Swamp Lantern", Category.ISLAND, "Laid-back swamp guitar & kalimba"),
                new TrackDef("lotus_atoll", "Lotus Atoll", "Coral Tide", Category.ISLAND, "Tropical island marimba & kalimba"),
                new TrackDef("jerrys_workshop", "Jerry's Workshop", "Snowfall Hearth", Category.ISLAND, "Festive 3/4 celesta & sleigh bells"),
                new TrackDef("dungeon_hub", "Dungeon Hub", "Before the Gate", Category.ISLAND, "Somber cathedral choir & horn"),
                new TrackDef("catacombs", "Catacombs", "Crypt Sprint", Category.ISLAND, "Driving gothic dungeon clear"),
                new TrackDef("kuudra", "Kuudra", "Tides of Ash", Category.ISLAND, "Relentless volcanic lava raid"),
                new TrackDef("the_rift", "The Rift", "Inverted Clockwork", Category.ISLAND, "Surreal ticking clockwork"),
                new TrackDef("critter_safari", "Critter Safari", "Wild Trail", Category.ISLAND, "Upbeat kalimba & hand drums")
        );

        List<TrackDef> bosses = List.of(
                new TrackDef(SLUG_BOSS_SLAYER, "Slayer Boss", "Blood & Steel", Category.BOSS, "High-adrenaline slayer battle"),
                new TrackDef(SLUG_BOSS_DUNGEON, "Dungeon Boss", "Necron's Throne", Category.BOSS, "Epic gothic orchestral boss theme"),
                new TrackDef(SLUG_BOSS_WORLD, "World & Dragon Boss", "Wings of the Void", Category.BOSS, "Sweeping cinematic boss battle")
        );

        List<TrackDef> all = new ArrayList<>(islands.size() + bosses.size());
        all.addAll(islands);
        all.addAll(bosses);

        Map<String, TrackDef> bySlug = new LinkedHashMap<>();
        Map<String, TrackDef> byIsland = new LinkedHashMap<>();
        for (TrackDef def : all) {
            bySlug.put(def.slug(), def);
            if (def.category() == Category.ISLAND) {
                byIsland.put(def.displayName(), def);
            }
        }

        ISLANDS = List.copyOf(islands);
        BOSSES = List.copyOf(bosses);
        ALL = List.copyOf(all);
        BY_SLUG = Collections.unmodifiableMap(bySlug);
        BY_ISLAND_NAME = Collections.unmodifiableMap(byIsland);
    }

    private SoundtrackCatalog() {}

    public static List<TrackDef> all() {
        return ALL;
    }

    public static List<TrackDef> islands() {
        return ISLANDS;
    }

    public static List<TrackDef> bosses() {
        return BOSSES;
    }

    public static TrackDef bySlug(String slug) {
        if (slug == null) return null;
        return BY_SLUG.get(slug.trim().toLowerCase(Locale.ROOT));
    }

    public static TrackDef byIslandName(String islandName) {
        if (islandName == null) return null;
        TrackDef exact = BY_ISLAND_NAME.get(islandName);
        if (exact != null) return exact;
        return BY_SLUG.get(slugify(islandName));
    }

    /** Registers all built-in soundtrack SoundEvents with Minecraft's registry once at startup. */
    public static void registerSoundEvents() {
        if (!SOUND_EVENTS.isEmpty()) return;
        for (TrackDef def : ALL) {
            Identifier id = soundEventId(def.slug());
            SoundEvent event = SoundEvent.createVariableRangeEvent(id);
            Registry.register(BuiltInRegistries.SOUND_EVENT, id, event);
            SOUND_EVENTS.put(def.slug(), event);
        }
    }

    public static Identifier soundEventId(String slug) {
        return Identifier.fromNamespaceAndPath("alpaka", "soundtrack_" + slug);
    }

    public static SoundEvent soundEvent(String slug) {
        return SOUND_EVENTS.get(slug);
    }

    /**
     * Turns an island, zone or boss name into a lowercase underscore filename stem:
     * {@code "Spider's Den"} -> {@code "spiders_den"}, {@code "Dragon's Nest"} -> {@code "dragons_nest"}.
     */
    public static String slugify(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String lower = raw.trim().toLowerCase(Locale.ROOT).replace("'", "").replace("\u2019", "");
        StringBuilder out = new StringBuilder(lower.length());
        boolean lastUnderscore = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                out.append(c);
                lastUnderscore = false;
            } else if (!lastUnderscore && out.length() > 0) {
                out.append('_');
                lastUnderscore = true;
            }
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == '_') end--;
        return out.substring(0, end);
    }
}
