package net.alpaka.addons.config;

import com.google.gson.JsonObject;
import net.alpaka.addons.features.slayer.SlayerType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loading the settings file: what an unusable value, an old layout or a damaged file turns into. */
class AlpakaConfigLoadTest {
    private static final int OLD_GOLD = 0xFFE5B849;
    private static final int TEAL = 0xFF29B6B2;

    @TempDir
    Path dir;

    private AlpakaConfig.ConfigStore store() {
        return new AlpakaConfig.ConfigStore(dir.resolve("alpaka.json").toFile(), dir.resolve("alpaka.json.bak").toFile());
    }

    private AlpakaConfig load(String json) throws IOException {
        Files.writeString(dir.resolve("alpaka.json"), json, StandardCharsets.UTF_8);
        AlpakaConfig.load(store());
        return AlpakaConfig.instance;
    }

    private String saved() throws IOException {
        return Files.readString(dir.resolve("alpaka.json"), StandardCharsets.UTF_8);
    }

    @Test
    void aFreshInstallGetsDefaultsAndAFileOfTheCurrentLayout() throws IOException {
        AlpakaConfig.load(store());

        assertFalse(AlpakaConfig.existedAtStart());
        assertEquals(AlpakaConfig.CONFIG_VERSION, AlpakaConfig.instance.configVersion);
        assertTrue(saved().contains("\"configVersion\": " + AlpakaConfig.CONFIG_VERSION));
    }

    @Test
    void chromaSwitchesMoveIntoTheColorPickers() throws IOException {
        AlpakaConfig config = load("{\"configVersion\": " + AlpakaConfig.CONFIG_VERSION
                + ", \"blockChromaEnabled\": true, \"blockChromaSpeed\": 1.5"
                + ", \"chromaHatRainbow\": true, \"chromaHatSpeed\": 2.0"
                + ", \"nameTagColorMode\": 1, \"nameTagAnimationSpeed\": 2.0}");

        assertTrue(config.blockOutlineChroma.enabled);
        assertTrue(config.blockFillChroma.enabled);
        assertEquals(1.5f, config.blockFillChroma.speed);
        assertTrue(config.chromaHatChroma.enabled);
        assertEquals(1.0f, config.chromaHatChroma.speed);
        assertEquals(1, config.nameTagColorEffect);
        assertTrue(config.nameTagChroma.enabled);
        assertEquals(0.48f, config.nameTagChroma.speed, 1e-6f);
        assertNull(config.blockChromaEnabled);
        assertNull(config.chromaHatRainbow);
        assertNull(config.nameTagColorMode);
        assertFalse(saved().contains("blockChromaEnabled"), "the old switches are not written back");
    }

    @Test
    void oldNameTagEffectsKeepTheirLook() throws IOException {
        assertEquals(0, load("{\"nameTagColorMode\": 0}").nameTagColorEffect);
        AlpakaConfig gradient = load("{\"nameTagColorMode\": 2}");
        assertEquals(1, gradient.nameTagColorEffect);
        assertFalse(gradient.nameTagChroma.enabled);
        assertEquals(2, load("{\"nameTagColorMode\": 3}").nameTagColorEffect);
        AlpakaConfig plainBlocks = load("{\"blockChromaEnabled\": false, \"blockChromaSpeed\": 0.5}");
        assertFalse(plainBlocks.blockOutlineChroma.enabled);
        assertEquals(0.5f, plainBlocks.blockOutlineChroma.speed);
    }

    @Test
    void nanAndInfinityGoBackToTheirDefaults() throws IOException {
        AlpakaConfig config = load("{\"configVersion\": 1, \"notificationHoldSeconds\": NaN, \"itemScale\": -Infinity, \"chatHistoryLimit\": 300}");

        assertEquals(4.5f, config.notificationHoldSeconds);
        assertEquals(1.0f, config.itemScale);
        assertEquals(300, config.chatHistoryLimit);
        assertFalse(saved().contains("NaN"), "the repaired values are written back");
    }

    @Test
    void aNanSetLaterNoLongerBlocksEverySave() throws IOException {
        load("{\"configVersion\": 1}");
        AlpakaConfig.instance.notificationHoldSeconds = Float.NaN;
        AlpakaConfig.instance.chatHistoryLimit = 1234;
        AlpakaConfig.save();

        AlpakaConfig reloaded = load(saved());

        assertEquals(1234, reloaded.chatHistoryLimit, "the save went through");
        assertEquals(4.5f, reloaded.notificationHoldSeconds);
    }

