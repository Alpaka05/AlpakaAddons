package net.alpaka.addons.features.itemprotection;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;
import net.alpaka.addons.utils.ItemData;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.item.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The items the player protected, by their SkyBlock uuid: Hypixel gives every unstackable item
 * (weapons, armor, tools, accessories, pets) one of its own that stays with it through reforges,
 * trades and the Auction House. Stackable items have none and cannot be told apart, so only items
 * with a uuid can be protected.
 *
 * Kept in a file of its own, not in alpaka.json, so "Reset All Settings" never drops a protection.
 */
public final class ProtectedItems {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "alpaka-protected-items.json";
    /** A pet's uuid sits inside its petInfo, which Hypixel stores as a JSON string. */
    private static final Pattern PET_UUID = Pattern.compile("\"uuid\"\\s*:\\s*\"([0-9a-fA-F-]{32,36})\"");

    private static final Set<String> UUIDS = new LinkedHashSet<>();
    private static boolean loaded;
    /** The file is there but could neither be read nor moved aside: saving now would replace it. */
    private static boolean readFailed;
    /** The last change couldn't be written: the file on disk is behind until {@link #retrySave} gets through. */
    private static boolean writeFailed;
    /** What went wrong reading the file, for the player to be told once; null when nothing did. */
    private static volatile String problem;

    private ProtectedItems() {}

    /** The item's SkyBlock uuid, or "" when it has none and cannot be protected. */
    public static String uuidOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        String uuid = ItemData.string(stack, "uuid");
        if (!uuid.isEmpty()) return uuid;
        return petUuid(ItemData.string(stack, "petInfo"));
    }

    static String petUuid(String petInfo) {
        if (petInfo.isEmpty()) return "";
        Matcher m = PET_UUID.matcher(petInfo);
        return m.find() ? m.group(1) : "";
    }

    public static boolean isProtected(ItemStack stack) {
        load();
        if (UUIDS.isEmpty() || stack == null || stack.isEmpty()) return false;
        String uuid = uuidOf(stack);
        return !uuid.isEmpty() && UUIDS.contains(uuid);
    }

    /** Protects the uuid, or unprotects it if it already was. True when it is protected now. */
    public static boolean toggle(String uuid) {
        load();
        boolean now;
        if (UUIDS.remove(uuid)) {
            now = false;
        } else {
            UUIDS.add(uuid);
            now = true;
        }
        save();
        return now;
    }

    /** Why the change just made is not on disk, for the player; null when it is. */
    public static String notSavedReason() {
        load();
        if (readFailed) return "Not saved: the protected items list couldn't be read.";
        if (writeFailed) return "Not saved yet: the protected items list couldn't be written. This is only sure to last until you quit.";
        return null;
    }

    /** Writes the list again when the last write failed; nothing to do otherwise. */
    static void retrySave() {
        if (writeFailed) save();
    }

    /** What went wrong reading the file, once; null afterwards and when nothing did. */
    public static String takeProblem() {
        String p = problem;
        problem = null;
        return p;
    }

    public static int count() {
        load();
        return UUIDS.size();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        File file = file().toFile();
        byte[] bytes;
        try {
            bytes = AtomicJsonFile.readBytes(file);
        } catch (IOException e) {
            // Unreadable but maybe intact: left where it is, and saves stay off for this session
            // so the next toggle cannot replace every protection with just the one.
            AlpakaAddons.LOGGER.warn("Could not read {}; protections are not saved this session", file, e);
            readFailed = true;
            problem = "Your protected items list (" + FILE_NAME + ") couldn't be read, so no item is protected"
                    + " this session and new protections aren't saved. Restart the game to try again.";
            return;
        }
        if (bytes == null) return;
        try {
            // Decoded here: bytes that are no UTF-8 are damage, like JSON that doesn't parse.
            UUIDS.addAll(parse(AtomicJsonFile.text(bytes)));
        } catch (RuntimeException e) {
            // Moved aside before anything can save over it, so the list can still be recovered by hand.
            File aside = AtomicJsonFile.quarantine(file);
            if (aside == null) readFailed = true;
            problem = aside != null
                    ? "Your protected items list was damaged, so no item is protected right now. The old file was kept as "
                            + aside.getName() + "; protect your items again."
                    : "Your protected items list is damaged, so no item is protected this session and new protections"
                            + " aren't saved.";
            AlpakaAddons.LOGGER.warn("Could not parse {}, starting with no protected items (old file kept as {})",
                    file, aside, e);
        }
    }

    private static void save() {
        if (readFailed) return;
        File file = file().toFile();
        try {
            // Written beside it first and moved over, so a crash mid-write never leaves a half file
            // that would drop every protection at the next start.
            AtomicJsonFile.write(file, serialize(UUIDS));
            writeFailed = false;
        } catch (IOException | RuntimeException e) {
            // Logged once, not at every retry.
            if (!writeFailed) AlpakaAddons.LOGGER.warn("Could not write {}", file, e);
            writeFailed = true;
        }
    }

    static String serialize(Collection<String> uuids) {
        JsonObject root = new JsonObject();
        JsonArray list = new JsonArray();
        for (String uuid : uuids) list.add(uuid);
        root.add("uuids", list);
        return GSON.toJson(root);
    }

    static Set<String> parse(String json) {
        Set<String> out = new LinkedHashSet<>();
        JsonElement root = JsonParser.parseString(json);
        // Anything but an object (an emptied or garbled file) is a broken file, not an empty list.
        if (!root.isJsonObject()) throw new IllegalStateException("not a JSON object");
        if (!root.getAsJsonObject().has("uuids")) return out;
        for (JsonElement e : root.getAsJsonObject().getAsJsonArray("uuids")) {
            if (e.isJsonPrimitive() && !e.getAsString().isBlank()) out.add(e.getAsString());
        }
        return out;
    }
}
