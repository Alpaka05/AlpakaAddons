package net.alpaka.addons.features.itemprotection;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.utils.ItemData;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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

    private ProtectedItems() {}

    /** The item's SkyBlock uuid, or "" when it has none and cannot be protected. Item Notes finds items by it too. */
    public static String uuidOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : uuidOf(ItemData.view(data));
    }

    /** The same from the item's custom data, the tag Hypixel keeps its SkyBlock fields in. */
    public static String uuidOf(CompoundTag custom) {
        String uuid = custom.getStringOr("uuid", "");
        if (!uuid.isEmpty()) return uuid;
        return petUuid(custom.getStringOr("petInfo", ""));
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
        Path file = file();
        if (!Files.exists(file)) return;
        try {
            UUIDS.addAll(parse(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            AlpakaAddons.LOGGER.warn("Could not read {}", file, e);
        }
    }

    private static void save() {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            // Written beside it first and moved over, so a crash mid-write never leaves a half file
            // that would drop every protection at the next start.
            Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
            Files.writeString(tmp, serialize(UUIDS), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            AlpakaAddons.LOGGER.warn("Could not write {}", file, e);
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
        if (!root.isJsonObject() || !root.getAsJsonObject().has("uuids")) return out;
        for (JsonElement e : root.getAsJsonObject().getAsJsonArray("uuids")) {
            if (e.isJsonPrimitive() && !e.getAsString().isBlank()) out.add(e.getAsString());
        }
        return out;
    }
}
