package net.alpaka.addons.features.profile;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;
import net.alpaka.addons.features.market.ItemIcons;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.item.ItemStack;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pets as the game shows them: the head of the pet, or of the skin it wears.
 *
 * Hypixel's API and resources don't carry the heads, so they come from the NEU item repository
 * (NotEnoughUpdates-REPO), which the profile viewer mods all draw theirs from: one small file per
 * pet and rarity, and one per skin. A head's texture never changes, so every one found is kept in
 * {@code config/alpaka-pet-heads.json} and asked for only once. One that is not there is kept too,
 * but only for a day: the repository gets a new pet some time after Hypixel does.
 */
public final class PetIcons {
    private PetIcons() {}

    private static final String NEU_ITEMS = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/items/";
    private static final Pattern TEXTURE = Pattern.compile("Value:\\\\?\"([A-Za-z0-9+/=]+)");
    /** Where a pet that does not come in its own rarity looks for a head: the rarities around it. */
    private static final int[] FALLBACK = {4, 5, 3, 2, 1, 0};
    private static final Gson GSON = new Gson();

    /** Head textures by NEU id ("GOLDEN_DRAGON;4", "PET_SKIN_GOLDEN_DRAGON_ANCIENT"); "" for none. */
    private static volatile Map<String, String> textures;
    /** The built heads, by texture. */
    private static final Map<String, ItemStack> STACKS = new ConcurrentHashMap<>();
    /** When each id may be asked for again: Long.MAX_VALUE while a request is out. */
    private static final Map<String, Long> ASKED = new ConcurrentHashMap<>();
    /** How long a failed request (offline, GitHub rate limit) waits before the next try. */
    private static final long RETRY_MS = 60_000L;
    private static final AtomicBoolean SAVE_PENDING = new AtomicBoolean();
    private static final Object SAVE_LOCK = new Object();
    private static final long SAVE_DELAY_MS = 2_000L;
    /**
     * The file's entry for the day (since 1970) its missing heads were noted, next to the heads. No
     * item is called that, so a version of the mod that doesn't know the entry never looks at it.
     */
    static final String MISSING_SINCE = "missing_since_day";

    /**
     * The pet's head: the skin's when it wears one, else the pet's own. Null while it is being
     * looked up, or when there is none; a skin not found yet shows the plain pet meanwhile.
     */
    public static ItemStack icon(ProfileData.Pet pet) {
        String texture = null;
        if (pet.skin() != null) {
            String skin = texture("PET_SKIN_" + pet.skin());
            if (skin != null && !skin.isEmpty()) texture = skin;
        }
        if (texture == null) {
            texture = petTexture(pet.type(), ProfileData.rarityRank(pet.tier()));
            if (texture == null || texture.isEmpty()) return null;
        }
        ItemStack built = STACKS.get(texture);
        if (built != null) return built;
        try {
            built = ItemIcons.head(texture);
        } catch (RuntimeException notBoundYet) {
            // Items get their components once a world is joined; until then, no icon.
            return null;
        }
        STACKS.put(texture, built);
        return built;
    }

    /**
     * The head texture of a pet type ("GOLDEN_DRAGON") without a skin, in this rarity (0 Common to
     * 5 Mythic) or the nearest one it comes in. Null while it is looked up, or when there is none.
     * A rarity below 0 is one the caller does not know: Legendary then, which most pets come in.
     */
    public static String headTexture(String type, int rarity) {
        String texture = petTexture(type, rarity < 0 ? 4 : rarity);
        return texture == null || texture.isEmpty() ? null : texture;
    }

    /** The head texture of a pet skin ("GOLDEN_DRAGON_ANCIENT"); null while it is looked up, or when there is none. */
    public static String skinTexture(String skin) {
        String texture = texture("PET_SKIN_" + skin);
        return texture == null || texture.isEmpty() ? null : texture;
    }

    /** The texture of the pet in its rarity or the nearest one it comes in; null while looking. */
    private static String petTexture(String type, int rarity) {
        String own = texture(type + ";" + Math.max(0, rarity));
        if (own == null) return null;
        if (!own.isEmpty()) return own;
        for (int r : FALLBACK) {
            if (r == rarity) continue;
            String other = texture(type + ";" + r);
            if (other == null) return null;
            if (!other.isEmpty()) return other;
        }
        return "";
    }

