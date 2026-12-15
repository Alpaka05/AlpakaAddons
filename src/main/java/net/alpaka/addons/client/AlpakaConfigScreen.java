package net.alpaka.addons.client;

import net.alpaka.addons.utils.MouseButtons;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.ConfigCategory;
import net.alpaka.addons.client.gui.ConfigOption;
import net.alpaka.addons.client.gui.ConfigTree;
import net.alpaka.addons.client.gui.EditableText;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.MenuAnimations;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.client.hud.HudEditorScreen;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.viewmodel.ViewmodelMouse;
import net.alpaka.addons.utils.ModVersion;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The config menu, redesigned for 2.0: three columns instead of one long list of cards.
 *
 * <ul>
 *   <li>Left, the sections - the old headers - grouped under their categories.</li>
 *   <li>In the middle, the features of the chosen section, one slim row each with its switch.</li>
 *   <li>On the right, everything that belongs to the chosen feature: its description, folded
 *       away on request, and its settings as plain rows without boxes.</li>
 * </ul>
 *
 * What belongs to which feature comes from {@link ConfigTree}. Searching lists every feature with a
 * match, from any section.
 *
 * Clickable areas are collected while drawing and tested against on the next click, so what is
 * drawn and what reacts can never disagree about where a row is.
 */
public class AlpakaConfigScreen extends Screen implements net.alpaka.addons.client.gui.NoticeHost, net.alpaka.addons.client.gui.TakesTypedText {

    // ---- Colors (the rest are AlpakaStyle's) --------------------------------------------------

    /** A preview's text color where its own codes set none: the chat's white. */
    private static final int CHAT_TEXT = 0xFFFFFFFF;

    // ---- Layout, in GUI pixels ------------------------------------------------------------------

    private static final int HEADER_H = AlpakaStyle.HEADER_H;
    private static final int PAD = AlpakaStyle.PAD;
    private static final int LINE_H = 9;
    private static final int GROUP_LABEL_H = 13;
    private static final int SECTION_ROW_H = 13;
    private static final int FEATURE_ROW_H = 20;
    private static final int FEATURE_ROW_GAP = 3;
    private static final int SETTING_ROW_H = 16;
    private static final int SLIDER_ROW_H = 24;
    private static final int ACTION_ROW_H = 18;
    /** Space above and below a full-width button, so a hovered row next to it doesn't merge with it into one box. */
    private static final int ACTION_GAP = 2;
    private static final int TOGGLE_W = 16;
    private static final int TOGGLE_H = 9;
    private static final int SWATCH_W = 16;
    private static final int SWATCH_H = 9;
    private static final int TEXT_FIELD_W = 76;
    private static final int CHOICE_FIELD_W = 84;
    private static final int KEY_FIELD_W = 76;
    private static final int PREVIEW_LABEL_H = 12;
    private static final int PREVIEW_PAD = 5;
    private static final int MAX_TEXT_OPTION_LENGTH = 32;
    private static final int MAX_SEARCH_LENGTH = 35;
    private static final int PRESET_CARD_H = 20;
    private static final int PRESET_GAP = 4;
    private static final int PRESET_BUTTON_H = 14;
    private static final int PRESET_ICON = 14;
    private static final int PRESET_MIN_FIELD_W = 60;
    private static final long TOOLTIP_DELAY_MS = AlpakaStyle.TOOLTIP_DELAY_MS;

    // ---- State ----------------------------------------------------------------------------------

    private final Screen parent;
    /** The version under the logo; it cannot change while the game runs. */
    private final String versionLabel = "v" + ModVersion.mod().split("\\+")[0];
    /**
     * The build part after it, {@code +133.bc91868}, so a test build says which commit it is. Empty
     * on a release build.
     */
    private final String buildLabel = ModVersion.mod().contains("+")
            ? ModVersion.mod().substring(ModVersion.mod().indexOf('+')) : "";
    private final EditableText search = new EditableText(MAX_SEARCH_LENGTH);
    /** How far the search text is scrolled left to keep the caret in view, this frame. */
    private int searchScrollPx = 0;
    private boolean searchFocused = false;
    private long caretBlinkFrom = 0L;

    private ConfigTree.Section selectedSection;
    private ConfigTree.Feature selectedFeature;

    /** Whether the details panel shows the feature's description; one choice for every feature. */
    private boolean descriptionOpen = true;

    /**
     * Dropdowns opened in the details panel. Every list starts folded each time the config opens,
     * so a long list of switches doesn't push the rest of the feature's settings out of view.
     */
    private final Set<ConfigOption> expanded = new HashSet<>();

    private ConfigOption focusedText = null;
    /** The text, caret and selection of {@link #focusedText} while it is edited; written back on every change. */
    private EditableText textEdit = null;
    /** The text setting that was being edited when the current click came in, and whether Shift was held. */
    private ConfigOption textBeforeClick = null;
    private boolean clickShift = false;
    /** Where each text setting's field was drawn last frame, for the screenshot tour. */
    private final java.util.Map<String, int[]> devTextFields = new java.util.HashMap<>();
    /**
     * The name fields of the preset cards, one per preset by position, so typing into one goes
     * through the same path as every other text setting. Grown as presets are added.
     */
    private final List<ConfigOption> presetNameFields = new ArrayList<>();
    /** The choice setting whose list is open, if any; one at a time. */
    private ConfigOption openChoice = null;
    /** The keybind waiting for its new key or mouse button, if any. */
    private ConfigOption listeningKey = null;
    /**
     * Set when a key press bound a keybind. GLFW sends that key's character right after it, which
     * must not start a search; cleared on the next frame, so a key without a character (F5) can't
     * swallow a later one.
     */
    private boolean swallowBoundKeyChar = false;

    private final Scroll sidebarScroll = new Scroll();
    private final Scroll featureScroll = new Scroll();
    private final Scroll detailScroll = new Scroll();

    /** A slider being dragged, and the track it is dragged along. */
    private ConfigOption draggedSlider = null;
    private int dragTrackX;
    private int dragTrackW;

    private long openTimeMs = 0L;
    private long lastFrameMs = System.currentTimeMillis();

    // ---- Animation state ------------------------------------------------------------------------

    /** Per-control hover progress (0..1), keyed by the control object or a small string tag. */
    private final Map<Object, Float> hoverAnim = new HashMap<>();
    /** Per-section selection blend (0..1) so sidebar highlight eases instead of snapping. */
    private final Map<ConfigTree.Section, Float> sectionSelectAnim = new HashMap<>();
    /** Per-feature selection blend (0..1) so card highlight and title color ease instead of snapping. */
    private final Map<ConfigTree.Feature, Float> featureSelectAnim = new HashMap<>();
    /** Per-preset active highlight blend (0..1). */
    private final Map<Integer, Float> presetActiveAnim = new HashMap<>();
    /** Per-dropdown accordion expansion (0..1). */
    private final Map<ConfigOption, Float> dropdownAnim = new HashMap<>();
    /** Per-choice list expansion (0..1), kept while collapsing so closing animates out cleanly. */
    private final Map<ConfigOption, Float> choiceAnim = new HashMap<>();
    /** Per-field focus/listening underline progress (0..1). */
    private final Map<ConfigOption, Float> fieldFocusAnim = new HashMap<>();
    /** Per-slider smoothed display position (0..1) so clicks glide smoothly to the new value. */
    private final Map<ConfigOption, Double> sliderDisplay = new HashMap<>();

    /** Gliding selection indicator Y in sidebar content-space (NaN until first positioned). */
    private float sidebarIndicatorY = Float.NaN;
    /** 0..1 visibility of the sidebar selection pill (fades out while searching). */
    private float sidebarIndicatorAlpha = 1.0f;
    /** Gliding left accent bar Y in feature-list content-space (NaN until first positioned). */
    private float featureIndicatorY = Float.NaN;
    /** 0..1 visibility of the feature selection bar. */
    private float featureIndicatorAlpha = 0.0f;

    /** Section/search switch slide + fade transition in the middle column. */
    private long featureListAnimStart = 0L;
    private int featureListSlideDir = 1;
    /** Feature switch slide + fade transition in the right column and header title. */
    private long detailAnimStart = 0L;
    private int detailSlideDir = 1;

    /** Smooth accordion progress (0..1) for the description, More Options and setup mouse controls. */
    private float descriptionAnim = 1.0f;
    private float moreOptionsAnim = 0.0f;
    private float mouseControlsAnim = 1.0f;

    /** Smooth search bar focus/hover blend (0..1). */
    private float searchFocusAnim = 0.0f;
    private float searchHoverAnim = 0.0f;
    /** Whether the previous search state was active, to animate entering/leaving search once. */
    private boolean wasSearchingState = false;

    /**
     * Setup mode, for the Viewmodel section: the menu slides to the edge away from the main hand and folds down to the
     * selected feature's settings, so the item in hand stays in view while it is adjusted. Toggled
     * by the Setup button in the header, which only the Viewmodel section shows.
     */
    private boolean setupMode = false;
    /** 0 for the full menu, 1 for setup mode, eased in between. */
    private float setupProgress = 0.0f;
    /**
     * The mouse button that grabbed the item in setup mode, -1 when none did (see
     * {@link ViewmodelMouse}).
     */
    private int viewmodelDragButton = -1;
    /**
     * Whether that drag turns the item rather than moves it: a right drag, or a left one with Alt,
     * for a trackpad, where dragging with the right button is awkward.
     */
    private boolean viewmodelDragTurns = false;

    /**
     * What is under the mouse with a tooltip to show, and since when: a setting, with its
     * description, or a feature whose name had to be cut, with the whole name.
     */
    private Object hoveredTip = null;
    private String hoveredTipText = null;
    private long hoveredSince = 0L;

    /** Clickable areas of the last frame, front-most last. */
    private final List<Hit> hits = new ArrayList<>();

    private interface ClickAction {
        void run(double mouseX, double mouseY);
    }

    /**
     * A place that answers a click. Pressing a control clicks; grabbing a slider or putting the
     * caret in a field does not, as vanilla's own sliders and fields don't.
     */
    private record Hit(int x, int y, int w, int h, ClickAction action, boolean sound) {
        Hit(int x, int y, int w, int h, ClickAction action) {
            this(x, y, w, h, action, true);
        }

        static Hit quiet(int x, int y, int w, int h, ClickAction action) {
            return new Hit(x, y, w, h, action, false);
        }

        boolean contains(double mx, double my) {
            return AlpakaStyle.inside(mx, my, x, y, w, h);
        }
    }

    /** A column's scroll position, eased toward its target with smooth edge fades. */
    private static final class Scroll {
        double current;
        double target;
        double max;
        float topFade;
        float bottomFade;

        void update(float deltaSec) {
            target = Math.max(0, Math.min(max, target));
            current = MenuAnimations.damp(current, target, deltaSec, 13.0, 0.05);
            topFade = MenuAnimations.damp(topFade, current > 0.5 ? 1.0f : 0.0f, deltaSec, 16.0f);
            bottomFade = MenuAnimations.damp(bottomFade, current + 1.0 < max ? 1.0f : 0.0f, deltaSec, 16.0f);
        }

        void by(double amount) {
            target = Math.max(0, Math.min(max, target + amount));
        }

        void reset() {
            current = 0;
            target = 0;
            topFade = 0;
        }

        int offset() {
            return (int) Math.round(current);
        }
    }

    public AlpakaConfigScreen(Screen parent) {
        this(parent, "");
    }

    /** Opens with the search box already filled, for {@code /aa <term>}. */
    public AlpakaConfigScreen(Screen parent, String initialSearch) {
        super(GuiFont.text("Alpaka Addons Config"));
        this.parent = parent;
        this.search.setText(initialSearch == null ? "" : initialSearch.trim());
        this.wasSearchingState = searching();
        this.mouseControlsAnim = mouseControlsOpen ? 1.0f : 0.0f;
        List<ConfigTree.Group> groups = ConfigTree.groups();
        if (!groups.isEmpty() && !groups.get(0).sections.isEmpty()) {
            selectSection(groups.get(0).sections.get(0));
        }
        if (searching()) selectFirstResult();
    }

    /** For the screenshot tour: the screen opened on a section, and on a feature in it if given. */
    static AlpakaConfigScreen openOn(String sectionTitle, String featureTitle) {
        AlpakaConfigScreen screen = new AlpakaConfigScreen(null, "");
        for (ConfigTree.Group group : ConfigTree.groups()) {
            for (ConfigTree.Section section : group.sections) {
                if (!section.title.equals(sectionTitle)) continue;
                screen.selectSection(section);
                for (ConfigTree.Feature feature : section.features) {
                    if (feature.title.equals(featureTitle)) screen.selectFeature(feature);
                }
                screen.revealSelected = true;
            }
        }
        return screen;
    }

    /**
     * The screen opened on the feature that holds the option with this id, for the HUD editor's
     * right click. Null when no feature holds it.
     */
    public static AlpakaConfigScreen openOnOption(Screen parent, String optionId) {
        for (ConfigTree.Group group : ConfigTree.groups()) {
            for (ConfigTree.Section section : group.sections) {
                for (ConfigTree.Feature feature : section.features) {
                    boolean holds = feature.master != null && feature.master.getId().equals(optionId);
                    for (ConfigOption option : feature.settings) {
                        if (optionId.equals(option.getId())) holds = true;
                    }
                    if (!holds) continue;
                    AlpakaConfigScreen screen = new AlpakaConfigScreen(parent, "");
                    screen.selectSection(section);
                    screen.selectFeature(feature);
                    screen.revealSelected = true;
                    return screen;
                }
            }
        }
        return null;
    }

    /** For the screenshot tour: starts in setup mode, already folded. */
    AlpakaConfigScreen inSetupMode() {
        setupMode = true;
        setupProgress = 1.0f;
        return this;
    }

    /** For the screenshot tour: a search with More Options unfolded. */
    AlpakaConfigScreen withMoreOptionsOpen() {
        moreOptionsOpen = true;
        moreOptionsAnim = 1.0f;
        return this;
    }

    /** For the screenshot tour: opens the list of the selected feature's choice setting. */
    AlpakaConfigScreen withChoiceOpen() {
        if (selectedFeature != null) {
            for (ConfigOption option : selectedFeature.panelOptions()) {
                if (option.getChoices() != null) {
                    openChoice = option;
                    choiceAnim.put(option, 1.0f);
                }
            }
        }
        return this;
    }

