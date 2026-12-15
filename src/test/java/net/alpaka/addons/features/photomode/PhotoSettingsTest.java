package net.alpaka.addons.features.photomode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The overlay's values: their sliders, and the settings file however it looks. */
class PhotoSettingsTest {

    private static PhotoSettings loadText(File dir, String text) throws IOException {
        File file = new File(dir, "settings.json");
        Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
        return PhotoSettings.load(file);
    }

    private static void assertDefaults(PhotoSettings s) {
        assertTrue(s.isDefault());
        assertEquals(0, s.tab);
    }

    @Test
    void aMissingFileGivesTheDefaults(@TempDir File dir) {
        assertDefaults(PhotoSettings.load(new File(dir, "settings.json")));
    }

    @Test
    void aBrokenFileIsMovedAsideAndGivesTheDefaults(@TempDir File dir) throws IOException {
        assertDefaults(loadText(dir, "{\"look\": \"warm\", \"exposure\": "));
        assertFalse(new File(dir, "settings.json").exists());
        String[] aside = dir.list((d, name) -> name.startsWith("settings.json.corrupt-"));
        assertEquals(1, aside == null ? 0 : aside.length);
    }

    @Test
    void jsonThatIsNoObjectIsMovedAsideToo(@TempDir File dir) throws IOException {
        assertDefaults(loadText(dir, "[1, 2, 3]"));
        assertFalse(new File(dir, "settings.json").exists());
    }

    @Test
    void wrongTypesKeepTheirDefaults(@TempDir File dir) throws IOException {
        PhotoSettings s = loadText(dir, "{\"look\": 3, \"aspect\": [\"1x1\"], \"exposure\": \"bright\","
                + " \"contrast\": true, \"grain\": null, \"vignette\": {}, \"saturation\": 1.5}");
        assertEquals(PhotoLook.NONE, s.look);
        assertEquals(PhotoAspect.FULL, s.aspect);
        assertEquals(0.0f, s.exposure);
        assertEquals(0.0f, s.contrast);
        assertEquals(0.0f, s.grain);
        assertEquals(0.0f, s.vignette);
        // The one usable value is still taken.
        assertEquals(1.5f, s.saturation);
    }

    @Test
    void valuesOutOfRangeComeBackIntoIt(@TempDir File dir) throws IOException {
        PhotoSettings s = loadText(dir, "{\"exposure\": 12, \"saturation\": -3, \"strength\": 7,"
                + " \"depth_of_field\": 2.5, \"focus\": 100000, \"vignette\": -1, \"grain\": NaN, \"tab\": 4}");
        assertEquals(2.0f, s.exposure);
        assertEquals(0.0f, s.saturation);
        assertEquals(1.0f, s.strength);
        assertEquals(1.0f, s.depthOfField);
        assertEquals(PhotoSettings.MAX_FOCUS, s.focus);
        assertEquals(0.0f, s.vignette);
        assertEquals(0.0f, s.grain);
        assertEquals(0, s.tab);
        // A focus closer than the nearest useful distance is that distance; 0 or less is Auto.
        assertEquals(PhotoSettings.MIN_FOCUS, loadText(dir, "{\"focus\": 0.01}").focus);
        assertEquals(0.0f, loadText(dir, "{\"focus\": -4}").focus);
    }

    @Test
    void unknownNamesFallBack(@TempDir File dir) throws IOException {
        PhotoSettings s = loadText(dir, "{\"look\": \"sepia\", \"aspect\": \"4x3\", \"exposure\": 0.5}");
        assertEquals(PhotoLook.NONE, s.look);
        assertEquals(PhotoAspect.FULL, s.aspect);
        assertEquals(0.5f, s.exposure);
    }

    @Test
    void savedSettingsComeBackTheSame(@TempDir File dir) {
        PhotoSettings s = new PhotoSettings();
        s.look = PhotoLook.FILM;
        s.strength = 0.65f;
        s.exposure = -0.7f;
        s.contrast = 0.25f;
        s.saturation = 1.2f;
        s.aspect = PhotoAspect.CINEMA;
        s.depthOfField = 0.4f;
        s.focus = 12.0f;
        s.vignette = 0.35f;
        s.grain = 0.15f;
        s.tab = 1;
        File file = new File(new File(dir, "alpaka-photo-mode"), "settings.json");
        s.save(file);
        assertTrue(file.isFile(), "the folder is made on the first save");
        PhotoSettings back = PhotoSettings.load(file);
        assertEquals(s.write(), back.write());
        assertEquals(PhotoSettings.VERSION, back.write().get("version").getAsInt());
    }

