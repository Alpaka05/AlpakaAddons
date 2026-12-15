package net.alpaka.addons.features.photomode;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * What the player set in Photo Mode's overlay, kept in {@code config/alpaka-photo-mode/settings.json}
 * so the next photo starts where the last one left off.
 *
 * The file is read value by value: a missing, broken or out-of-range value falls back to its
 * default or into its range on its own, and a file that is not JSON at all is moved aside and
 * replaced by the defaults, so an old or hand-edited file can never stop Photo Mode from opening.
 */
public final class PhotoSettings {
    /** Written into the file, for a later change of its layout to recognise this one. */
    static final int VERSION = 1;

    /** Below this many blocks a focus distance means nothing useful; the near plane is 0.05. */
    static final float MIN_FOCUS = 0.5f;
    /** The far end of the Focus slider; a round number, since far distances are rounded to fives. */
    static final float MAX_FOCUS = 250.0f;
    /** The share of the Focus slider, at its left end, that stands for Auto. */
    static final double AUTO_FOCUS_NOTCH = 0.06;

    public PhotoLook look = PhotoLook.NONE;
    /** How much of the look is applied, 0..1. */
    public float strength = 1.0f;
    /** In stops, -2..2. */
    public float exposure = 0.0f;
    /** -1..1: negative flattens the picture, positive gives it an S-curve. */
    public float contrast = 0.0f;
    /** 0..2: 0 is gray, 1 untouched. */
    public float saturation = 1.0f;
    public PhotoAspect aspect = PhotoAspect.FULL;
    /** How shallow the depth of field is, 0..1; 0 keeps everything sharp. */
    public float depthOfField = 0.0f;
    /** The focus distance in blocks; 0 focuses on whatever is in the middle of the frame. */
    public float focus = 0.0f;
    public float vignette = 0.0f;
    public float grain = 0.0f;
    /** The overlay's page the player looked at last: 0 Color, 1 Camera. */
    public int tab = 0;

    /** The sliders of the overlay, with their ranges, defaults and how they read. */
    public enum Slider {
        STRENGTH("Strength", 0.0f, 1.0f, 0.01f, 1.0f),
        EXPOSURE("Exposure", -2.0f, 2.0f, 0.1f, 0.0f),
        CONTRAST("Contrast", -1.0f, 1.0f, 0.01f, 0.0f),
        SATURATION("Saturation", 0.0f, 2.0f, 0.01f, 1.0f),
        DEPTH_OF_FIELD("Depth of Field", 0.0f, 1.0f, 0.01f, 0.0f),
        FOCUS("Focus", 0.0f, MAX_FOCUS, 0.0f, 0.0f),
        VIGNETTE("Vignette", 0.0f, 1.0f, 0.01f, 0.0f),
        GRAIN("Grain", 0.0f, 1.0f, 0.01f, 0.0f);

        public final String label;
        final float min;
        final float max;
        /** What a value is rounded to, and what one notch of the mouse wheel moves it by. */
        final float step;
        final float defaultValue;

        Slider(String label, float min, float max, float step, float defaultValue) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.step = step;
            this.defaultValue = defaultValue;
        }

        public float get(PhotoSettings s) {
            return switch (this) {
                case STRENGTH -> s.strength;
                case EXPOSURE -> s.exposure;
                case CONTRAST -> s.contrast;
                case SATURATION -> s.saturation;
                case DEPTH_OF_FIELD -> s.depthOfField;
                case FOCUS -> s.focus;
                case VIGNETTE -> s.vignette;
                case GRAIN -> s.grain;
            };
        }

        /** Sets the value, rounded to the slider's step and kept in its range. */
        public void set(PhotoSettings s, float value) {
            float v = clean(value);
            switch (this) {
                case STRENGTH -> s.strength = v;
                case EXPOSURE -> s.exposure = v;
                case CONTRAST -> s.contrast = v;
                case SATURATION -> s.saturation = v;
                case DEPTH_OF_FIELD -> s.depthOfField = v;
                case FOCUS -> s.focus = v;
                case VIGNETTE -> s.vignette = v;
                case GRAIN -> s.grain = v;
            }
        }

