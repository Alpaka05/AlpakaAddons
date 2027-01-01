package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Always SkyBlock is the one feature on the Dev page, and off until somebody asks for it. */
class AlwaysSkyblockTreeTest {

    @Test
    void alwaysSkyblockIsAloneUnderDevAndOffByDefault() {
        AlpakaConfig.instance = new AlpakaConfig();
        ConfigTree.Section dev = ConfigTree.groups().stream()
                .flatMap(group -> group.sections.stream())
                .filter(section -> section.title.equals("Dev"))
                .findFirst().orElseThrow();
        assertEquals(List.of("Always SkyBlock"), dev.features.stream().map(feature -> feature.title).toList());
        ConfigTree.Feature feature = dev.features.get(0);
        assertTrue(feature.hasToggle());
        assertFalse(feature.isOn());
        assertTrue(feature.settings.isEmpty());
    }
}
