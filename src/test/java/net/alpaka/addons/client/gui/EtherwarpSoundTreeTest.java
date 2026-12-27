package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Etherwarp sound works without the overlay, so it is a feature of its own on the Sounds page. */
class EtherwarpSoundTreeTest {

    @Test
    void etherwarpSoundIsTheLastFeatureUnderSounds() {
        AlpakaConfig.instance = new AlpakaConfig();
        ConfigTree.Section sounds = ConfigTree.groups().stream()
                .flatMap(group -> group.sections.stream())
                .filter(section -> section.title.equals("Sounds"))
                .findFirst().orElseThrow();
        ConfigTree.Feature last = sounds.features.get(sounds.features.size() - 1);
        assertEquals("Etherwarp Sound", last.title);
        assertTrue(last.hasToggle());
        assertEquals(List.of("etherwarp_sound_type", "etherwarp_sound_volume"),
                last.settings.stream().map(ConfigOption::getId).toList());
    }
}