    /** What is known about this id: its texture, "" for none, or null while it is asked for. */
    private static String known(String id) {
        return textures().get(id);
    }

    /** The texture of this NEU item, asked for in the background the first time; null until known. */
    private static String texture(String id) {
        String value = known(id);
        if (value != null) return value;
        // texture() runs every frame for every pet shown, so a failed id waits before it is asked
        // for again instead of sending a new request each frame while offline or rate limited.
        Long retryAt = ASKED.get(id);
        if (retryAt != null && System.currentTimeMillis() < retryAt) return null;
        boolean claimed = retryAt == null
                ? ASKED.putIfAbsent(id, Long.MAX_VALUE) == null
                : ASKED.replace(id, retryAt, Long.MAX_VALUE);
        if (claimed) {
            ProfileApi.neuItem(NEU_ITEMS + ProfileApi.encode(id) + ".json").whenComplete((body, failure) -> {
                if (failure != null && !(failure.getCause() instanceof ProfileApi.NotFound) && !(failure instanceof ProfileApi.NotFound)) {
                    // Offline or the repository slow: try again on a later look, a minute from now.
                    ASKED.put(id, System.currentTimeMillis() + RETRY_MS);
                    return;
                }
                String found = failure == null ? extract(body) : null;
                remember(id, found == null ? "" : found);
            });
        }
        return null;
    }

    /** The texture value in a NEU item file, or null without one. */
    static String extract(String body) {
        if (body == null) return null;
        Matcher m = TEXTURE.matcher(body);
        return m.find() ? m.group(1) : null;
    }

    private static void remember(String id, String texture) {
        textures().put(id, texture);
        // A page of pets brings dozens of answers within a second; they share one save shortly after
        // instead of each writing the whole file.
        if (SAVE_PENDING.compareAndSet(false, true)) {
            CompletableFuture.delayedExecutor(SAVE_DELAY_MS, TimeUnit.MILLISECONDS).execute(PetIcons::save);
        }
    }

    /**
     * The known textures, read from the file the first time. Asked for per pet per frame on the
     * render thread, so once loaded it is handed out without taking the lock.
     */
    private static Map<String, String> textures() {
        Map<String, String> loaded = textures;
        if (loaded != null) return loaded;
        synchronized (PetIcons.class) {
            if (textures == null) {
                Map<String, String> fresh = new ConcurrentHashMap<>();
                long today = LocalDate.now(ZoneOffset.UTC).toEpochDay();
                try {
                    String json = AtomicJsonFile.read(file());
                    if (json != null) {
                        Map<String, String> fromFile = GSON.fromJson(json, new TypeToken<Map<String, String>>() {}.getType());
                        if (fromFile != null) fresh.putAll(stillKnown(fromFile, today));
                    }
                } catch (IOException | JsonParseException e) {
                    AlpakaAddons.LOGGER.warn("Couldn't read the pet heads; asking for them again", e);
                }
                fresh.putIfAbsent(MISSING_SINCE, Long.toString(today));
                textures = fresh;
            }
            return textures;
        }
    }

    /**
     * What still holds of the file: every head found, and the missing ones as long as they were
     * noted today. Older ones are left out, so they are asked for again; they used to stay missing
     * for good. A file from before the day was noted counts as old.
     */
    static Map<String, String> stillKnown(Map<String, String> fromFile, long today) {
        String day = Long.toString(today);
        boolean missingHolds = day.equals(fromFile.get(MISSING_SINCE));
        Map<String, String> known = new HashMap<>();
        fromFile.forEach((id, texture) -> {
            // A hand-edited "null" has no place in the map this goes into.
            if (id == null || texture == null || id.equals(MISSING_SINCE)) return;
            if (!texture.isEmpty() || missingHolds) known.put(id, texture);
        });
        known.put(MISSING_SINCE, day);
        return known;
    }

    /**
     * Writes a snapshot of the textures, in the background. Only the writes share a lock, as two at
     * once would share the temporary file; the render thread never waits on it.
     */
    private static void save() {
        SAVE_PENDING.set(false);
        synchronized (SAVE_LOCK) {
            try {
                AtomicJsonFile.write(file(), GSON.toJson(new HashMap<>(textures())));
            } catch (IOException e) {
                AlpakaAddons.LOGGER.warn("Couldn't save the pet heads", e);
            }
        }
    }

    private static File file() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-pet-heads.json").toFile();
    }
}
