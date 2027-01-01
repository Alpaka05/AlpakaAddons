package net.alpaka.addons.features.soundtrack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.alpaka.addons.client.gui.ConfigTree;
import net.alpaka.addons.features.waypoints.Islands;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedInputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class IslandSoundtrackTest {

    private static final Path SOUNDS_DIR = Path.of("src/main/resources/assets/alpaka/sounds/soundtrack");
    private static final Path SOUNDS_JSON = Path.of("src/main/resources/assets/alpaka/sounds.json");

    @Test
    void everySkyblockIslandHasABuiltinTrackAndValidVorbisAsset() throws Exception {
        List<String> allIslands = Islands.getNames();
        assertEquals(24, allIslands.size(), "Expected all 24 known SkyBlock islands");
        for (String island : allIslands) {
            SoundtrackCatalog.TrackDef def = SoundtrackCatalog.byIslandName(island);
            assertNotNull(def, "Missing SoundtrackCatalog entry for island: " + island);
            assertEquals(island, def.displayName());
        }

        JsonObject soundsJson = JsonParser.parseString(Files.readString(SOUNDS_JSON)).getAsJsonObject();
        for (SoundtrackCatalog.TrackDef def : SoundtrackCatalog.all()) {
            Path ogg = SOUNDS_DIR.resolve(def.slug() + ".ogg");
            assertTrue(Files.isRegularFile(ogg), "Missing OGG asset: " + ogg);
            String err = SoundtrackLibrary.validateOggFile(ogg);
            assertNull(err, "OGG asset failed JOrbis validation (" + ogg + "): " + err);

            String eventKey = "soundtrack_" + def.slug();
            assertTrue(soundsJson.has(eventKey), "Missing sounds.json entry: " + eventKey);
            JsonObject soundObj = soundsJson.getAsJsonObject(eventKey)
                    .getAsJsonArray("sounds").get(0).getAsJsonObject();
            assertEquals("alpaka:soundtrack/" + def.slug(), soundObj.get("name").getAsString());
            assertTrue(soundObj.get("stream").getAsBoolean(), eventKey + " must have stream=true");
        }
    }

    @Test
    void equalPowerCrossfadeKeepsConstantEnergyAndHandlesPartialGain() {
        assertEquals(0.0f, SoundtrackPlayer.equalPowerFadeIn(0.0f), 1e-5f);
        assertEquals(1.0f, SoundtrackPlayer.equalPowerFadeIn(1.0f), 1e-5f);
        assertEquals(1.0f, SoundtrackPlayer.equalPowerFadeOut(0.0f), 1e-5f);
        assertEquals(0.0f, SoundtrackPlayer.equalPowerFadeOut(1.0f), 1e-5f);

        for (int i = 0; i <= 20; i++) {
            float t = i / 20.0f;
            float in = SoundtrackPlayer.equalPowerFadeIn(t);
            float out = SoundtrackPlayer.equalPowerFadeOut(t);
            assertEquals(1.0f, in * in + out * out, 1e-4f, "Energy must stay constant at t=" + t);
        }

        // Partial fade-in (re-promoting a fading deck from 0.4 -> 1.0) and clamped out-of-range progress.
        assertEquals(0.4f, SoundtrackPlayer.computeDeckGain(0.4f, 1.0f, -0.2f, false), 1e-5f);
        assertEquals(1.0f, SoundtrackPlayer.computeDeckGain(0.4f, 1.0f, 1.5f, false), 1e-5f);
        assertTrue(SoundtrackPlayer.computeDeckGain(0.4f, 1.0f, 0.5f, false) > 0.7f);
        assertEquals(0.0f, SoundtrackPlayer.computeDeckGain(0.6f, 0.0f, 1.0f, true), 1e-5f);
    }

    @Test
    void resolverEnforcesPriorityHysteresisAndWarpIsolation(@TempDir Path tempDir) throws Exception {
        Path customHub = tempDir.resolve("my_hub.ogg");
        Path customZone = tempDir.resolve("zone_dragons_nest.ogg");
        Path customBlaze = tempDir.resolve("boss_slayer_blaze.ogg");
        Path customF7 = tempDir.resolve("boss_dungeon_f7.ogg");
        Files.writeString(customHub, "stub");
        Files.writeString(customZone, "stub");
        Files.writeString(customBlaze, "stub");
        Files.writeString(customF7, "stub");

        Map<String, Path> files = Map.of(
                "my_hub.ogg", customHub,
                "zone_dragons_nest.ogg", customZone,
                "boss_slayer_blaze.ogg", customBlaze,
                "boss_dungeon_f7.ogg", customF7
        );
        SoundtrackResolver resolver = new SoundtrackResolver(new SoundtrackResolver.FileLookup() {
            @Override
            public Path resolveFile(String fileName) { return files.get(fileName); }
            @Override
            public Path resolveDropIn(String stem) { return files.get(stem + ".ogg"); }
        });

        Map<String, String> overrides = new HashMap<>();
        overrides.put("hub", "my_hub.ogg");

        // 1. Explicit island override wins over built-in
        var hub = resolver.resolve(ctx(true, true, true, true, 1, "Hub", true, "Village", null, null, null, null, overrides, 1000));
        assertNotNull(hub);
        assertEquals(SoundtrackResolver.SourceKind.LOCAL_FILE, hub.kind());
        assertEquals(customHub, hub.localPath());

        // 2. While tab list is settling after a warp, hold previous automatic island track
        var settling = resolver.resolve(ctx(true, true, true, true, 2, "", false, "", null, null, null, null, overrides, 1200));
        assertNotNull(settling);
        assertEquals(customHub, settling.localPath());

        // 3. Arriving in The End resolves built-in Void Horizon; zone hysteresis waits ZONE_SETTLE_MS
        var endEarly = resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "Dragon's Nest", null, null, null, null, overrides, 1300));
        assertNotNull(endEarly);
        assertEquals("the_end", endEarly.builtinSlug());

        var endSettled = resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "Dragon's Nest", null, null, null, null, overrides, 1300 + SoundtrackResolver.ZONE_SETTLE_MS));
        assertNotNull(endSettled);
        assertEquals(customZone, endSettled.localPath());

        // 4. Dungeon boss > Slayer boss > World boss priority, plus specific boss_dungeon_f7.ogg
        var dungeonBoss = resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "Dragon's Nest", "F7", "blaze", "dragon", null, overrides, 2800));
        assertNotNull(dungeonBoss);
        assertEquals(customF7, dungeonBoss.localPath());

        // 5. Slayer boss overrides zone and matches specific boss_slayer_blaze.ogg
        var boss = resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "Dragon's Nest", null, "blaze", null, null, overrides, 3000));
        assertNotNull(boss);
        assertEquals(customBlaze, boss.localPath());

        // 6. Zone hysteresis keeps advancing during boss fight: leaving Dragon's Nest mid-fight settles to The End
        resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "The End", null, "blaze", null, null, overrides, 3200));
        resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "The End", null, "blaze", null, null, overrides, 4100));
        // After boss ends and BOSS_HOLD_MS passes, returns directly to The End (NOT stale Dragon's Nest)
        var afterFight = resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "The End", null, null, null, null, overrides, 4100 + SoundtrackResolver.BOSS_HOLD_MS + 10));
        assertNotNull(afterFight);
        assertEquals("the_end", afterFight.builtinSlug());

        // 7. Warping away mid-boss NEVER holds the boss track while the new world settles
        resolver.resolve(ctx(true, true, true, true, 2, "The End", true, "The End", null, "blaze", null, null, overrides, 9000));
        var warpFromBoss = resolver.resolve(ctx(true, true, true, true, 3, "", false, "", null, null, null, null, overrides, 9100));
        assertNotNull(warpFromBoss);
        assertEquals("the_end", warpFromBoss.builtinSlug(), "Must not carry boss music across a world warp");

        // 8. Preview overrides even when master toggle is off and outside SkyBlock; invalid preview returns null
        var preview = resolver.resolve(ctx(false, true, true, false, 3, "", false, "", null, null, null, "crimson_isle", overrides, 9500));
        assertNotNull(preview);
        assertEquals("crimson_isle", preview.builtinSlug());
        assertNull(resolver.previewTrackFor("nonexistent_track_xyz", overrides, true));
    }

    @Test
    void resolverHandlesMuteBuiltinOffAndCaseInsensitiveZones(@TempDir Path tempDir) throws Exception {
        Path dropInHub = tempDir.resolve("hub.ogg");
        Path zoneFile = tempDir.resolve("custom_zone.ogg");
        Files.writeString(dropInHub, "stub");
        Files.writeString(zoneFile, "stub");

        SoundtrackResolver resolver = new SoundtrackResolver(new SoundtrackResolver.FileLookup() {
            @Override
            public Path resolveFile(String fileName) {
                return "custom_zone.ogg".equals(fileName) ? zoneFile : null;
            }
            @Override
            public Path resolveDropIn(String stem) {
                return "hub".equals(stem) ? dropInHub : null;
            }
        });

        Map<String, String> overrides = new HashMap<>();

        // @builtin forces built-in track over drop-in hub.ogg
        overrides.put("hub", SoundtrackLibrary.VALUE_BUILTIN);
        var forcedBuiltin = resolver.resolve(ctx(true, true, true, true, 1, "Hub", true, "", null, null, null, null, overrides, 1000));
        assertNotNull(forcedBuiltin);
        assertEquals(SoundtrackResolver.SourceKind.BUILTIN, forcedBuiltin.kind());
        assertFalse(resolver.wasExplicitlyMuted());

        // @muted island returns null and sets wasExplicitlyMuted=true
        overrides.put("hub", SoundtrackLibrary.VALUE_MUTED);
        assertNull(resolver.resolve(ctx(true, true, true, true, 1, "Hub", true, "", null, null, null, null, overrides, 1100)));
        assertTrue(resolver.wasExplicitlyMuted());

        // useBuiltin=false without a local file returns null and does NOT flag explicit mute (yields to vanilla);
        // preview also respects useBuiltin=false when no local file exists (e.g. after deleting a local file).
        overrides.clear();
        assertNull(resolver.resolve(ctx(true, false, true, true, 1, "Garden", true, "", null, null, null, null, overrides, 1200)));
        assertFalse(resolver.wasExplicitlyMuted());
        assertNull(resolver.previewTrackFor("garden", overrides, false));
        assertNotNull(resolver.previewTrackFor("hub", overrides, false));

        // bossMusicEnabled=false ignores active boss triggers
        var noBoss = resolver.resolve(ctx(true, true, false, true, 1, "Garden", true, "", null, "blaze", "dragon", null, overrides, 1300));
        assertNotNull(noBoss);
        assertEquals("garden", noBoss.builtinSlug());

        // Muted boss falls back to island track cleanly
        overrides.put(SoundtrackCatalog.SLUG_BOSS_SLAYER, SoundtrackLibrary.VALUE_MUTED);
        var mutedBoss = resolver.resolve(ctx(true, true, true, true, 1, "Garden", true, "", null, "blaze", null, null, overrides, 1400));
        assertNotNull(mutedBoss);
        assertEquals("garden", mutedBoss.builtinSlug());

        // Case-insensitive and slug-fallback explicit zone override ("zone:dragons nest" matches "Dragon's Nest")
        overrides.put("zone:crystal nucleus", "custom_zone.ogg");
        resolver.resolve(ctx(true, true, true, true, 1, "Crystal Hollows", true, "Crystal Nucleus", null, null, null, null, overrides, 2000));
        var zoneMatch = resolver.resolve(ctx(true, true, true, true, 1, "Crystal Hollows", true, "Crystal Nucleus", null, null, null, null, overrides, 2000 + SoundtrackResolver.ZONE_SETTLE_MS));
        assertNotNull(zoneMatch);
        assertEquals(zoneFile, zoneMatch.localPath());

        overrides.put("zone:dragons nest", "custom_zone.ogg");
        resolver.resolve(ctx(true, true, true, true, 1, "The End", true, "Dragon's Nest", null, null, null, null, overrides, 3000));
        var slugZoneMatch = resolver.resolve(ctx(true, true, true, true, 1, "The End", true, "Dragon's Nest", null, null, null, null, overrides, 3000 + SoundtrackResolver.ZONE_SETTLE_MS));
        assertNotNull(slugZoneMatch);
        assertEquals(zoneFile, slugZoneMatch.localPath());

        // Muted zone silences instead of falling back to island
        overrides.put("zone:dragons nest", SoundtrackLibrary.VALUE_MUTED);
        assertNull(resolver.resolve(ctx(true, true, true, true, 1, "The End", true, "Dragon's Nest", null, null, null, null, overrides, 4000)));
        assertTrue(resolver.wasExplicitlyMuted());
    }

    @Test
    void localFileSafetyValidationDropInFilteringAndEofLooping(@TempDir Path tempDir) throws Exception {
        assertTrue(SoundtrackLibrary.isSafeOggFileName("hub.ogg"));
        assertFalse(SoundtrackLibrary.isSafeOggFileName("../hub.ogg"));
        assertFalse(SoundtrackLibrary.isSafeOggFileName("sub/hub.ogg"));
        assertFalse(SoundtrackLibrary.isSafeOggFileName("hub.mp3"));
        assertNull(SoundtrackLibrary.safeResolve(tempDir, "../escape.ogg"));
        assertEquals("foo_bar.ogg", SoundtrackLibrary.sanitizeImportName("foo/bar"));

        // Mono and stereo formats are supported; 3-channel surround is rejected for OpenAL safety
        assertTrue(SoundtrackLibrary.isSupportedFormat(new AudioFormat(44100f, 16, 1, true, false)));
        assertTrue(SoundtrackLibrary.isSupportedFormat(new AudioFormat(44100f, 16, 2, true, false)));
        assertFalse(SoundtrackLibrary.isSupportedFormat(new AudioFormat(44100f, 16, 3, true, false)));

        // Folder scan rejects corrupt drop-ins while exposing valid ones
        Path validOgg = SOUNDS_DIR.resolve("boss_slayer.ogg");
        Path copiedValid = tempDir.resolve("hub.ogg");
        Path corruptDropIn = tempDir.resolve("garden.ogg");
        Files.copy(validOgg, copiedValid);
        Files.writeString(corruptDropIn, "not a real ogg vorbis file..............................................");

        SoundtrackLibrary.setFolderOverrideForTest(tempDir);
        try {
            List<String> valid = SoundtrackLibrary.rescanNow();
            assertEquals(List.of("hub.ogg"), valid);
            assertNotNull(SoundtrackLibrary.resolveDropIn("hub"));
            assertNull(SoundtrackLibrary.resolveDropIn("garden"), "Corrupt drop-in must never be returned");
            assertNotNull(SoundtrackLibrary.invalidReasonForDropIn("garden"));

            // Non-local identifiers return null from resolveLocalStream
            assertNull(SoundtrackLibrary.resolveLocalStream(Identifier.parse("minecraft:sounds/music/game/calm1.ogg"), true));

            // Unique target numbering
            assertEquals("hub (2).ogg", SoundtrackLibrary.uniqueTarget(tempDir, "hub.ogg").getFileName().toString());

            // Registered handle streams and closes cleanly on cancel
            SoundtrackLibrary.LocalHandle handle = SoundtrackLibrary.registerLocalSoundLocation(copiedValid);
            CompletableFuture<AudioStream> future = SoundtrackLibrary.resolveLocalStream(handle.streamPath(), true);
            assertNotNull(future);
            try (AudioStream s = future.join()) {
                assertNotNull(s.getFormat());
                ByteBuffer b = s.read(4096);
                assertNotNull(b);
                assertTrue(b.hasRemaining());
            }
            SoundtrackLibrary.cancelLocalHandle(handle.streamPath());

            // Missing file marks LocalTicket failed so SoundtrackPlayer can drop the dead channel
            SoundtrackLibrary.LocalHandle missingHandle = SoundtrackLibrary.registerLocalSoundLocation(tempDir.resolve("missing.ogg"));
            CompletableFuture<AudioStream> missingFuture = SoundtrackLibrary.resolveLocalStream(missingHandle.streamPath(), true);
            assertNotNull(missingFuture);
            assertThrows(Exception.class, missingFuture::join);
            assertTrue(SoundtrackLibrary.hasLocalHandleFailed(missingHandle.streamPath()));
            SoundtrackLibrary.cancelLocalHandle(missingHandle.streamPath());
            // Deleting a previewed local .ogg invalidates the preview even if built-in fallback is enabled
            SoundtrackResolver liveResolver = new SoundtrackResolver();
            var beforeDelete = liveResolver.previewTrackFor("hub", Map.of(), true);
            assertNotNull(beforeDelete);
            assertEquals(SoundtrackResolver.SourceKind.LOCAL_FILE, beforeDelete.kind());
            assertTrue(IslandSoundtrackFeature.isPreviewStillValid(beforeDelete, beforeDelete.localPath()));
            Files.delete(copiedValid);
            SoundtrackLibrary.rescanNow();
            var afterDeleteWithBuiltin = liveResolver.previewTrackFor("hub", Map.of(), true);
            assertNotNull(afterDeleteWithBuiltin);
            assertEquals(SoundtrackResolver.SourceKind.BUILTIN, afterDeleteWithBuiltin.kind());
            assertFalse(IslandSoundtrackFeature.isPreviewStillValid(afterDeleteWithBuiltin, beforeDelete.localPath()),
                    "Preview started on a local file must stop instead of silently switching to built-in when deleted");
            assertNull(liveResolver.previewTrackFor("hub", Map.of(), false));
        } finally {
            SoundtrackLibrary.setFolderOverrideForTest(null);
        }

        // Exercise actual EOF reopen in LoopingFileAudioStream using a short real OGG from assets
        Path shortOgg = Path.of("src/main/resources/assets/alpaka/sounds/button_click.ogg");
        Path tempCopy = tempDir.resolve("loop_test.ogg");
        Files.copy(shortOgg, tempCopy);
        long singlePassBytes = 0;
        try (JOrbisAudioStream once = new JOrbisAudioStream(new BufferedInputStream(Files.newInputStream(tempCopy)))) {
            while (true) {
                ByteBuffer b = once.read(4096);
                if (b == null || !b.hasRemaining()) break;
                singlePassBytes += b.remaining();
            }
        }
        assertTrue(singlePassBytes > 0);

        long loopedBytes = 0;
        try (LoopingFileAudioStream looping = new LoopingFileAudioStream(tempCopy, true)) {
            AudioFormat fmt = looping.getFormat();
            assertNotNull(fmt);
            // Read more than 2 full passes to prove EOF close-and-reopen works seamlessly.
            while (loopedBytes <= singlePassBytes * 2) {
                ByteBuffer chunk = looping.read(4096);
                assertNotNull(chunk, "Looping stream must reopen at EOF");
                assertTrue(chunk.hasRemaining());
                loopedBytes += chunk.remaining();
            }
            // Delete the file while playing; next EOF must degrade gracefully to null (no NPE).
            Files.delete(tempCopy);
            ByteBuffer afterDelete = null;
            for (int guard = 0; guard < 200; guard++) {
                afterDelete = looping.read(4096);
                if (afterDelete == null) break;
            }
            assertNull(afterDelete, "Deleted file at EOF must return null cleanly");
            assertEquals(fmt, looping.getFormat(), "getFormat() must remain safe after close");
            assertNull(looping.read(4096), "read() after close must return null, never a heap buffer");
        }
    }

    @Test
    void sidebarZoneAndWorldBossMatchersWork() {
        assertEquals("Dragon's Nest", SoundtrackResolver.parseSidebarZone(List.of("SKYBLOCK", "⏣ Dragon's Nest", "Purse: 100")));
        assertEquals("Wizard Tower", SoundtrackResolver.parseSidebarZone(List.of("RIFT", "ф Wizard Tower")));
        assertEquals("dragon", SoundtrackResolver.matchWorldBoss(List.of("Superior Dragon")));
        assertEquals("arachne", SoundtrackResolver.matchWorldBoss(List.of("Arachne Keeper")));
        // Kuudra keeps its dedicated kuudra.ogg island track rather than boss_world
        assertNull(SoundtrackResolver.matchWorldBoss(List.of("Kuudra")));
        assertNull(SoundtrackResolver.matchWorldBoss(List.of("Dragon NPC")));
        assertNull(SoundtrackResolver.matchWorldBoss(List.of("Jerry Event")));
    }

    @Test
    void islandSoundtrackIsPlacedInGeneralSoundsSection() {
        ConfigTree.Feature found = null;
        String sectionTitle = null;
        for (ConfigTree.Group group : ConfigTree.groups()) {
            for (ConfigTree.Section section : group.sections) {
                for (ConfigTree.Feature feature : section.features) {
                    if (feature.master != null && "island_soundtrack".equals(feature.master.getId())) {
                        found = feature;
                        sectionTitle = section.title;
                    }
                }
            }
        }
        assertNotNull(found, "island_soundtrack must be a feature in ConfigTree");
        assertEquals("Sounds", sectionTitle, "island_soundtrack must live in the Sounds tab");
        assertTrue(found.settings.size() >= 6, "Expected volume, crossfade, toggles, manage, and folder settings");
    }

    private static SoundtrackResolver.Context ctx(
            boolean enabled, boolean useBuiltin, boolean bossMusic, boolean onSkyblock,
            int worldGen, String island, boolean islandKnown, String zone,
            String dungeonFloor, String slayerType, String worldBoss, String preview,
            Map<String, String> overrides, long nowMs
    ) {
        return new SoundtrackResolver.Context(
                enabled, useBuiltin, bossMusic, onSkyblock, worldGen,
                island, islandKnown, zone, dungeonFloor, slayerType, worldBoss,
                preview, overrides, nowMs
        );
    }
}
