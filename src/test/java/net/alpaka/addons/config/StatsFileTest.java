package net.alpaka.addons.config;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a save of the slayer record treats a file it finds damaged or can't read. */
class StatsFileTest {
    @TempDir
    Path dir;

    @Test
    void aDamagedFileIsKeptAsideBeforeTheRecordIsWritten() throws IOException {
        Path file = dir.resolve("alpaka-stats.json");
        Files.writeString(file, "{\"accounts\": {\"a\": ", StandardCharsets.UTF_8);

        AlpakaStats.writeMerged(file.toFile(), new AlpakaStats(), "a");

        try (var files = Files.list(dir)) {
            Path aside = files.filter(f -> f.getFileName().toString().contains(".corrupt-")).findFirst().orElseThrow();
            assertEquals("{\"accounts\": {\"a\": ", Files.readString(aside), "the damaged copy is kept as it was");
        }
        assertTrue(JsonParser.parseString(Files.readString(file)).isJsonObject(), "the record took its place");
    }

    @Test
    void aFileWithBytesThatAreNoUtf8IsKeptAsideLikeAnyDamage() throws IOException {
        Path file = dir.resolve("alpaka-stats.json");
        byte[] bytes = {'{', '"', 'a', '"', ':', '"', (byte) 0xE4, '"', '}'};
        Files.write(file, bytes);

        AlpakaStats.writeMerged(file.toFile(), new AlpakaStats(), "a");

        try (var files = Files.list(dir)) {
            Path aside = files.filter(f -> f.getFileName().toString().contains(".corrupt-")).findFirst().orElseThrow();
            org.junit.jupiter.api.Assertions.assertArrayEquals(bytes, Files.readAllBytes(aside));
        }
        assertTrue(JsonParser.parseString(Files.readString(file)).isJsonObject());
    }

    @Test
    void aFileThatCannotBeReadIsNotWrittenOver() throws IOException {
        // A folder where the file should be: it is there, but reading it fails like a locked file.
        Path file = dir.resolve("alpaka-stats.json");
        Files.createDirectory(file);

        assertThrows(IOException.class, () -> AlpakaStats.writeMerged(file.toFile(), new AlpakaStats(), "a"));
        assertTrue(Files.isDirectory(file), "left where it was");
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().contains(".corrupt-")), "not moved aside");
        }
    }

    @Test
    void aDamagedFileIsNotReplacedWhileTheBackupCannotBeRead() throws IOException {
        Path file = dir.resolve("alpaka-stats.json");
        Files.writeString(file, "{\"accounts\": {\"a\": ", StandardCharsets.UTF_8);
        // The backup there but unreadable, like one a sync tool holds locked.
        Files.createDirectory(dir.resolve("alpaka-stats.json.bak"));

        assertThrows(IOException.class, () -> AlpakaStats.writeMerged(file.toFile(), new AlpakaStats(), "a"));
        assertEquals("{\"accounts\": {\"a\": ", Files.readString(file), "left as it was");
        assertTrue(Files.isDirectory(dir.resolve("alpaka-stats.json.bak")), "backup untouched");
    }

    @Test
    void nullsWhereMapsBelongAreReadAsEmpty() throws IOException {
        Path file = dir.resolve("alpaka-stats.json");
        Files.writeString(file, "{\"accounts\": {\"a\": {\"profiles\": {\"p\": {\"slayerBossMap\": null}, \"q\": null}}, \"b\": null}}",
                StandardCharsets.UTF_8);

        AlpakaStats.writeMerged(file.toFile(), new AlpakaStats(), "a");

        var written = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var profile = written.getAsJsonObject("accounts").getAsJsonObject("a").getAsJsonObject("profiles").getAsJsonObject("p");
        assertTrue(profile.get("slayerBossMap").isJsonObject(), "a null map is read as an empty one");
    }

    @Test
    void aFileThatReadsIsMergedNotMovedAside() throws IOException {
        Path file = dir.resolve("alpaka-stats.json");
        Files.writeString(file, "{\"accounts\": {}}", StandardCharsets.UTF_8);
        AlpakaStats.writeMerged(file.toFile(), new AlpakaStats(), "a");
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().contains(".corrupt-")));
        }
        File backup = dir.resolve("alpaka-stats.json.bak").toFile();
        assertTrue(backup.isFile(), "a copy that parsed becomes the backup");
    }
}