    @Test
    void nullTextsListsAndPresetsGetUsableValues() throws IOException {
        AlpakaConfig config = load("""
                {"configVersion": 1, "bridgeBotName": null, "statsDirectory": null,
                 "itemPresets": [null, {"scale": NaN, "xOffset": 0.5}, {}],
                 "commandWheelPages": [null, ["/hub", null, "/pv"]],
                 "slayerBossMap": {"BLAZE": null}}
                """);

        assertEquals("", config.bridgeBotName);
        assertEquals("", config.statsDirectory);
        assertEquals(2, config.itemPresets.size(), "presets can be deleted here, so a null one is dropped");
        assertEquals(1.0f, config.itemPresets.get(0).scale);
        assertEquals(0.5f, config.itemPresets.get(0).xOffset);
        assertEquals(List.of(List.of("/hub", "/pv")), config.commandWheelPages);
        assertNotNull(config.slayerBossMap.get(SlayerType.BLAZE));
    }

    @Test
    void theOldGoldBecomesTealOnceAndAChosenGoldStays() throws IOException {
        JsonObject old = new JsonObject();
        old.addProperty("menuAccentColor", OLD_GOLD);
        old.addProperty("chatHistoryLimit", 20000);

        AlpakaConfig config = load(old.toString());
        assertEquals(TEAL, config.menuAccentColor);
        assertEquals(5000, config.chatHistoryLimit, "the history slider ends at 5000");
        assertEquals(AlpakaConfig.CONFIG_VERSION, config.configVersion);

        // Picked again by hand: from now on it is a choice.
        config.menuAccentColor = OLD_GOLD;
        AlpakaConfig.save();
        assertEquals(OLD_GOLD, load(saved()).menuAccentColor);
    }

    @Test
    void theAlphaChiefSolverOnlyStaysOnWhereBossHighlightWasOn() throws IOException {
        AlpakaConfig off = load("{\"slayerBossHighlightEnabled\": false, \"svenAlphaChiefSolver\": true}");
        assertFalse(off.svenAlphaChiefSolver, "it only ran while Boss Highlight was on");
        assertFalse(saved().contains("slayerBossHighlightEnabled"), "the old switch is not written again");

        assertTrue(load("{\"slayerBossHighlightEnabled\": true, \"svenAlphaChiefSolver\": true}").svenAlphaChiefSolver);
        assertFalse(load("{\"slayerBossHighlightEnabled\": true, \"svenAlphaChiefSolver\": false}").svenAlphaChiefSolver);

        // Switched on again after the move, it stays on.
        assertTrue(load("{\"svenAlphaChiefSolver\": true}").svenAlphaChiefSolver);
    }

    @Test
    void aHistoryPastTheSlidersEndIsCutOnceAndAShorterOneStays() throws IOException {
        assertEquals(5000, load("{\"configVersion\": 1, \"chatHistoryLimit\": 20000}").chatHistoryLimit);
        assertEquals(3000, load("{\"configVersion\": 1, \"chatHistoryLimit\": 3000}").chatHistoryLimit);
        assertEquals(1000, load("{}").chatHistoryLimit, "1000 by default");
    }

    @Test
    void slayerChatSwitchesMoveToTheMessageFilter() throws IOException {
        AlpakaConfig off = load("{\"configVersion\": 2, \"hideSlayerChatMessages\": false, \"hideSlayerChatQuest\": true,"
                + " \"cleanBlazeEnabled\": true, \"cleanBlazeDamageChat\": false}");
        assertFalse(off.messageFilterSlayerQuest, "Hide Slayer Chat Spam was off");
        assertFalse(off.messageFilterSlayerRadio, "Hide Slayer Chat Spam was off");
        assertTrue(off.messageFilterBlazeWrongDagger);
        assertFalse(off.messageFilterBlazeDamage);
        assertNull(off.hideSlayerChatMessages, "legacy field cleared");
        assertNull(off.cleanBlazeDamageChat, "legacy field cleared");

        AlpakaConfig on = load("{\"configVersion\": 2, \"hideSlayerChatRadio\": false, \"cleanBlazeEnabled\": false}");
        assertTrue(on.messageFilterSlayerQuest, "fields missing next to old ones were on by default");
        assertFalse(on.messageFilterSlayerRadio);
        assertFalse(on.messageFilterBlazeWrongDagger, "Clean Blaze was off");

        AlpakaConfig fresh = load("{\"configVersion\": 2, \"cleanBlazeEnabled\": false}");
        assertTrue(fresh.messageFilterBlazeDamage, "without any old chat field the defaults stay");
        assertTrue(fresh.messageFilterSlayerQuest);

        assertTrue(load("{\"configVersion\": 3, \"hideSlayerChatQuest\": false}").messageFilterSlayerQuest,
                "a migrated file is not migrated again");
    }

