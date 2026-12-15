package net.alpaka.addons.features.itemnotes;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;
import net.alpaka.addons.features.itemprotection.ProtectedItems;
import net.alpaka.addons.utils.AlpakaPrefix;
import net.alpaka.addons.utils.ItemData;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Every note, by its item's uuid, kept in {@code config/alpaka-item-notes/notes.json}.
 *
 * Hypixel's uuids are unique across all players and profiles, so one file holds them all, and it
 * lives apart from alpaka.json so "Reset All Settings" never drops a note. The player's own words
 * are the one thing here that cannot be fetched again, so the file is written whole beside itself
 * and moved into place, the last good one is kept as {@code notes.json.bak}, and a file that cannot
 * be read is moved aside (never written over) and the backup taken in its place.
 *
 * The notes are an unmodifiable map replaced on each change: the tooltip may be built on another
 * thread than the one that writes, and a reader always sees one whole state.
 */
public final class ItemNotes {
    private ItemNotes() {}

    private static final String DIR = "alpaka-item-notes";
    private static final String FILE = "notes.json";
    /** How long what was seen of an item waits before it is written, so a busy menu writes once. */
    private static final long SEEN_WRITE_DELAY_MS = 10_000;

    private static volatile Map<String, ItemNote> notes = Map.of();
    private static boolean loaded;
    /** The tour's own file, so the dev client's notes stay as they are; null for the real one. */
    private static File override;
    /** Whether the file on disk was read fine this session, which makes it worth a backup. */
    private static boolean readFine;
    private static boolean backedUp;
    /** The file could be neither read nor moved aside: nothing is written over it this session. */
    private static boolean writeBlocked;
    /** When something not yet written changed, 0 when everything is on disk. */
    private static long dirtySince;
    /** A word for the player about the file, said once they are in a world. */
    private static Component pendingNotice;
    /** Counts changes, for screens that list the notes. */
    private static int version;

    /** The item each note was last seen as this session, by uuid; render thread only. */
    private static final Map<String, ItemStack> SEEN = new HashMap<>();
    /** The stack object each note was last drawn from, so the same one is not compared every frame. */
    private static final Map<String, ItemStack> LAST_DRAWN = new HashMap<>();
    /** Stacks read back from the file for the list, by note. */
    private static final Map<ItemNote, ItemStack> DECODED = new IdentityHashMap<>();

    // ---- Reading --------------------------------------------------------------------------------

    public static ItemNote get(String uuid) {
        load();
        return uuid == null || uuid.isEmpty() ? null : notes.get(uuid);
    }

    /** The note on this item, or null; cheap when there are no notes at all. */
    public static ItemNote of(ItemStack stack) {
        load();
        if (notes.isEmpty() || stack == null || stack.isEmpty()) return null;
        return notes.get(ProtectedItems.uuidOf(stack));
    }

    public static Collection<ItemNote> all() {
        load();
        return notes.values();
    }

    public static int count() {
        load();
        return notes.size();
    }

    /** Goes up with every change to the notes. */
    public static int version() {
        return version;
    }

    // ---- Changing -------------------------------------------------------------------------------

    /** Adds or replaces a note and writes the file at once. */
    public static void put(ItemNote note) {
        load();
        Map<String, ItemNote> next = new LinkedHashMap<>(notes);
        next.put(note.uuid(), note);
        replace(next);
        save();
    }

    /** Deletes the note on this uuid, if there is one, and writes the file at once. */
    public static void remove(String uuid) {
        load();
        if (!notes.containsKey(uuid)) return;
        Map<String, ItemNote> next = new LinkedHashMap<>(notes);
        next.remove(uuid);
        replace(next);
        SEEN.remove(uuid);
        LAST_DRAWN.remove(uuid);
        save();
    }

    private static void replace(Map<String, ItemNote> next) {
        notes = Collections.unmodifiableMap(next);
        version++;
        // A replaced note's stack read back from the file is no longer needed.
        Set<ItemNote> current = Collections.newSetFromMap(new IdentityHashMap<>());
        current.addAll(next.values());
        DECODED.keySet().retainAll(current);
    }

    // ---- The item as it was seen ----------------------------------------------------------------

