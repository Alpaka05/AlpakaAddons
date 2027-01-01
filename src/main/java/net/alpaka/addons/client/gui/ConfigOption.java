package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class ConfigOption {
    public enum Type {
        BOOLEAN,
        SLIDER,
        ACTION,
        HEADER,
        DROPDOWN,
        TEXT,
        /** A sample of what the feature puts on screen, drawn in the settings; see {@link #preview}. */
        PREVIEW,
        /** The viewmodel presets, one card each, which the config screen draws itself; see {@link #presets}. */
        PRESETS,
        /** One of the mod's keys, bound right in the settings; see {@link #keybind}. */
        KEYBIND
    }

    /**
     * One tickable line inside a {@link Type#DROPDOWN}.
     *
     * Deliberately not a nested {@link ConfigOption}: an entry has no card, no description and no
     * animation state of its own, and letting the search index or the layout treat it as a normal
     * option would put it back in the flat list this exists to get it out of.
     */
    public static class ToggleEntry {
        private final String label;
        private final Supplier<Boolean> getter;
        private final Consumer<Boolean> setter;
        private float toggleProgress = -1.0f;
        private final float[] toggleSpring = new float[2];

        public ToggleEntry(String label, Supplier<Boolean> getter, Consumer<Boolean> setter) {
            this.label = label;
            this.getter = getter;
            this.setter = setter;
        }

        public String getLabel() { return label; }
        public boolean get() { return getter != null && getter.get(); }
        public void toggle() {
            if (setter != null) setter.accept(!get());
        }

        /** Where this entry's toggle knob is drawn, 0 (off) to 1 (on); the real state until first updated. */
        public float getToggleProgress() {
            return toggleProgress < 0.0f ? (get() ? 1.0f : 0.0f) : toggleProgress;
        }

        public void updateToggleProgress(float deltaSec) {
            float target = get() ? 1.0f : 0.0f;
            if (toggleProgress < 0.0f) {
                toggleProgress = target;
                toggleSpring[0] = target;
                toggleSpring[1] = 0.0f;
                return;
            }
            toggleSpring[0] = toggleProgress;
            MenuAnimations.spring(toggleSpring, target, deltaSec, 195.0f, 20.5f, MenuAnimations.current());
            toggleProgress = toggleSpring[0];
        }
    }

    private Supplier<String> textGetter;
    private Consumer<String> textSetter;
    private String placeholder = "";

    private final String id;
    private final String title;
    private final String description;
    private final ConfigCategory category;
    private final Type type;
    private String keywords;

    // Boolean
    private Supplier<Boolean> getterBool;
    private Consumer<Boolean> setterBool;

    // Slider
    private Supplier<Float> getterFloat;
    private Consumer<Float> setterFloat;
    private float minVal;
    private float maxVal;
    private Function<Float, String> formatter;
    /** The config field a slider shows, or null for one made from a plain getter, whose default is not known. */
    private Function<AlpakaConfig, Float> sliderField;

    // Action
    private Consumer<Screen> actionHandler;
    private String actionLabel;
    /** Set for color options only: the current color, which the button shows as its swatch. */
    private java.util.function.IntSupplier colorGetter;

    // Dropdown
    private List<ToggleEntry> entries;
    private boolean expanded = false;

    // Animation & Hover state tracking
    private float hoverProgress = 0.0f;
    /** 0..1 knob position of a BOOLEAN option, springing toward its state; -1 until first drawn. */
    private float toggleProgress = -1.0f;
    private final float[] toggleSpring = new float[2];

    // Header constructor
    public ConfigOption(String title, ConfigCategory category) {
        this.id = title.toLowerCase(Locale.ROOT).replace(" ", "_");
        this.title = title;
        this.description = "";
        this.category = category;
        this.type = Type.HEADER;
        this.keywords = title.toLowerCase(Locale.ROOT);
    }

    // Preview constructor, see preview()
    private ConfigOption(String title, ConfigCategory category, Type type, String id) {
        this.id = id;
        this.title = title;
        this.description = "";
        this.category = category;
        this.type = type;
        this.keywords = title.toLowerCase(Locale.ROOT);
    }

    // Boolean option constructor
    public ConfigOption(String id, String title, String description, ConfigCategory category,
                        Supplier<Boolean> getterBool, Consumer<Boolean> setterBool, String keywords) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
        this.type = Type.BOOLEAN;
        this.getterBool = getterBool;
        this.setterBool = setterBool;
        this.keywords = (title + " " + description + " " + keywords).toLowerCase(Locale.ROOT);
    }

    // Float Slider option constructor
    public ConfigOption(String id, String title, String description, ConfigCategory category,
                        Supplier<Float> getterFloat, Consumer<Float> setterFloat,
                        float minVal, float maxVal, Function<Float, String> formatter, String keywords) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
        this.type = Type.SLIDER;
        this.getterFloat = getterFloat;
        this.setterFloat = setterFloat;
        this.minVal = minVal;
        this.maxVal = maxVal;
        this.formatter = formatter;
        this.keywords = (title + " " + description + " " + keywords).toLowerCase(Locale.ROOT);
    }

    /**
     * A slider over a field of the config. Given the field rather than a getter, as a color option
     * is, so its default can be read from a fresh config and the menu can offer to go back to it.
     */
    public ConfigOption(String id, String title, String description, ConfigCategory category,
                        Function<AlpakaConfig, Float> field, Consumer<Float> setterFloat,
                        float minVal, float maxVal, Function<Float, String> formatter, String keywords) {
        this(id, title, description, category, () -> field.apply(AlpakaConfig.instance), setterFloat,
                minVal, maxVal, formatter, keywords);
        this.sliderField = field;
    }

    // Action button constructor
    public ConfigOption(String id, String title, String description, ConfigCategory category,
                        String actionLabel, Consumer<Screen> actionHandler, String keywords) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
        this.type = Type.ACTION;
        this.actionLabel = actionLabel;
        this.actionHandler = actionHandler;
        this.keywords = (title + " " + description + " " + keywords).toLowerCase(Locale.ROOT);
    }

    /**
     * A color option: a button showing the current color as a swatch, which opens the color
     * picker. Every color setting is made this way, so the config screen needs no list of them.
     *
     * The option is given the config field rather than a getter, so its default can be read from a
     * fresh config: the picker's reset button goes back to that without a second copy of it here.
     */
    public static ConfigOption color(String id, String title, String description, ConfigCategory category,
                                     java.util.function.ToIntFunction<AlpakaConfig> field,
                                     java.util.function.IntConsumer setter, String keywords) {
        java.util.function.IntSupplier getter = () -> field.applyAsInt(AlpakaConfig.instance);
        int defaultColor = field.applyAsInt(defaults());
        ConfigOption[] self = new ConfigOption[1];
        ConfigOption option = new ConfigOption(id, title, description, category, "Choose Color",
                parent -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(
                        new net.alpaka.addons.client.ColorPickerScreen(parent, title, getter.getAsInt(),
                                defaultColor, setter::accept, self[0].chromaSpec(), self[0].gradientSpec())),
                keywords);
        self[0] = option;
        option.colorGetter = getter;
        option.colorSetter = setter;
        option.colorDefault = defaultColor;
        return option;
    }

    /** Set for color options only: writes the color, and what a fresh config holds. */
    private java.util.function.IntConsumer colorSetter;
    private int colorDefault;

    /** The color as it is stored, without the rainbow {@link #getColor} lays over it. */
    public int getStoredColor() { return colorGetter.getAsInt(); }

    /** Sets a color option's color, the same way its picker does. */
    public void setColor(int argb) {
        if (colorSetter != null) colorSetter.accept(argb);
    }

    /** The color a fresh config holds for this option. */
    public int getDefaultColor() { return colorDefault; }

    /** Whether the option's picker offers more than one color: a rainbow or a gradient. */
    public boolean hasColorEffects() { return chromaField != null || gradientEndField != null; }

    /** The color option's rainbow, or null for one without; see {@link #withChroma}. */
    private java.util.function.Function<AlpakaConfig, net.alpaka.addons.config.Chroma> chromaField;
    private boolean chromaSpread;

    /**
     * Lets this color option be a moving rainbow instead: its picker gets a Chroma switch with
     * speed and saturation sliders. Only for options where a rainbow makes sense, so it is asked for
     * per option rather than offered by every picker.
     *
     * @param spread whether the rainbow runs along something (the letters of a text), which adds
     *               a Size slider for how far one rainbow reaches
     */
    public ConfigOption withChroma(java.util.function.Function<AlpakaConfig, net.alpaka.addons.config.Chroma> field,
                                   boolean spread) {
        this.chromaField = field;
        this.chromaSpread = spread;
        return this;
    }

    private net.alpaka.addons.client.ColorPickerScreen.ChromaSpec chromaSpec() {
        if (chromaField == null) return null;
        // The sanitizer puts a missing chroma back on load, so the live one is always there.
        return new net.alpaka.addons.client.ColorPickerScreen.ChromaSpec(
                chromaField.apply(AlpakaConfig.instance), chromaField.apply(defaults()), chromaSpread);
    }

    /** The color option's second color and its Gradient switch, or null; see {@link #withGradient}. */
    private java.util.function.ToIntFunction<AlpakaConfig> gradientEndField;
    private java.util.function.IntConsumer gradientEndSetter;
    private java.util.function.Predicate<AlpakaConfig> gradientOnField;
    private java.util.function.Consumer<Boolean> gradientOnSetter;

    /**
     * Lets this color option be a gradient as well: its picker offers Solid and Gradient, and in
     * Gradient edits a second color, the end, next to the option's own, the start. Only for
     * options that color text, where a gradient runs along the letters.
     */
    public ConfigOption withGradient(java.util.function.ToIntFunction<AlpakaConfig> endField,
                                     java.util.function.IntConsumer endSetter,
                                     java.util.function.Predicate<AlpakaConfig> onField,
                                     java.util.function.Consumer<Boolean> onSetter) {
        this.gradientEndField = endField;
        this.gradientEndSetter = endSetter;
        this.gradientOnField = onField;
        this.gradientOnSetter = onSetter;
        return this;
    }

    private net.alpaka.addons.client.ColorPickerScreen.GradientSpec gradientSpec() {
        if (gradientEndField == null) return null;
        return new net.alpaka.addons.client.ColorPickerScreen.GradientSpec(
                gradientEndField.applyAsInt(AlpakaConfig.instance), gradientEndField.applyAsInt(defaults()),
                gradientOnField.test(AlpakaConfig.instance), gradientOnField.test(defaults()),
                (on, end) -> {
                    gradientEndSetter.accept(end);
                    gradientOnSetter.accept(on);
                });
    }

    /**
     * The end color while this option shows a gradient, for its swatch in the config list; null
     * while it is one color (or a rainbow, which {@link #getColor} shows).
     */
    public Integer getGradientEnd() {
        if (gradientEndField == null || !gradientOnField.test(AlpakaConfig.instance)) return null;
        if (chromaField != null) {
            net.alpaka.addons.config.Chroma chroma = chromaField.apply(AlpakaConfig.instance);
            if (chroma != null && chroma.enabled) return null;
        }
        return gradientEndField.applyAsInt(AlpakaConfig.instance);
    }

    /** How a color option colors: with its one color, as a gradient to a second one, or as a rainbow. */
    public enum ColorMode {
        SOLID("Solid"), GRADIENT("Gradient"), CHROMA("Chroma");

        public final String label;

        ColorMode(String label) { this.label = label; }
    }

    /** The modes this color option offers, in the order its picker lists them; Solid is always one. */
    public List<ColorMode> getColorModes() {
        List<ColorMode> modes = new java.util.ArrayList<>(3);
        modes.add(ColorMode.SOLID);
        if (gradientEndField != null) modes.add(ColorMode.GRADIENT);
        if (chromaField != null) modes.add(ColorMode.CHROMA);
        return modes;
    }

    /** The mode the option is in now. A rainbow that is on wins over a gradient, as it does where the color is drawn. */
    public ColorMode getColorMode() {
        net.alpaka.addons.config.Chroma chroma = getChroma();
        if (chroma != null && chroma.enabled) return ColorMode.CHROMA;
        return gradientEndField != null && gradientOnField.test(AlpakaConfig.instance) ? ColorMode.GRADIENT : ColorMode.SOLID;
    }

    /**
     * Puts the option into a mode it offers, the way its picker's mode buttons do: Chroma leaves
     * the gradient as it was, so switching the rainbow off again brings back what was there before.
     * Does not save; like the picker, the caller does once it is done.
     */
    public void setColorMode(ColorMode mode) {
        net.alpaka.addons.config.Chroma chroma = getChroma();
        if (chroma != null) chroma.enabled = mode == ColorMode.CHROMA;
        if (mode == ColorMode.CHROMA) return;
        if (gradientEndField != null) gradientOnSetter.accept(mode == ColorMode.GRADIENT);
    }

    /** The option's rainbow in the live config, to read and to set; null for an option without one. */
    public net.alpaka.addons.config.Chroma getChroma() {
        return chromaField == null ? null : chromaField.apply(AlpakaConfig.instance);
    }

    /** Whether the rainbow runs along something, such as the letters of a text, and so has a size. */
    public boolean isChromaSpread() { return chromaSpread; }

    /** The gradient's second color as it is stored, whether or not the gradient is on; 0 without one. */
    public int getStoredGradientEnd() {
        return gradientEndField == null ? 0 : gradientEndField.applyAsInt(AlpakaConfig.instance);
    }

    /** Sets the gradient's second color. Does not save, see {@link #setColorMode}. */
    public void setGradientEnd(int argb) {
        if (gradientEndSetter != null) gradientEndSetter.accept(argb);
    }

    /** The second color a fresh config holds. */
    public int getDefaultGradientEnd() {
        return gradientEndField == null ? 0 : gradientEndField.applyAsInt(defaults());
    }

    /** A config as freshly created, for reading defaults from; made once, never saved. */
    private static AlpakaConfig defaults;

    private static AlpakaConfig defaults() {
        if (defaults == null) {
            defaults = new AlpakaConfig();
        }
        return defaults;
    }

    // Dropdown constructor
    public ConfigOption(String id, String title, String description, ConfigCategory category,
                        List<ToggleEntry> entries, String keywords) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
        this.type = Type.DROPDOWN;
        this.entries = entries;
        // Entry labels join the search index, so searching for a line by name still finds the
        // dropdown that holds it rather than turning up nothing.
        StringBuilder entryText = new StringBuilder();
        if (entries != null) {
            for (ToggleEntry entry : entries) entryText.append(' ').append(entry.getLabel());
        }
        this.keywords = (title + " " + description + " " + keywords + entryText).toLowerCase(Locale.ROOT);
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public ConfigCategory getCategory() { return category; }
    public Type getType() { return type; }

    /**
     * A search box's contents in the form {@link #matchesNormalized} expects.
     *
     * Kept separate so a caller filtering the whole option list normalises once instead of once per
     * option - the config screen does this several times a frame while a search is active.
     */
    public static String normalizeQuery(String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    }

    /** Whether this option matches an already-normalised query. Allocation-free. */
    public boolean matchesNormalized(String normalizedQuery) {
        if (normalizedQuery.isEmpty()) return true;
        // keywords already holds the title and description, lowercased, so one test covers all three.
        return keywords.contains(normalizedQuery);
    }

    public boolean matches(String query) {
        return matchesNormalized(normalizeQuery(query));
    }

    // Dropdown getters/setters
    public List<ToggleEntry> getEntries() { return entries; }
    public int getEntryCount() { return entries == null ? 0 : entries.size(); }
    public boolean isExpanded() { return expanded; }
    public void setExpanded(boolean expanded) { this.expanded = expanded; }
    public void toggleExpanded() { this.expanded = !this.expanded; }

    /** How many of this dropdown's lines are ticked, for the collapsed summary. */
    public int getEnabledEntryCount() {
        if (entries == null) return 0;
        int count = 0;
        for (ToggleEntry entry : entries) {
            if (entry.get()) count++;
        }
        return count;
    }

    // Boolean getters/setters
    public boolean getBool() { return getterBool != null && getterBool.get(); }
    public void toggleBool() {
        if (setterBool != null) {
            setterBool.accept(!getBool());
        }
    }

    // Slider getters/setters
    /**
     * The value, clamped to the slider's range. A hand-edited or old config can hold an index past
     * the end of a choice list, and the formatters index their name arrays with it every frame.
     */
    public float getFloat() {
        if (getterFloat == null) return minVal;
        float value = getterFloat.get();
        if (maxVal <= minVal || Float.isNaN(value)) return Float.isNaN(value) ? minVal : value;
        return Math.max(minVal, Math.min(maxVal, value));
    }
    public void setFloat(float val) {
        if (setterFloat != null) {
            setterFloat.accept(Math.max(minVal, Math.min(maxVal, val)));
        }
    }
    /**
     * Puts a slider's stored value back inside the range when it lies outside it. A value inside is
     * never written, so a setter's rounding cannot touch it. Returns whether the value changed.
     */
    public boolean clampStoredValue() {
        if (type != Type.SLIDER || getterFloat == null || setterFloat == null || maxVal <= minVal) return false;
        float stored = getterFloat.get();
        if (stored >= minVal && stored <= maxVal) return false;
        setFloat(getFloat());
        return true;
    }
    public float getMinVal() { return minVal; }
    public float getMaxVal() { return maxVal; }

    /** Whether the slider's default is known, so it can be put back to it. */
    public boolean hasSliderDefault() { return sliderField != null; }

    /** The value a fresh config holds for a slider with {@link #hasSliderDefault}. */
    public float getDefaultFloat() {
        return Math.max(minVal, Math.min(maxVal, sliderField.apply(defaults())));
    }

    /**
     * Whether the slider is away from its default, as the player sees it: a drag back to the same
     * shown number counts as the default, even when the value behind it is off by a fraction.
     */
    public boolean isSliderChanged() {
        return sliderField != null && !format(getDefaultFloat()).equals(getFormattedValue());
    }

    public void resetSlider() {
        if (sliderField != null) setFloat(getDefaultFloat());
    }

    public double getSliderNormalizedValue() {
        if (maxVal <= minVal) return 0.0;
        return (getFloat() - minVal) / (maxVal - minVal);
    }

    public void setSliderNormalizedValue(double normalized) {
        float val = (float) (minVal + normalized * (maxVal - minVal));
        setFloat(val);
    }

    /** The last value {@link #getFormattedValue} formatted, and its text. */
    private float formattedFor = Float.NaN;
    private String formatted;

    /** How the slider words a value that is not (yet) its own, for a menu that draws the slider itself. */
    public String format(float value) {
        return formatter != null ? formatter.apply(value) : String.format(Locale.ROOT, "%.1f", value);
    }

    public String getFormattedValue() {
        float value = getFloat();
        // A list that changes while the game runs names an index differently from one moment to
        // the next, so its text is not kept.
        if (choiceSource != null) return format(value);
        // Asked for every frame the slider is on screen; the text only changes with the value, as
        // every other formatter is a plain function of it. Compared by bits, so -0.0 and 0.0 keep
        // their own texts.
        if (formatted == null || Float.floatToRawIntBits(value) != Float.floatToRawIntBits(formattedFor)) {
            formatted = format(value);
            formattedFor = value;
        }
        return formatted;
    }

    // Action
    public String getActionLabel() { return actionLabel != null ? actionLabel : "Open…"; }

    private String[] choices;

    /**
     * Makes this slider a pick from a list: the value is an index into {@code names}, and the
     * settings show it as a select field that opens the list, not as a track to drag along.
     */
    public ConfigOption choices(String[] names) {
        this.choices = names;
        return this;
    }

    private Supplier<String[]> choiceSource;

    /**
     * Like {@link #choices(String[])}, for a list that changes while the game runs (saved files,
     * say): the names are asked for each time they are shown. Give the slider a range wide enough
     * for the longest list; the index is clamped to the list anyway.
     */
    public ConfigOption choices(Supplier<String[]> names) {
        this.choiceSource = names;
        return this;
    }

    /** The names to pick from, or null for an ordinary slider. */
    public String[] getChoices() { return choiceSource != null ? choiceSource.get() : choices; }

    /** The index of the current choice, clamped to the list. */
    public int getChoiceIndex() {
        String[] names = getChoices();
        if (names == null || names.length == 0) return 0;
        return Math.max(0, Math.min(names.length - 1, Math.round(getFloat())));
    }

    private Supplier<net.minecraft.network.chat.Component> previewText;

    /**
     * A live sample of what a feature puts on screen - a chat line, say - drawn in its settings and
     * rebuilt every frame, so ticking one of the feature's toggles shows its effect at once.
     */
    public static ConfigOption preview(String id, String title, ConfigCategory category,
                                       Supplier<net.minecraft.network.chat.Component> text) {
        ConfigOption option = new ConfigOption(title, category, Type.PREVIEW, id);
        option.previewText = text;
        return option;
    }

    /**
     * The list of saved viewmodel presets: a card per preset with its name, Load, Save and Delete,
     * and a button that adds one. A single option, because how many presets there are changes while
     * the menu is open and the option list is built once.
     */
    public static ConfigOption presets(String id, String title, ConfigCategory category, String keywords) {
        ConfigOption option = new ConfigOption(title, category, Type.PRESETS, id);
        option.keywords = (title + " " + keywords).toLowerCase(Locale.ROOT);
        return option;
    }

    private Supplier<net.minecraft.client.KeyMapping> keyMapping;

    /**
     * One of the mod's keys, shown as a field with the bound key: a click on it waits for the next
     * key or mouse button. Placed in the settings of the feature it belongs to, which is why the keys
     * are not in vanilla's Controls; see AlpakaKeyBinds.
     *
     * The mapping is given as a supplier because the features make theirs when they register, which
     * may be after this list is built.
     */
    public static ConfigOption keybind(String id, String title, String description, ConfigCategory category,
                                       Supplier<net.minecraft.client.KeyMapping> mapping, String keywords) {
        ConfigOption option = new ConfigOption(id, title, description, category, Type.KEYBIND,
                (title + " " + description + " key keybind hotkey bind button " + keywords).toLowerCase(Locale.ROOT));
        option.keyMapping = mapping;
        return option;
    }

    private ConfigOption(String id, String title, String description, ConfigCategory category, Type type, String keywords) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
        this.type = type;
        this.keywords = keywords;
    }

    /** The key mapping a keybind option sets, or null while its feature has not registered it. */
    public net.minecraft.client.KeyMapping getKeyMapping() {
        return keyMapping == null ? null : keyMapping.get();
    }

    /** The sample a preview shows. */
    public net.minecraft.network.chat.Component getPreviewText() {
        return previewText == null ? net.minecraft.network.chat.Component.empty() : previewText.get();
    }

    /** Whether this is a color option, made by {@link #color}. */
    public boolean isColor() { return colorGetter != null; }

    /** The color a color option currently holds. */
    public int getColor() {
        int color = colorGetter.getAsInt();
        if (chromaField != null) {
            net.alpaka.addons.config.Chroma chroma = chromaField.apply(AlpakaConfig.instance);
            // The swatch shows the rainbow moving, so the row tells at a glance that Chroma is on.
            if (chroma != null && chroma.enabled) return (color & 0xFF000000) | chroma.rgbNow(0.0);
        }
        return color;
    }

    private boolean dangerous = false;

    /**
     * Makes this action ask first, in a dialog, for actions that overwrite or throw away something the
     * player set: resetting settings, saving over a preset. The action runs only once the dialog's
     * confirm button is clicked; Cancel and Escape go back to the menu without doing anything.
     *
     * @param dangerous whether the action destroys settings: its row and the dialog's confirm button
     *                  are then red, otherwise the confirm button carries the accent
     */
    public ConfigOption confirm(String title, String message, String confirmLabel, boolean dangerous) {
        Consumer<Screen> action = this.actionHandler;
        this.actionHandler = parent -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(
                new net.alpaka.addons.client.AlpakaConfirmScreen(parent, title, message, confirmLabel, dangerous,
                        () -> action.accept(parent)));
        this.dangerous = dangerous;
        return this;
    }

    /** Whether this action destroys settings, which its row shows in red. */
    public boolean isDangerous() { return dangerous; }

    public void triggerAction(Screen parent) {
        if (actionHandler != null) {
            actionHandler.accept(parent);
        }
    }

    // Animation & Hover states
    public float getHoverProgress() { return hoverProgress; }
    public void updateHoverProgress(boolean isHovered, float deltaSec) {
        this.hoverProgress = PloppAnimation.interpolate(hoverProgress, isHovered ? 1.0f : 0.0f, deltaSec, 12.0f);
    }

    /** Where the toggle knob is drawn, 0 (off) to 1 (on); the real state until first updated. */
    public float getToggleProgress() {
        return toggleProgress < 0.0f ? (getBool() ? 1.0f : 0.0f) : toggleProgress;
    }

    public void updateToggleProgress(float deltaSec) {
        float target = getBool() ? 1.0f : 0.0f;
        if (toggleProgress < 0.0f) {
            toggleProgress = target;
            toggleSpring[0] = target;
            toggleSpring[1] = 0.0f;
            return;
        }
        toggleSpring[0] = toggleProgress;
        MenuAnimations.spring(toggleSpring, target, deltaSec, 195.0f, 20.5f, MenuAnimations.current());
        toggleProgress = toggleSpring[0];
    }


    /**
     * A free-text option, edited inline in the config list.
     *
     * Exists because some settings are a name rather than a choice - the bridge bot's account, say -
     * and routing those through a button that opens its own screen makes typing one word a
     * three-click detour.
     */
    public ConfigOption(String id, String title, String description, ConfigCategory category,
                        Supplier<String> getter, Consumer<String> setter,
                        String placeholder, String keywords) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
        this.type = Type.TEXT;
        this.textGetter = getter;
        this.textSetter = setter;
        this.placeholder = placeholder;
        this.keywords = (title + " " + description + " " + keywords).toLowerCase(Locale.ROOT);
    }

    public String getText() {
        return textGetter != null ? textGetter.get() : "";
    }

    public void setText(String value) {
        if (textSetter != null) textSetter.accept(value);
    }

    public String getPlaceholder() {
        return placeholder;
    }

    private boolean secret = false;
    private int maxLength = 32;

    /**
     * Marks a text option as a secret, such as an API key: shown masked but for its last four
     * characters, and long enough to paste one in.
     */
    public ConfigOption secret(int maxLength) {
        this.secret = true;
        this.maxLength = maxLength;
        return this;
    }

    public boolean isSecret() {
        return secret;
    }

    /** How many characters the text may have. */
    public int getMaxLength() {
        return maxLength;
    }

    /** The text as the field shows it: a secret masked but for its end, so the player can tell which key it is. */
    public String getShownText() {
        String text = getText();
        if (!secret || text.isEmpty()) return text;
        // Drawn every frame; the mask only changes with the text.
        if (text.equals(shownTextFor)) return shownText;
        String end = text.length() > 8 ? text.substring(text.length() - 4) : "";
        shownText = "•".repeat(Math.min(10, text.length() - end.length())) + end;
        shownTextFor = text;
        return shownText;
    }

    private String shownTextFor;
    private String shownText;

    /**
     * What the field shows while the text is being edited: for a secret, one dot for each hidden
     * character, so the caret and the selection land on the right characters; null for any other
     * text, which shows as it is.
     */
    public String getEditingMask(String text) {
        if (!secret || text.isEmpty()) return null;
        int hidden = text.length() > 8 ? text.length() - 4 : text.length();
        return "•".repeat(hidden) + text.substring(hidden);
    }
}
