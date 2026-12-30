package net.alpaka.addons.config;

import net.alpaka.addons.features.chat.CustomMessageFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Reset All Settings: settings go back to their defaults, what the player made or earned stays. It
 * used to take the chat filters, aliases, saved colors and best terminal times with it, unannounced.
 */
class ResetToDefaultsTest {
    @TempDir
    Path dir;

    private AlpakaConfig saved;

    private AlpakaConfig.ConfigStore store() {
        return new AlpakaConfig.ConfigStore(dir.resolve("alpaka.json").toFile(), dir.resolve("alpaka.json.bak").toFile());
    }

    @BeforeEach
    void freshConfig() {
        saved = AlpakaConfig.instance;
        AlpakaConfig.load(store());
    }

    @AfterEach
    void restoreConfig() {
        AlpakaConfig.instance = saved;
    }

    @Test
    void whatThePlayerMadeOrEarnedIsKept() {
        AlpakaConfig before = AlpakaConfig.instance;
        CustomMessageFilter filter = new CustomMessageFilter();
        filter.text = "Your own words";
        before.messageFilterCustom.add(filter);
        before.commandAliases.add(new AlpakaConfig.CommandAlias("v", "visit"));
        before.commandKeyShortcuts.add(new AlpakaConfig.KeyShortcut("key.keyboard.y", 0, "sbmenu"));
        before.customColorPresets.add(0xFF123456);
        before.customGradientPresets.add(new GradientPreset());
        before.customChromaPresets.add(new Chroma(true, 1.0f, 30.0f, 100.0f));
        before.terminalPracticeBestMs.put("PANES", 4_200L);
        before.smolderingPolarizationMs.put("profile", 60_000L);
        before.skykingsApiKey = "my-key";
        before.itemPresets.get(0).name = "Mine";

        AlpakaConfig.resetToDefaults();
        // As the next start finds it, so the file is right too.
        AlpakaConfig.load(store());

        AlpakaConfig after = AlpakaConfig.instance;
        assertEquals("Your own words", after.messageFilterCustom.get(0).text);
        assertEquals("visit", after.commandAliases.get(0).command);
        assertEquals("sbmenu", after.commandKeyShortcuts.get(0).command);
        assertEquals(0xFF123456, after.customColorPresets.get(0));
        assertEquals(1, after.customGradientPresets.size());
        assertEquals(1, after.customChromaPresets.size());
        assertEquals(4_200L, after.terminalPracticeBestMs.get("PANES"));
        assertEquals(60_000L, after.smolderingPolarizationMs.get("profile"));
        assertEquals("my-key", after.skykingsApiKey);
        assertEquals("Mine", after.itemPresets.get(0).name);
    }

    @Test
    void settingsAndTheListsWithDefaultsGoBack() {
        AlpakaConfig config = AlpakaConfig.instance;
        AlpakaConfig defaults = new AlpakaConfig();
        config.zoomEnabled = true;
        config.commandShortcutsEnabled = true;
        config.slayerHudX = 1234;
        config.keyBinds.put("key.alpaka.zoom", "key.keyboard.c");
        config.inventoryButtons.clear();

        AlpakaConfig.resetToDefaults();

        AlpakaConfig after = AlpakaConfig.instance;
        assertFalse(after.zoomEnabled);
        assertFalse(after.commandShortcutsEnabled);
        assertEquals(defaults.slayerHudX, after.slayerHudX);
        assertEquals(defaults.keyBinds, after.keyBinds);
        assertEquals(defaults.inventoryButtons.size(), after.inventoryButtons.size());
    }
}