    @Test
    void slidersRoundToTheirSteps() {
        PhotoSettings s = new PhotoSettings();
        PhotoSettings.Slider.EXPOSURE.set(s, 0.34f);
        assertEquals(0.3f, s.exposure);
        PhotoSettings.Slider.CONTRAST.set(s, -0.0001f);
        assertEquals(0.0f, s.contrast);
        assertEquals("+0%", PhotoSettings.Slider.CONTRAST.format(s));
        PhotoSettings.Slider.SATURATION.set(s, Float.NaN);
        assertEquals(1.0f, s.saturation);
        PhotoSettings.Slider.GRAIN.nudge(s, 3);
        assertEquals(0.03f, s.grain);
        PhotoSettings.Slider.GRAIN.nudge(s, -10);
        assertEquals(0.0f, s.grain);
    }

    @Test
    void slidersReadAsTheyShouldInTheOverlay() {
        PhotoSettings s = new PhotoSettings();
        assertEquals("+0.0 EV", PhotoSettings.Slider.EXPOSURE.format(s));
        s.exposure = -1.5f;
        assertEquals("-1.5 EV", PhotoSettings.Slider.EXPOSURE.format(s));
        assertEquals("100%", PhotoSettings.Slider.SATURATION.format(s));
        assertEquals("Off", PhotoSettings.Slider.DEPTH_OF_FIELD.format(s));
        s.depthOfField = 0.42f;
        assertEquals("42%", PhotoSettings.Slider.DEPTH_OF_FIELD.format(s));
        assertEquals("Auto", PhotoSettings.Slider.FOCUS.format(s));
        s.focus = 3.1f;
        assertEquals("3.1 Blocks", PhotoSettings.Slider.FOCUS.format(s));
        s.focus = 42.0f;
        assertEquals("42 Blocks", PhotoSettings.Slider.FOCUS.format(s));
    }

    @Test
    void theFocusSliderStartsAtAutoAndRunsOnALogScale() {
        assertEquals(0.0f, PhotoSettings.normToFocus(0.0));
        assertEquals(0.0f, PhotoSettings.normToFocus(PhotoSettings.AUTO_FOCUS_NOTCH));
        assertEquals(PhotoSettings.MIN_FOCUS, PhotoSettings.normToFocus(PhotoSettings.AUTO_FOCUS_NOTCH + 1e-9));
        assertEquals(PhotoSettings.MAX_FOCUS, PhotoSettings.normToFocus(1.0));
        assertEquals(0.0, PhotoSettings.focusToNorm(0.0f));
        // Every octave of distance takes the same share of the track.
        double near = PhotoSettings.focusToNorm(2.0f) - PhotoSettings.focusToNorm(1.0f);
        double far = PhotoSettings.focusToNorm(128.0f) - PhotoSettings.focusToNorm(64.0f);
        assertEquals(near, far, 1e-9);
        // And the knob lands where it was put, give or take the rounding of the distance.
        for (double norm = 0.1; norm <= 1.0; norm += 0.05) {
            assertEquals(norm, PhotoSettings.focusToNorm(PhotoSettings.normToFocus(norm)), 0.02);
        }
    }

    @Test
    void focusIsRoundedTheWayItReads() {
        assertEquals(3.1f, PhotoSettings.roundFocus(3.14f));
        assertEquals(42.0f, PhotoSettings.roundFocus(42.4f));
        assertEquals(125.0f, PhotoSettings.roundFocus(123.0f));
        assertEquals(PhotoSettings.MAX_FOCUS, PhotoSettings.roundFocus(255.0f));
        assertEquals(0.0f, PhotoSettings.roundFocus(Float.NaN));
    }

    @Test
    void theWheelLeavesAndReachesAutoInOneNotch() {
        PhotoSettings s = new PhotoSettings();
        PhotoSettings.Slider.FOCUS.nudge(s, -1);
        assertEquals(0.0f, s.focus);
        PhotoSettings.Slider.FOCUS.nudge(s, 1);
        assertEquals(PhotoSettings.MIN_FOCUS, s.focus);
        float last = s.focus;
        for (int i = 0; i < 60; i++) {
            PhotoSettings.Slider.FOCUS.nudge(s, 1);
            assertTrue(s.focus > last || s.focus == PhotoSettings.MAX_FOCUS, "every notch moves it on: " + s.focus);
            last = s.focus;
        }
        assertEquals(PhotoSettings.MAX_FOCUS, s.focus);
        s.focus = PhotoSettings.MIN_FOCUS;
        PhotoSettings.Slider.FOCUS.nudge(s, -1);
        assertEquals(0.0f, s.focus);
    }

    @Test
    void resetBringsBackEverythingButThePage() {
        PhotoSettings s = new PhotoSettings();
        s.look = PhotoLook.MONO;
        s.aspect = PhotoAspect.SQUARE;
        s.grain = 0.5f;
        s.focus = 8.0f;
        s.tab = 1;
        assertFalse(s.isDefault());
        s.reset();
        assertTrue(s.isDefault());
        assertEquals(1, s.tab);
    }
}
