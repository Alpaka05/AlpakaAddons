package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Menu Animations setting placement, mode semantics and framerate-independent damping. */
class MenuAnimationsTest {

    @Test
    void modeLookupAndDefault() {
        assertEquals(MenuAnimations.Mode.values().length, MenuAnimations.NAMES.length);
        assertEquals(MenuAnimations.Mode.values().length, MenuAnimations.Mode.MENU_ORDER.length);
        assertEquals(MenuAnimations.Mode.OFF, MenuAnimations.Mode.of(0));
        assertEquals(MenuAnimations.Mode.SMOOTH, MenuAnimations.Mode.of(1));
        assertEquals(MenuAnimations.Mode.FAST, MenuAnimations.Mode.of(2));
        assertEquals(MenuAnimations.Mode.SMOOTH, MenuAnimations.Mode.of(-1));
        assertEquals(MenuAnimations.Mode.SMOOTH, MenuAnimations.Mode.of(99));
        assertEquals(0, MenuAnimations.Mode.OFF.menuIndex());
        assertEquals(1, MenuAnimations.Mode.FAST.menuIndex());
        assertEquals(2, MenuAnimations.Mode.SMOOTH.menuIndex());
        assertFalse(MenuAnimations.Mode.OFF.enabled());
        assertTrue(MenuAnimations.Mode.SMOOTH.enabled());
        assertTrue(MenuAnimations.Mode.FAST.enabled());
        assertEquals(1, new AlpakaConfig().menuAnimations, "fresh config defaults to Smooth");
    }

    @Test
    void offSnapsImmediately() {
        assertEquals(1.0f, MenuAnimations.damp(0.0f, 1.0f, 0.001f, 12.0f, MenuAnimations.Mode.OFF));
        assertEquals(100.0, MenuAnimations.damp(0.0, 100.0, 0.001f, 12.0, 0.05, MenuAnimations.Mode.OFF));
        assertEquals(1.0f, MenuAnimations.progress(1000L, 1001L, 250.0f, MenuAnimations.Mode.OFF));
        assertEquals(1.0f, MenuAnimations.openScale(1000L, 1001L, MenuAnimations.Mode.OFF));
        assertEquals(0.0f, MenuAnimations.openOffsetY(1000L, 1001L, MenuAnimations.Mode.OFF));
        assertEquals(1.0f, MenuAnimations.backdropAlpha(1000L, 1001L, MenuAnimations.Mode.OFF));
        assertEquals(1.0f, MenuAnimations.tooltipAlpha(1000L, 1001L, MenuAnimations.Mode.OFF));
    }

    @Test
    void fastMovesAheadOfSmoothAndBothConverge() {
        float smoothStep = MenuAnimations.damp(0.0f, 1.0f, 0.016f, 14.0f, MenuAnimations.Mode.SMOOTH);
        float fastStep = MenuAnimations.damp(0.0f, 1.0f, 0.016f, 14.0f, MenuAnimations.Mode.FAST);
        assertTrue(smoothStep > 0.0f && smoothStep < 1.0f);
        assertTrue(fastStep > smoothStep && fastStep < 1.0f);

        float smoothProgress = MenuAnimations.progress(1000L, 1100L, 200.0f, MenuAnimations.Mode.SMOOTH);
        float fastProgress = MenuAnimations.progress(1000L, 1100L, 200.0f, MenuAnimations.Mode.FAST);
        assertTrue(smoothProgress < fastProgress);
        assertEquals(1.0f, MenuAnimations.openScale(1000L, 1500L, MenuAnimations.Mode.SMOOTH));
        assertEquals(0.0f, MenuAnimations.openOffsetY(1000L, 1500L, MenuAnimations.Mode.SMOOTH));
    }

    @Test
    void dampIsFramerateIndependent() {
        float oneStep = MenuAnimations.damp(0.0f, 1.0f, 0.032f, 15.0f, MenuAnimations.Mode.SMOOTH);
        float half1 = MenuAnimations.damp(0.0f, 1.0f, 0.016f, 15.0f, MenuAnimations.Mode.SMOOTH);
        float twoSteps = MenuAnimations.damp(half1, 1.0f, 0.016f, 15.0f, MenuAnimations.Mode.SMOOTH);
        assertEquals(oneStep, twoSteps, 1e-4f, "two 16ms frames must match one 32ms frame");
    }

    @Test
    void openAnimationStartsScaledAndLiftedThenSettles() {
        float startScale = MenuAnimations.openScale(1000L, 1000L, MenuAnimations.Mode.SMOOTH);
        float startOffset = MenuAnimations.openOffsetY(1000L, 1000L, MenuAnimations.Mode.SMOOTH);
        assertTrue(startScale < 1.0f);
        assertTrue(startOffset > 0.0f);
        assertEquals(1.0f, MenuAnimations.openScale(1000L, 1000L + (long) MenuAnimations.OPEN_DURATION_MS + 1, MenuAnimations.Mode.SMOOTH));
        assertEquals(0.0f, MenuAnimations.openOffsetY(1000L, 1000L + (long) MenuAnimations.OPEN_DURATION_MS + 1, MenuAnimations.Mode.SMOOTH));
    }

