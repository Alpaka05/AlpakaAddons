package net.alpaka.addons.features.breakreminder;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The clock's file: what goes in comes back, and a broken or old file never stops the game. */
class BreakReminderStoreTest {

    @TempDir
    Path dir;

    @Test
    void whatIsSavedComesBack() {
        BreakClock.Saved saved = new BreakClock.Saved();
        saved.day = "2026-12-15";
        saved.playedTodayMs = 4_200_000L;
        saved.breaksToday = 2;
        saved.sinceBreakMs = 1_800_000L;
        saved.breakAnchorMs = 600_000L;
        saved.snoozeUntilMs = 2_400_000L;
        saved.sinceEyesMs = 300_000L;
        saved.sinceDrinkMs = 900_000L;
        saved.lastInputAt = 1_797_000_000_000L;
        saved.breakCounted = true;

        File file = dir.resolve("clock.json").toFile();
        BreakReminderStore.save(file, saved);
        BreakClock.Saved back = BreakReminderStore.load(file);

        assertNotNull(back);
        assertEquals(BreakReminderStore.toJson(saved), BreakReminderStore.toJson(back));
    }

    @Test
    void anOlderFileKeepsTheDefaultsForWhatItLacks() {
        BreakClock.Saved saved = BreakReminderStore.parse("{\"day\": \"2026-12-15\", \"breaksToday\": 3}");
        assertEquals(3, saved.breaksToday);
        assertEquals(-1L, saved.snoozeUntilMs, "no snooze, not a snooze at 0");
        assertEquals(0L, saved.lastInputAt);
        assertFalse(saved.breakCounted);
    }

    @Test
    void textThatIsNoClockIsRefused() {
        assertThrows(Exception.class, () -> BreakReminderStore.parse("not json {"));
        assertThrows(Exception.class, () -> BreakReminderStore.parse("[1, 2, 3]"));
        assertThrows(Exception.class, () -> BreakReminderStore.parse("null"));
        assertThrows(Exception.class, () -> BreakReminderStore.parse("{\"breaksToday\": \"many\"}"));
    }

    @Test
    void noFileIsAFreshStart() {
        assertNull(BreakReminderStore.load(dir.resolve("missing.json").toFile()));
    }

    @Test
    void aBrokenFileIsMovedAsideAndTheClockStartsFresh() throws IOException {
        File file = dir.resolve("clock.json").toFile();
        Files.writeString(file.toPath(), "{\"day\": \"2026-12-15\", \"playedTo", StandardCharsets.UTF_8);

        assertNull(BreakReminderStore.load(file));
        assertFalse(file.exists(), "the broken file is out of the way of the next save");
        File[] aside = dir.toFile().listFiles((d, name) -> name.startsWith("clock.json.corrupt-"));
        assertNotNull(aside);
        assertEquals(1, aside.length, "and kept, for a look by hand");

        // A fresh clock from nothing still works and saves over the place the file was.
        BreakClock clock = BreakClock.restore(null, ZoneOffset.UTC, 1_797_000_000_000L);
        BreakReminderStore.save(file, clock.save());
        assertTrue(file.exists());
        assertNotNull(BreakReminderStore.load(file));
    }
}
