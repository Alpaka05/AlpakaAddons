package net.alpaka.addons.features.viewmodel;

import net.alpaka.addons.config.AlpakaConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Enchant Glow, Swing Trail and Equip Animation are features of their own in the menu, so each works
 * by its own switch. They used to need Viewmodel Modifiers as well, which the menu said nowhere.
 */
class ViewmodelEffectSwitchesTest {
    private AlpakaConfig saved;

    @BeforeEach
    void freshConfig() {
        saved = AlpakaConfig.instance;
        AlpakaConfig.instance = new AlpakaConfig();
    }

    @AfterEach
    void restoreConfig() {
        AlpakaConfig.instance = saved;
    }

    @Test
    void eachWorksWithoutViewmodelModifiers() {
        AlpakaConfig config = AlpakaConfig.instance;
        assertFalse(config.itemSizeFeatureEnabled);
        config.itemGlowEnabled = true;
        config.itemSwingTrailEnabled = true;
        config.itemEquipAnimationEnabled = true;

        assertTrue(HandItemGlowFeature.isEnabled());
        assertTrue(SwingTrailFeature.isEnabled());
        assertTrue(EquipAnimation.active());
    }

    @Test
    void viewmodelModifiersAloneSwitchNoneOfThemOn() {
        AlpakaConfig.instance.itemSizeFeatureEnabled = true;

        assertFalse(HandItemGlowFeature.isEnabled());
        assertFalse(SwingTrailFeature.isEnabled());
        assertFalse(EquipAnimation.active());
    }
}