    @Test
    void menuAnimationsOptionLivesUnderDesign() {
        AlpakaConfig.instance = new AlpakaConfig();
        ConfigTree.Feature found = null;
        String groupName = null;
        String sectionName = null;
        for (ConfigTree.Group group : ConfigTree.groups()) {
            for (ConfigTree.Section section : group.sections) {
                for (ConfigTree.Feature feature : section.features) {
                    if (feature.master != null && "menu_animations".equals(feature.master.getId())) {
                        found = feature;
                        groupName = group.title;
                        sectionName = section.title;
                    }
                }
            }
        }
        assertNotNull(found, "menu_animations feature must exist in ConfigTree");
        assertEquals("General", groupName);
        assertEquals("Design", sectionName);
        assertEquals("Menu Animations", found.title);
        assertArrayEquals(new String[] {"Off", "Fast", "Smooth"}, found.master.getChoices());
        assertEquals(2, found.master.getChoiceIndex(), "Smooth is third in menu order (Off, Fast, Smooth)");

        // Selecting Fast (menu index 1) stores Mode.FAST ordinal (2); Smooth (index 2) stores 1.
        found.master.setFloat(1);
        assertEquals(MenuAnimations.Mode.FAST.ordinal(), AlpakaConfig.instance.menuAnimations);
        assertEquals(1, found.master.getChoiceIndex());
        found.master.setFloat(2);
        assertEquals(MenuAnimations.Mode.SMOOTH.ordinal(), AlpakaConfig.instance.menuAnimations);
        assertEquals(2, found.master.getChoiceIndex());
    }

    @Test
    void toggleEntryRespectsMenuAnimationsMode() {
        AlpakaConfig.instance = new AlpakaConfig();
        boolean[] state = {false};
        ConfigOption.ToggleEntry entry = new ConfigOption.ToggleEntry("Test", () -> state[0], v -> state[0] = v);
        entry.updateToggleProgress(0.016f);
        assertEquals(0.0f, entry.getToggleProgress());

        AlpakaConfig.instance.menuAnimations = MenuAnimations.Mode.SMOOTH.ordinal();
        state[0] = true;
        entry.updateToggleProgress(0.016f);
        assertTrue(entry.getToggleProgress() > 0.0f && entry.getToggleProgress() < 1.0f);

        AlpakaConfig.instance.menuAnimations = MenuAnimations.Mode.OFF.ordinal();
        state[0] = false;
        entry.updateToggleProgress(0.016f);
        assertEquals(0.0f, entry.getToggleProgress());
    }

    @Test
    void staggerSpringCloseAndPressBehavePerMode() {
        // Stagger: later items lag behind earlier items in Smooth, and snap in Off.
        float first = MenuAnimations.staggerProgress(1000L, 1080L, 0, 380.0f, 24.0f, MenuAnimations.Mode.SMOOTH);
        float fourth = MenuAnimations.staggerProgress(1000L, 1080L, 3, 380.0f, 24.0f, MenuAnimations.Mode.SMOOTH);
        assertTrue(first > fourth);
        assertEquals(1.0f, MenuAnimations.staggerProgress(1000L, 1001L, 5, 380.0f, 24.0f, MenuAnimations.Mode.OFF));

        // Spring: settles to target smoothly with slight overshoot in Smooth, snaps in Off.
        float[] state = {0.0f, 0.0f};
        float peak = 0.0f;
        for (int i = 0; i < 60; i++) {
            MenuAnimations.spring(state, 1.0f, 0.016f, 195.0f, 20.5f, MenuAnimations.Mode.SMOOTH);
            peak = Math.max(peak, state[0]);
        }
        assertTrue(peak > 1.0f && peak < 1.08f, "Smooth spring should have a subtle overshoot: " + peak);
        assertEquals(1.0f, state[0], 0.01f);
        MenuAnimations.spring(state, 0.0f, 0.016f, 195.0f, 20.5f, MenuAnimations.Mode.OFF);
        assertEquals(0.0f, state[0]);

        // Close animation shrinks, drops and fades out cleanly.
        assertTrue(MenuAnimations.closeScale(1000L, 1120L, MenuAnimations.Mode.SMOOTH) < 1.0f);
        assertTrue(MenuAnimations.closeOffsetY(1000L, 1120L, MenuAnimations.Mode.SMOOTH) > 0.0f);
        assertEquals(0.0f, MenuAnimations.closeAlpha(1000L, 1000L + (long) MenuAnimations.CLOSE_DURATION_MS + 1, MenuAnimations.Mode.SMOOTH));

        // Click press pulse dips inward mid-pulse and returns to 1.0.
        assertTrue(MenuAnimations.pressScale(1000L, 1060L, MenuAnimations.Mode.SMOOTH) < 1.0f);
        assertEquals(1.0f, MenuAnimations.pressScale(1000L, 1400L, MenuAnimations.Mode.SMOOTH));
        assertEquals(1.0f, MenuAnimations.pressScale(1000L, 1060L, MenuAnimations.Mode.OFF));
    }
}