    @Test
    void anExistingFileKeepsTheKeysThatUsedToBeDefaults() throws IOException {
        AlpakaConfig had = load("{\"configVersion\": 4, \"keyBindsImported\": true}");
        assertEquals("key.keyboard.c", had.keyBinds.get("key.alpaka.zoom"), "Zoom stays on C");
        assertEquals(1, had.keyBinds.size(), "no keys of the removed market screens are written");
        assertEquals("key.keyboard.unknown", load("{\"configVersion\": 4, \"keyBindsImported\": true,"
                + " \"keyBinds\": {\"key.alpaka.zoom\": \"key.keyboard.unknown\"}}").keyBinds.get("key.alpaka.zoom"),
                "a key the player unbound stays unbound");

        assertEquals("key.keyboard.right", load("{\"configVersion\": 5, \"keyBindsImported\": true,"
                + " \"keyBinds\": {\"key.alpaka.zoom\": \"key.keyboard.right\"}}").keyBinds.get("key.alpaka.zoom"),
                "a migrated file is not migrated again");
        assertTrue(load("{\"configVersion\": 5, \"keyBindsImported\": true}").keyBinds.isEmpty());
    }

    @Test
    void aFreshInstallStartsWithEveryKeyUnbound() throws IOException {
        AlpakaConfig.load(store());
        assertTrue(AlpakaConfig.instance.keyBinds.isEmpty());
        assertFalse(AlpakaConfig.instance.zoomEnabled);
    }

    @Test
    void hideExplosionsBecomesHideVisualClutterWithOnlyExplosions() throws IOException {
        AlpakaConfig had = load("{\"configVersion\": 3, \"hideExplosions\": true}");
        assertTrue(had.hideVisualClutter, "the old switch turns the new feature on");
        assertTrue(had.clutterExplosions);
        assertFalse(had.clutterFallingBlocks, "nothing hides that was not hidden before");
        assertFalse(had.clutterHitParticles);
        assertFalse(had.clutterFireworks);
        assertFalse(had.clutterExperienceOrbs);
        assertFalse(had.clutterDragonDeath);
        assertFalse(had.clutterAttachedArrows);
        assertFalse(had.clutterLightning);
        assertFalse(had.clutterBurningEntities);
        assertTrue(saved().contains("\"hideVisualClutter\": true"));

        AlpakaConfig hadNot = load("{\"configVersion\": 3, \"hideExplosions\": false}");
        assertFalse(hadNot.hideVisualClutter);
        assertTrue(hadNot.clutterFallingBlocks, "switched on later, it comes with every effect");
        assertTrue(hadNot.clutterDragonDeath);

        AlpakaConfig later = load("{\"configVersion\": 4, \"hideVisualClutter\": true, \"clutterFallingBlocks\": true}");
        assertTrue(later.clutterFallingBlocks, "a choice made after the step stays");
    }

    @Test
    void theBlazeMuteCarriesOverToItsSounds() throws IOException {
        AlpakaConfig noise = load("{\"muteVanillaSoundsInBlazeSlayer\": true, \"blazeMuteAllWorldAudio\": false}");
        assertTrue(noise.cleanBlazeMuteBlazes);
        assertTrue(noise.cleanBlazeMuteFireballs);
        assertTrue(noise.cleanBlazeMuteFireLava);
        assertFalse(noise.cleanBlazeMuteFerocity, "it was not muted before");
        assertFalse(noise.cleanBlazeMuteOtherSounds);
        assertFalse(saved().contains("muteVanillaSoundsInBlazeSlayer"), "the old switch is gone from the file");

        AlpakaConfig all = load("{\"muteVanillaSoundsInBlazeSlayer\": true, \"blazeMuteAllWorldAudio\": true}");
        assertTrue(all.cleanBlazeMuteBlazes);
        assertTrue(all.cleanBlazeMuteFerocity);
        assertTrue(all.cleanBlazeMuteVanquishers);
        assertTrue(all.cleanBlazeMuteOtherSounds);

        AlpakaConfig off = load("{\"muteVanillaSoundsInBlazeSlayer\": false, \"blazeMuteAllWorldAudio\": true}");
        assertFalse(off.cleanBlazeMuteBlazes);
        assertFalse(off.cleanBlazeMuteOtherSounds, "it only counted with the mute on");
    }