    /** In setup mode a singleplayer world keeps running, so a test swing actually plays out. */
    @Override
    public boolean isPauseScreen() {
        return !setupMode;
    }

    @Override
    protected void init() {
        // Once only: back from a dialog or a picker the menu is simply there again, not opening anew.
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis();
        lastFrameMs = System.currentTimeMillis();
        ellipsized.clear();
        descriptionLinesText = null;
    }

    // ---- Selection ------------------------------------------------------------------------------

    private boolean searching() {
        return !search.getText().isBlank();
    }

    private String query() {
        return ConfigOption.normalizeQuery(search.getText());
    }

    private void selectSection(ConfigTree.Section section) {
        ConfigTree.Section previous = selectedSection;
        selectedSection = section;
        if (!isViewmodelSection()) setupMode = false;
        selectedFeature = section.features.isEmpty() ? null : section.features.get(0);
        openChoice = null;
        featureScroll.reset();
        detailScroll.reset();
        if (openTimeMs != 0L && section != previous) {
            long now = System.currentTimeMillis();
            featureListAnimStart = now;
            featureListSlideDir = sectionOrder(section) >= sectionOrder(previous) ? 1 : -1;
            featureIndicatorY = Float.NaN;
            detailAnimStart = now;
            detailSlideDir = 1;
        }
    }

    private void selectFeature(ConfigTree.Feature feature) {
        if (feature == selectedFeature) return;
        ConfigTree.Feature previous = selectedFeature;
        int prevIdx = previous == null ? -1 : listedFeatures().indexOf(previous);
        int nextIdx = feature == null ? -1 : listedFeatures().indexOf(feature);
        selectedFeature = feature;
        openChoice = null;
        detailScroll.reset();
        if (openTimeMs != 0L) {
            detailAnimStart = System.currentTimeMillis();
            detailSlideDir = (prevIdx >= 0 && nextIdx >= 0 && nextIdx < prevIdx) ? -1 : 1;
        }
    }

    /** Linear index of a section in the sidebar, so switching up vs. down slides in matching direction. */
    private static int sectionOrder(ConfigTree.Section target) {
        if (target == null) return 0;
        int idx = 0;
        for (ConfigTree.Group group : ConfigTree.groups()) {
            for (ConfigTree.Section section : group.sections) {
                if (section == target) return idx;
                idx++;
            }
        }
        return 0;
    }

    /** Set when a feature was chosen from outside the list, which then scrolls it into view. */
    private boolean revealSelected = false;

    /**
     * The search results for the text in {@link #listedFor}. The tree and every title and keyword in
     * it are fixed once built, so the same text always finds the same features; callers only read the
     * list.
     */
    private String listedFor = null;
    /** Whether {@link #listedCache} was built with More Options open. */
    private boolean listedOpen = false;
    private List<ConfigTree.Feature> listedCache = null;
    /** Features matched by description/settings, kept while More Options animates closed. */
    private List<ConfigTree.Feature> listedMoreFeatures = List.of();
    /**
     * Where in the listed features the More Options header goes: after the name matches, whether
     * the features found by their description or settings are listed under it or folded away. -1
     * when the search found none of those.
     */
    private int listedSplit = -1;
    /** How many features the search found only by their description or settings. */
    private int listedMoreCount = 0;
    /** Whether More Options shows its features; folded each time the menu opens. */
    private boolean moreOptionsOpen = false;

    /**
     * The features the middle column lists: the section's, or while searching the features whose
     * name matches, then those found by their description or settings if More Options is open.
     */
    private List<ConfigTree.Feature> listedFeatures() {
        if (!searching()) return selectedSection == null ? List.of() : selectedSection.features;
        String raw = search.getText();
        if (!raw.equals(listedFor) || moreOptionsOpen != listedOpen) {
            String q = query();
            // Name matches first, each group in menu order: what the player most likely means stays
            // on top instead of mixed in with every feature that merely mentions the word.
            List<ConfigTree.Feature> byName = new ArrayList<>();
            List<ConfigTree.Feature> byContent = new ArrayList<>();
            for (ConfigTree.Group group : ConfigTree.groups()) {
                for (ConfigTree.Section section : group.sections) {
                    for (ConfigTree.Feature feature : section.features) {
                        if (feature.matchesName(q)) byName.add(feature);
                        else if (feature.matches(q)) byContent.add(feature);
                    }
                }
            }
            listedSplit = byContent.isEmpty() ? -1 : byName.size();
            listedMoreCount = byContent.size();
            listedMoreFeatures = byContent;
            if (moreOptionsShown(byName.size())) byName.addAll(byContent);
            listedCache = byName;
            listedFor = raw;
            listedOpen = moreOptionsOpen;
        }
        return listedCache;
    }

    /** More Options is always open when no name matched, or the search would look empty. */
    private boolean moreOptionsShown(int nameMatches) {
        return moreOptionsOpen || nameMatches == 0;
    }

    private static final String MORE_OPTIONS_LABEL = "More Options";
    private static final int MORE_OPTIONS_H = 18;

    /** The room the More Options header takes in the middle column. */
    private int splitHeight() {
        if (!searching() || listedSplit < 0) return 0;
        return MORE_OPTIONS_H;
    }

    /** The top of a row in the middle column, below the label when it is past the split. */
    private int featureRowTop(int index) {
        int top = index * (FEATURE_ROW_H + FEATURE_ROW_GAP);
        if (searching() && listedSplit >= 0 && index >= listedSplit) top += splitHeight();
        return top;
    }

    private void selectFirstResult() {
        List<ConfigTree.Feature> found = listedFeatures();
        ConfigTree.Feature previous = selectedFeature;
        selectedFeature = found.isEmpty() ? null : found.get(0);
        featureScroll.reset();
        detailScroll.reset();
        if (openTimeMs != 0L && selectedFeature != previous) {
            detailAnimStart = System.currentTimeMillis();
            detailSlideDir = 1;
        }
    }

    private void onSearchChanged() {
        boolean nowSearching = searching();
        if (nowSearching) {
            List<ConfigTree.Feature> found = listedFeatures();
            if (!found.contains(selectedFeature)) selectFirstResult();
        } else if (selectedFeature != null) {
            selectedSection = selectedFeature.section;
        }
        if (openTimeMs != 0L && nowSearching != wasSearchingState) {
            featureListAnimStart = System.currentTimeMillis();
            featureListSlideDir = 1;
            featureIndicatorY = Float.NaN;
        }
        wasSearchingState = nowSearching;
        featureScroll.reset();
    }

    // ---- Geometry -------------------------------------------------------------------------------

    /** The full menu's width, before setup mode folds it. */
    private int fullPanelW() {
        return Math.max(240, Math.min(Math.min(640, this.width - 16), this.width - 8));
    }

    /** The sidebar: as wide as its longest section name needs, the rest going to the features. */
    private int fullSidebarW() {
        return Math.max(84, Math.min(104, (int) (fullPanelW() * 0.19)));
    }

    /** The features' column: wide enough that most names fit beside their switch uncut. */
    private int fullFeatureColumnW() {
        return (int) ((fullPanelW() - fullSidebarW()) * 0.46);
    }

    /** Setup mode's width: the settings column alone, a little wider than in the full menu. */
    private int setupPanelW() {
        int detail = fullPanelW() - fullSidebarW() - fullFeatureColumnW();
        return Math.min(this.width - 16, Math.max(detail, 190));
    }

    private int panelW() {
        return Math.round(lerp(fullPanelW(), setupPanelW(), setupProgress));
    }

    private int panelH() {
        return Math.max(160, Math.min(Math.min(380, this.height - 16), this.height - 8));
    }

    private int panelX() {
        float centred = (this.width - fullPanelW()) / 2.0f;
        // Away from the hand holding the item: the left edge for the right hand, and the other way.
        boolean rightHanded = this.minecraft == null
                || this.minecraft.options.mainHand().get() == net.minecraft.world.entity.HumanoidArm.RIGHT;
        float side = rightHanded ? 8 : this.width - setupPanelW() - 8;
        return Math.round(lerp(centred, side, setupProgress));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private boolean isViewmodelSection() {
        return selectedSection != null && "Viewmodel".equals(selectedSection.title) && !searching();
    }

    /** The Setup button, at the right end of the header. */
    private static final int SETUP_BTN_W = 44;

    private int panelY() {
        return (this.height - panelH()) / 2;
    }

    private int sidebarW() {
        return Math.round(fullSidebarW() * (1.0f - setupProgress));
    }

    private int featureColumnW() {
        return Math.round(fullFeatureColumnW() * (1.0f - setupProgress));
    }

    // ---- Drawing --------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        float deltaSec = Math.min(0.1f, (now - lastFrameMs) / 1000.0f);
        lastFrameMs = now;
        swallowBoundKeyChar = false;
        hits.clear();

        if (setupMode && !isViewmodelSection()) setupMode = false;
        float setupTarget = setupMode ? 1.0f : 0.0f;
        setupProgress = MenuAnimations.damp(setupProgress, setupTarget, deltaSec, 11.0f);
        if (Math.abs(setupProgress - setupTarget) < 0.003f) setupProgress = setupTarget;

        // Opened from the custom main menu, the menu itself is what shows behind the window.
        if (this.parent instanceof net.alpaka.addons.features.mainmenu.CustomMainMenuScreen menu) {
            menu.extractAsBackdrop(graphics, this.width, this.height, partialTick);
        }

        // In setup mode the world stays undimmed: it is what is being adjusted.
        float backdropAlpha = (1.0f - setupProgress) * MenuAnimations.backdropAlpha(openTimeMs, now);
        AlpakaStyle.backdrop(graphics, this.width, this.height, backdropAlpha);

        boolean scaling = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height);

        int x = panelX();
        int y = panelY();
        int w = panelW();
        int h = panelH();
        AlpakaStyle.panel(graphics, x, y, w, h);

        int sideW = sidebarW();
        int featW = featureColumnW();
        int featX = x + sideW;
        int detailX = featX + featW;
        int detailW = x + w - detailX;
        int bodyY = y + HEADER_H;
        int bodyH = h - HEADER_H;

        drawZones(graphics, x, y, w, h, sideW, featX);

        hoveredTipThisFrame = null;
        hoveredTipTextThisFrame = null;

        float detailRaw = MenuAnimations.progress(detailAnimStart, now, MenuAnimations.PANEL_SWITCH_MS);
        float detailAlpha = MenuAnimations.easeOutCubic(detailRaw);
        int detailSlideY = Math.round((1.0f - MenuAnimations.easeOutQuart(detailRaw)) * 7.0f * detailSlideDir);

        drawHeader(graphics, mouseX, mouseY, x, y, w, sideW, featX, featW, detailX, detailW, deltaSec, detailAlpha, detailSlideY);
        AlpakaStyle.headerLine(graphics, x, y, w);
        // Folding away in setup mode: clipped to their shrinking widths, and gone once folded.
        if (setupProgress < 0.999f) {
            graphics.enableScissor(x, bodyY, detailX, y + h);
            drawSidebar(graphics, mouseX, mouseY, x, bodyY, sideW, bodyH, deltaSec);
            drawFeatures(graphics, mouseX, mouseY, featX, bodyY, featW, bodyH, deltaSec, now);
            graphics.disableScissor();
            // Inside a framed page the columns part with a plain hairline; a brighter divider would
            // cut the page in two.
            int divider = AlpakaStyle.HEADER != AlpakaStyle.PANEL ? AlpakaStyle.LINE : AlpakaStyle.DIVIDER;
            ModernGuiUtils.drawRect(graphics, detailX, bodyY + 4, 1, bodyH - 8, divider);
        }
        // Setup mode keeps a legend of the mouse controls under the settings.
        mouseControlsAnim = MenuAnimations.damp(mouseControlsAnim, mouseControlsOpen ? 1.0f : 0.0f, deltaSec, 15.0f);
        int controlsH = mouseControlsShown() ? mouseControlsHeight(detailW - 1) : 0;
        drawDetails(graphics, mouseX, mouseY, detailX + 1, bodyY, detailW - 1, bodyH - controlsH, deltaSec, detailAlpha, detailSlideY);
        if (controlsH > 0) drawMouseControls(graphics, detailX + 1, bodyY + bodyH - controlsH, detailW - 1, controlsH);

        if (hoveredTipThisFrame != hoveredTip) {
            hoveredTip = hoveredTipThisFrame;
            hoveredTipText = hoveredTipTextThisFrame;
            hoveredSince = now;
        }
        if (hoveredTip != null && now - hoveredSince >= TOOLTIP_DELAY_MS && draggedSlider == null) {
            float tipAlpha = MenuAnimations.tooltipAlpha(hoveredSince + TOOLTIP_DELAY_MS, now);
            AlpakaStyle.tooltip(graphics, this.font, this.width, this.height, mouseX, mouseY, hoveredTipText, tipAlpha);
        }

        AlpakaStyle.endOpen(graphics, scaling);

