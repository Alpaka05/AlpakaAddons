package net.alpaka.addons.features.profile;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProfileCacheFailedWriteTest {
    private static final String ME = "8f16f5a695d3468392aed51c1a5bb037";

    @TempDir
    Path dir;

    @Test
    void aFailedWriteLeavesNoTempFile() throws Exception {
        // A folder where the file goes, with something in it: the move over it fails.
        Path blocked = dir.resolve(ME + ".json.gz");
        Files.createDirectories(blocked);
        Files.writeString(blocked.resolve("keep"), "x");
        ProfileCache.write(dir, ME, JsonParser.parseString("{\"profile\": {\"member\": {}}}")).join();
        try (var files = Files.list(dir)) {
            assertEquals(java.util.List.of(blocked), files.toList());
        }
    }
}