        public void reset(PhotoSettings s) {
            set(s, defaultValue);
        }

        public boolean isDefault(PhotoSettings s) {
            return get(s) == defaultValue;
        }

        /** Where the knob sits for the current value, 0..1. */
        public double norm(PhotoSettings s) {
            if (this == FOCUS) return focusToNorm(s.focus);
            return (get(s) - min) / (double) (max - min);
        }

        /** Sets the value the knob stands for at this point of the track. */
        public void setNorm(PhotoSettings s, double norm) {
            norm = Math.max(0.0, Math.min(1.0, norm));
            set(s, this == FOCUS ? normToFocus(norm) : (float) (min + norm * (max - min)));
        }

        /**
         * One notch of the mouse wheel up (positive) or down. Focus moves by a share of its track,
         * which on its log scale is the same step in feel near and far, and leaves Auto or comes
         * back to it in a single notch instead of crawling through Auto's part of the track.
         */
        public void nudge(PhotoSettings s, int notches) {
            if (this == FOCUS) {
                if (s.focus <= 0.0f) {
                    if (notches > 0) set(s, MIN_FOCUS);
                    return;
                }
                double next = norm(s) + notches * 0.02;
                if (next < AUTO_FOCUS_NOTCH) {
                    set(s, 0.0f);
                } else {
                    setNorm(s, next);
                }
            } else {
                set(s, get(s) + notches * step);
            }
        }

        /** The value as the overlay shows it, next to the slider's name. */
        public String format(PhotoSettings s) {
            float v = get(s);
            return switch (this) {
                case EXPOSURE -> String.format(Locale.ROOT, "%+.1f EV", v == 0.0f ? 0.0f : v);
                case CONTRAST -> String.format(Locale.ROOT, "%+d%%", Math.round(v * 100.0f));
                case SATURATION, STRENGTH -> Math.round(v * 100.0f) + "%";
                case DEPTH_OF_FIELD, VIGNETTE, GRAIN -> v <= 0.0f ? "Off" : Math.round(v * 100.0f) + "%";
                case FOCUS -> formatFocus(v);
            };
        }