    /**
     * A noted item drawn in a menu. Remembers how it looks for the list of all notes, and keeps its
     * name and picture with the note when they changed (a reforge, a recombobulator), written a few
     * seconds later so a menu that redraws many noted items writes once.
     */
    public static void seen(ItemStack stack, ItemNote note) {
        String uuid = note.uuid();
        if (LAST_DRAWN.get(uuid) == stack) return;
        LAST_DRAWN.put(uuid, stack);
        ItemStack known = SEEN.get(uuid);
        if (known != null && ItemStack.matches(known, stack)) return;
        SEEN.put(uuid, stack.copyWithCount(1));
        ItemNote.Item item = describe(stack);
        // Without the registries at hand the stack could not be written; keep the one there is.
        if (item.stack() == null && note.item().stack() != null) {
            item = new ItemNote.Item(item.id(), item.name(), note.item().stack());
        }
        if (item.equals(note.item())) return;
        Map<String, ItemNote> next = new LinkedHashMap<>(notes);
        next.put(uuid, note.withItem(item));
        replace(next);
        if (dirtySince == 0) dirtySince = System.currentTimeMillis();
    }

    /** What a note keeps of its item: the SkyBlock id, the name with its colors, and the stack itself. */
    public static ItemNote.Item describe(ItemStack stack) {
        return new ItemNote.Item(ItemData.id(stack), legacy(stack.getHoverName()), encode(stack));
    }

    /**
     * The item to draw for a note in the list: as it was seen this session, or as the file kept it
     * once the game can read that back (in a world); EMPTY when neither is at hand.
     */
    public static ItemStack icon(ItemNote note) {
        ItemStack seen = SEEN.get(note.uuid());
        if (seen != null) return seen;
        JsonElement stored = note.item().stack();
        if (stored == null) return ItemStack.EMPTY;
        ItemStack cached = DECODED.get(note);
        if (cached != null) return cached;
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        // No registries before a world, and items have no components to build from on the title screen.
        if (connection == null || !Items.STONE.builtInRegistryHolder().areComponentsBound()) return ItemStack.EMPTY;
        RegistryOps<JsonElement> ops = connection.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        ItemStack decoded = ItemStack.OPTIONAL_CODEC.parse(ops, stored).result().orElse(ItemStack.EMPTY);
        DECODED.put(note, decoded);
        return decoded;
    }

