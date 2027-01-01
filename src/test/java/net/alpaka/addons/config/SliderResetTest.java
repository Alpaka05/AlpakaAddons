package net.alpaka.addons.config;

import net.alpaka.addons.client.gui.AlpakaConfigRegistry;
import net.alpaka.addons.client.gui.ConfigCategory;
import net.alpaka.addons.client.gui.ConfigOption;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The arrow beside a changed slider, which puts it back to its default. */
class SliderResetTest {
    @TempDir
    Path dir;

    private AlpakaConfig saved;

    @BeforeEach
    void freshConfig() {
        saved = AlpakaConfig.instance;
        // The sliders' setters save, which must not go to the real config folder.
        AlpakaConfig.load(new AlpakaConfig.ConfigStore(dir.resolve("alpaka.json").toFile(), dir.resolve("alpaka.json.bak").toFile()));
    }

    @AfterEach
    void restoreConfig() {
        AlpakaConfig.instance = saved;
    }

    /** The sliders with a track; one over a list of names is a select field and has no arrow. */
    private static List<ConfigOption> sliders() {
        List<ConfigOption> sliders = new ArrayList<>();
        for (ConfigCategory category : ConfigCategory.values()) {
            for (ConfigOption option : AlpakaConfigRegistry.getOptions(category, "")) {
                if (option.getType() == ConfigOption.Type.SLIDER && option.getChoices() == null) sliders.add(option);
            }
        }
        return sliders;
    }

    @Test
    void everySliderKnowsItsDefault() {
        List<String> without = new ArrayList<>();
        for (ConfigOption slider : sliders()) {
            if (!slider.hasSliderDefault()) without.add(slider.getId());
        }
        assertEquals(List.of(), without, "these read AlpakaConfig.instance themselves; give them the field, config -> config.…");
    }

    @Test
    void everySliderGoesBackToItsDefault() {
        for (ConfigOption slider : sliders()) {
            String id = slider.getId();
            assertFalse(slider.isSliderChanged(), id + " counts as changed in a fresh config");
            boolean atMax = slider.getDefaultFloat() >= slider.getMaxVal();
            slider.setFloat(atMax ? slider.getMinVal() : slider.getMaxVal());
            assertTrue(slider.isSliderChanged(), id + " at the end of its track");
            slider.resetSlider();
            assertFalse(slider.isSliderChanged(), id + " after the reset");
        }
    }
}
