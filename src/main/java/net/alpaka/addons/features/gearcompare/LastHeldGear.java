package net.alpaka.addons.features.gearcompare;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;
import net.alpaka.addons.utils.ItemData;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.item.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * The weapon or tool of each kind the player held last (sword, bow, wand, rod, pickaxe ...), per
 * SkyBlock profile, so that one in a menu can be compared with it while something else is in hand.
 *
 * Kept in {@code config/alpaka-gear-compare/last-held.json}, so it is there right after joining:
 * {@code {"version": 1, "places": {"<account>/<profile>": {"MELEE": <item>, ...}}}}. A file that can't
 * be read is moved aside and the kinds start unknown; an entry that can't be read stays unknown.
 * Written in the background a few seconds after a change, and when the game closes.
 */
final class LastHeldGear {
    private LastHeldGear() {
    }

    private static final int VERSION = 1;
    private static final Gson GSON = new GsonBuilder().create();
    /** How long after a change the file is written, so a run of changes is one write. */
    private static final long WRITE_DELAY_MS = 10_000L;
    private static final long WRITER_WAIT_MS = 3_000L;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "Alpaka Gear Compare writer");
        thread.setDaemon(true);
        return thread;
    });

    /** Place ("account/profile", "/rift" in the Rift) to the item kept for each kind; read from the file per place when first asked. */
    private static final Map<String, EnumMap<GearText.Slot, ItemStack>> HELD = new HashMap<>();
    /** The file's content, kept current and already encoded. */
    private static JsonObject places;
    private static long changedAtMs;
    private static boolean dirty;

    /** The item of {@code slot}'s kind last held at {@code place}; null when none has been. */
    static ItemStack get(String place, GearText.Slot slot) {
        EnumMap<GearText.Slot, ItemStack> kept = load(place);
        return kept == null ? null : kept.get(slot);
    }

    /**
     * Keeps {@code stack} as the last held of its kind. It is written to the file only when it is
     * another item or its name or stats changed: a drill's fuel or a weapon's kill counter changes
     * the item all the time without changing what it is compared by.
     */
    static void remember(String place, GearText.Slot slot, ItemStack stack, List<GearText.Stat> stats) {
        // Without the server's registries the kept items can be neither read nor written.
        DynamicOps<JsonElement> ops = ops();
        if (ops == null) return;
        EnumMap<GearText.Slot, ItemStack> kept = load(place);
        if (kept == null) {
            kept = new EnumMap<>(GearText.Slot.class);
            HELD.put(place, kept);
        }
        ItemStack before = kept.put(slot, stack.copy());
        if (before != null && sameForComparing(before, stack, stats)) return;

        JsonElement encoded = ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null);
        if (encoded == null) return;
        // A hand-edited entry that is not an object is replaced rather than failing the write.
        JsonObject forPlace = file().get(place) instanceof JsonObject o ? o : null;
        if (forPlace == null) {
            forPlace = new JsonObject();
            file().add(place, forPlace);
        }
        forPlace.add(slot.name(), encoded);
        dirty = true;
        changedAtMs = System.currentTimeMillis();
    }

    private static boolean sameForComparing(ItemStack before, ItemStack now, List<GearText.Stat> stats) {
        if (!ItemData.string(before, "uuid").equals(ItemData.string(now, "uuid"))) return false;
        if (!before.getHoverName().getString().equals(now.getHoverName().getString())) return false;
        return GearText.stats(GearTooltip.plainLore(before)).equals(stats);
    }

    /** Writes a change once it has rested for a few seconds. */
    static void tick() {
        if (dirty && System.currentTimeMillis() - changedAtMs >= WRITE_DELAY_MS) save();
    }

    /** Writes what is left and waits a moment for it, as the game closes. */
    static void stop() {
        if (dirty) save();
        WRITER.shutdown();
        try {
            if (!WRITER.awaitTermination(WRITER_WAIT_MS, TimeUnit.MILLISECONDS)) {
                AlpakaAddons.LOGGER.warn("{} was still being written as the game closed", storageFile().getName());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- The file -------------------------------------------------------------------------------

    /** The items kept for {@code place}, decoded from the file the first time; null when there are none. */
    private static EnumMap<GearText.Slot, ItemStack> load(String place) {
        EnumMap<GearText.Slot, ItemStack> kept = HELD.get(place);
        if (kept != null) return kept;
        JsonObject stored = file().get(place) instanceof JsonObject o ? o : null;
        if (stored == null) return null;
        DynamicOps<JsonElement> ops = ops();
        // Items can only be decoded with the server's registries; asked again once they are there.
        if (ops == null) return null;
        kept = new EnumMap<>(GearText.Slot.class);
        for (Map.Entry<String, JsonElement> entry : stored.entrySet()) {
            GearText.Slot slot = slotNamed(entry.getKey());
            if (slot == null || slot.source != GearText.Source.HELD) continue;
            ItemStack stack = ItemStack.CODEC.parse(ops, entry.getValue()).result().orElse(null);
            if (stack != null && !stack.isEmpty()) kept.put(slot, stack);
        }
        HELD.put(place, kept);
        return kept;
    }

    private static GearText.Slot slotNamed(String name) {
        try {
            return GearText.Slot.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static DynamicOps<JsonElement> ops() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? null : connection.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    private static File storageFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-gear-compare").resolve("last-held.json").toFile();
    }

    /** The places object of the file, read the first time it is needed. */
    private static JsonObject file() {
        if (places != null) return places;
        places = new JsonObject();
        File file = storageFile();
        try {
            String text = AtomicJsonFile.read(file);
            if (text != null) {
                JsonElement root = JsonParser.parseString(text);
                if (root instanceof JsonObject object && object.get("places") instanceof JsonObject stored) places = stored;
            }
        } catch (IOException | RuntimeException e) {
            // Moved aside, so the next save does not replace what may still be recovered by hand.
            AlpakaAddons.LOGGER.warn("Could not read {}, starting without last held weapons and tools", file, e);
            AtomicJsonFile.quarantine(file);
        }
        return places;
    }

    /** Writes the file in the background, from a copy made here. */
    private static void save() {
        dirty = false;
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.add("places", file().deepCopy());
        File file = storageFile();
        Runnable write = () -> {
            try {
                AtomicJsonFile.write(file, GSON.toJson(root));
            } catch (IOException | RuntimeException e) {
                AlpakaAddons.LOGGER.warn("Could not write {}", file, e);
            }
        };
        try {
            WRITER.execute(write);
        } catch (RejectedExecutionException stopped) {
            write.run();
        }
    }
}