        if (mouseControlsShown() && ViewmodelMouse.available()
                && (viewmodelDragButton >= 0 || onSetupView(mouseX, mouseY))) {
            graphics.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.RESIZE_ALL);
        }

        // Notices over the menu, where the HUD would hide them behind it.
        net.alpaka.addons.features.notification.AlpakaNotifications.renderOverScreen(graphics);
    }

    /**
     * The sidebar column and the header strip in their own tones, where the theme has them: each is
     * the panel's rounded shape clipped to its part, so it keeps the window's outer corners. Where
     * the two meet, the page inside gets a rounded corner of its own, so it reads as a sheet set
     * into the frame rather than a notch cut out of it.
     */
    private void drawZones(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int sideW, int featX) {
        int radius = AlpakaStyle.PANEL_RADIUS;
        AlpakaStyle.headerBand(graphics, x, y, w);
        boolean sidebar = AlpakaStyle.SIDEBAR != AlpakaStyle.PANEL && sideW > 0;
        if (sidebar) {
            graphics.enableScissor(x, y, x + sideW, y + h);
            ModernGuiUtils.drawRoundedRect(graphics, x, y, sideW + radius * 2, h, radius, AlpakaStyle.SIDEBAR);
            graphics.disableScissor();
        }
        if (sidebar && AlpakaStyle.HEADER != AlpakaStyle.PANEL && featX + radius * 2 <= x + w) {
            int bodyY = y + HEADER_H;
            ModernGuiUtils.drawRect(graphics, featX, bodyY, radius, radius, AlpakaStyle.HEADER);
            ModernGuiUtils.drawRoundedRect(graphics, featX, bodyY, radius * 2, radius * 2, radius, AlpakaStyle.PANEL);
        }
    }

    private Object hoveredTipThisFrame = null;
    private String hoveredTipTextThisFrame = null;

    private void drawHeader(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w,
                            int sideW, int featX, int featW, int detailX, int detailW,
                            float deltaSec, float detailAlpha, int detailSlideY) {
        // The logo and the search fold away with their columns in setup mode.
        if (setupProgress < 0.999f) {
            graphics.enableScissor(x, y, detailX, y + HEADER_H);
            drawLogoAndSearch(graphics, mouseX, mouseY, x, y, featX, featW, deltaSec);
            graphics.disableScissor();
        }

        // The chosen feature's name, over its settings; the Setup button beside it on Viewmodel.
        boolean setupButton = isViewmodelSection();
        boolean stepper = setupButton && setupMode && setupProgress > 0.5f && selectedSection.features.size() > 1;
        int titleShift = Math.round(detailSlideY * 0.45f);
        if (stepper) {
            // In setup mode the feature list is folded away, so the header steps through the
            // section's features instead: arrows either side of the name.
            int arrow = 14;
            int ay = y + (HEADER_H - arrow) / 2;
            int leftX = detailX + PAD - 2;
            int rightX = detailX + detailW - PAD - SETUP_BTN_W - 4 - arrow;
            boolean hoverLeft = inside(mouseX, mouseY, leftX, ay, arrow, arrow);
            boolean hoverRight = inside(mouseX, mouseY, rightX, ay, arrow, arrow);
            AlpakaStyle.chevronButton(graphics, leftX, ay, arrow, true, dampHover("step_left", hoverLeft, deltaSec), true);
            AlpakaStyle.chevronButton(graphics, rightX, ay, arrow, false, dampHover("step_right", hoverRight, deltaSec), true);
            hits.add(new Hit(leftX, ay, arrow, arrow, (mx, my) -> stepFeature(-1)));
            hits.add(new Hit(rightX, ay, arrow, arrow, (mx, my) -> stepFeature(1)));
            if (selectedFeature != null) {
                int from = leftX + arrow + 2;
                int room = rightX - 2 - from;
                String name = ellipsize(selectedFeature.title, room);
                int nameW = GuiFont.width(this.font, name);
                graphics.enableScissor(from, y, rightX - 2, y + HEADER_H);
                AlpakaStyle.title(graphics, this.font, name, from + (room - nameW) / 2, y + titleShift, detailAlpha);
                graphics.disableScissor();
            }
        } else if (selectedFeature != null) {
            int room = detailW - PAD * 2 - 4 - (setupButton ? SETUP_BTN_W + 6 : 0);
            String name = ellipsize(selectedFeature.title, room);
            graphics.enableScissor(detailX, y, detailX + detailW, y + HEADER_H);
            AlpakaStyle.title(graphics, this.font, name, detailX + PAD + 2, y + titleShift, detailAlpha);
            graphics.disableScissor();
        }
        if (setupButton) {
            int bx = detailX + detailW - PAD - SETUP_BTN_W;
            int by = AlpakaStyle.headerButtonY(y);
            boolean hover = inside(mouseX, mouseY, bx, by, SETUP_BTN_W, AlpakaStyle.BUTTON_H);
            AlpakaStyle.button(graphics, this.font, bx, by, SETUP_BTN_W,
                    AlpakaStyle.BUTTON_H, setupMode ? "Back" : "Setup",
                    dampHover("setup_btn", hover, deltaSec),
                    setupMode ? AlpakaStyle.ButtonKind.PRIMARY
                            : AlpakaStyle.ButtonKind.PLAIN, true, 1.0f);
            hits.add(new Hit(bx, by, SETUP_BTN_W, AlpakaStyle.BUTTON_H,
                    (mx, my) -> setupMode = !setupMode));
        }
    }

    /**
     * Whether the point is on the open view beside the folded menu, where the item in hand is
     * adjusted with the mouse.
     */
    private boolean onSetupView(double mouseX, double mouseY) {
        return setupMode && setupProgress >= 0.999f && isViewmodelSection()
                && !inside(mouseX, mouseY, panelX(), panelY(), panelW(), panelH());
    }

    private static final boolean MAC = net.minecraft.util.Util.getPlatform() == net.minecraft.util.Util.OS.OSX;

    /** What the mouse does on the open view in setup mode: what to press, and what it changes. */
    private static final String[][] MOUSE_CONTROLS = {
            {"Drag", "Move"},
            {"Shift + Drag/Scroll", "Forward/Back"},
            {MAC ? "Right Drag or Option + Drag" : "Right Drag or Alt + Drag", "Turn"},
            {"Shift + Right Drag", "Roll"},
            {"Scroll", "Size"},
    };
    private static final String MOUSE_CONTROLS_TITLE = "Mouse Controls (on the World)";
    private static final String MOUSE_CONTROLS_OFF = "Turn on Viewmodel Modifiers to adjust the item with the mouse.";
    private static final int CONTROLS_LINE_H = 11;
    private static final int CONTROLS_PAD = 6;
    /**
     * Whether the mouse controls are unfolded. Folded, only their heading is left, which gives a
     * small window's settings their room back; kept for the rest of the session.
     */
    private static boolean mouseControlsOpen = true;

    /** Whether the settings column ends in the mouse controls: in setup mode, once folded. */
    private boolean mouseControlsShown() {
        return setupMode && setupProgress >= 0.999f && isViewmodelSection();
    }

    private int mouseControlsHeight(int w) {
        int collapsed = CONTROLS_PAD * 2 + CONTROLS_LINE_H;
        if (mouseControlsAnim <= 0.002f) return collapsed;
        int lines = ViewmodelMouse.available() ? MOUSE_CONTROLS.length
                : this.font.split(GuiFont.text(MOUSE_CONTROLS_OFF), w - PAD * 2).size();
        int body = CONTROLS_LINE_H * lines + 2;
        return collapsed + Math.round(body * mouseControlsAnim);
    }

    /**
     * Under the settings in setup mode: how the item is adjusted with the mouse on the world beside
     * the menu, one control per line, or that Viewmodel Modifiers has to be on for it.
     */
    private void drawMouseControls(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
        int divider = AlpakaStyle.HEADER != AlpakaStyle.PANEL ? AlpakaStyle.LINE : AlpakaStyle.DIVIDER;
        ModernGuiUtils.drawRect(graphics, x + PAD - 2, y, w - PAD * 2 + 4, 1, divider);
        int left = x + PAD + 2;
        int right = x + w - PAD - 2;
        int ty = y + CONTROLS_PAD + 1;
        AlpakaStyle.groupLabel(graphics, this.font, MOUSE_CONTROLS_TITLE, left, ty);
        AlpakaStyle.chevron(graphics, right - 4, ty + 4, mouseControlsAnim, AlpakaStyle.TEXT_SOFT);
        hits.add(new Hit(x, y + 1, w, CONTROLS_PAD + CONTROLS_LINE_H, (mx, my) -> mouseControlsOpen = !mouseControlsOpen));
        if (mouseControlsAnim <= 0.005f) return;
        int bodyTop = ty + CONTROLS_LINE_H + 2;
        int bodyBottom = y + h;
        if (bodyBottom <= bodyTop) return;
        graphics.enableScissor(x, bodyTop, x + w, bodyBottom);
        ty = bodyTop - Math.round((1.0f - mouseControlsAnim) * 4.0f);
        if (!ViewmodelMouse.available()) {
            for (net.minecraft.util.FormattedCharSequence line : this.font.split(GuiFont.text(MOUSE_CONTROLS_OFF), right - left)) {
                drawText(graphics, line, left, ty, AlpakaStyle.TEXT_MUTED, mouseControlsAnim);
                ty += CONTROLS_LINE_H;
            }
            graphics.disableScissor();
            return;
        }
        for (String[] control : MOUSE_CONTROLS) {
            String action = control[1];
            int actionW = GuiFont.width(this.font, action);
            drawText(graphics, GuiFont.text(action), right - actionW, ty, AlpakaStyle.TEXT_MUTED, mouseControlsAnim);
            drawText(graphics, GuiFont.text(ellipsize(control[0], right - actionW - 8 - left)), left, ty, AlpakaStyle.TEXT, mouseControlsAnim);
            ty += CONTROLS_LINE_H;
        }
        graphics.disableScissor();
    }

    /** Grabs the item in hand when setup mode's open view is clicked, with the left or right button. */
    private boolean startViewmodelDrag(MouseButtonEvent event) {
        if (!MouseButtons.isLeftOrRight(event.button()) || !ViewmodelMouse.available() || !onSetupView(event.x(), event.y())) return false;
        for (Hit hit : hits) {
            if (hit.contains(event.x(), event.y())) return false;
        }
        viewmodelDragButton = event.button();
        viewmodelDragTurns = event.button() == MouseButtons.RIGHT || event.hasAltDown();
        // One write for the whole drag, as for a slider.
        AlpakaConfig.beginDeferredSaves();
        return true;
    }

    /** The previous or next feature of the selected section, wrapping round; for setup mode. */
    private void stepFeature(int direction) {
        List<ConfigTree.Feature> features = selectedSection.features;
        if (features.isEmpty()) return;
        int index = Math.max(0, features.indexOf(selectedFeature));
        selectFeature(features.get(Math.floorMod(index + direction, features.size())));
        revealSelected = true;
    }

    /**
     * The version under the logo. The build part follows it, shrunk as far as needed to end before
     * {@code right}: in the smallest layout a full test build's version would run under the search.
     */
    private void drawVersion(GuiGraphicsExtractor graphics, int x, int y, int right) {
        Component version = GuiFont.text(versionLabel);
        graphics.text(this.font, version, x, y, AlpakaStyle.TEXT_MUTED, false);
        if (buildLabel.isEmpty()) return;
        Component build = GuiFont.text(buildLabel);
        int bx = x + this.font.width(version);
        int width = this.font.width(build);
        float scale = Math.min(1f, Math.max(0.5f, (right - bx) / (float) width));
        // On a sidebar of its own tone a long build would run out over the next column's color,
        // so there it is cut at the sidebar's edge instead.
        int edge = right - 2;
        boolean clip = AlpakaStyle.SIDEBAR != AlpakaStyle.PANEL && bx + width * scale > edge;
        if (clip) graphics.enableScissor(bx, y - 1, edge, y + 10);
        graphics.pose().pushMatrix();
        // Bottom-aligned with the version, so the smaller text sits on the same line.
        graphics.pose().translate(bx, y + 8 * (1 - scale));
        graphics.pose().scale(scale, scale);
        graphics.text(this.font, build, 0, 0, AlpakaStyle.TEXT_MUTED, false);
        graphics.pose().popMatrix();
        if (clip) graphics.disableScissor();
    }

    private void drawLogoAndSearch(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int featX, int featW, float deltaSec) {
        // Logo: the name large, the version small beneath it.
        Component title = GuiFont.title("ALPAKA");
        if (title == null) title = GuiFont.text("ALPAKA");
        // In line with the sidebar's labels below it.
        graphics.text(this.font, title, x + PAD, y + 8, AlpakaStyle.TEXT, false);
        drawVersion(graphics, x + PAD, y + 22, featX + 4 - 6);

        // Search: a pill over the feature column.
        int sx = featX + 4;
        int sw = featW - 8;
        int sh = 18;
        int sy = y + (HEADER_H - sh) / 2;
        boolean hover = inside(mouseX, mouseY, sx, sy, sw, sh);
        searchFocusAnim = MenuAnimations.damp(searchFocusAnim, searchFocused ? 1.0f : 0.0f, deltaSec, 16.0f);
        searchHoverAnim = MenuAnimations.damp(searchHoverAnim, hover && !searchFocused ? 1.0f : 0.0f, deltaSec, 18.0f);
        ModernGuiUtils.drawRoundedRect(graphics, sx, sy, sw, sh, sh / 2, AlpakaStyle.FIELD);
        // On a dark header frame a LINE outline would hardly show, so hover there takes the divider.
        int hoverOutline = AlpakaStyle.HEADER != AlpakaStyle.PANEL ? AlpakaStyle.DIVIDER : AlpakaStyle.LINE;
        if (searchFocusAnim > 0.01f || searchHoverAnim > 0.01f) {
            int outline;
            if (searchFocusAnim > 0.01f && searchHoverAnim > 0.01f) {
                outline = ModernGuiUtils.lerpColor(AlpakaStyle.fade(hoverOutline, searchHoverAnim),
                        AlpakaStyle.fade(AlpakaStyle.accentDim(), searchFocusAnim), searchFocusAnim);
            } else if (searchFocusAnim > 0.01f) {
                outline = AlpakaStyle.fade(AlpakaStyle.accentDim(), searchFocusAnim);
            } else {
                outline = AlpakaStyle.fade(hoverOutline, searchHoverAnim);
            }
            ModernGuiUtils.drawRoundedOutline(graphics, sx, sy, sw, sh, sh / 2, outline);
        }

        int tx = sx + 9;
        int ty = sy + (sh - 8) / 2;
        int iconX = sx + sw - 16;
        // The text keeps clear of the icon: cut with an ellipsis at rest, scrolled to the caret
        // while typing.
        int room = iconX - 4 - tx;
        searchScrollPx = 0;
        if (search.isEmpty() && !searchFocused) {
            graphics.text(this.font, GuiFont.text("Search…"), tx, ty, AlpakaStyle.TEXT_MUTED, false);
        } else if (!searchFocused) {
            graphics.text(this.font, GuiFont.text(ellipsize(search.getText(), room)), tx, ty, AlpakaStyle.TEXT, false);
        } else {
            String text = search.getText();
            int caretPx = GuiFont.width(this.font, text.substring(0, search.getCaret()));
            searchScrollPx = Math.max(0, caretPx - room + 1);
            int ox = tx - searchScrollPx;
            graphics.enableScissor(tx, sy, tx + room + 1, sy + sh);
            if (search.hasSelection()) {
                int from = ox + GuiFont.width(this.font, text.substring(0, search.getSelectionStart()));
                int to = ox + GuiFont.width(this.font, text.substring(0, search.getSelectionEnd()));
                ModernGuiUtils.drawRect(graphics, from, ty - 1, to - from, 10, AlpakaStyle.accentDim());
            }
            graphics.text(this.font, GuiFont.text(text), ox, ty, AlpakaStyle.TEXT, false);
            if ((System.currentTimeMillis() - caretBlinkFrom) / 500 % 2 == 0) {
                ModernGuiUtils.drawRect(graphics, ox + caretPx, ty - 1, 1, 10, AlpakaStyle.TEXT);
            }
            graphics.disableScissor();
        }
        // The field first, the clear button after: the later hit is the one on top.
        int scrolled = searchScrollPx;
        hits.add(Hit.quiet(sx, sy, sw, sh, (mx, my) -> {
            searchFocused = true;
            caretBlinkFrom = System.currentTimeMillis();
            search.setCaretFromX((int) mx - tx + scrolled, s -> GuiFont.width(this.font, s), clickShift);
        }));
        if (!search.isEmpty()) {
            boolean hoverClear = inside(mouseX, mouseY, iconX - 3, sy + 2, 14, 14);
            float clearHoverP = dampHover("search_clear", hoverClear, deltaSec);
            // Just the cross, lit in the accent on hover; a box around it crowds the slim field.
            int gw = GuiFont.width(this.font, "✕");
            graphics.text(this.font, GuiFont.text("✕"), iconX - 3 + (14 - gw) / 2, sy + 5,
                    ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_MUTED, ModernGuiUtils.getAccentColor(), clearHoverP), false);
            hits.add(new Hit(iconX - 3, sy + 2, 14, 14, (mx, my) -> {
                search.setText("");
                onSearchChanged();
            }));
        } else {
            drawSearchIcon(graphics, iconX + 2, sy + 4,
                    ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_MUTED, ModernGuiUtils.getAccentColor(), searchFocusAnim));
        }
    }

    /** A magnifying glass: a ring of four short strokes and a handle, from plain fills. */
    private static void drawSearchIcon(GuiGraphicsExtractor graphics, int x, int y, int color) {
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, 7, 7, 3, color);
        ModernGuiUtils.drawRect(graphics, x + 6, y + 6, 1, 1, color);
        ModernGuiUtils.drawRect(graphics, x + 7, y + 7, 1, 1, color);
        ModernGuiUtils.drawRect(graphics, x + 8, y + 8, 1, 1, color);
    }

    private void drawSidebar(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int h, float deltaSec) {
        // The HUD editor's button sits in the bottom corner, below the sections, so it is one
        // click away whichever section is open.
        int footerH = AlpakaStyle.BUTTON_H + PAD + 9;
        drawHudEditorButton(graphics, mouseX, mouseY, x, y + h - AlpakaStyle.BUTTON_H - PAD, w, deltaSec);

        int clipY = y + 4;
        int clipH = h - 8 - footerH;
        int contentH = 4;
        float targetIndicatorY = Float.NaN;
        int scanY = 0;
        List<ConfigTree.Group> groups = ConfigTree.groups();
        for (int i = 0; i < groups.size(); i++) {
            ConfigTree.Group group = groups.get(i);
            scanY += GROUP_LABEL_H;
            for (ConfigTree.Section section : group.sections) {
                if (section == selectedSection) targetIndicatorY = scanY;
                scanY += SECTION_ROW_H;
            }
            if (i < groups.size() - 1) scanY += 9;
        }
        contentH += scanY;
        sidebarScroll.max = Math.max(0, contentH - clipH);
        sidebarScroll.update(deltaSec);

        boolean hasActiveSection = !searching() && !Float.isNaN(targetIndicatorY);
        sidebarIndicatorAlpha = MenuAnimations.damp(sidebarIndicatorAlpha, hasActiveSection ? 1.0f : 0.0f, deltaSec, 16.0f);
        if (!Float.isNaN(targetIndicatorY)) {
            if (Float.isNaN(sidebarIndicatorY)) sidebarIndicatorY = targetIndicatorY;
            else sidebarIndicatorY = MenuAnimations.damp(sidebarIndicatorY, targetIndicatorY, deltaSec, 16.0f);
        }

        graphics.enableScissor(x, clipY, x + w, clipY + clipH);
        int baseY = clipY + 2 - sidebarScroll.offset();

        // Gliding selection pill and slim accent bar behind the selected section.
        if (sidebarIndicatorAlpha > 0.01f && !Float.isNaN(sidebarIndicatorY)) {
            int accent = ModernGuiUtils.getAccentColor();
            float exactY = baseY + sidebarIndicatorY;
            int iy = (int) Math.floor(exactY);
            float fracY = exactY - iy;
            int pillX = x + PAD - 3;
            int pillW = w - PAD * 2 + 6;
            graphics.pose().pushMatrix();
            if (fracY > 0.001f) graphics.pose().translate(0.0f, fracY);
            ModernGuiUtils.drawRoundedRect(graphics, pillX, iy, pillW, SECTION_ROW_H, AlpakaStyle.FIELD_RADIUS,
                    AlpakaStyle.fade((accent & 0x00FFFFFF) | 0x22000000, sidebarIndicatorAlpha));
            ModernGuiUtils.drawRoundedRect(graphics, pillX, iy + 2, 2, SECTION_ROW_H - 4, 1,
                    AlpakaStyle.fade(accent, sidebarIndicatorAlpha));
            graphics.pose().popMatrix();
        }

        int rowY = baseY;
        for (int i = 0; i < groups.size(); i++) {
            ConfigTree.Group group = groups.get(i);
            AlpakaStyle.groupLabel(graphics, this.font, group.title, x + PAD, rowY + 2);
            rowY += GROUP_LABEL_H;
            for (ConfigTree.Section section : group.sections) {
                boolean selected = !searching() && section == selectedSection;
                boolean hover = inside(mouseX, mouseY, x, rowY, w, SECTION_ROW_H) && inside(mouseX, mouseY, x, clipY, w, clipH);
                float hoverP = dampHover(section, hover && !selected, deltaSec);
                float selP = dampSectionSelect(section, selected, deltaSec);
                if (hoverP > 0.01f) {
                    ModernGuiUtils.drawRoundedRect(graphics, x + PAD - 3, rowY, w - PAD * 2 + 6, SECTION_ROW_H,
                            AlpakaStyle.FIELD_RADIUS, AlpakaStyle.fade(AlpakaStyle.TEXT, hoverP * 0.06f));
                }
                int baseColor = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_SOFT, AlpakaStyle.TEXT, hoverP);
                int color = ModernGuiUtils.lerpColor(baseColor, ModernGuiUtils.getAccentColor(), selP);
                String label = ellipsize(section.title, w - PAD - 14);
                if (selP < 0.99f) {
                    ModernGuiUtils.drawRoundedRect(graphics, x + PAD + 1, rowY + 5, 2, 2, 1,
                            AlpakaStyle.fade(color, 1.0f - selP));
                }
                graphics.text(this.font, GuiFont.text(label), x + PAD + 7, rowY + 2, color, false);
                if (visible(rowY, SECTION_ROW_H, clipY, clipH)) {
                    hits.add(new Hit(x, Math.max(rowY, clipY), w, SECTION_ROW_H, (mx, my) -> {
                        if (searching()) {
                            search.setText("");
                            searchFocused = false;
                            wasSearchingState = false;
                        }
                        selectSection(section);
                    }));
                }
                rowY += SECTION_ROW_H;
            }
            if (i < groups.size() - 1) {
                ModernGuiUtils.drawRect(graphics, x + PAD, rowY + 4, w - PAD * 2, 1, AlpakaStyle.SIDEBAR_LINE);
                rowY += 9;
            }
        }
        AlpakaStyle.scrollFades(graphics, x, clipY, w, clipH, sidebarScroll.topFade, sidebarScroll.bottomFade,
                AlpakaStyle.SIDEBAR);
        graphics.disableScissor();
    }

    private void drawHudEditorButton(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, float deltaSec) {
        int bx = x + PAD;
        int bw = w - PAD * 2;
        ModernGuiUtils.drawRect(graphics, bx, y - 9, bw, 1, AlpakaStyle.SIDEBAR_LINE);
        boolean hover = inside(mouseX, mouseY, bx, y, bw, AlpakaStyle.BUTTON_H);
        AlpakaStyle.button(graphics, this.font, bx, y, bw, AlpakaStyle.BUTTON_H,
                ellipsize("HUD Editor", bw - 8), dampHover("hud_editor_btn", hover, deltaSec),
                AlpakaStyle.ButtonKind.PLAIN, true, 1.0f);
        hits.add(new Hit(bx, y, bw, AlpakaStyle.BUTTON_H,
                (mx, my) -> this.minecraft.gui.setScreen(new HudEditorScreen(this))));
    }

    private void drawFeatures(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int h,
                              float deltaSec, long now) {
        List<ConfigTree.Feature> features = listedFeatures();
        int clipY = y + 4;
        int clipH = h - 8;
        int rowX = x + 4;
        int rowW = w - 8;
        int split = searching() ? listedSplit : -1;
        boolean foldableMore = split > 0;
        moreOptionsAnim = foldableMore
                ? MenuAnimations.damp(moreOptionsAnim, moreOptionsOpen ? 1.0f : 0.0f, deltaSec, 15.0f)
                : (split == 0 ? 1.0f : 0.0f);

        int nameCount = foldableMore ? split : features.size();
        int moreFullH = foldableMore ? listedMoreFeatures.size() * (FEATURE_ROW_H + FEATURE_ROW_GAP) : 0;
        int moreShownH = foldableMore ? Math.round(moreFullH * moreOptionsAnim) : 0;
        int totalH = nameCount * (FEATURE_ROW_H + FEATURE_ROW_GAP) + splitHeight() + moreShownH + 4;
        featureScroll.max = Math.max(0, totalH - clipH);
        if (revealSelected) {
            revealSelected = false;
            int index = features.indexOf(selectedFeature);
            if (index >= 0) {
                int top = featureRowTop(index);
                featureScroll.target = Math.max(0, top - clipH / 2 + FEATURE_ROW_H);
                featureScroll.current = Math.max(0, Math.min(featureScroll.max, featureScroll.target));
            }
        }
        featureScroll.update(deltaSec);

        float listRaw = MenuAnimations.progress(featureListAnimStart, now, MenuAnimations.PANEL_SWITCH_MS);
        float listAlpha = MenuAnimations.easeOutCubic(listRaw);
        int listSlideY = Math.round((1.0f - MenuAnimations.easeOutQuart(listRaw)) * 7.0f * featureListSlideDir);

        graphics.enableScissor(x, clipY, x + w, clipY + clipH);
        if (features.isEmpty()) {
            String empty = searching() ? "Nothing matches \"" + search.getText().trim() + "\"" : "Nothing here yet";
            // Wrapped rather than cut, so a long search still shows in full.
            int lineY = clipY + 6 + listSlideY;
            for (FormattedText line : GuiFont.splitLines(this.font, empty, rowW - 12)) {
                drawText(graphics, Language.getInstance().getVisualOrder(line), rowX + 6, lineY, AlpakaStyle.TEXT_MUTED, listAlpha);
                lineY += LINE_H + 1;
            }
        }
        int baseY = clipY + 2 + listSlideY - featureScroll.offset();
        int rowY = baseY;
        float selectedContentY = Float.NaN;
        if (foldableMore) {
            for (int index = 0; index < nameCount; index++) {
                ConfigTree.Feature feature = features.get(index);
                if (feature == selectedFeature) selectedContentY = rowY - baseY;
                drawFeatureCard(graphics, mouseX, mouseY, x, w, clipY, clipH, rowX, rowW, rowY, feature, deltaSec, listAlpha, true);
                rowY += FEATURE_ROW_H + FEATURE_ROW_GAP;
            }
            rowY = drawMoreOptionsHeader(graphics, mouseX, mouseY, x, w, clipY, clipH, rowX, rowW, rowY, deltaSec, listAlpha);
            if (moreShownH > 0) {
                graphics.enableScissor(x, rowY, x + w, rowY + moreShownH);
                int moreY = rowY - Math.round((1.0f - moreOptionsAnim) * 4.0f);
                float moreAlpha = listAlpha * moreOptionsAnim;
                for (ConfigTree.Feature feature : listedMoreFeatures) {
                    if (feature == selectedFeature && moreOptionsOpen) selectedContentY = moreY - baseY;
                    drawFeatureCard(graphics, mouseX, mouseY, x, w, Math.max(clipY, rowY),
                            Math.min(clipY + clipH, rowY + moreShownH) - Math.max(clipY, rowY),
                            rowX, rowW, moreY, feature, deltaSec, moreAlpha, moreOptionsOpen);
                    moreY += FEATURE_ROW_H + FEATURE_ROW_GAP;
                }
                graphics.disableScissor();
                rowY += moreShownH;
            }
        } else {
            for (int index = 0; index < features.size(); index++) {
                ConfigTree.Feature feature = features.get(index);
                if (index == split) {
                    rowY = drawMoreOptionsHeader(graphics, mouseX, mouseY, x, w, clipY, clipH, rowX, rowW, rowY, deltaSec, listAlpha);
                }
                if (feature == selectedFeature) selectedContentY = rowY - baseY;
                drawFeatureCard(graphics, mouseX, mouseY, x, w, clipY, clipH, rowX, rowW, rowY, feature, deltaSec, listAlpha, true);
                rowY += FEATURE_ROW_H + FEATURE_ROW_GAP;
            }
        }

        // Gliding accent bar on the left edge of the selected feature card.
        boolean hasSelected = !Float.isNaN(selectedContentY);
        featureIndicatorAlpha = MenuAnimations.damp(featureIndicatorAlpha, hasSelected ? 1.0f : 0.0f, deltaSec, 18.0f);
        if (hasSelected) {
            if (Float.isNaN(featureIndicatorY)) featureIndicatorY = selectedContentY;
            else featureIndicatorY = MenuAnimations.damp(featureIndicatorY, selectedContentY, deltaSec, 18.0f);
        }
        if (featureIndicatorAlpha > 0.01f && !Float.isNaN(featureIndicatorY)) {
            float exactY = baseY + featureIndicatorY;
            int iy = (int) Math.floor(exactY);
            float fracY = exactY - iy;
            int barColor = AlpakaStyle.fade(ModernGuiUtils.getAccentColor(), listAlpha * featureIndicatorAlpha);
            graphics.pose().pushMatrix();
            if (fracY > 0.001f) graphics.pose().translate(0.0f, fracY);
            ModernGuiUtils.drawRoundedRect(graphics, rowX, iy + 4, 2, FEATURE_ROW_H - 8, 1, barColor);
            graphics.pose().popMatrix();
        }

        AlpakaStyle.scrollFades(graphics, x, clipY, w, clipH, featureScroll.topFade, featureScroll.bottomFade, AlpakaStyle.PANEL);
        graphics.disableScissor();
    }

    /** Draws one feature card in the middle column with smooth hover, selection and toggle motion. */
    private void drawFeatureCard(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int colX, int colW,
                                 int clipY, int clipH, int rowX, int rowW, int rowY,
                                 ConfigTree.Feature feature, float deltaSec, float alpha, boolean interactive) {
        if (feature.hasToggle()) feature.master.updateToggleProgress(deltaSec);
        if (!visible(rowY, FEATURE_ROW_H, clipY, clipH) || clipH <= 0 || alpha <= 0.01f) return;

        boolean selected = feature == selectedFeature;
        boolean hover = interactive && inside(mouseX, mouseY, rowX, rowY, rowW, FEATURE_ROW_H)
                && inside(mouseX, mouseY, colX, clipY, colW, clipH);
        float hoverP = dampHover(feature, hover && !selected, deltaSec);
        float selP = dampFeatureSelect(feature, selected, deltaSec);

        int restOrHover = ModernGuiUtils.lerpColor(AlpakaStyle.ROW, AlpakaStyle.ROW_HOVER, hoverP);
        int background = ModernGuiUtils.lerpColor(restOrHover, AlpakaStyle.ROW_SELECTED, selP);
        ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, FEATURE_ROW_H, AlpakaStyle.CARD_RADIUS,
                AlpakaStyle.fade(background, alpha));

        // The dots keep their place whether drawn or not, so every switch lines up.
        int right = rowX + rowW - 6;
        if (!feature.panelOptions().isEmpty()) {
            int dotsColor = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_MUTED, AlpakaStyle.TEXT_SOFT, Math.max(selP, hoverP));
            drawDots(graphics, right - 1, rowY + (FEATURE_ROW_H - 7) / 2, AlpakaStyle.fade(dotsColor, alpha));
        }
        right -= 7;
        int toggleX = right - TOGGLE_W;
        int toggleY = rowY + (FEATURE_ROW_H - TOGGLE_H) / 2;
        if (interactive) {
            // The row first, its switch after: the later hit is the one on top.
            hits.add(new Hit(rowX, Math.max(rowY, clipY), rowW, FEATURE_ROW_H, (mx, my) -> selectFeature(feature)));
        }
        if (feature.hasToggle()) {
            AlpakaStyle.toggle(graphics, toggleX, toggleY, TOGGLE_W, TOGGLE_H, feature.master.getToggleProgress(), alpha);
            if (interactive) {
                ConfigOption master = feature.master;
                hits.add(new Hit(toggleX - 3, Math.max(rowY, clipY), TOGGLE_W + 6, FEATURE_ROW_H, (mx, my) -> {
                    master.toggleBool();
                    selectFeature(feature);
                }));
            }
        }

        int titleColor = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT, ModernGuiUtils.getAccentColor(), selP);
        int titleW = (feature.hasToggle() ? toggleX : right) - (rowX + 8) - 6;
        String shownTitle = ellipsize(feature.title, titleW);
        drawText(graphics, GuiFont.text(shownTitle), rowX + 8, rowY + (FEATURE_ROW_H - 8) / 2, titleColor, alpha);
        // A name cut short shows in full as a tooltip.
        if (hover && !shownTitle.equals(feature.title)) {
            hoveredTipThisFrame = feature;
            hoveredTipTextThisFrame = feature.title;
        }
    }

    /**
     * The header over the features the search found only by their description or settings, one line
     * like a section heading: "More Options" on the left, a thin line through the rest, then how many
     * and a chevron that folds them. Returns where the next row starts.
     */
    private int drawMoreOptionsHeader(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int w, int clipY, int clipH,
                                      int rowX, int rowW, int rowY, float deltaSec, float alpha) {
        // With no name match it is always open, so it is a plain heading without the chevron.
        boolean foldable = listedSplit > 0;
        boolean hover = foldable && inside(mouseX, mouseY, rowX, rowY, rowW, MORE_OPTIONS_H) && inside(mouseX, mouseY, x, clipY, w, clipH);
        float hoverP = dampHover("more_options_hdr", hover, deltaSec);
        int color = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_MUTED, AlpakaStyle.TEXT_SOFT, hoverP);
        int textY = rowY + (MORE_OPTIONS_H - 8) / 2;
        int right = rowX + rowW - 4;
        if (foldable) {
            AlpakaStyle.chevron(graphics, right - 4, rowY + MORE_OPTIONS_H / 2, moreOptionsAnim, AlpakaStyle.fade(color, alpha));
            right -= 12;
        }
        String count = String.valueOf(listedMoreCount);
        int countX = right - GuiFont.width(this.font, count);
        drawText(graphics, GuiFont.text(count), countX, textY, color, alpha);
        int labelX = rowX + 4;
        String label = ellipsize(MORE_OPTIONS_LABEL, countX - 6 - labelX);
        drawText(graphics, GuiFont.text(label), labelX, textY, color, alpha);
        int lineFrom = labelX + GuiFont.width(this.font, label) + 6;
        int lineTo = countX - 6;
        if (lineTo > lineFrom) {
            ModernGuiUtils.drawRect(graphics, lineFrom, rowY + MORE_OPTIONS_H / 2, lineTo - lineFrom, 1, AlpakaStyle.fade(AlpakaStyle.LINE, alpha));
        }
        if (foldable && visible(rowY, MORE_OPTIONS_H, clipY, clipH)) {
            hits.add(new Hit(rowX, Math.max(rowY, clipY), rowW, MORE_OPTIONS_H, (mx, my) -> {
                moreOptionsOpen = !moreOptionsOpen;
                // Folding away the chosen feature chooses the first one still listed.
                if (!listedFeatures().contains(selectedFeature)) {
                    List<ConfigTree.Feature> listed = listedFeatures();
                    selectFeature(listed.isEmpty() ? null : listed.get(0));
                }
            }));
        }
        return rowY + MORE_OPTIONS_H;
    }

    /** The "more settings" mark: three dots stacked. */
    private static void drawDots(GuiGraphicsExtractor graphics, int x, int y, int color) {
        for (int i = 0; i < 3; i++) ModernGuiUtils.drawRect(graphics, x, y + i * 3, 1, 1, color);
    }

    private void drawDetails(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int h,
                             float deltaSec, float detailAlpha, int detailSlideY) {
        int clipY = y + 4;
        int clipH = h - 8;
        int rowX = x + PAD - 2;
        int rowW = w - PAD * 2 + 2;
        graphics.enableScissor(x, clipY, x + w, clipY + clipH);
        ConfigTree.Feature feature = selectedFeature;
        if (feature == null) {
            graphics.disableScissor();
            return;
        }

        int rowY = clipY + 2 + detailSlideY - detailScroll.offset();
        int startY = rowY;

        // In setup mode the feature list with its switches is folded away, so the feature's own
        // switch moves to the top of its settings.
        if (setupMode && setupProgress > 0.5f && feature.hasToggle()) {
            ConfigOption master = feature.master;
            boolean shown = visible(rowY, SETTING_ROW_H, clipY, clipH);
            boolean hover = inside(mouseX, mouseY, rowX, rowY, rowW, SETTING_ROW_H) && inside(mouseX, mouseY, x, clipY, w, clipH);
            float hoverP = dampHover("setup_enabled", hover, deltaSec);
            if (hoverP > 0.01f) {
                ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, SETTING_ROW_H, AlpakaStyle.ROW_RADIUS,
                        AlpakaStyle.fade(AlpakaStyle.ROW, hoverP * detailAlpha));
            }
            int right = rowX + rowW - 4;
            // While the list is still folding it animates the switch already.
            if (setupProgress >= 0.999f) master.updateToggleProgress(deltaSec);
            drawText(graphics, GuiFont.text("Enabled"), rowX + 4, rowY + 4, AlpakaStyle.TEXT, detailAlpha);
            AlpakaStyle.toggle(graphics, right - TOGGLE_W, rowY + (SETTING_ROW_H - TOGGLE_H) / 2,
                    TOGGLE_W, TOGGLE_H, master.getToggleProgress(), detailAlpha);
            if (shown) hits.add(new Hit(rowX, Math.max(rowY, clipY), rowW, SETTING_ROW_H, (mx, my) -> master.toggleBool()));
            rowY += SETTING_ROW_H;
        }

        // Description, smoothly expanded/collapsed on request.
        descriptionAnim = MenuAnimations.damp(descriptionAnim, descriptionOpen ? 1.0f : 0.0f, deltaSec, 15.0f);
        String description = feature.description == null ? "" : feature.description;
        if (!description.isEmpty()) {
            boolean hover = inside(mouseX, mouseY, rowX, rowY, rowW, SETTING_ROW_H) && inside(mouseX, mouseY, x, clipY, w, clipH);
            float hoverP = dampHover("description_hdr", hover, deltaSec);
            if (hoverP > 0.01f) {
                ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, SETTING_ROW_H, AlpakaStyle.ROW_RADIUS,
                        AlpakaStyle.fade(AlpakaStyle.ROW, hoverP * detailAlpha));
            }
            drawText(graphics, GuiFont.text("Description"), rowX + 4, rowY + 4, AlpakaStyle.TEXT, detailAlpha);
            AlpakaStyle.chevron(graphics, rowX + rowW - 8, rowY + 8, descriptionAnim,
                    AlpakaStyle.fade(AlpakaStyle.TEXT_SOFT, detailAlpha));
            if (visible(rowY, SETTING_ROW_H, clipY, clipH)) {
                hits.add(new Hit(rowX, Math.max(rowY, clipY), rowW, SETTING_ROW_H, (mx, my) -> descriptionOpen = !descriptionOpen));
            }
            rowY += SETTING_ROW_H;
            if (descriptionAnim > 0.005f) {
                List<net.minecraft.util.FormattedCharSequence> lines = descriptionLines(description, rowW - 8);
                int fullH = lines.size() * (LINE_H + 1) + 5;
                int shownH = Math.round(fullH * descriptionAnim);
                if (shownH > 0) {
                    graphics.enableScissor(x, rowY, x + w, rowY + shownH);
                    int lineY = rowY + 1 - Math.round((1.0f - descriptionAnim) * 4.0f);
                    float textAlpha = detailAlpha * descriptionAnim;
                    for (net.minecraft.util.FormattedCharSequence line : lines) {
                        drawText(graphics, line, rowX + 4, lineY, AlpakaStyle.TEXT_MUTED, textAlpha);
                        lineY += LINE_H + 1;
                    }
                    graphics.disableScissor();
                }
                rowY += shownH;
            }
        }

        List<ConfigOption> options = feature.panelOptions();
        if (options.isEmpty()) {
            drawText(graphics, GuiFont.text("No further settings."), rowX + 4, rowY + 4, AlpakaStyle.TEXT_MUTED, detailAlpha);
            rowY += SETTING_ROW_H;
        }
        for (ConfigOption option : options) {
            rowY = drawSetting(graphics, mouseX, mouseY, option, rowX, rowY, rowW, x, w, clipY, clipH, deltaSec, detailAlpha);
        }

        // rowY - startY is the content's height whatever the scroll; adding the offset again made the
        // limit grow with every turn of the wheel, until the column scrolled away into emptiness.
        detailScroll.max = Math.max(0, rowY - startY + 6 - clipH);
        detailScroll.update(deltaSec);
        AlpakaStyle.scrollFades(graphics, x, clipY, w, clipH, detailScroll.topFade, detailScroll.bottomFade, AlpakaStyle.PANEL);
        graphics.disableScissor();
    }

    /** Draws one setting row and returns the y the next one starts at. */
    private int drawSetting(GuiGraphicsExtractor graphics, int mouseX, int mouseY, ConfigOption option,
                            int rowX, int rowY, int rowW, int colX, int colW, int clipY, int clipH,
                            float deltaSec, float alpha) {
        if (option.getType() == ConfigOption.Type.PRESETS) {
            return drawPresets(graphics, mouseX, mouseY, rowX, rowY, rowW, colX, colW, clipY, clipH, deltaSec, alpha);
        }
        List<net.minecraft.util.FormattedCharSequence> previewLines = option.getType() == ConfigOption.Type.PREVIEW
                ? this.font.split(option.getPreviewText(), rowW - 2 * PREVIEW_PAD) : List.of();
        int rowH = switch (option.getType()) {
            case SLIDER -> option.getChoices() != null ? SETTING_ROW_H : SLIDER_ROW_H;
            case PREVIEW -> PREVIEW_LABEL_H + Math.max(1, previewLines.size()) * LINE_H + 2 * PREVIEW_PAD + 2;
            case ACTION -> option.isColor() ? SETTING_ROW_H : ACTION_ROW_H;
            default -> SETTING_ROW_H;
        };
        int buttonGap = option.getType() == ConfigOption.Type.ACTION && !option.isColor() ? ACTION_GAP : 0;
        rowY += buttonGap;
        boolean shown = visible(rowY, rowH, clipY, clipH);
        boolean hover = inside(mouseX, mouseY, rowX, rowY, rowW, rowH) && inside(mouseX, mouseY, colX, clipY, colW, clipH);
        if (hover) {
            hoveredTipThisFrame = option;
            hoveredTipTextThisFrame = listeningKey == option
                    ? "Press a key or a mouse button. Escape unbinds it, a click anywhere keeps it as it was."
                    : option.getDescription();
        }
        // Keep accordion expansion state advancing even while scrolled out of view so scroll height
        // and collapse animations stay exact.
        float dropdownProgress = option.getType() == ConfigOption.Type.DROPDOWN
                ? dampOption(dropdownAnim, option, expanded.contains(option), deltaSec, 15.0f, expanded.contains(option) ? 1.0f : 0.0f)
                : 0.0f;
        float choiceProgress = option.getType() == ConfigOption.Type.SLIDER && option.getChoices() != null
                ? dampOption(choiceAnim, option, openChoice == option, deltaSec, 16.0f, openChoice == option ? 1.0f : 0.0f)
                : 0.0f;

        // A row wholly outside the column's clip would draw nothing: its text would be laid out only
        // for the scissor to drop it. Skip it, keeping a switch's animation running so its knob is in
        // the right place when the row scrolls back in. An open list counts as part of its row, and
        // the y returned is exactly what drawing it would have returned.
        if (!shown) {
            int blockH = rowH;
            if (option.getType() == ConfigOption.Type.DROPDOWN && dropdownProgress > 0.005f) {
                blockH = rowH + Math.round((option.getEntries().size() * SETTING_ROW_H + 2) * dropdownProgress);
            } else if (option.getType() == ConfigOption.Type.SLIDER && option.getChoices() != null && choiceProgress > 0.005f) {
                blockH = rowH + Math.round((option.getChoices().length * SETTING_ROW_H + 2) * choiceProgress);
            }
            if (!visible(rowY, blockH, clipY, clipH)) {
                if (option.getType() == ConfigOption.Type.BOOLEAN) option.updateToggleProgress(deltaSec);
                else if (option.getType() == ConfigOption.Type.DROPDOWN) {
                    for (ConfigOption.ToggleEntry entry : option.getEntries()) entry.updateToggleProgress(deltaSec);
                }
                return rowY + blockH + buttonGap;
            }
        }
        int labelY = rowY + 4;
        int right = rowX + rowW - 4;
        int hitY = Math.max(rowY, clipY);
        float rowHoverP = dampHover(option, hover, deltaSec);

        switch (option.getType()) {
            case BOOLEAN -> {
                if (rowHoverP > 0.01f) {
                    ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, rowH, AlpakaStyle.ROW_RADIUS,
                            AlpakaStyle.fade(AlpakaStyle.ROW, rowHoverP * alpha));
                }
                option.updateToggleProgress(deltaSec);
                drawLabel(graphics, option.getTitle(), rowX + 4, labelY, right - TOGGLE_W - 8 - (rowX + 4), alpha);
                AlpakaStyle.toggle(graphics, right - TOGGLE_W, rowY + (rowH - TOGGLE_H) / 2,
                        TOGGLE_W, TOGGLE_H, option.getToggleProgress(), alpha);
                if (shown) hits.add(new Hit(rowX, hitY, rowW, rowH, (mx, my) -> option.toggleBool()));
            }
            case SLIDER -> {
                if (option.getChoices() != null) {
                    return drawChoice(graphics, mouseX, mouseY, option, rowX, rowY, rowW, rowH, colX, colW,
                            clipY, clipH, rowHoverP, choiceProgress, deltaSec, alpha);
                }
                String value = option.getFormattedValue();
                int valueW = GuiFont.width(this.font, value);
                drawLabel(graphics, option.getTitle(), rowX + 4, labelY, right - valueW - 8 - (rowX + 4), alpha);
                drawText(graphics, GuiFont.text(value), right - valueW, labelY, AlpakaStyle.TEXT, alpha);
                int trackX = rowX + 4;
                int trackW = rowW - 8;
                int trackY = rowY + 17;
                double targetNorm = option.getSliderNormalizedValue();
                double displayNorm = sliderDisplay.getOrDefault(option, targetNorm);
                double lambda = draggedSlider == option ? 36.0 : 18.0;
                displayNorm = MenuAnimations.damp(displayNorm, targetNorm, deltaSec, lambda, 0.0005);
                sliderDisplay.put(option, displayNorm);
                AlpakaStyle.sliderTrack(graphics, trackX, trackY, trackW, displayNorm,
                        rowHoverP, draggedSlider == option, alpha);
                if (shown) {
                    hits.add(Hit.quiet(rowX, hitY, rowW, rowH, (mx, my) -> {
                        draggedSlider = option;
                        dragTrackX = trackX;
                        dragTrackW = trackW;
                        // One write for the whole drag, not one per mouse move.
                        AlpakaConfig.beginDeferredSaves();
                        option.setSliderNormalizedValue(Math.max(0.0, Math.min(1.0, (mx - trackX) / (double) trackW)));
                    }));
                }
            }
            case ACTION -> {
                if (option.isColor()) {
                    if (rowHoverP > 0.01f) {
                        ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, rowH, AlpakaStyle.ROW_RADIUS,
                                AlpakaStyle.fade(AlpakaStyle.ROW, rowHoverP * alpha));
                    }
                    drawLabel(graphics, option.getTitle(), rowX + 4, labelY, right - SWATCH_W - 8 - (rowX + 4), alpha);
                    int sy = rowY + (rowH - SWATCH_H) / 2;
                    Integer gradientEnd = option.getGradientEnd();
                    if (gradientEnd != null) {
                        AlpakaStyle.gradientSwatch(graphics, right - SWATCH_W, sy, SWATCH_W, SWATCH_H, option.getColor(), gradientEnd, alpha);
                    } else {
                        AlpakaStyle.swatch(graphics, right - SWATCH_W, sy, SWATCH_W, SWATCH_H, option.getColor(), alpha);
                    }
                    // A white ring while the mouse is on the swatch itself, the spot that opens the picker.
                    boolean swatchHover = hover && inside(mouseX, mouseY, right - SWATCH_W - 2, sy - 2, SWATCH_W + 4, SWATCH_H + 4);
                    float swatchRingP = dampHover(option.getId() + "#swatch", swatchHover, deltaSec);
                    if (swatchRingP > 0.01f) {
                        ModernGuiUtils.drawRoundedOutline(graphics, right - SWATCH_W - 1, sy - 1, SWATCH_W + 2, SWATCH_H + 2, 3,
                                AlpakaStyle.fade(AlpakaStyle.TEXT, swatchRingP * alpha));
                    }
                    if (shown) hits.add(new Hit(rowX, hitY, rowW, rowH, (mx, my) -> option.triggerAction(this)));
                } else {
                    // A button the width of the column, named for what it does; red for what destroys.
                    AlpakaStyle.button(graphics, this.font, rowX, rowY, rowW, rowH, ellipsize(option.getActionLabel(), rowW - 12),
                            rowHoverP, option.isDangerous() ? AlpakaStyle.ButtonKind.DANGER : AlpakaStyle.ButtonKind.PLAIN, true, alpha);
                    if (shown) hits.add(new Hit(rowX, hitY, rowW, rowH, (mx, my) -> option.triggerAction(this)));
                }
            }
            case DROPDOWN -> {
                boolean open = expanded.contains(option);
                if (rowHoverP > 0.01f) {
                    ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, rowH, AlpakaStyle.ROW_RADIUS,
                            AlpakaStyle.fade(AlpakaStyle.ROW, rowHoverP * alpha));
                }
                String count = option.getEnabledEntryCount() + "/" + option.getEntryCount();
                int countW = GuiFont.width(this.font, count);
                drawLabel(graphics, option.getTitle(), rowX + 4, labelY, right - countW - 20 - (rowX + 4), alpha);
                drawText(graphics, GuiFont.text(count), right - 12 - countW, labelY, AlpakaStyle.TEXT_MUTED, alpha);
                int chevColor = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_SOFT, ModernGuiUtils.getAccentColor(), dropdownProgress);
                AlpakaStyle.chevron(graphics, right - 4, rowY + 8, dropdownProgress, AlpakaStyle.fade(chevColor, alpha));
                if (shown) {
                    hits.add(new Hit(rowX, hitY, rowW, rowH, (mx, my) -> {
                        if (!expanded.remove(option)) expanded.add(option);
                    }));
                }
                if (dropdownProgress > 0.005f) {
                    int fullH = option.getEntries().size() * SETTING_ROW_H + 2;
                    int shownH = Math.round(fullH * dropdownProgress);
                    int listTop = rowY + rowH;
                    if (shownH > 0) {
                        graphics.enableScissor(colX, listTop, colX + colW, listTop + shownH);
                        int entryY = listTop - Math.round((1.0f - dropdownProgress) * 4.0f);
                        float entryAlpha = alpha * dropdownProgress;
                        int entryClipTop = Math.max(clipY, listTop);
                        int entryClipH = Math.min(clipY + clipH, listTop + shownH) - entryClipTop;
                        for (ConfigOption.ToggleEntry entry : option.getEntries()) {
                            entry.updateToggleProgress(deltaSec);
                            boolean entryHover = open && entryClipH > 0
                                    && inside(mouseX, mouseY, rowX, entryY, rowW, SETTING_ROW_H)
                                    && inside(mouseX, mouseY, colX, entryClipTop, colW, entryClipH);
                            float entryHoverP = dampHover(entry, entryHover, deltaSec);
                            if (entryHoverP > 0.01f) {
                                ModernGuiUtils.drawRoundedRect(graphics, rowX, entryY, rowW, SETTING_ROW_H, AlpakaStyle.ROW_RADIUS,
                                        AlpakaStyle.fade(AlpakaStyle.ROW, entryHoverP * entryAlpha));
                            }
                            ModernGuiUtils.drawRect(graphics, rowX + 6, entryY, 1, SETTING_ROW_H, AlpakaStyle.fade(AlpakaStyle.LINE, entryAlpha));
                            int entryLabelW = right - TOGGLE_W - 8 - (rowX + 14);
                            int labelColor = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_MUTED, AlpakaStyle.TEXT_SOFT, entry.getToggleProgress());
                            drawText(graphics, GuiFont.text(ellipsize(entry.getLabel(), entryLabelW)), rowX + 14, entryY + 4,
                                    labelColor, entryAlpha);
                            AlpakaStyle.toggle(graphics, right - TOGGLE_W, entryY + (SETTING_ROW_H - TOGGLE_H) / 2,
                                    TOGGLE_W, TOGGLE_H, entry.getToggleProgress(), entryAlpha);
                            if (open && entryClipH > 0 && visible(entryY, SETTING_ROW_H, entryClipTop, entryClipH)) {
                                hits.add(new Hit(rowX, Math.max(entryY, entryClipTop), rowW, SETTING_ROW_H, (mx, my) -> entry.toggle()));
                            }
                            entryY += SETTING_ROW_H;
                        }
                        graphics.disableScissor();
                    }
                    return listTop + shownH;
                }
            }
            case PREVIEW -> {
                // Drawn as chat draws it: vanilla's text with its shadow, on chat's dark backdrop.
                drawText(graphics, GuiFont.text(option.getTitle()), rowX + 4, rowY + 2, AlpakaStyle.TEXT_MUTED, alpha);
                int boxY = rowY + PREVIEW_LABEL_H;
                int boxH = rowH - PREVIEW_LABEL_H - 2;
                ModernGuiUtils.drawRoundedRect(graphics, rowX, boxY, rowW, boxH, AlpakaStyle.ROW_RADIUS,
                        AlpakaStyle.fade(AlpakaStyle.PREVIEW, alpha));
                int lineY = boxY + PREVIEW_PAD;
                int chatColor = AlpakaStyle.fadeText(CHAT_TEXT, alpha);
                if (chatColor != 0) {
                    for (net.minecraft.util.FormattedCharSequence line : previewLines) {
                        graphics.text(this.font, line, rowX + PREVIEW_PAD, lineY, chatColor, true);
                        lineY += LINE_H;
                    }
                }
            }
            case TEXT -> {
                if (rowHoverP > 0.01f) {
                    ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, rowH, AlpakaStyle.ROW_RADIUS,
                            AlpakaStyle.fade(AlpakaStyle.ROW, rowHoverP * alpha));
                }
                int fieldW = Math.min(TEXT_FIELD_W, rowW / 2);
                int fieldX = right - fieldW;
                drawLabel(graphics, option.getTitle(), rowX + 4, labelY, fieldX - 8 - (rowX + 4), alpha);
                boolean focused = focusedText == option;
                boolean fieldHover = inside(mouseX, mouseY, fieldX, rowY + 2, fieldW, rowH - 4);
                float focusP = dampOption(fieldFocusAnim, option, focused, deltaSec, 18.0f, 0.0f);
                float fieldHoverP = dampHover(option.getId() + "#field", fieldHover, deltaSec);
                drawTextOption(graphics, option, fieldX, rowY + 2, fieldW, rowH - 4, focused, focusP, fieldHoverP, alpha);
                devTextFields.put(option.getId(), new int[] {fieldX, rowY + 2, fieldW, rowH - 4});
                if (shown) {
                    hits.add(Hit.quiet(rowX, hitY, rowW, rowH, (mx, my) -> focusText(option, fieldX, fieldW, mx)));
                }
            }
            case KEYBIND -> {
                KeyMapping mapping = option.getKeyMapping();
                if (mapping == null) return rowY + rowH;
                if (rowHoverP > 0.01f) {
                    ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, rowH, AlpakaStyle.ROW_RADIUS,
                            AlpakaStyle.fade(AlpakaStyle.ROW, rowHoverP * alpha));
                }
                boolean listening = listeningKey == option;
                float listenP = dampOption(fieldFocusAnim, option, listening, deltaSec, 18.0f, 0.0f);
                int fieldW = Math.min(KEY_FIELD_W, rowW / 2);
                int fieldX = right - fieldW;
                int fieldY = rowY + 2;
                int fieldH = rowH - 4;
                // Reset, a circular arrow left of the field, only while the key is not its default.
                int resetW = fieldH;
                int resetX = fieldX - 3 - resetW;
                boolean showReset = !mapping.isDefault() && !listening;
                drawLabel(graphics, option.getTitle(), rowX + 4, labelY, (showReset ? resetX : fieldX) - 8 - (rowX + 4), alpha);
                boolean resetHover = showReset && hover && inside(mouseX, mouseY, resetX, fieldY, resetW, fieldH);
                if (showReset) {
                    AlpakaStyle.resetButton(graphics, resetX, fieldY, resetW,
                            dampHover(option.getId() + "#reset", resetHover, deltaSec), alpha);
                    if (resetHover) hoveredTipTextThisFrame = "Back to the default key: "
                            + mapping.getDefaultKey().getDisplayName().getString() + ".";
                }
                boolean fieldHover = hover && inside(mouseX, mouseY, fieldX, fieldY, fieldW, fieldH);
                float fieldHoverP = dampHover(option.getId() + "#field", fieldHover && !listening, deltaSec);
                int fieldBg = ModernGuiUtils.lerpColor(AlpakaStyle.FIELD, AlpakaStyle.ROW_HOVER, fieldHoverP);
                ModernGuiUtils.drawRoundedRect(graphics, fieldX, fieldY, fieldW, fieldH, AlpakaStyle.FIELD_RADIUS,
                        AlpakaStyle.fade(fieldBg, alpha));
                AlpakaStyle.fieldEdge(graphics, fieldX, fieldY, fieldW, fieldH, fieldHoverP, alpha);
                AlpakaStyle.fieldUnderline(graphics, fieldX, fieldY, fieldW, fieldH, listenP, alpha);
                String value;
                int color;
                if (listening) {
                    value = "Press a Key";
                    color = ModernGuiUtils.getAccentColor();
                } else if (mapping.isUnbound()) {
                    value = "Not Bound";
                    color = AlpakaStyle.TEXT_MUTED;
                } else {
                    value = mapping.getTranslatedKeyMessage().getString();
                    // Red when another key mapping shares the key, as vanilla's Controls shows it,
                    // and the tooltip says which.
                    KeyMapping other = AlpakaKeyBinds.conflict(mapping);
                    color = other != null ? AlpakaStyle.DANGER_SOFT : AlpakaStyle.TEXT;
                    if (other != null && hover && !resetHover) {
                        hoveredTipTextThisFrame = option.getDescription() + " " + value + " is also bound to "
                                + Component.translatable(other.getName()).getString() + ".";
                    }
                }
                String keyText = ellipsize(value, fieldW - 8);
                int keyColor = AlpakaStyle.fadeText(color, alpha);
                if (keyColor != 0) {
                    ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(keyText), fieldX + fieldW / 2, fieldY + (fieldH - 8) / 2, keyColor);
                }
                if (shown) {
                    hits.add(new Hit(rowX, hitY, rowW, rowH, (mx, my) -> {
                        listeningKey = option;
                        focusedText = null;
                        searchFocused = false;
                    }));
                    if (showReset) {
                        hits.add(new Hit(resetX, Math.max(fieldY, clipY), resetW, fieldH,
                                (mx, my) -> AlpakaKeyBinds.set(mapping, mapping.getDefaultKey())));
                    }
                }
            }
            default -> {
            }
        }
        return rowY + rowH + buttonGap;
    }

    /**
     * The viewmodel presets: a card each, in the order they were made, with the name as a text field
     * (empty shows "Preset n"), Load, Save and Delete; the active one carries the accent. Below them
     * a button that adds a preset holding the current settings.
     */
    private int drawPresets(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int rowX, int rowY, int rowW,
                            int colX, int colW, int clipY, int clipH, float deltaSec, float alpha) {
        AlpakaConfig config = AlpakaConfig.instance;
        List<AlpakaConfig.ItemPreset> presets = config.itemPresets;
        int accent = ModernGuiUtils.getAccentColor();
        boolean inColumn = inside(mouseX, mouseY, colX, clipY, colW, clipH);
        int y = rowY;
        for (int i = 0; i < presets.size(); i++) {
            int index = i;
            boolean active = config.activeItemPresetIndex == i;
            if (!visible(y, PRESET_CARD_H, clipY, clipH)) {
                y += PRESET_CARD_H + PRESET_GAP;
                continue;
            }
            int midY = y + PRESET_CARD_H / 2;
            float activeP = dampPresetActive(i, active, deltaSec);
            int cardBg = ModernGuiUtils.lerpColor(AlpakaStyle.ROW,
                    ModernGuiUtils.lerpColor(AlpakaStyle.ROW, accent, 0.12f) | 0xFF000000, activeP);
            ModernGuiUtils.drawRoundedRect(graphics, rowX, y, rowW, PRESET_CARD_H, AlpakaStyle.ROW_RADIUS,
                    AlpakaStyle.fade(cardBg, alpha));
            if (activeP > 0.01f) {
                ModernGuiUtils.drawRoundedRect(graphics, rowX, y + 4, 2, PRESET_CARD_H - 8, 1,
                        AlpakaStyle.fade(accent, activeP * alpha));
            }

            String number = String.valueOf(i + 1);
            int numberX = rowX + 9 - GuiFont.width(this.font, number) / 2;
            int numColor = ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_MUTED, accent, activeP);
            drawText(graphics, GuiFont.text(number), numberX, midY - 4, numColor, alpha);

            // From the right: delete, Save, Load; the name field takes what is left.
            int right = rowX + rowW - 3;
            int deleteX = right - PRESET_ICON;
            int saveW = GuiFont.width(this.font, "Save") + 8;
            int saveX = deleteX - 2 - saveW;
            int loadW = GuiFont.width(this.font, "Load") + 8;
            int loadX = saveX - 2 - loadW;
            int buttonY = midY - PRESET_BUTTON_H / 2;
            int fieldX = rowX + 17;
            // Every name field ends at the same place, a word's width short of Load, but never so
            // early that a name has no room left.
            int fieldGap = GuiFont.width(this.font, "Active") + 16;
            int fieldEnd = Math.max(fieldX + PRESET_MIN_FIELD_W, loadX - fieldGap);
            int fieldW = Math.max(20, fieldEnd - fieldX);
            ConfigOption nameField = presetNameField(i);
            boolean fieldHover = inColumn && inside(mouseX, mouseY, fieldX, y + 4, fieldW, PRESET_CARD_H - 8);
            boolean nameFocused = focusedText == nameField;
            float nameFocusP = dampOption(fieldFocusAnim, nameField, nameFocused, deltaSec, 18.0f, 0.0f);
            float nameHoverP = dampHover(nameField.getId() + "#field", fieldHover, deltaSec);
            drawTextOption(graphics, nameField, fieldX, y + 4, fieldW, PRESET_CARD_H - 8, nameFocused, nameFocusP, nameHoverP, alpha);

            boolean loadHover = inColumn && inside(mouseX, mouseY, loadX, buttonY, loadW, PRESET_BUTTON_H);
            boolean saveHover = inColumn && inside(mouseX, mouseY, saveX, buttonY, saveW, PRESET_BUTTON_H);
            boolean deleteHover = inColumn && inside(mouseX, mouseY, deleteX, midY - PRESET_ICON / 2, PRESET_ICON, PRESET_ICON);
            AlpakaStyle.button(graphics, this.font, loadX, buttonY, loadW, PRESET_BUTTON_H, "Load",
                    dampHover("preset_load_" + i, loadHover, deltaSec), AlpakaStyle.ButtonKind.PRIMARY, true, alpha);
            // A plain button would vanish on the card, which has the same gray; this one sits a step lighter.
            float saveHoverP = dampHover("preset_save_" + i, saveHover, deltaSec);
            int saveBg = ModernGuiUtils.lerpColor(AlpakaStyle.ROW_SELECTED,
                    ModernGuiUtils.lerpColor(AlpakaStyle.ROW_SELECTED, AlpakaStyle.TEXT, 0.06f), saveHoverP);
            ModernGuiUtils.drawRoundedRect(graphics, saveX, buttonY, saveW, PRESET_BUTTON_H, AlpakaStyle.ROW_RADIUS,
                    AlpakaStyle.fade(saveBg, alpha));
            int saveText = AlpakaStyle.fadeText(ModernGuiUtils.lerpColor(AlpakaStyle.TEXT_SOFT, AlpakaStyle.TEXT, saveHoverP), alpha);
            if (saveText != 0) ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("Save"), saveX + saveW / 2, midY - 4, saveText);
            AlpakaStyle.trashButton(graphics, deleteX, midY - PRESET_ICON / 2, PRESET_ICON,
                    dampHover("preset_del_" + i, deleteHover, deltaSec), alpha);

            int hitY = Math.max(y, clipY);
            hits.add(Hit.quiet(fieldX, Math.max(y + 4, clipY), fieldW, PRESET_CARD_H - 8,
                    (mx, my) -> focusText(nameField, fieldX, fieldW, mx)));
            hits.add(new Hit(loadX, hitY, loadW, PRESET_CARD_H, (mx, my) -> config.loadPreset(index)));
            hits.add(new Hit(saveX, hitY, saveW, PRESET_CARD_H, (mx, my) -> this.minecraft.gui.setScreen(
                    new AlpakaConfirmScreen(this, "Save to " + config.presetName(index),
                            "Saves your current viewmodel and swing settings to " + config.presetName(index)
                                    + ", replacing what is saved there now.",
                            "Save", false, () -> config.savePreset(index)))));
            hits.add(new Hit(deleteX, hitY, PRESET_ICON, PRESET_CARD_H, (mx, my) -> this.minecraft.gui.setScreen(
                    new AlpakaConfirmScreen(this, "Delete Preset",
                            "Deletes " + config.presetName(index) + ". Your current settings stay as they are. "
                                    + "This cannot be undone.",
                            "Delete", true, () -> config.deletePreset(index)))));
            y += PRESET_CARD_H + PRESET_GAP;
        }

        // Adds a preset holding the current settings, with its name field ready to type into.
        boolean addHover = inColumn && inside(mouseX, mouseY, rowX, y, rowW, ACTION_ROW_H);
        AlpakaStyle.button(graphics, this.font, rowX, y, rowW, ACTION_ROW_H, "+ New Preset",
                dampHover("preset_add", addHover, deltaSec), AlpakaStyle.ButtonKind.PLAIN, true, alpha);
        if (visible(y, ACTION_ROW_H, clipY, clipH)) {
            hits.add(new Hit(rowX, Math.max(y, clipY), rowW, ACTION_ROW_H, (mx, my) -> {
                config.addPreset();
                focusText(presetNameField(config.itemPresets.size() - 1), 0, 0, Double.NaN);
            }));
        }
        y += ACTION_ROW_H + 4;
        for (FormattedText line : GuiFont.splitLines(this.font, "A new preset starts with your current settings.", rowW - 8)) {
            drawText(graphics, Language.getInstance().getVisualOrder(line), rowX + 4, y, AlpakaStyle.TEXT_MUTED, alpha);
            y += LINE_H + 1;
        }
        return y + 4;
    }

    /** The name field of the preset at this position, made on first use. */
    private ConfigOption presetNameField(int index) {
        while (presetNameFields.size() <= index) {
            int i = presetNameFields.size();
            presetNameFields.add(new ConfigOption("preset_name_" + i, "Name", "", ConfigCategory.VIEWMODEL,
                    () -> i < AlpakaConfig.instance.itemPresets.size() ? nullToEmpty(AlpakaConfig.instance.itemPresets.get(i).name) : "",
                    value -> {
                        if (i < AlpakaConfig.instance.itemPresets.size()) AlpakaConfig.instance.itemPresets.get(i).name = value;
                    },
                    "Preset " + (i + 1), ""));
        }
        return presetNameFields.get(index);
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    /**
     * A slider over a list of names, drawn as a select field: the label, and the current name in a
     * field with a chevron. A click opens the names underneath, a click on one picks it.
     */
    private int drawChoice(GuiGraphicsExtractor graphics, int mouseX, int mouseY, ConfigOption option,
                           int rowX, int rowY, int rowW, int rowH, int colX, int colW, int clipY, int clipH,
                           float rowHoverP, float openProgress, float deltaSec, float alpha) {
        String[] names = option.getChoices();
        boolean open = openChoice == option;
        int right = rowX + rowW - 4;
        int current = option.getChoiceIndex();
        // As wide as its longest name needs, but never at the cost of the setting's own label: the
        // field grows only into room the label leaves free, and keeps its usual width at least.
        int widest = 0;
        for (String name : names) widest = Math.max(widest, GuiFont.width(this.font, name));
        int labelRoom = rowW - 8 - GuiFont.width(this.font, option.getTitle()) - 12;
        int fieldW = Math.min(rowW / 2, Math.max(CHOICE_FIELD_W, Math.min(widest + 18, labelRoom)));
        int fieldX = right - fieldW;
        if (rowHoverP > 0.01f) {
            ModernGuiUtils.drawRoundedRect(graphics, rowX, rowY, rowW, rowH, AlpakaStyle.ROW_RADIUS,
                    AlpakaStyle.fade(AlpakaStyle.ROW, rowHoverP * alpha));
        }
        drawLabel(graphics, option.getTitle(), rowX + 4, rowY + 4, fieldX - 8 - (rowX + 4), alpha);
        AlpakaStyle.selectField(graphics, this.font, fieldX, rowY + 2, fieldW, rowH - 4, names[current],
                openProgress, rowHoverP, alpha);
        if (visible(rowY, rowH, clipY, clipH)) {
            hits.add(new Hit(rowX, Math.max(rowY, clipY), rowW, rowH, (mx, my) -> openChoice = open ? null : option));
        }
        int listTop = rowY + rowH;
        if (openProgress <= 0.005f) return listTop;

        int fullH = names.length * SETTING_ROW_H + 2;
        int shownH = Math.round(fullH * openProgress);
        if (shownH > 0) {
            graphics.enableScissor(colX, listTop, colX + colW, listTop + shownH);
            int y = listTop - Math.round((1.0f - openProgress) * 4.0f);
            float entryAlpha = alpha * openProgress;
            int entryClipTop = Math.max(clipY, listTop);
            int entryClipH = Math.min(clipY + clipH, listTop + shownH) - entryClipTop;
            for (int i = 0; i < names.length; i++) {
                int index = i;
                boolean entryHover = open && entryClipH > 0
                        && inside(mouseX, mouseY, rowX, y, rowW, SETTING_ROW_H)
                        && inside(mouseX, mouseY, colX, entryClipTop, colW, entryClipH);
                float entryHoverP = dampHover(option.getId() + "#choice_" + i, entryHover, deltaSec);
                AlpakaStyle.choiceEntry(graphics, this.font, rowX, y, rowW, SETTING_ROW_H, names[i],
                        i == current, entryHoverP, entryAlpha);
                if (open && entryClipH > 0 && visible(y, SETTING_ROW_H, entryClipTop, entryClipH)) {
                    hits.add(new Hit(rowX, Math.max(y, entryClipTop), rowW, SETTING_ROW_H, (mx, my) -> {
                        option.setFloat(index);
                        openChoice = null;
                    }));
                }
                y += SETTING_ROW_H;
            }
            graphics.disableScissor();
        }
        return listTop + shownH;
    }

    private void drawLabel(GuiGraphicsExtractor graphics, String label, int x, int y, int maxW, float alpha) {
        drawText(graphics, GuiFont.text(ellipsize(label, maxW)), x, y, AlpakaStyle.TEXT_SOFT, alpha);
    }

    private void drawText(GuiGraphicsExtractor graphics, Component text, int x, int y, int color, float alpha) {
        int c = AlpakaStyle.fadeText(color, alpha);
        if (c != 0) graphics.text(this.font, text, x, y, c, false);
    }

    private void drawText(GuiGraphicsExtractor graphics, net.minecraft.util.FormattedCharSequence text, int x, int y, int color, float alpha) {
        int c = AlpakaStyle.fadeText(color, alpha);
        if (c != 0) graphics.text(this.font, text, x, y, c, false);
    }

    // ---- Animation helpers ----------------------------------------------------------------------

    private float dampHover(Object key, boolean hovered, float deltaSec) {
        float current = hoverAnim.getOrDefault(key, 0.0f);
        float next = MenuAnimations.damp(current, hovered ? 1.0f : 0.0f, deltaSec, 18.0f);
        if (next == 0.0f) hoverAnim.remove(key);
        else hoverAnim.put(key, next);
        return next;
    }

    private float dampSectionSelect(ConfigTree.Section section, boolean selected, float deltaSec) {
        float current = sectionSelectAnim.getOrDefault(section, selected ? 1.0f : 0.0f);
        float next = MenuAnimations.damp(current, selected ? 1.0f : 0.0f, deltaSec, 16.0f);
        sectionSelectAnim.put(section, next);
        return next;
    }

    private float dampFeatureSelect(ConfigTree.Feature feature, boolean selected, float deltaSec) {
        float current = featureSelectAnim.getOrDefault(feature, selected ? 1.0f : 0.0f);
        float next = MenuAnimations.damp(current, selected ? 1.0f : 0.0f, deltaSec, 16.0f);
        featureSelectAnim.put(feature, next);
        return next;
    }

    private float dampPresetActive(int index, boolean active, float deltaSec) {
        float current = presetActiveAnim.getOrDefault(index, active ? 1.0f : 0.0f);
        float next = MenuAnimations.damp(current, active ? 1.0f : 0.0f, deltaSec, 16.0f);
        presetActiveAnim.put(index, next);
        return next;
    }

    private static float dampOption(Map<ConfigOption, Float> map, ConfigOption option, boolean active,
                                    float deltaSec, float lambda, float initial) {
        float current = map.containsKey(option) ? map.get(option) : initial;
        float next = MenuAnimations.damp(current, active ? 1.0f : 0.0f, deltaSec, lambda);
        if (next == 0.0f && !active) map.remove(option);
        else map.put(option, next);
        return next;
    }

    // ---- Helpers --------------------------------------------------------------------------------

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return AlpakaStyle.inside(mx, my, x, y, w, h);
    }

    private static boolean visible(int y, int h, int clipY, int clipH) {
        return y + h > clipY && y < clipY + clipH;
    }

    /** The open description's lines and what they were wrapped for; see {@link #descriptionLines}. */
    private String descriptionLinesText;
    private int descriptionLinesWidth;
    private Style descriptionLinesStyle;
    private Language descriptionLinesLanguage;
    private List<net.minecraft.util.FormattedCharSequence> descriptionLines = List.of();

    /**
     * The description word-wrapped to the width, as it is drawn. An open description used to be
     * wrapped anew every frame, though it only changes with the feature, the column's width, the
     * menu font or the language; init() drops it with the other measurements.
     */
    private List<net.minecraft.util.FormattedCharSequence> descriptionLines(String description, int maxW) {
        Style style = GuiFont.style();
        Language language = Language.getInstance();
        if (!description.equals(descriptionLinesText) || maxW != descriptionLinesWidth
                || style != descriptionLinesStyle || language != descriptionLinesLanguage) {
            List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
            for (FormattedText line : GuiFont.splitLines(this.font, description, maxW)) {
                lines.add(language.getVisualOrder(line));
            }
            descriptionLines = lines;
            descriptionLinesText = description;
            descriptionLinesWidth = maxW;
            descriptionLinesStyle = style;
            descriptionLinesLanguage = language;
        }
        return descriptionLines;
    }

    /** A label and the width it was cut to: the key for {@link #ellipsized}. */
    private record Fit(String text, int maxW) {
    }

    /**
     * ellipsize's answers. The same labels are cut to the same widths every frame, and cutting one
     * that overflows measures it once per character removed. A width depends on the menu font, so the
     * map is dropped when {@link GuiFont#style()} changes; it is also dropped in init(), which runs
     * again after a resize and after a resource reload changed the glyphs.
     */
    private final Map<Fit, String> ellipsized = new HashMap<>();
    private Style ellipsizedStyle;

    /** The text cut to fit the width, with an ellipsis where it was cut. */
    private String ellipsize(String text, int maxW) {
        if (text == null) return "";
        if (maxW <= 0) return "";
        Style style = GuiFont.style();
        if (style != ellipsizedStyle) {
            ellipsized.clear();
            ellipsizedStyle = style;
        }
        Fit key = new Fit(text, maxW);
        String cached = ellipsized.get(key);
        if (cached != null) return cached;
        String result = AlpakaStyle.ellipsize(this.font, text, maxW);
        // A text field being typed into adds one entry per value.
        if (ellipsized.size() >= 512) ellipsized.clear();
        ellipsized.put(key, result);
        return result;
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (listeningKey != null) {
            // The middle and side buttons bind; left and right click are what the menu is used with,
            // so they leave the key as it was, as a click outside a text field does.
            ConfigOption option = listeningKey;
            listeningKey = null;
            if (!MouseButtons.isLeftOrRight(event.button()) && option.getKeyMapping() != null) {
                AlpakaKeyBinds.set(option.getKeyMapping(), InputConstants.Type.MOUSE.getOrCreate(event.button()));
            }
            return true;
        }
        if (event.button() == MouseButtons.RIGHT && startViewmodelDrag(event)) return true;
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, doubleClick);
        double mx = event.x();
        double my = event.y();

        ConfigOption previousText = focusedText;
        textBeforeClick = focusedText;
        clickShift = event.hasShiftDown();
        focusedText = null;
        if (previousText != null) AlpakaConfig.save();
        boolean wasSearching = searchFocused;
        searchFocused = false;
        search.clearSelection();

        // Front-most first: later hits were drawn on top, a feature's switch over its row.
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (hit.contains(mx, my)) {
                if (hit.sound()) AlpakaStyle.click();
                hit.action().run(mx, my);
                return true;
            }
        }
        if (startViewmodelDrag(event)) return true;
        if (wasSearching && !searchFocused) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (viewmodelDragButton >= 0 && event.button() == viewmodelDragButton) {
            viewmodelDragButton = -1;
            AlpakaConfig.endDeferredSaves();
            return true;
        }
        if (event.button() == MouseButtons.LEFT && draggedSlider != null) {
            draggedSlider = null;
            AlpakaConfig.endDeferredSaves();
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (viewmodelDragButton >= 0 && event.button() == viewmodelDragButton) {
            // Shift held during a move slides the item forward and back instead, which works however
            // the system reports a wheel turned with Shift (macOS makes it a sideways scroll).
            if (!viewmodelDragTurns && event.hasShiftDown()) ViewmodelMouse.push(deltaY);
            else if (!viewmodelDragTurns) ViewmodelMouse.move(deltaX, deltaY, this.height);
            else ViewmodelMouse.turn(deltaX, deltaY, event.hasShiftDown());
            return true;
        }
        if (draggedSlider != null) {
            draggedSlider.setSliderNormalizedValue(Math.max(0.0, Math.min(1.0, (event.x() - dragTrackX) / (double) dragTrackW)));
            return true;
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // Over the open view in setup mode the wheel resizes the item, or with Shift moves it nearer.
        // macOS turns a wheel held with Shift into a sideways scroll, so that counts too.
        double notches = scrollY != 0 ? scrollY : scrollX;
        if (notches != 0 && ViewmodelMouse.available() && onSetupView(mouseX, mouseY)) {
            ViewmodelMouse.scroll(notches, this.minecraft != null && this.minecraft.hasShiftDown());
            return true;
        }
        if (scrollY == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int featX = panelX() + sidebarW();
        int detailX = featX + featureColumnW();
        // In setup mode the sidebar and the feature list are folded away and only the settings are
        // left, so the wheel turns those wherever else the mouse is.
        if (setupProgress >= 0.999f || mouseX >= detailX) detailScroll.by(-scrollY * 24);
        else if (mouseX < featX) sidebarScroll.by(-scrollY * 20);
        else featureScroll.by(-scrollY * 24);
        return true;
    }

    /** For the screenshot tour: a point this far across the field of the text setting with this id. */
    public int[] devTextFieldPoint(String optionId, double fraction) {
        int[] r = devTextFields.get(optionId);
        if (r == null) return new int[] {0, 0};
        return new int[] {r[0] + (int) (r[2] * fraction), r[1] + r[3] / 2};
    }

    /** A text setting's field: the caret and selection while it is edited, a secret masked. */
    private void drawTextOption(GuiGraphicsExtractor graphics, ConfigOption option, int x, int y, int w, int h,
                                boolean focused, float focusProgress, float hoverProgress, float alpha) {
        if (focused && textEdit != null) {
            AlpakaStyle.textField(graphics, this.font, x, y, w, h, textEdit, option.getEditingMask(textEdit.getText()),
                    option.getPlaceholder(), true, focusProgress, hoverProgress, caretBlinkFrom, alpha);
        } else {
            AlpakaStyle.textField(graphics, this.font, x, y, w, h, option.getShownText(), option.getPlaceholder(),
                    focusProgress, hoverProgress, caretBlinkFrom, alpha);
        }
    }

    /**
     * Starts editing a text setting, or moves the caret of the one being edited to the click (Shift
     * selects up to it). A click beside the field, on its label, starts with the caret at the end.
     */
    private void focusText(ConfigOption option, int fieldX, int fieldW, double mouseX) {
        boolean wasEditing = textBeforeClick == option && textEdit != null;
        if (!wasEditing) {
            textEdit = new EditableText(option.getMaxLength());
            textEdit.setText(option.getText());
        }
        focusedText = option;
        searchFocused = false;
        caretBlinkFrom = System.currentTimeMillis();
        // A secret at rest shows a shortened mask, so a first click there cannot be mapped to a character.
        boolean onField = !Double.isNaN(mouseX) && mouseX >= fieldX && mouseX < fieldX + fieldW;
        if (onField && (wasEditing || !option.isSecret())) {
            AlpakaStyle.clickTextField(this.font, textEdit, option.getEditingMask(textEdit.getText()), fieldX, fieldW,
                    mouseX, wasEditing, clickShift);
        }
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (swallowBoundKeyChar) {
            swallowBoundKeyChar = false;
            return true;
        }
        if (focusedText != null) {
            if (textEdit.insert(event.codepoint())) focusedText.setText(textEdit.getText());
            caretBlinkFrom = System.currentTimeMillis();
            return true;
        }
        if (searchFocused) {
            if (search.insert(event.codepoint())) onSearchChanged();
            caretBlinkFrom = System.currentTimeMillis();
            return true;
        }
        // Typing with no field focused starts a search, so the menu can be searched right after it
        // opens. The box isn't focused on open itself: then the first Escape would only leave it
        // instead of closing the menu. A leading space types nothing, and in setup mode the search
        // is folded away.
        if (!setupMode && !Character.isWhitespace(event.codepoint())) {
            searchFocused = true;
            search.setCaret(search.getText().length());
            if (search.insert(event.codepoint())) onSearchChanged();
            caretBlinkFrom = System.currentTimeMillis();
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (listeningKey != null) {
            // Escape unbinds, as in vanilla's Controls.
            ConfigOption option = listeningKey;
            listeningKey = null;
            swallowBoundKeyChar = true;
            if (option.getKeyMapping() != null) {
                AlpakaKeyBinds.set(option.getKeyMapping(), key == InputConstants.KEY_ESCAPE
                        ? InputConstants.UNKNOWN : InputConstants.getKey(event));
            }
            return true;
        }
        // The letter the key types on the player's layout, as vanilla's shortcuts read it since 26.3,
        // so Ctrl+F is the key that says F on an AZERTY keyboard too.
        if (event.hasControlDownWithQuirk() && event.shortcutKey() == 'f') {
            searchFocused = true;
            caretBlinkFrom = System.currentTimeMillis();
            search.selectAll();
            return true;
        }
        if (focusedText != null) {
            // Arrows, Home and End, selecting with Shift, select all, copy, cut, paste (the first
            // line of the clipboard, cut to what the field takes) and undo, as in any text field.
            String before = textEdit.getText();
            if (textEdit.keyPressed(event)) {
                if (!textEdit.getText().equals(before)) focusedText.setText(textEdit.getText());
                caretBlinkFrom = System.currentTimeMillis();
                return true;
            }
            if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN
                    || key == InputConstants.KEY_NUMPADENTER) {
                focusedText = null;
                AlpakaConfig.save();
                return true;
            }
        }
        if (openChoice != null && key == InputConstants.KEY_ESCAPE) {
            openChoice = null;
            return true;
        }
        if (searchFocused) {
            if (key == InputConstants.KEY_ESCAPE) {
                searchFocused = false;
                search.clearSelection();
                return true;
            }
            String before = search.getText();
            if (search.keyPressed(event)) {
                if (!search.getText().equals(before)) onSearchChanged();
                caretBlinkFrom = System.currentTimeMillis();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) this.minecraft.gui.setScreen(this.parent);
    }

    /**
     * A drag the screen never saw end must not leave saves deferred for the rest of the session, and
     * a text field still focused when the screen is replaced (disconnect, quit) is only saved on blur.
     */
    @Override
    public void removed() {
        if (focusedText != null) {
            focusedText = null;
            AlpakaConfig.save();
        }
        draggedSlider = null;
        viewmodelDragButton = -1;
        listeningKey = null;
        AlpakaConfig.endDeferredSaves();
        super.removed();
    }
}
