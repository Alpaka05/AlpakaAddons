package net.alpaka.addons.features.breakreminder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;

/**
 * The Break Reminder's clock on disk, in {@code config/alpaka-break-reminder/clock.json}: today's
 * play time and breaks, the play since the last break, and when the player last did anything, so
 * a restart neither forgets nor invents a break.
 *
 * Kept out of the settings file, which a reset of all settings would take with it. A file that
 * cannot be read is moved aside and the clock starts fresh, which costs at most a day's statistic.
 */
final class BreakReminderStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private BreakReminderStore() {
    }

    static File file() {
        return FabricLoader.getInstance().getConfigDir().resolve("alpaka-break-reminder").resolve("clock.json").toFile();
    }

    /** What the file holds, or null when there is none or it cannot be read. */
    static BreakClock.Saved load(File file) {
        try {
            String json = AtomicJsonFile.read(file);
            return json == null ? null : parse(json);
        } catch (Exception e) {
            File aside = AtomicJsonFile.quarantine(file);
            AlpakaAddons.LOGGER.warn("Could not read the Break Reminder's clock; the file was moved to {}", aside, e);
            return null;
        }
    }

    /**
     * The saved clock in {@code json}. Throws for text that is not a JSON object of the right shape;
     * fields it does not have keep their defaults, and {@link BreakClock#restore} checks the values.
     */
    static BreakClock.Saved parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        BreakClock.Saved saved = GSON.fromJson(root, BreakClock.Saved.class);
        if (saved == null) throw new IllegalArgumentException("empty");
        return saved;
    }

    static String toJson(BreakClock.Saved saved) {
        return GSON.toJson(saved);
    }

    static void save(File file, BreakClock.Saved saved) {
        try {
            AtomicJsonFile.write(file, toJson(saved));
        } catch (Exception e) {
            AlpakaAddons.LOGGER.warn("Could not save the Break Reminder's clock", e);
        }
    }
}