    @Test
    void aFileFromANewerVersionGetsNoStepsAndKeepsItsNumber() throws IOException {
        JsonObject newer = new JsonObject();
        newer.addProperty("configVersion", 99);
        newer.addProperty("menuAccentColor", OLD_GOLD);

        AlpakaConfig config = load(newer.toString());

        assertEquals(OLD_GOLD, config.menuAccentColor);
        assertEquals(99, config.configVersion);
    }

    @Test
    void theWorldAgeHudBecomesShowDayOnce() throws IOException {
        AlpakaConfig config = load("""
                {"configVersion": 1, "worldAgeHudEnabled": true, "worldAgeHudX": 10, "worldAgeHudY": 20,
                 "worldAgeHudScale": 1.5, "performanceHudEnabled": false}
                """);

        assertTrue(config.performanceHudEnabled);
        assertTrue(config.performanceHudShowDay);
        assertFalse(config.performanceHudShowFps || config.performanceHudShowPing || config.performanceHudShowTps);
        assertEquals(10, config.performanceHudX);
        assertEquals(20, config.performanceHudY);
        assertEquals(1.5f, config.performanceHudScale);
        assertNull(config.worldAgeHudEnabled);

        AlpakaConfig.save();
        assertFalse(saved().contains("worldAgeHud"), "the legacy fields are gone from the file");
    }

    @Test
    void anEmptyFileFallsBackToTheBackup() throws IOException {
        Files.writeString(dir.resolve("alpaka.json.bak"), "{\"configVersion\": 1, \"chatHistoryLimit\": 777}", StandardCharsets.UTF_8);

        AlpakaConfig config = load("");

        assertEquals(777, config.chatHistoryLimit);
        String notice = AlpakaConfig.takeLoadNotice();
        assertNotNull(notice);
        assertTrue(notice.contains("last good copy"));
        File[] kept = dir.toFile().listFiles((d, name) -> name.startsWith("alpaka.json.corrupt-"));
        assertNotNull(kept);
        assertEquals(1, kept.length, "the damaged file is kept aside");
    }

    @Test
    void interFromBefore131MovesToPoppinsOnce() throws IOException {
        // 1.3.0 and older: Inter was the default, and there was no chatHistoryLimit yet.
        AlpakaConfig config = load("{\"menuFont\": 1}");
        assertEquals(2, config.menuFont);
        assertTrue(config.menuFontNunitoApplied);

        // Picked again afterwards: it stays.
        config.menuFont = 1;
        AlpakaConfig.save();
        assertEquals(1, load(saved()).menuFont);
    }

    @Test
    void interChosenIn131OrLaterStays() throws IOException {
        // 1.3.1 and 1.4.0 already defaulted to Poppins, so Inter there was the player's choice.
        AlpakaConfig config = load("{\"menuFont\": 1, \"chatHistoryLimit\": 1000}");
        assertEquals(1, config.menuFont);
        assertTrue(config.menuFontNunitoApplied);
    }

    @Test
    void anEmptyFileWithoutABackupGivesDefaults() throws IOException {
        AlpakaConfig config = load("");

        assertEquals(new AlpakaConfig().chatHistoryLimit, config.chatHistoryLimit);
        String notice = AlpakaConfig.takeLoadNotice();
        assertNotNull(notice);
        assertTrue(notice.contains("reset"));
    }

    @Test
    void presetsCarryTheF5HandButOldOnesLeaveItAlone() throws IOException {
        AlpakaConfig config = load("{\"configVersion\": " + AlpakaConfig.CONFIG_VERSION
                + ", \"renderHandInThirdPerson\": true"
                + ", \"itemPresets\": [{\"scale\": 1.5}]}");

        // A preset from before the F5 hand was part of presets keeps the current switch.
        assertNull(config.itemPresets.get(0).renderHandInThirdPerson);
        config.loadPreset(0);
        assertTrue(config.renderHandInThirdPerson);

        config.savePreset(0);
        config.renderHandInThirdPerson = false;
        config.loadPreset(0);
        assertTrue(config.renderHandInThirdPerson);
        assertTrue(saved().contains("\"renderHandInThirdPerson\": true"));
    }

