package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Always SkyBlock is a feature of its own on the Main page, and off until somebody asks for it. */
class AlwaysSkyblockTreeTest {

    @Test
    void alwaysSkyblockIsOnTheMainPageAndOffByDefault() {
        AlpakaConfig.instance = new AlpakaConfig();
        ConfigTree.Feature feature = ConfigTree.groups().stream()
                .flatMap(group -> group.sections.stream())
                .flatMap(section -> section.features.stream())
                .filter(candidate -> candidate.title.equals("Always SkyBlock"))
                .findFirst().orElseThrow();
        assertEquals("Main", feature.section.title);
        assertTrue(feature.hasToggle());
        assertFalse(feature.isOn());
        assertTrue(feature.settings.isEmpty());
    }
}
