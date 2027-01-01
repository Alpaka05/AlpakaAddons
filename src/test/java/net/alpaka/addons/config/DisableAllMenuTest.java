package net.alpaka.addons.config;

import net.alpaka.addons.client.gui.ConfigTree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Disable All Features against the menu itself: no feature with a switch may still be on afterwards.
 * DisableAllFeaturesTest works from a list somebody has to keep; Hide Players was missing in that
 * list and in the method alike, and stayed on.
 */
class DisableAllMenuTest {
    @TempDir
    Path dir;

    private AlpakaConfig saved;

    @BeforeEach
    void freshConfig() {
        saved = AlpakaConfig.instance;
        AlpakaConfig.load(new AlpakaConfig.ConfigStore(
                dir.resolve("alpaka.json").toFile(), dir.resolve("alpaka.json.bak").toFile()));
    }

    @AfterEach
    void restoreConfig() {
        AlpakaConfig.instance = saved;
    }

    private static List<ConfigTree.Feature> featuresWithASwitch() {
        return ConfigTree.groups().stream()
                .flatMap(group -> group.sections.stream())
                .flatMap(section -> section.features.stream())
                .filter(ConfigTree.Feature::hasToggle)
                .toList();
    }

    @Test
    void noFeatureInTheMenuStaysOn() throws IllegalAccessException {
        for (Field field : AlpakaConfig.class.getFields()) {
            if (field.getType() == boolean.class && !Modifier.isStatic(field.getModifiers())) {
                field.setBoolean(AlpakaConfig.instance, true);
            }
        }
        List<ConfigTree.Feature> features = featuresWithASwitch();
        assertTrue(features.size() > 50, "the menu lists its features");
        assertTrue(features.stream().allMatch(feature -> feature.master.getBool()), "every switch starts on");

        AlpakaConfig.instance.disableAllFeatures();

        assertEquals(List.of(), features.stream()
                .filter(feature -> feature.master.getBool()).map(feature -> feature.title).toList());
    }
}
