package net.alpaka.addons.client.gui;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The menu is built again when another build of the mod runs than the one it came from, as after a
 * live update through Hotwire, and only then: it asks each time it opens.
 */
class ConfigTreeRefreshTest {

    @Test
    void theSameBuildKeepsTheTree() {
        ConfigTree.refresh();
        List<ConfigTree.Group> before = ConfigTree.groups();
        ConfigTree.refresh();
        assertSame(before, ConfigTree.groups());
    }

    @Test
    void anotherBuildGetsATreeOfItsOwnOnce() throws ReflectiveOperationException {
        ConfigTree.refresh();
        List<ConfigTree.Group> before = ConfigTree.groups();
        List<String> outline = outline(before);
        // A search result kept from the old list would hold options the new tree does not know.
        ConfigOption stale = AlpakaConfigRegistry.getOptions(ConfigCategory.VIEWMODEL, "swing").getFirst();

        Field registeredBy = AlpakaConfigRegistry.class.getDeclaredField("registeredBy");
        registeredBy.setAccessible(true);
        registeredBy.set(null, "another build");
        ConfigTree.refresh();

        List<ConfigTree.Group> after = ConfigTree.groups();
        assertNotSame(before, after);
        assertEquals(outline, outline(after));
        ConfigOption found = AlpakaConfigRegistry.getOptions(ConfigCategory.VIEWMODEL, "swing").getFirst();
        assertNotSame(stale, found);
        assertEquals(stale.getId(), found.getId());

        ConfigTree.refresh();
        assertSame(after, ConfigTree.groups());
    }

    private static List<String> outline(List<ConfigTree.Group> groups) {
        List<String> lines = new ArrayList<>();
        for (ConfigTree.Group group : groups) {
            for (ConfigTree.Section section : group.sections) {
                for (ConfigTree.Feature feature : section.features) {
                    lines.add(group.title + " > " + section.title + " > " + feature.title);
                    for (ConfigOption option : feature.settings) lines.add("  " + option.getId());
                }
            }
        }
        return lines;
    }
}