        /** The value rounded to the step and kept in range; a value that is no number is the default. */
        float clean(float value) {
            if (!Float.isFinite(value)) return defaultValue;
            if (this == FOCUS) return roundFocus(value);
            float v = Math.max(min, Math.min(max, value));
            v = Math.round(v / step) * step;
            // Rounding to a step like 0.1 leaves float dust (0.30000001); one more round in
            // thousandths takes it away, and adding 0 turns -0 into 0 so it never reads "-0%".
            v = Math.round(v * 1000.0f) / 1000.0f;
            return Math.max(min, Math.min(max, v)) + 0.0f;
        }
    }

    /** The Focus slider: Auto in its first notch, then from MIN_FOCUS to MAX_FOCUS on a log scale. */
    static float normToFocus(double norm) {
        if (norm <= AUTO_FOCUS_NOTCH) return 0.0f;
        double t = (norm - AUTO_FOCUS_NOTCH) / (1.0 - AUTO_FOCUS_NOTCH);
        return roundFocus((float) (MIN_FOCUS * Math.pow(MAX_FOCUS / MIN_FOCUS, t)));
    }

    static double focusToNorm(float focus) {
        if (focus <= 0.0f) return 0.0;
        double t = Math.log(focus / MIN_FOCUS) / Math.log(MAX_FOCUS / MIN_FOCUS);
        return AUTO_FOCUS_NOTCH + Math.max(0.0, Math.min(1.0, t)) * (1.0 - AUTO_FOCUS_NOTCH);
    }

    /**
     * A focus distance rounded the way it reads: tenths of a block up close, whole blocks further
     * out, fives at a distance. 0 (Auto) stays 0.
     */
    static float roundFocus(float focus) {
        if (!(focus > 0.0f)) return 0.0f;
        float f = Math.max(MIN_FOCUS, Math.min(MAX_FOCUS, focus));
        if (f < 10.0f) return Math.round(f * 10.0f) / 10.0f;
        if (f < 100.0f) return Math.round(f);
        return Math.min(MAX_FOCUS, Math.round(f / 5.0f) * 5.0f);
    }

    static String formatFocus(float focus) {
        if (focus <= 0.0f) return "Auto";
        if (focus < 10.0f) return String.format(Locale.ROOT, "%.1f Blocks", focus);
        return Math.round(focus) + " Blocks";
    }

    /** Every value back to its default; the page the overlay shows stays. */
    public void reset() {
        look = PhotoLook.NONE;
        aspect = PhotoAspect.FULL;
        for (Slider slider : Slider.values()) slider.reset(this);
    }

    /** Whether everything is at its default, which leaves the picture as the game drew it. */
    public boolean isDefault() {
        if (look != PhotoLook.NONE || aspect != PhotoAspect.FULL) return false;
        for (Slider slider : Slider.values()) {
            if (!slider.isDefault(this)) return false;
        }
        return true;
    }

    // ---- The file ----------------------------------------------------------------------------

    /** The settings in the file, or the defaults if it is missing or unreadable. */
    static PhotoSettings load(File file) {
        PhotoSettings settings = new PhotoSettings();
        String text;
        try {
            text = AtomicJsonFile.read(file);
        } catch (IOException e) {
            AlpakaAddons.LOGGER.warn("Could not read the Photo Mode settings, using the defaults", e);
            return settings;
        }
        if (text == null) return settings;
        JsonObject json;
        try {
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonObject()) throw new IllegalStateException("not an object");
            json = root.getAsJsonObject();
        } catch (RuntimeException e) {
            AlpakaAddons.LOGGER.warn("The Photo Mode settings are not readable, using the defaults", e);
            AtomicJsonFile.quarantine(file);
            return settings;
        }
        settings.read(json);
        return settings;
    }

    /** Takes over every value the object holds a usable form of; the rest keep their defaults. */
    void read(JsonObject json) {
        String lookId = string(json, "look");
        if (lookId != null) look = PhotoLook.byId(lookId);
        String aspectId = string(json, "aspect");
        if (aspectId != null) aspect = PhotoAspect.byId(aspectId);
        for (Slider slider : Slider.values()) {
            Float value = number(json, key(slider));
            if (value != null) slider.set(this, value);
        }
        Float page = number(json, "tab");
        if (page != null) tab = page.intValue() == 1 ? 1 : 0;
    }

    JsonObject write() {
        JsonObject json = new JsonObject();
        json.addProperty("version", VERSION);
        json.addProperty("look", look.id);
        json.addProperty("aspect", aspect.id);
        for (Slider slider : Slider.values()) json.addProperty(key(slider), slider.get(this));
        json.addProperty("tab", tab);
        return json;
    }

    void save(File file) {
        try {
            AtomicJsonFile.write(file, write().toString());
        } catch (IOException | RuntimeException e) {
            AlpakaAddons.LOGGER.warn("Could not save the Photo Mode settings", e);
        }
    }

    /** "depth_of_field" for DEPTH_OF_FIELD: the name the value has in the file. */
    private static String key(Slider slider) {
        return slider.name().toLowerCase(Locale.ROOT);
    }

    private static String string(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element instanceof JsonPrimitive primitive && primitive.isString()) return primitive.getAsString();
        return null;
    }

    private static Float number(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element instanceof JsonPrimitive primitive && primitive.isNumber()) {
            float value = primitive.getAsFloat();
            return Float.isFinite(value) ? value : null;
        }
        return null;
    }
}
