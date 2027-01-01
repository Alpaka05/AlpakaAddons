package net.alpaka.addons.features.resourcepack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerPackCacheTest {
    private static final String HASH = "0123456789abcdef0123456789abcdef01234567";

    @Test
    void packListSurvivesARoundTrip() {
        Map<UUID, String> packs = new LinkedHashMap<>();
        packs.put(UUID.randomUUID(), HASH);
        packs.put(UUID.randomUUID(), "fedcba9876543210fedcba9876543210fedcba98");
        assertEquals(packs, ServerPackCache.fromJson(ServerPackCache.toJson(packs)));
    }

    @Test
    void badEntriesAreDroppedAndTheRestKept() {
        UUID good = UUID.randomUUID();
        String json = "{\"packs\":[{\"id\":\"not-a-uuid\",\"hash\":\"" + HASH + "\"},"
                + "{\"id\":\"" + UUID.randomUUID() + "\",\"hash\":\"../../evil\"},"
                + "{\"id\":\"" + good + "\",\"hash\":\"" + HASH.toUpperCase() + "\"}]}";
        assertEquals(Map.of(good, HASH), ServerPackCache.fromJson(json));
    }

    @Test
    void brokenFileGivesAnEmptyList() {
        assertTrue(ServerPackCache.fromJson("{oops").isEmpty());
        assertTrue(ServerPackCache.fromJson("[]").isEmpty());
    }

    @Test
    void hashComesFromTheDownloadFileName() {
        assertEquals(HASH, ServerPackCache.hashOf(Path.of("downloads", "id", HASH)));
        assertNull(ServerPackCache.hashOf(Path.of("downloads", "id", "pack.zip")));
    }

    @Test
    void cachedPackMustMatchItsHash(@TempDir Path dir) throws IOException {
        Path pack = dir.resolve("pack");
        Files.writeString(pack, "abc");
        // SHA-1 of "abc".
        assertTrue(ServerPackCache.hasSha1(pack, "a9993e364706816aba3e25717850c26c9cd0d89d"));
        assertTrue(ServerPackCache.hasSha1(pack, "A9993E364706816ABA3E25717850C26C9CD0D89D"));
        assertFalse(ServerPackCache.hasSha1(pack, HASH), "a file put under another pack's hash is not that pack");
        assertFalse(ServerPackCache.hasSha1(dir.resolve("missing"), HASH));
    }

    @Test
    void onlyHypixelsOwnHostsCount() {
        assertTrue(ServerPackCache.isHypixelHost("mc.hypixel.net"));
        assertTrue(ServerPackCache.isHypixelHost("hypixel.net"));
        assertTrue(ServerPackCache.isHypixelHost("MC.Hypixel.NET:25565"));
        assertTrue(ServerPackCache.isHypixelHost("alpha.hypixel.net."));
        assertFalse(ServerPackCache.isHypixelHost("hypixel.net.example.com"));
        assertTrue(ServerPackCache.isAlphaHost("alpha.hypixel.net:25565"));
        assertFalse(ServerPackCache.isAlphaHost("play.hypixel.net"));
        assertFalse(ServerPackCache.isHypixelHost("fakehypixel.net"));
        assertFalse(ServerPackCache.isHypixelHost("play.example.com"));
    }
}
