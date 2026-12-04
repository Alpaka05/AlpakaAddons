package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Darkening, fade-in and the custom picture are one feature, "Container Background", under Interface. */
class ContainerBackgroundTreeTest {

    @Test
    void containerBackgroundHoldsBothSides() {
        AlpakaConfig.instance = new AlpakaConfig();
        ConfigTree.Feature found = null;
        String section = null;
        for (ConfigTree.Group group : ConfigTree.groups()) {
            for (ConfigTree.Section s : group.sections) {
                for (ConfigTree.Feature feature : s.features) {
                    if (feature.title.equals("Container Background")) {
                        found = feature;
                        section = s.title;
                    }
                    assertEquals(false, feature.title.equals("Inventory Background"), "Inventory Background is no feature of its own any more");
                }
            }
        }
        assertNotNull(found);
        assertEquals("Interface", section);
        assertNull(found.master);
        List<String> ids = found.settings.stream().map(ConfigOption::getId).toList();
        assertEquals(List.of("container_bg_opacity", "container_bg_fade_in", "container_bg_fade_duration",
                "inventory_background", "inventory_background_image", "inventory_background_add",
                "inventory_background_remove", "inventory_background_folder", "inventory_background_opacity"), ids);
    }
}
