package net.alpaka.addons.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtomicJsonFileTest {
    @TempDir
    Path dir;

    @Test
    void writesReplacesAndLeavesNoTempFile() throws Exception {
        File file = dir.resolve("alpaka.json").toFile();
        AtomicJsonFile.write(file, "{\"a\":1}");
        AtomicJsonFile.write(file, "{\"a\":2}");
        assertEquals("{\"a\":2}", AtomicJsonFile.read(file));
        assertFalse(dir.resolve("alpaka.json.tmp").toFile().exists());
        assertArrayEquals(new String[] {"alpaka.json"}, dir.toFile().list(), "no temporary file of any name is left");
    }

    @Test
    void readingRemovesOnlyOldTempFilesOfAKilledWrite() throws Exception {
        File file = dir.resolve("alpaka.json").toFile();
        AtomicJsonFile.write(file, "{}");
        File stale = dir.resolve("alpaka.json.7f3a.tmp").toFile();
        File fresh = dir.resolve("alpaka.json.1b2c.tmp").toFile();
        File other = dir.resolve("alpaka.json.notes.tmp").toFile();
        for (File f : new File[] {stale, fresh, other}) assertTrue(f.createNewFile());
        assertTrue(stale.setLastModified(System.currentTimeMillis() - 120_000L));
        assertTrue(other.setLastModified(System.currentTimeMillis() - 120_000L));
        assertEquals("{}", AtomicJsonFile.read(file));
        assertFalse(stale.exists(), "a temporary file older than a minute is from a killed write");
        assertTrue(fresh.exists(), "a recent one may belong to a write still going on");
        assertTrue(other.exists(), "only names write() makes are touched");
    }

    @Test
    void bytesThatAreNoUtf8ReadAsReplacementCharactersInsteadOfFailing() throws Exception {
        // An editor that saved Latin-1, or a write cut off inside a character: the file is there and
        // readable, so it must not count as one that can't be read (which stops every save).
        File file = dir.resolve("alpaka.json").toFile();
        java.nio.file.Files.write(file.toPath(), new byte[] {'{', '"', 'a', '"', ':', '"', (byte) 0xC3, '(', '"', '}'});
        String text = AtomicJsonFile.read(file);
        assertEquals("{\"a\":\"\uFFFD(\"}", text);
    }

    @Test
    void missingFileReadsAsNull() throws Exception {
        assertNull(AtomicJsonFile.read(dir.resolve("absent.json").toFile()));
    }

    @Test
    void quarantineMovesTheFileAside() throws Exception {
        File file = dir.resolve("alpaka.json").toFile();
        AtomicJsonFile.write(file, "");
        File aside = AtomicJsonFile.quarantine(file);
        assertNotNull(aside);
        assertFalse(file.exists());
        assertTrue(aside.getName().startsWith("alpaka.json.corrupt-"));
    }

    @Test
    void createsMissingParentFolders() throws Exception {
        File file = dir.resolve("nested/deeper/alpaka-stats.json").toFile();
        AtomicJsonFile.write(file, "{}");
        assertEquals("{}", AtomicJsonFile.read(file));
    }
}