    private static JsonElement encode(ItemStack stack) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return null;
        try {
            RegistryOps<JsonElement> ops = connection.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            JsonElement json = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack.copyWithCount(1)).result().orElse(null);
            return json != null && json.isJsonObject() ? json : null;
        } catch (RuntimeException e) {
            AlpakaAddons.LOGGER.debug("Could not keep the look of a noted item", e);
            return null;
        }
    }

    /**
     * The name as a string with § codes, which keeps its colors in a file and draws as it was: a
     * code for each part's color and emphasis, the nearest legacy color for one in hex (as Chat
     * Copy writes them).
     */
    static String legacy(Component component) {
        StringBuilder out = new StringBuilder();
        component.visit((style, part) -> {
            if (part.isEmpty()) return Optional.empty();
            TextColor color = style.getColor();
            out.append(color == null ? ChatFormatting.RESET : nearest(color));
            if (style.isObfuscated()) out.append(ChatFormatting.OBFUSCATED);
            if (style.isBold()) out.append(ChatFormatting.BOLD);
            if (style.isStrikethrough()) out.append(ChatFormatting.STRIKETHROUGH);
            if (style.isUnderlined()) out.append(ChatFormatting.UNDERLINE);
            if (style.isItalic()) out.append(ChatFormatting.ITALIC);
            out.append(part);
            return Optional.empty();
        }, Style.EMPTY);
        String coded = out.toString();
        String reset = ChatFormatting.RESET.toString();
        return coded.startsWith(reset) ? coded.substring(reset.length()) : coded;
    }

    private static ChatFormatting nearest(TextColor color) {
        int rgb = color.getValue();
        ChatFormatting best = ChatFormatting.WHITE;
        long bestDistance = Long.MAX_VALUE;
        for (ChatFormatting format : ChatFormatting.values()) {
            // The sixteen colors come first in the enum, white last; after them the styles.
            if (format.ordinal() > ChatFormatting.WHITE.ordinal()) continue;
            int other = TextColor.fromLegacyFormat(format).getValue();
            if (other == rgb) return format;
            long dr = ((rgb >> 16) & 0xFF) - ((other >> 16) & 0xFF);
            long dg = ((rgb >> 8) & 0xFF) - ((other >> 8) & 0xFF);
            long db = (rgb & 0xFF) - (other & 0xFF);
            long distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = format;
            }
        }
        return best;
    }

    // ---- The file -------------------------------------------------------------------------------

    private static File file() {
        if (override != null) return override;
        return FabricLoader.getInstance().getConfigDir().resolve(DIR).resolve(FILE).toFile();
    }

    private static File backupFile() {
        File file = file();
        return new File(file.getAbsoluteFile().getParentFile(), file.getName() + ".bak");
    }

    /** For the screenshot tour: notes from a file of its own. */
    public static void useFile(File file) {
        flush();
        override = file;
        loaded = false;
        notes = Map.of();
        readFine = backedUp = writeBlocked = false;
        SEEN.clear();
        LAST_DRAWN.clear();
        DECODED.clear();
        version++;
        load();
    }

    static void load() {
        if (loaded) return;
        loaded = true;
        File file = file();
        try {
            String json = AtomicJsonFile.read(file);
            if (json == null) return;
            ItemNotesFile.Parsed parsed = ItemNotesFile.parse(json);
            replace(index(parsed.notes()));
            readFine = true;
            if (parsed.skipped() > 0) {
                AlpakaAddons.LOGGER.warn("Skipped {} damaged notes in {}", parsed.skipped(), file);
            }
        } catch (IOException | ItemNotesFile.Unreadable e) {
            AlpakaAddons.LOGGER.warn("Could not read {}", file, e);
            recover(file);
        }
    }

    /** The file could not be read: moved aside for recovery by hand, and the backup taken instead. */
    private static void recover(File file) {
        File aside = AtomicJsonFile.quarantine(file);
        if (aside == null) {
            writeBlocked = true;
            pendingNotice = Component.literal("Couldn't read your item notes (" + file.getName()
                    + "). Notes stay unsaved until the game restarts, so nothing is written over it.").withStyle(ChatFormatting.RED);
            return;
        }
        int restored = -1;
        File backup = backupFile();
        try {
            String json = AtomicJsonFile.read(backup);
            if (json != null) {
                ItemNotesFile.Parsed parsed = ItemNotesFile.parse(json);
                replace(index(parsed.notes()));
                restored = parsed.notes().size();
            }
        } catch (IOException | ItemNotesFile.Unreadable e) {
            AlpakaAddons.LOGGER.warn("Could not read the backup {} either", backup, e);
        }
        String kept = "It was kept as " + aside.getName() + " in config/" + DIR + ".";
        pendingNotice = restored >= 0
                ? Component.literal("Your item notes file was damaged, so the backup was loaded ("
                        + restored + (restored == 1 ? " note). " : " notes). ") + kept).withStyle(ChatFormatting.YELLOW)
                : Component.literal("Your item notes file was damaged and there was no backup. " + kept).withStyle(ChatFormatting.RED);
        // What the backup held is what the file holds from now on.
        if (restored >= 0) save();
    }

    private static Map<String, ItemNote> index(Collection<ItemNote> list) {
        Map<String, ItemNote> map = new LinkedHashMap<>();
        for (ItemNote note : list) map.put(note.uuid(), note);
        return map;
    }

    private static void save() {
        dirtySince = 0;
        if (writeBlocked) return;
        File file = file();
        // The file as it was when the session began, before anything was written over it.
        if (readFine && !backedUp && file.isFile()) {
            AtomicJsonFile.backup(file, backupFile());
        }
        backedUp = true;
        try {
            AtomicJsonFile.write(file, ItemNotesFile.serialize(notes.values()));
        } catch (IOException e) {
            AlpakaAddons.LOGGER.warn("Could not write {}", file, e);
        }
    }

    /** Writes what was seen of items when it waited long enough; says a word about the file once in a world. */
    static void tick(Minecraft client) {
        if (dirtySince != 0 && System.currentTimeMillis() - dirtySince >= SEEN_WRITE_DELAY_MS) save();
        if (pendingNotice != null && client.player != null) {
            AlpakaPrefix.send(pendingNotice);
            pendingNotice = null;
        }
    }

    /** Writes anything not yet on disk; on leaving a server and when the game closes. */
    static void flush() {
        if (dirtySince != 0) save();
    }

    /** Leaving a server: the stacks seen there belong to its registries, so they are let go. */
    static void leftServer() {
        flush();
        SEEN.clear();
        LAST_DRAWN.clear();
        DECODED.clear();
    }
}