    @Test
    void aFileWithBytesThatAreNoUtf8IsTreatedAsDamaged() throws IOException {
        // Saved by an editor as Latin-1: one "ä" in a string. Moved aside like any damaged file and
        // the last good copy restored, rather than every save being switched off or the "ä" being
        // replaced for good.
        byte[] head = ("{\"configVersion\": " + AlpakaConfig.CONFIG_VERSION + ", \"itemSwingSpeed\": 0.5, \"statsDirectory\": \"C:/Spiele/M")
                .getBytes(StandardCharsets.UTF_8);
        byte[] tail = "rz\"}".getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[head.length + 1 + tail.length];
        System.arraycopy(head, 0, bytes, 0, head.length);
        bytes[head.length] = (byte) 0xE4;
        System.arraycopy(tail, 0, bytes, head.length + 1, tail.length);
        Files.write(dir.resolve("alpaka.json"), bytes);
        Files.writeString(dir.resolve("alpaka.json.bak"), "{\"configVersion\": " + AlpakaConfig.CONFIG_VERSION
                + ", \"itemSwingSpeed\": 0.25}", StandardCharsets.UTF_8);

        AlpakaConfig.load(store());
        assertEquals(0.25f, AlpakaConfig.instance.itemSwingSpeed, 1e-6);
        String notice = AlpakaConfig.takeLoadNotice();
        assertNotNull(notice);
        assertTrue(notice.contains("damaged"), notice);
        try (var files = Files.list(dir)) {
            Path aside = files.filter(f -> f.getFileName().toString().contains(".corrupt-")).findFirst().orElseThrow();
            org.junit.jupiter.api.Assertions.assertArrayEquals(bytes, Files.readAllBytes(aside), "kept byte for byte");
        }
        AlpakaConfig.instance.itemSwingSpeed = 0.75f;
        AlpakaConfig.save();
        assertTrue(Files.readString(dir.resolve("alpaka.json")).contains("0.75"), "saved again");
    }

    @Test
    void aDamagedFileWhoseBackupCannotBeReadLeavesBothAlone() throws IOException {
        Path file = dir.resolve("alpaka.json");
        Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
        // A folder where the backup should be: it is there, but reading it fails like a locked file.
        Files.createDirectory(dir.resolve("alpaka.json.bak"));

        AlpakaConfig.load(store());
        String notice = AlpakaConfig.takeLoadNotice();
        assertNotNull(notice);
        assertTrue(notice.contains("can't be read right now"), notice);
        AlpakaConfig.instance.itemSwingSpeed = 0.75f;
        AlpakaConfig.save();
        assertEquals("{ not json", Files.readString(file), "neither moved aside nor written over");
        assertTrue(Files.isDirectory(dir.resolve("alpaka.json.bak")), "backup untouched");
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().contains(".corrupt-")), "not moved aside");
        }
    }

    @Test
    void aFileThatCannotBeReadIsNeitherMovedNorWrittenOver() throws IOException {
        // A folder where the file should be: it exists, but reading it fails like a locked file.
        Files.createDirectory(dir.resolve("alpaka.json"));
        Files.writeString(dir.resolve("alpaka.json.bak"), "{\"configVersion\": " + AlpakaConfig.CONFIG_VERSION
                + ", \"itemSwingSpeed\": 0.5}", StandardCharsets.UTF_8);
        AlpakaConfig.load(store());

        // The backup stands in for this session, and the player hears why.
        assertEquals(0.5f, AlpakaConfig.instance.itemSwingSpeed, 1e-6);
        String notice = AlpakaConfig.takeLoadNotice();
        assertNotNull(notice);
        assertTrue(notice.contains("couldn't be read"), notice);
        AlpakaConfig.save();
        assertTrue(Files.isDirectory(dir.resolve("alpaka.json")), "left where it was");
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().contains(".corrupt-")), "not moved aside");
        }
        assertTrue(Files.readString(dir.resolve("alpaka.json.bak")).contains("0.5"), "backup untouched");

        // The next start that can read a file saves again.
        Files.delete(dir.resolve("alpaka.json"));
        AlpakaConfig.load(store());
        AlpakaConfig.save();
        assertTrue(Files.isRegularFile(dir.resolve("alpaka.json")));
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "setWritable(false) cannot write-protect a folder on Windows")
    void aDamagedFileThatCannotBeMovedAsideIsNotWrittenOver() throws IOException {
        Path file = dir.resolve("alpaka.json");
        Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
        // A folder that can't be written to: reading works, moving the file aside doesn't.
        assertTrue(dir.toFile().setWritable(false));
        try {
            // Root may write anyway; then there is nothing to test.
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(dir), "folder still writable (root?)");
            AlpakaConfig.load(store());
            String notice = AlpakaConfig.takeLoadNotice();
            assertNotNull(notice);
            assertTrue(notice.contains("aren't saved"), notice);
            AlpakaConfig.save();
            assertEquals("{ not json", Files.readString(file, StandardCharsets.UTF_8), "the damaged file is left as it was");
        } finally {
            dir.toFile().setWritable(true);
        }
    }
}
