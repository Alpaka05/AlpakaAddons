package net.alpaka.addons.client.gui;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The mod's one design language, the config menu's, for every window it draws - the config menu
 * itself, the color picker, the command wheel editor, the HUD editor's bar and the confirmation
 * dialog - so they read as parts of one menu: a dark rounded panel with a soft shadow that pops
 * open, a hairline under the header, slim rows that only show a background on hover, the accent
 * for whatever is active, and the menu font without shadows.
 *
 * Hover goes one step lighter: a setting row from the panel to {@link #ROW}, a card from
 * {@link #ROW} to {@link #ROW_HOVER}; buttons, which sit on rows themselves, go to
 * {@link #ROW_SELECTED} so they stay apart from the row under them.
 */
public final class AlpakaStyle {
    private AlpakaStyle() {}

    // ---- Colors ---------------------------------------------------------------------------------

    // The colors follow the Menu Theme the player picked, so they are set by applyTheme rather than
    // fixed: every window reads them as it draws and changes look the moment the theme does. They
    // start out as the dark theme's, which is what a fresh config picks too.

    public static int BACKDROP = 0x80000000;
    public static int PANEL = 0xFF131313;
    /**
     * The config menu's sidebar column and every window's header strip. Most themes keep them in
     * the panel's own color; the Alpaka theme paints them in a darker roast, a frame around the
     * lighter page, so its menus read in layers rather than as one flat brown.
     */
    public static int SIDEBAR = 0xFF131313;
    public static int HEADER = 0xFF131313;
    /** The hairlines on the sidebar: softer than {@link #LINE} where the sidebar is darker than the panel. */
    public static int SIDEBAR_LINE = 0xFF262626;
    public static int LINE = 0xFF262626;
    public static int DIVIDER = 0xFF3A3A3A;
    public static int ROW = 0xFF1E1E1E;
    public static int ROW_HOVER = 0xFF242424;
    public static int ROW_SELECTED = 0xFF2A2A2A;
    public static int FIELD = 0xFF1F1F1F;
    public static int TEXT = 0xFFEDEDED;
    public static int TEXT_SOFT = 0xFFBDBDBD;
    public static int TEXT_MUTED = 0xFF7C7C7C;
    public static int TRACK = 0xFF3A3A3A;
    /** A switch that is off: its outline, and its knob. */
    private static int TOGGLE_OFF = 0xFF6E6E6E;
    private static int TOGGLE_KNOB_OFF = 0xFF8A8A8A;
    /** Behind a tooltip: opaque, so nothing under it shows through its text. */
    private static int TOOLTIP = 0xFF1A1A1A;
    /** The ring around a color knob, which has to stand out from the color inside it. */
    private static int KNOB_RING = 0xFFEDEDED;
    /** Behind a preview of something the game draws itself: the dark of the chat's own background. */
    public static int PREVIEW = 0xFF0D0D0D;
    public static int DANGER = 0xFFE5534B;
    /** A dangerous action's text at rest; {@link #DANGER} once hovered. */
    public static int DANGER_SOFT = 0xFFC9726C;

    /** The window colors the HUDs keep whatever the Menu Theme: they sit over the world, not in a menu. */
    public static final int HUD_PANEL = 0xFF131313;
    public static final int HUD_TEXT = 0xFFEDEDED;
    public static final int HUD_TEXT_SOFT = 0xFFBDBDBD;

    /**
     * The Menu Theme's choices as the list shows them, light to dark. The config saves a theme's
     * place in {@link Theme} instead, so reordering the list never changes a saved choice.
     */
    public static final String[] THEME_NAMES = {"Light", "Dark", "OLED", "Alpaka"};

    /**
     * The looks a menu can have: the dark one it always had, a light one, one of pure black for
     * OLED screens, whose black pixels are off, and a coffee brown one. New ones go at the end, as
     * the config saves a theme's place here. Accent and danger colors stay the player's.
     */
    public enum Theme {
        //     backdrop     panel        line         divider      row          row hover    row selected field
        //     text         text soft    text muted   track        toggle off   knob off     tooltip      knob ring
        //     preview      danger       danger soft  sidebar      header       sidebar line
        DARK(0x80000000, 0xFF131313, 0xFF262626, 0xFF3A3A3A, 0xFF1E1E1E, 0xFF242424, 0xFF2A2A2A, 0xFF1F1F1F,
                0xFFEDEDED, 0xFFBDBDBD, 0xFF7C7C7C, 0xFF3A3A3A, 0xFF6E6E6E, 0xFF8A8A8A, 0xFF1A1A1A, 0xFFEDEDED,
                0xFF0D0D0D, 0xFFE5534B, 0xFFC9726C, 0xFF131313, 0xFF131313, 0xFF262626),
        LIGHT(0x66000000, 0xFFF3F3F5, 0xFFDEDEE2, 0xFFC6C6CC, 0xFFE7E7EA, 0xFFE0E0E4, 0xFFD6D6DB, 0xFFE9E9EC,
                0xFF1C1C21, 0xFF46464D, 0xFF85858D, 0xFFC6C6CC, 0xFF9C9CA3, 0xFF8A8A91, 0xFFFFFFFF, 0xFFFFFFFF,
                0xFF2B2B2B, 0xFFD23B32, 0xFFC0564F, 0xFFF3F3F5, 0xFFF3F3F5, 0xFFDEDEE2),
        OLED(0xB0000000, 0xFF000000, 0xFF1A1A1A, 0xFF2C2C2C, 0xFF0D0D0D, 0xFF141414, 0xFF1B1B1B, 0xFF0F0F0F,
                0xFFEDEDED, 0xFFBDBDBD, 0xFF7C7C7C, 0xFF2E2E2E, 0xFF6E6E6E, 0xFF8A8A8A, 0xFF0A0A0A, 0xFFEDEDED,
                0xFF000000, 0xFFE5534B, 0xFFC9726C, 0xFF000000, 0xFF000000, 0xFF1A1A1A),
        // Espresso browns with cream text, like the coffee themes of code editors: a dark, slightly
        // redder roast frames the windows (sidebar and header), the page inside is a milder mocha,
        // and the cards on it are caramel.
        ALPAKA(0x80000000, 0xFF2B211C, 0xFF3D3029, 0xFF54443A, 0xFF392B23, 0xFF42322A, 0xFF4B3A2F, 0xFF33261F,
                0xFFF3E6D8, 0xFFD2BFAB, 0xFFA99482, 0xFF54443A, 0xFF9B8270, 0xFFB39B87, 0xFF32271F, 0xFFF3E6D8,
                0xFF1A1411, 0xFFE5674F, 0xFFC98370, 0xFF1E1411, 0xFF1E1411, 0xFF32251F);

        private final int[] c;

        Theme(int... colors) {
            this.c = colors;
        }

        /** A few of the theme's colors, for drawing a small preview of it without switching to it. */
        public int panel() {
            return c[1];
        }

        public int row() {
            return c[4];
        }

        public int text() {
            return c[8];
        }

        public int textMuted() {
            return c[10];
        }

        public int sidebar() {
            return c[19];
        }

        /** The themes in the order of {@link #THEME_NAMES}. */
        public static final Theme[] MENU_ORDER = {LIGHT, DARK, OLED, ALPAKA};

        /** The theme saved under this index, the dark one for anything unknown. */
        public static Theme of(int index) {
            Theme[] all = values();
            return index >= 0 && index < all.length ? all[index] : DARK;
        }
    }

    /** Switches every menu to the theme. Called on loading the config and whenever the option changes. */
    public static void applyTheme(Theme theme) {
        int[] c = theme.c;
        BACKDROP = c[0];
        PANEL = c[1];
        LINE = c[2];
        DIVIDER = c[3];
        ROW = c[4];
        ROW_HOVER = c[5];
        ROW_SELECTED = c[6];
        FIELD = c[7];
        TEXT = c[8];
        TEXT_SOFT = c[9];
        TEXT_MUTED = c[10];
        TRACK = c[11];
        TOGGLE_OFF = c[12];
        TOGGLE_KNOB_OFF = c[13];
        TOOLTIP = c[14];
        KNOB_RING = c[15];
        PREVIEW = c[16];
        DANGER = c[17];
        DANGER_SOFT = c[18];
        SIDEBAR = c[19];
        HEADER = c[20];
        SIDEBAR_LINE = c[21];
    }

    // ---- Metrics, in GUI pixels -----------------------------------------------------------------

    /** The header of every window, the config menu's included, and the height of the HUD editor's bar. */
    public static final int HEADER_H = 33;
    /** Corner radius of a window: the config menu, a dialog, a picker. */
    public static final int PANEL_RADIUS = 8;
    public static final int PAD = 8;
    public static final int ROW_H = 16;
    public static final int BUTTON_H = 18;
    public static final int ROW_RADIUS = 4;
    /** Rows that stand as cards of their own, like the config's features; a little rounder than a row. */
    public static final int CARD_RADIUS = 5;
    /** Corner radius of fields: text, choices, the hex code. */
    public static final int FIELD_RADIUS = 3;
    public static final int TOOLTIP_DELAY_MS = 450;

    /** The three kinds of button: plain, the one that confirms, and the one that destroys. */
    public enum ButtonKind { PLAIN, PRIMARY, DANGER }

    /** The player's accent color: what is selected, focused or about to happen. */
    public static int accent() {
        return ModernGuiUtils.getAccentColor();
    }

    /**
     * The click of a control: vanilla's button click, which the custom sounds swap for their chime
     * when the player turned them on. Every window of the mod clicks this way, so a press sounds the
     * same in the config, a dialog or the pause menu.
     */
    public static void click() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc == null) return;
        net.minecraft.client.gui.components.AbstractWidget.playButtonClickSound(mc.getSoundManager());
    }

    /** The accent, dimmed: a focused outline, a text selection. */
    public static int accentDim() {
        return ModernGuiUtils.getAccentDimColor();
    }

    // ---- The window -----------------------------------------------------------------------------

    /** The dimmed game behind the window, against an identity pose so it never slides along. */
    public static void backdrop(GuiGraphicsExtractor graphics, int width, int height) {
        backdrop(graphics, width, height, 1.0f);
    }

    /** The backdrop at a share of its strength, for a window that lets the world through at times. */
    public static void backdrop(GuiGraphicsExtractor graphics, int width, int height, float strength) {
        int alpha = Math.round(((BACKDROP >>> 24) & 0xFF) * Math.max(0.0f, Math.min(1.0f, strength)));
        if (alpha <= 0) return;
        graphics.pose().pushMatrix();
        graphics.pose().identity();
        graphics.fill(0, 0, width, height, alpha << 24);
        graphics.pose().popMatrix();
    }

    /**
     * Starts the window's opening pop around the screen's centre. Returns whether a pose was pushed,
     * which {@link #endOpen} needs to know.
     */
    public static boolean beginOpen(GuiGraphicsExtractor graphics, long openTimeMs, int width, int height) {
        long now = System.currentTimeMillis();
        MenuAnimations.Mode mode = MenuAnimations.current();
        if (!mode.enabled() || MenuAnimations.openRawProgress(openTimeMs, now, mode) >= 1.0f) return false;
        float scale = MenuAnimations.openScale(openTimeMs, now, mode);
        float offsetY = MenuAnimations.openOffsetY(openTimeMs, now, mode);
        graphics.pose().pushMatrix();
        if (offsetY != 0.0f) graphics.pose().translate(0.0f, offsetY);
        graphics.pose().scaleAround(scale, scale, width / 2.0f, height / 2.0f);
        return true;
    }

    public static void endOpen(GuiGraphicsExtractor graphics, boolean pushed) {
        if (pushed) graphics.pose().popMatrix();
    }

    /** The window itself: a rounded dark panel with a soft shadow. */
    public static void panel(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
        panel(graphics, x, y, w, h, 1.0f);
    }

    /** Minimum alpha at which panels, controls and text draw together so shapes never pop in ahead of labels. */
    public static final float MIN_ALPHA = 0.02f;

    /** The window panel at a given alpha, for smooth open and close fades. */
    public static void panel(GuiGraphicsExtractor graphics, int x, int y, int w, int h, float alpha) {
        if (alpha < MIN_ALPHA) return;
        ModernGuiUtils.drawPanelShadow(graphics, x, y, w, h, PANEL_RADIUS, alpha);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, PANEL_RADIUS, fade(PANEL, alpha));
    }

    /**
     * A small window that floats over another one, such as an open list: the panel with a lighter
     * shadow and a hairline edge that keeps it apart from the window beneath.
     */
    public static void popover(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
        ModernGuiUtils.drawPanelShadow(graphics, x, y, w, h, PANEL_RADIUS, 0.8f);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, PANEL_RADIUS, PANEL);
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, PANEL_RADIUS, LINE);
    }

    /** The header: a title on the left, and the hairline that closes it off below. */
    public static void header(GuiGraphicsExtractor graphics, Font font, String title, int x, int y, int w) {
        headerBand(graphics, x, y, w);
        title(graphics, font, title, x + PAD + 2, y);
        headerLine(graphics, x, y, w);
    }

    /**
     * The header's own tone, for a theme that has one: the panel's rounded top in {@link #HEADER},
     * cut off at the header's bottom. Drawn straight after {@link #panel}, before anything in the
     * header.
     */
    public static void headerBand(GuiGraphicsExtractor graphics, int x, int y, int w) {
        headerBand(graphics, x, y, w, 1.0f);
    }

    public static void headerBand(GuiGraphicsExtractor graphics, int x, int y, int w, float alpha) {
        if (HEADER == PANEL || w <= 0 || alpha < MIN_ALPHA) return;
        graphics.enableScissor(x, y, x + w, y + HEADER_H);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, HEADER_H + PANEL_RADIUS * 2, PANEL_RADIUS, fade(HEADER, alpha));
        graphics.disableScissor();
    }

    /** A window's title, centred in the height of the header whose top is {@code headerY}. */
    public static void title(GuiGraphicsExtractor graphics, Font font, String title, int x, int headerY) {
        title(graphics, font, title, x, headerY, 1.0f);
    }

    /** A window's title at a given alpha, for fading between features. */
    public static void title(GuiGraphicsExtractor graphics, Font font, String title, int x, int headerY, float alpha) {
        int color = fadeText(TEXT, alpha);
        if (color != 0) graphics.text(font, GuiFont.text(title), x, headerY + (HEADER_H - 8) / 2, color, false);
    }

    /**
     * The hairline that closes a header off, along the bottom of the header whose top is {@code y}.
     * A header in a tone of its own needs none: the change of color is the edge.
     */
    public static void headerLine(GuiGraphicsExtractor graphics, int x, int y, int w) {
        headerLine(graphics, x, y, w, 1.0f);
    }

    public static void headerLine(GuiGraphicsExtractor graphics, int x, int y, int w, float alpha) {
        if (HEADER != PANEL || alpha < MIN_ALPHA) return;
        ModernGuiUtils.drawRect(graphics, x + PAD, y + HEADER_H - 1, w - PAD * 2, 1, fade(LINE, alpha));
    }

    /** Where a button in a header sits: centred in its height. */
    public static int headerButtonY(int headerY) {
        return headerY + (HEADER_H - BUTTON_H) / 2;
    }

    /** A small label over a group of controls, as the config's sidebar labels its categories. */
    public static void groupLabel(GuiGraphicsExtractor graphics, Font font, String label, int x, int y) {
        groupLabel(graphics, font, label, x, y, 1.0f);
    }

    public static void groupLabel(GuiGraphicsExtractor graphics, Font font, String label, int x, int y, float alpha) {
        int c = fadeText(TEXT_MUTED, alpha);
        if (c != 0) graphics.text(font, GuiFont.text(label), x, y, c, false);
    }

    // ---- Controls -------------------------------------------------------------------------------

    /**
     * A button: a slim rounded row with its label centred. Plain ones turn lighter on hover; the
     * primary one carries the accent, the dangerous one red.
     */
    public static void button(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                              String label, boolean hover, ButtonKind kind) {
        button(graphics, font, x, y, w, h, label, hover, kind, true);
    }

    /** A button that may be switched off: then it keeps its place, dimmed, and ignores the mouse. */
    public static void button(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                              String label, boolean hover, ButtonKind kind, boolean enabled) {
        button(graphics, font, x, y, w, h, label, hover ? 1.0f : 0.0f, kind, enabled, 1.0f);
    }

    /** A button with smooth hover blending (0..1) and optional panel-transition alpha. */
    public static void button(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                              String label, float hoverProgress, ButtonKind kind, boolean enabled, float alpha) {
        if (alpha < MIN_ALPHA) return;
        if (!enabled) {
            ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, ROW_RADIUS, fade(ROW, alpha));
            int muted = fadeText(TEXT_MUTED, alpha);
            if (muted != 0) ModernGuiUtils.centeredText(graphics, font, GuiFont.text(label), x + w / 2, y + (h - 8) / 2, muted);
            return;
        }
        float hp = MenuAnimations.clamp01(hoverProgress);
        int accent = ModernGuiUtils.getAccentColor();
        int background;
        int text;
        switch (kind) {
            case PRIMARY -> {
                background = ModernGuiUtils.lerpColor(
                        (accent & 0x00FFFFFF) | 0x33000000,
                        (accent & 0x00FFFFFF) | 0x59000000, hp);
                text = ModernGuiUtils.lerpColor(accent, TEXT, hp);
            }
            case DANGER -> {
                background = ModernGuiUtils.lerpColor(ROW, (DANGER & 0x00FFFFFF) | 0x40000000, hp);
                text = ModernGuiUtils.lerpColor(DANGER_SOFT, DANGER, hp);
            }
            default -> {
                background = ModernGuiUtils.lerpColor(ROW, ROW_SELECTED, hp);
                text = ModernGuiUtils.lerpColor(TEXT_SOFT, TEXT, hp);
            }
        }
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, ROW_RADIUS, fade(background, alpha));
        int textColor = fadeText(text, alpha);
        if (textColor != 0) ModernGuiUtils.centeredText(graphics, font, GuiFont.text(label), x + w / 2, y + (h - 8) / 2, textColor);
    }

    /** A glyph that acts as a button, with a soft square behind it on hover. */
    public static void iconButton(GuiGraphicsExtractor graphics, Font font, int x, int y, int size, String glyph,
                                  boolean hover, boolean enabled, boolean danger) {
        if (hover && enabled) {
            ModernGuiUtils.drawRoundedRect(graphics, x, y, size, size, FIELD_RADIUS,
                    danger ? (DANGER & 0x00FFFFFF) | 0x33000000 : ROW_SELECTED);
        }
        int color = !enabled ? DIVIDER
                : hover ? (danger ? DANGER : ModernGuiUtils.getAccentColor())
                : TEXT_MUTED;
        int gw = GuiFont.width(font, glyph);
        graphics.text(font, GuiFont.text(glyph), x + (size - gw) / 2, y + (size - 8) / 2, color, false);
    }

    /**
     * A delete button: a small bin, gray until hovered, then red on a soft red square. Drawn with
     * rectangles rather than a glyph, since the menu fonts have no bin.
     */
    public static void trashButton(GuiGraphicsExtractor graphics, int x, int y, int size, boolean hover) {
        trashButton(graphics, x, y, size, hover ? 1.0f : 0.0f, 1.0f);
    }

    public static void trashButton(GuiGraphicsExtractor graphics, int x, int y, int size, float hoverProgress, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float hp = MenuAnimations.clamp01(hoverProgress);
        if (hp > 0.01f) {
            ModernGuiUtils.drawRoundedRect(graphics, x, y, size, size, FIELD_RADIUS,
                    fade((DANGER & 0x00FFFFFF) | 0x33000000, hp * alpha));
        }
        int color = fade(ModernGuiUtils.lerpColor(TEXT_MUTED, DANGER, hp), alpha);
        int cx = x + size / 2;
        int cy = y + size / 2;
        // Lid with its handle, then the can with two ribs.
        ModernGuiUtils.drawRect(graphics, cx - 1, cy - 5, 3, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 4, cy - 4, 9, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 3, cy - 2, 1, 6, color);
        ModernGuiUtils.drawRect(graphics, cx + 3, cy - 2, 1, 6, color);
        ModernGuiUtils.drawRect(graphics, cx - 2, cy + 4, 5, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 1, cy - 1, 1, 4, color);
        ModernGuiUtils.drawRect(graphics, cx + 1, cy - 1, 1, 4, color);
    }

    /** The color at a share of its alpha. */
    public static int fade(int color, float alpha) {
        if (alpha >= 1.0f) return color;
        int a = Math.round((color >>> 24) * Math.max(0.0f, alpha));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    /**
     * Like {@link #fade}, for text: returns 0 once the alpha falls below 4 so callers can skip
     * queueing invisible glyphs (and avoid vanilla font renderers treating tiny alpha as opaque).
     */
    public static int fadeText(int color, float alpha) {
        int faded = fade(color, alpha);
        return (faded >>> 24) < 4 ? 0 : faded;
    }

    /**
     * A paste button: a small clipboard in the same thin lines as {@link #trashButton}, gray until
     * hovered, then in the accent color on a soft square.
     */
    public static void pasteButton(GuiGraphicsExtractor graphics, int x, int y, int size, boolean hover) {
        if (hover) ModernGuiUtils.drawRoundedRect(graphics, x, y, size, size, FIELD_RADIUS, ROW_SELECTED);
        int color = hover ? ModernGuiUtils.getAccentColor() : TEXT_MUTED;
        int cx = x + size / 2;
        int cy = y + size / 2;
        // The clip on top, the board round it, then three lines of text on the board.
        ModernGuiUtils.drawRect(graphics, cx - 1, cy - 6, 3, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 2, cy - 5, 5, 2, color);
        ModernGuiUtils.drawRect(graphics, cx - 4, cy - 4, 2, 1, color);
        ModernGuiUtils.drawRect(graphics, cx + 3, cy - 4, 2, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 4, cy - 3, 1, 8, color);
        ModernGuiUtils.drawRect(graphics, cx + 4, cy - 3, 1, 8, color);
        ModernGuiUtils.drawRect(graphics, cx - 3, cy + 5, 7, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 2, cy - 1, 5, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 2, cy + 1, 5, 1, color);
        ModernGuiUtils.drawRect(graphics, cx - 2, cy + 3, 3, 1, color);
    }

    /** An arrow that acts as a button, drawn with the menu's chevron rather than a glyph. */
    public static void chevronButton(GuiGraphicsExtractor graphics, int x, int y, int size, boolean left,
                                     boolean hover, boolean enabled) {
        chevronButton(graphics, x, y, size, left, hover ? 1.0f : 0.0f, enabled);
    }

    public static void chevronButton(GuiGraphicsExtractor graphics, int x, int y, int size, boolean left,
                                     float hoverProgress, boolean enabled) {
        float hp = enabled ? MenuAnimations.clamp01(hoverProgress) : 0.0f;
        if (hp > 0.01f) ModernGuiUtils.drawRoundedRect(graphics, x, y, size, size, FIELD_RADIUS, fade(ROW_SELECTED, hp));
        int color = !enabled ? DIVIDER : ModernGuiUtils.lerpColor(TEXT_MUTED, ModernGuiUtils.getAccentColor(), hp);
        sideChevron(graphics, x + size / 2, y + size / 2, left, color);
    }

    /**
     * A text field: a rounded box with a line along its bottom that lights up in the accent color
     * while it has the focus, and a blinking caret.
     */
    public static void textField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                 String text, String placeholder, boolean focused, boolean hover, long caretFrom) {
        textField(graphics, font, x, y, w, h, text, placeholder, focused, focused ? 1.0f : 0.0f, hover ? 1.0f : 0.0f, caretFrom, 1.0f);
    }

    public static void textField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                 String text, String placeholder, float focusProgress, float hoverProgress, long caretFrom, float alpha) {
        textField(graphics, font, x, y, w, h, text, placeholder, false, focusProgress, hoverProgress, caretFrom, alpha);
    }

    public static void textField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                 String text, String placeholder, boolean focused, float focusProgress,
                                 float hoverProgress, long caretFrom, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float hp = MenuAnimations.clamp01(hoverProgress) * (1.0f - MenuAnimations.clamp01(focusProgress));
        int bg = ModernGuiUtils.lerpColor(FIELD, ROW_HOVER, hp);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, FIELD_RADIUS, fade(bg, alpha));
        fieldEdge(graphics, x, y, w, h, hp, alpha);
        fieldUnderline(graphics, x, y, w, h, focusProgress, alpha);
        int ty = y + (h - 8) / 2;
        boolean empty = text.isEmpty();
        String shown = empty && !focused ? placeholder : text;
        // While typing, the end stays in view; at rest the start does, cut with an ellipsis.
        String clipped = focused ? clipLeft(font, shown, w - 10) : ellipsize(font, shown, w - 10);
        int textColor = fadeText(empty && !focused ? TEXT_MUTED : TEXT, alpha);
        if (textColor != 0) graphics.text(font, GuiFont.text(clipped), x + 5, ty, textColor, false);
        if (focused && (System.currentTimeMillis() - caretFrom) / 500 % 2 == 0) {
            int caretX = x + 5 + GuiFont.width(font, clipped);
            ModernGuiUtils.drawRect(graphics, caretX, ty - 1, 1, 10, fade(TEXT, alpha));
        }
    }

    /**
     * A text field being edited: as above, with the caret where it really is and the selection
     * marked, scrolled so the caret stays in view. At rest it is the plain field.
     *
     * @param shown what to draw for the text, one character for each of its characters (a secret's
     *              mask); null draws the text itself.
     */
    public static void textField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                 EditableText edit, String shown, String placeholder, boolean focused, boolean hover,
                                 long caretFrom) {
        textField(graphics, font, x, y, w, h, edit, shown, placeholder, focused, focused ? 1.0f : 0.0f, hover ? 1.0f : 0.0f, caretFrom, 1.0f);
    }

    public static void textField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                 EditableText edit, String shown, String placeholder, boolean focused,
                                 float focusProgress, float hoverProgress, long caretFrom, float alpha) {
        if (alpha < MIN_ALPHA) return;
        String text = shownText(edit, shown);
        if (!focused) {
            textField(graphics, font, x, y, w, h, text, placeholder, false, focusProgress, hoverProgress, caretFrom, alpha);
            return;
        }
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, FIELD_RADIUS, fade(FIELD, alpha));
        fieldEdge(graphics, x, y, w, h, 0.0f, alpha);
        fieldUnderline(graphics, x, y, w, h, focusProgress, alpha);
        int ty = y + (h - 8) / 2;
        int tx = x + 5;
        int room = w - 10;
        int ox = tx - fieldScroll(font, text, edit.getCaret(), room);
        graphics.enableScissor(tx - 1, y, tx + room + 1, y + h);
        if (edit.hasSelection()) {
            int from = ox + GuiFont.width(font, text.substring(0, edit.getSelectionStart()));
            int to = ox + GuiFont.width(font, text.substring(0, edit.getSelectionEnd()));
            ModernGuiUtils.drawRect(graphics, from, ty - 1, to - from, 10, fade(accentDim(), alpha));
        }
        int textColor = fadeText(TEXT, alpha);
        if (textColor != 0) graphics.text(font, GuiFont.text(text), ox, ty, textColor, false);
        if ((System.currentTimeMillis() - caretFrom) / 500 % 2 == 0) {
            ModernGuiUtils.drawRect(graphics, ox + GuiFont.width(font, text.substring(0, edit.getCaret())), ty - 1, 1, 10, fade(TEXT, alpha));
        }
        graphics.disableScissor();
    }

    /**
     * Puts the caret of a field drawn with {@link #textField(GuiGraphicsExtractor, Font, int, int, int, int,
     * EditableText, String, String, boolean, boolean, long)} under the mouse; with {@code extend}
     * (Shift held) the selection runs to it instead. {@code wasFocused} says whether the field was
     * being edited when it was clicked, since a field at rest is drawn unscrolled.
     */
    public static void clickTextField(Font font, EditableText edit, String shown, int x, int w, double mouseX,
                                      boolean wasFocused, boolean extend) {
        String text = shownText(edit, shown);
        int scroll = wasFocused ? fieldScroll(font, text, edit.getCaret(), w - 10) : 0;
        edit.setCaretFromX((int) mouseX - (x + 5) + scroll,
                s -> GuiFont.width(font, text.substring(0, Math.min(s.length(), text.length()))), extend && wasFocused);
    }

    private static String shownText(EditableText edit, String shown) {
        return shown != null && shown.length() == edit.getText().length() ? shown : edit.getText();
    }

    /** How far the text is scrolled left so the caret stays inside {@code room}. */
    private static int fieldScroll(Font font, String text, int caret, int room) {
        return Math.max(0, GuiFont.width(font, text.substring(0, Math.min(caret, text.length()))) - room + 1);
    }

    /**
     * A slim switch: a rounded outline with a dot that slides across, gray when off and in the
     * accent color when on.
     */
    public static void toggle(GuiGraphicsExtractor graphics, int x, int y, int w, int h, float progress) {
        toggle(graphics, x, y, w, h, progress, 1.0f);
    }

    public static void toggle(GuiGraphicsExtractor graphics, int x, int y, int w, int h, float progress, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float colorP = MenuAnimations.clamp01(progress);
        float motionP = Math.max(-0.08f, Math.min(1.08f, progress));
        int accent = ModernGuiUtils.getAccentColor();
        int outline = fade(ModernGuiUtils.lerpColor(TOGGLE_OFF, accent, colorP), alpha);
        int knob = fade(ModernGuiUtils.lerpColor(TOGGLE_KNOB_OFF, accent, colorP), alpha);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, h / 2,
                fade(ModernGuiUtils.lerpColor(0x00000000, (accent & 0x00FFFFFF) | 0x26000000, colorP), alpha));
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, h / 2, outline);
        int size = h - 4;
        // Mid-flight pill stretch in Smooth mode: at rest (0 or 1) extraW is 0 so the dot is identical.
        float midFlight = Math.max(0.0f, 1.0f - Math.abs(colorP - 0.5f) * 2.0f);
        float stretch = MenuAnimations.current() == MenuAnimations.Mode.SMOOTH ? midFlight * 2.4f : 0.0f;
        int knobW = size + Math.round(stretch);
        int travel = w - 4 - size;
        float exactX = x + 2 + travel * motionP - (knobW - size) * 0.5f;
        exactX = Math.max(x + 1.5f, Math.min(x + w - 1.5f - knobW, exactX));
        int kx = (int) Math.floor(exactX);
        float fracX = exactX - kx;
        if (fracX > 0.001f) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(fracX, 0.0f);
            ModernGuiUtils.drawRoundedRect(graphics, kx, y + 2, knobW, size, size / 2, knob);
            graphics.pose().popMatrix();
        } else {
            ModernGuiUtils.drawRoundedRect(graphics, kx, y + 2, knobW, size, size / 2, knob);
        }
    }

    /**
     * The hairline round a field in a framed theme, whose fields sit only a shade off the page: it
     * keeps their shape without making them brighter than the rows they sit in. A hovered field's
     * edge lights up, as the search field's outline does.
     */
    public static void fieldEdge(GuiGraphicsExtractor graphics, int x, int y, int w, int h, boolean hover) {
        fieldEdge(graphics, x, y, w, h, hover ? 1.0f : 0.0f, 1.0f);
    }

    public static void fieldEdge(GuiGraphicsExtractor graphics, int x, int y, int w, int h, float hoverProgress, float alpha) {
        if (HEADER != PANEL && alpha >= MIN_ALPHA) {
            int color = ModernGuiUtils.lerpColor(LINE, DIVIDER, MenuAnimations.clamp01(hoverProgress));
            ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, FIELD_RADIUS, fade(color, alpha));
        }
    }

    /**
     * The line along a field's bottom: the accent while it has the focus (or listens for a key),
     * a hairline at rest. A framed theme's edge already draws that hairline, so there it is left
     * out at rest rather than doubled.
     */
    public static void fieldUnderline(GuiGraphicsExtractor graphics, int x, int y, int w, int h, boolean active) {
        fieldUnderline(graphics, x, y, w, h, active ? 1.0f : 0.0f, 1.0f);
    }

    public static void fieldUnderline(GuiGraphicsExtractor graphics, int x, int y, int w, int h, float activeProgress, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float ap = MenuAnimations.clamp01(activeProgress);
        if (HEADER == PANEL) {
            ModernGuiUtils.drawRect(graphics, x + 3, y + h - 1, w - 6, 1, fade(LINE, alpha));
        }
        if (ap > 0.01f) {
            int fullW = w - 6;
            int activeW = Math.max(2, Math.round(fullW * MenuAnimations.easeOutCubic(ap)));
            int ax = x + 3 + (fullW - activeW) / 2;
            ModernGuiUtils.drawRect(graphics, ax, y + h - 1, activeW, 1,
                    fade(ModernGuiUtils.getAccentColor(), alpha * Math.min(1.0f, ap * 1.4f)));
        }
    }

    /**
     * A select field: the current value in a field, with a chevron that points down while its list
     * is open. Its list is drawn with {@link #choiceEntry}.
     */
    public static void selectField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                   String value, boolean open) {
        selectField(graphics, font, x, y, w, h, value, open ? 1.0f : 0.0f, 0.0f, 1.0f);
    }

    public static void selectField(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                   String value, float openProgress, float hoverProgress, float alpha) {
        if (alpha < MIN_ALPHA) return;
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, FIELD_RADIUS, fade(FIELD, alpha));
        fieldEdge(graphics, x, y, w, h, 0.0f, alpha);
        int textColor = fadeText(TEXT, alpha);
        if (textColor != 0) {
            graphics.text(font, GuiFont.text(ellipsize(font, value, w - 16)), x + 4, y + (h - 8) / 2, textColor, false);
        }
        chevron(graphics, x + w - 6, y + h / 2, openProgress, fade(TEXT_SOFT, alpha));
    }

    /**
     * One name of an open choice list: on one unbroken line down the list, the current choice
     * marked on it and named in the accent.
     */
    public static void choiceEntry(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                   String name, boolean current, boolean hover) {
        choiceEntry(graphics, font, x, y, w, h, name, current, hover ? 1.0f : 0.0f, 1.0f);
    }

    public static void choiceEntry(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                   String name, boolean current, float hoverProgress, float alpha) {
        choiceEntry(graphics, font, x, y, w, h, name, current, hoverProgress, alpha, 0.0f);
    }

    /**
     * {@code textNudgeX} moves only the name (the hover nudge of the config menu's animations); the
     * row background and the rail on the left stay where they are.
     */
    public static void choiceEntry(GuiGraphicsExtractor graphics, Font font, int x, int y, int w, int h,
                                   String name, boolean current, float hoverProgress, float alpha,
                                   float textNudgeX) {
        if (alpha < MIN_ALPHA) return;
        float hp = MenuAnimations.clamp01(hoverProgress);
        if (hp > 0.01f) ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, ROW_RADIUS, fade(ROW, hp * alpha));
        ModernGuiUtils.drawRect(graphics, x + 6, y, 1, h, fade(LINE, alpha));
        if (current) ModernGuiUtils.drawRect(graphics, x + 6, y + 2, 1, h - 4, fade(ModernGuiUtils.getAccentColor(), alpha));
        int baseColor = current ? ModernGuiUtils.getAccentColor() : ModernGuiUtils.lerpColor(TEXT_SOFT, TEXT, hp);
        int textColor = fadeText(baseColor, alpha);
        if (textColor != 0) {
            boolean nudged = textNudgeX > 0.05f;
            if (nudged) {
                graphics.pose().pushMatrix();
                graphics.pose().translate(textNudgeX, 0.0f);
            }
            graphics.text(font, GuiFont.text(ellipsize(font, name, w - 24)), x + 14, y + (h - 8) / 2, textColor, false);
            if (nudged) graphics.pose().popMatrix();
        }
    }

    /**
     * A small chevron, pointing down when open and right when closed: two smooth strokes as quads,
     * so the diagonals stay clean at every GUI scale instead of stepping pixel by pixel.
     */
    public static void chevron(GuiGraphicsExtractor graphics, int cx, int cy, boolean open, int color) {
        chevron(graphics, cx, cy, open ? 1.0f : 0.0f, color);
    }

    /**
     * A chevron smoothly rotated from closed (0, pointing right) to open (1, pointing down).
     */
    public static void chevron(GuiGraphicsExtractor graphics, int cx, int cy, float openProgress, int color) {
        if ((color >>> 24) < 4) return;
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(guiScale());
        float s = 2.5f;
        float t = 1.1f;
        float p = MenuAnimations.clamp01(openProgress);
        // Smoothstep moves cleanly through the 45-degree midpoint so the chevron doesn't linger as a right angle.
        float eased = p * p * (3.0f - 2.0f * p);
        double angle = eased * (Math.PI / 2.0);
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        // Pivot around the triangle's visual centroid (-s/6, 0) while keeping the closed (0) and
        // open (1) resting bounds identical to the static chevron.
        float pivot = -s / 6.0f;
        float ox = cx + pivot * (1.0f - eased);
        float oy = cy + pivot * eased;
        float ax = -s / 2.0f - pivot, ay = -s;
        float bx = s / 2.0f - pivot, by = 0.0f;
        float dx = -s / 2.0f - pivot, dy = s;
        float rax = ox + ax * cos - ay * sin, ray = oy + ax * sin + ay * cos;
        float rbx = ox + bx * cos - by * sin, rby = oy + bx * sin + by * cos;
        float rdx = ox + dx * cos - dy * sin, rdy = oy + dx * sin + dy * cos;
        stroke(mesh, rax, ray, rbx, rby, t, color);
        stroke(mesh, rbx, rby, rdx, rdy, t, color);
        mesh.submit(graphics);
    }

    /** A chevron pointing left or right, a little larger than the dropdowns' one, for stepping. */
    public static void sideChevron(GuiGraphicsExtractor graphics, int cx, int cy, boolean left, int color) {
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(guiScale());
        float s = 3.0f;
        float t = 1.2f;
        float d = left ? -1 : 1;
        stroke(mesh, cx - d * s / 2, cy - s, cx + d * s / 2, cy, t, color);
        stroke(mesh, cx + d * s / 2, cy, cx - d * s / 2, cy + s, t, color);
        mesh.submit(graphics);
    }

    /** Line width for the mesh-drawn hairlines below: a little over a screen pixel, in GUI units. */
    private static float meshLine(int scale) {
        return Math.max(1.5f, scale * 0.6f) / scale;
    }

    /**
     * A dashed circle, for an empty slot waiting to be filled - the color picker's plus. Each dash
     * is a ring segment with feathered edges, so it stays smooth at any GUI scale and position.
     */
    public static void dashedCircle(GuiGraphicsExtractor graphics, float cx, float cy, float radius, int dashes, int color) {
        int scale = guiScale();
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(scale);
        float line = meshLine(scale);
        float step = (float) (2.0 * Math.PI / dashes);
        float span = step * 0.55f;
        for (int d = 0; d < dashes; d++) {
            float from = d * step - (float) Math.PI / 2 - span / 2;
            mesh.ringSector(cx, cy, radius - line, radius, from, from + span, from, from + span, color, color, false);
        }
        mesh.submit(graphics);
    }

    /**
     * A reset button: the usual undo arrow, pointing left with its line curling back underneath, gray
     * until hovered, then in the accent on a soft square. Drawn as a mesh rather than a glyph, since
     * the menu fonts have no such arrow.
     */
    public static void resetButton(GuiGraphicsExtractor graphics, int x, int y, int size, boolean hover) {
        resetButton(graphics, x, y, size, hover ? 1.0f : 0.0f, 1.0f);
    }

    public static void resetButton(GuiGraphicsExtractor graphics, int x, int y, int size, float hoverProgress, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float hp = MenuAnimations.clamp01(hoverProgress);
        if (hp > 0.01f) ModernGuiUtils.drawRoundedRect(graphics, x, y, size, size, FIELD_RADIUS, fade(ROW_SELECTED, hp * alpha));
        int color = fade(ModernGuiUtils.lerpColor(TEXT_MUTED, ModernGuiUtils.getAccentColor(), hp), alpha);
        int scale = guiScale();
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(scale);
        float line = Math.max(1.0f, meshLine(scale));
        // The two level lines lie on whole GUI pixels, so they come out crisp; the rest follows from
        // the height between them, in elevenths.
        int drop = Math.round(size * 0.42f);
        float u = drop / 11.0f;
        float left = x + size / 2.0f - 8 * u;
        float top = y + Math.round(size / 2.0f - 3 * u);
        float bottom = top + drop;
        float bendX = left + 16 * u - drop / 2.0f;
        float head = 5 * u;
        smoothStroke(mesh, left, top, bendX, top, line, color);
        mesh.ringSector(bendX, top + drop / 2.0f, (drop - line) / 2, (drop + line) / 2, (float) (-Math.PI / 2),
                (float) (Math.PI / 2), (float) (-Math.PI / 2), (float) (Math.PI / 2), color, color, false);
        smoothStroke(mesh, bendX, bottom, left + 7 * u, bottom, line, color);
        smoothStroke(mesh, left, top, left + head, top - head, line, color);
        smoothStroke(mesh, left, top, left + head, top + head, line, color);
        mesh.submit(graphics);
    }

    /** A cross that closes the window: gray until hovered, then in the accent on a soft square. */
    public static void closeButton(GuiGraphicsExtractor graphics, int x, int y, int size, float hoverProgress, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float hp = MenuAnimations.clamp01(hoverProgress);
        if (hp > 0.01f) ModernGuiUtils.drawRoundedRect(graphics, x, y, size, size, FIELD_RADIUS, fade(ROW_SELECTED, hp * alpha));
        int color = fade(ModernGuiUtils.lerpColor(TEXT_SOFT, ModernGuiUtils.getAccentColor(), hp), alpha);
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(guiScale());
        float cx = x + size / 2.0f;
        float cy = y + size / 2.0f;
        float half = 3.0f;
        float t = 1.2f;
        stroke(mesh, cx - half, cy - half, cx + half, cy + half, t, color);
        stroke(mesh, cx - half, cy + half, cx + half, cy - half, t, color);
        mesh.submit(graphics);
    }

    /** A plus centred on the point, its arms feathered like the dashed circle. */
    public static void plus(GuiGraphicsExtractor graphics, float cx, float cy, float half, int color) {
        int scale = guiScale();
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(scale);
        float t = meshLine(scale) / 2;
        mesh.convexPolygon(new float[] {cx - half, cy - t, cx + half, cy - t, cx + half, cy + t, cx - half, cy + t}, color);
        mesh.convexPolygon(new float[] {cx - t, cy - half, cx + t, cy - half, cx + t, cy - t, cx - t, cy - t}, color);
        mesh.convexPolygon(new float[] {cx - t, cy + t, cx + t, cy + t, cx + t, cy + half, cx - t, cy + half}, color);
        mesh.submit(graphics);
    }

    /**
     * A round knob: a soft shadow, a light ring and the color inside. Drawn at a fractional
     * position, so it glides with the mouse instead of hopping from one GUI pixel to the next,
     * which on a high GUI scale is several screen pixels at a time.
     */
    public static void knob(GuiGraphicsExtractor graphics, float cx, float cy, int diameter, int color) {
        // The circles are the shader's own, which are round at any size; the fraction of a pixel
        // the integer rectangles cannot express goes into the pose instead.
        int x = (int) Math.floor(cx - diameter / 2.0f);
        int y = (int) Math.floor(cy - diameter / 2.0f);
        graphics.pose().pushMatrix();
        graphics.pose().translate(cx - diameter / 2.0f - x, cy - diameter / 2.0f - y);
        int round = (diameter + 3) / 2;
        ModernGuiUtils.drawRoundedRect(graphics, x - 1, y, diameter + 2, diameter + 2, round, 0x50000000);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, diameter, diameter, round, KNOB_RING);
        ModernGuiUtils.drawRoundedRect(graphics, x + 2, y + 2, diameter - 4, diameter - 4, round, color | 0xFF000000);
        graphics.pose().popMatrix();
    }

    private static net.alpaka.addons.features.wheel.WheelMesh scratchMesh;
    private static int scratchMeshScale;

    /**
     * One mesh for the small shapes here, emptied for each: they are drawn one after another on the
     * render thread and submit() copies out what was collected, so a fresh mesh per chevron or
     * reset button was only garbage, several per visible row every frame. Made again when the GUI
     * scale changes, since its edge feather is one screen pixel.
     */
    private static net.alpaka.addons.features.wheel.WheelMesh scratchMesh(int scale) {
        if (scratchMesh == null || scratchMeshScale != scale) {
            scratchMesh = new net.alpaka.addons.features.wheel.WheelMesh(1.0f / scale);
            scratchMeshScale = scale;
        }
        scratchMesh.reset();
        return scratchMesh;
    }

    private static int guiScale() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc == null ? 2 : (int) Math.max(1, mc.getWindow().getGuiScale());
    }

    /** A straight stroke of the given thickness, with square ends half a thickness past each point. */
    private static void stroke(net.alpaka.addons.features.wheel.WheelMesh mesh, float x0, float y0, float x1, float y1,
                               float thickness, int color) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len == 0) return;
        float ux = dx / len * thickness / 2;
        float uy = dy / len * thickness / 2;
        float nx = -uy;
        float ny = ux;
        mesh.quad(x0 - ux + nx, y0 - uy + ny, color, x1 + ux + nx, y1 + uy + ny, color,
                x1 + ux - nx, y1 + uy - ny, color, x0 - ux - nx, y0 - uy - ny, color);
    }

    /** A line with round ends and feathered edges, as wide as a ring of the same thickness. */
    private static void smoothStroke(net.alpaka.addons.features.wheel.WheelMesh mesh, float x0, float y0, float x1, float y1,
                                     float thickness, int color) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len == 0) return;
        // convexQuad puts its feather outside the shape, a ring half of it inside.
        float half = Math.max(0.05f, (thickness - 1.0f / guiScale()) / 2);
        float nx = -dy / len * half;
        float ny = dx / len * half;
        mesh.convexQuad(x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, x0 - nx, y0 - ny, color);
        mesh.disc(x0, y0, thickness / 2, color);
        mesh.disc(x1, y1, thickness / 2, color);
    }

    /**
     * A tooltip by the mouse: the text wrapped to a narrow box, kept on the screen; the config menu
     * shows a setting's description this way after {@link #TOOLTIP_DELAY_MS} of hovering.
     */
    public static void tooltip(GuiGraphicsExtractor graphics, Font font, int screenW, int screenH,
                               int mouseX, int mouseY, String text) {
        tooltip(graphics, font, screenW, screenH, mouseX, mouseY, text, 1.0f);
    }

    /** A tooltip fading in with a gentle upward float and subtle pop (alpha 0..1). */
    public static void tooltip(GuiGraphicsExtractor graphics, Font font, int screenW, int screenH,
                               int mouseX, int mouseY, String text, float alpha) {
        if (text == null || text.isBlank() || alpha < MIN_ALPHA) return;
        float a = MenuAnimations.clamp01(alpha);
        float motion = MenuAnimations.current().motionScale;
        // Over everything drawn so far, its text included.
        graphics.nextStratum();
        int maxW = 170;
        int lineH = 10;
        java.util.List<net.minecraft.network.chat.FormattedText> lines = GuiFont.splitLines(font, text, maxW);
        int w = 0;
        for (net.minecraft.network.chat.FormattedText line : lines) w = Math.max(w, font.width(line));
        int h = lines.size() * lineH + 6;
        w += 10;
        int x = Math.min(mouseX + 10, screenW - w - 4);
        int y = Math.min(mouseY + 10, screenH - h - 4);
        float rise = (1.0f - a) * 7.0f * motion;
        float scale = 1.0f - (1.0f - a) * 0.06f * motion;
        boolean transform = rise > 0.05f || scale < 0.999f;
        if (transform) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(0.0f, rise);
            graphics.pose().scaleAround(scale, scale, x + w * 0.5f, y + h * 0.5f);
        }
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, ROW_RADIUS, fade(TOOLTIP, a));
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, ROW_RADIUS, fade(DIVIDER, a));
        int textColor = fadeText(TEXT_SOFT, a);
        if (textColor != 0) {
            int ly = y + 4;
            for (net.minecraft.network.chat.FormattedText line : lines) {
                graphics.text(font, net.minecraft.locale.Language.getInstance().getVisualOrder(line), x + 5, ly, textColor, false);
                ly += lineH;
            }
        }
        if (transform) graphics.pose().popMatrix();
    }

    /**
     * A color swatch: the color over a checkerboard where it is see-through, in a hairline edge so a
     * dark color still shows its shape on the dark window.
     */
    public static void swatch(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int color) {
        swatch(graphics, x, y, w, h, color, 1.0f);
    }

    public static void swatch(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int color, float alpha) {
        if (alpha < MIN_ALPHA) return;
        int radius = 2;
        if ((color >>> 24) < 0xFF) {
            ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, radius, fade(FIELD, alpha));
            int cell = Math.max(2, h / 3);
            int track = fade(TRACK, alpha);
            for (int cy = 0; cy * cell < h; cy++) {
                for (int cx = 0; cx * cell < w; cx++) {
                    if ((cx + cy) % 2 != 0) continue;
                    int cellX = x + cx * cell;
                    int cellY = y + cy * cell;
                    int cellW = Math.min(cell, w - cx * cell);
                    int cellH = Math.min(cell, h - cy * cell);
                    boolean corner = (cx == 0 || cellX + cellW == x + w) && (cy == 0 || cellY + cellH == y + h);
                    if (corner) {
                        // A square cell would poke out of the swatch's rounded corner, so draw the
                        // whole rounded swatch shape clipped to the cell instead.
                        graphics.enableScissor(cellX, cellY, cellX + cellW, cellY + cellH);
                        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, radius, track);
                        graphics.disableScissor();
                    } else {
                        ModernGuiUtils.drawRect(graphics, cellX, cellY, cellW, cellH, track);
                    }
                }
            }
        }
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, radius, fade(color, alpha));
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, radius, fade(DIVIDER, alpha));
    }

    /** A swatch for a gradient: the start color on the left running into the end color on the right. */
    public static void gradientSwatch(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int from, int to) {
        gradientSwatch(graphics, x, y, w, h, from, to, 1.0f);
    }

    public static void gradientSwatch(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int from, int to, float alpha) {
        if (alpha < MIN_ALPHA) return;
        swatch(graphics, x, y, w, h, from, alpha);
        // Inset by the hairline, so the square quad stays inside the swatch's rounded corners.
        int c0 = fade(from | 0xFF000000, alpha);
        int c1 = fade(to | 0xFF000000, alpha);
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(guiScale());
        mesh.quad(x + 1, y + 1, c0, x + 1, y + h - 1, c0, x + w - 1, y + h - 1, c1, x + w - 1, y + 1, c1);
        mesh.submit(graphics);
    }

    /**
     * Soft edges for a scrolling area: the window's color fading out over a few pixels at the top
     * and the bottom of the clip, so a row cut by the edge reads as scrolled away, not broken off.
     * Drawn only on the side where something is hidden.
     */
    public static void scrollFades(GuiGraphicsExtractor graphics, int x, int y, int w, int h,
                                   boolean above, boolean below) {
        scrollFades(graphics, x, y, w, h, above ? 1.0f : 0.0f, below ? 1.0f : 0.0f, PANEL);
    }

    /** The scroll fades over a part of a window that has a background of its own, like the sidebar. */
    public static void scrollFades(GuiGraphicsExtractor graphics, int x, int y, int w, int h,
                                   boolean above, boolean below, int background) {
        scrollFades(graphics, x, y, w, h, above ? 1.0f : 0.0f, below ? 1.0f : 0.0f, background);
    }

    /** Scroll fades whose top and bottom strengths ease in and out (0..1). */
    public static void scrollFades(GuiGraphicsExtractor graphics, int x, int y, int w, int h,
                                   float aboveAlpha, float belowAlpha, int background) {
        int fadePx = 6;
        int clear = background & 0x00FFFFFF;
        if (aboveAlpha > 0.01f) {
            graphics.fillGradient(x, y, x + w, y + fadePx, fade(background, aboveAlpha), clear);
        }
        if (belowAlpha > 0.01f) {
            graphics.fillGradient(x, y + h - fadePx, x + w, y + h, clear, fade(background, belowAlpha));
        }
    }

    /** The text cut to fit the width, with an ellipsis where it was cut. */
    public static String ellipsize(Font font, String text, int maxW) {
        if (text == null || maxW <= 0) return "";
        Fit key = new Fit(text, maxW, false);
        String cached = cachedFit(font, key);
        if (cached != null) return cached;
        if (GuiFont.width(font, text) <= maxW) return rememberFit(key, text);
        String dots = "…";
        int end = text.length();
        while (end > 0 && GuiFont.width(font, text.substring(0, end) + dots) > maxW) end--;
        return rememberFit(key, text.substring(0, end).trim() + dots);
    }

    /** The end of a text that fits the width - the part being typed stays in view. */
    private static String clipLeft(Font font, String text, int maxW) {
        Fit key = new Fit(text, maxW, true);
        String cached = cachedFit(font, key);
        if (cached != null) return cached;
        if (GuiFont.width(font, text) <= maxW) return rememberFit(key, text);
        int start = 0;
        while (start < text.length() && GuiFont.width(font, text.substring(start)) > maxW) start++;
        return rememberFit(key, text.substring(start));
    }

    /** A cut text: the text, the width and which end was kept. */
    private record Fit(String text, int maxW, boolean keepEnd) {}

    /**
     * Cut texts, by text and width. Cutting one measures it once per character removed, and the
     * same labels are cut to the same widths every frame (market rows, chest value lines, inventory
     * buttons, text fields). Texts that fit as they are land here too, so a label that fits is not
     * measured again every frame either. A width depends on the font, the menu
     * font setting and the loaded glyphs, so the map is dropped when the font or {@link
     * GuiFont#style()} differs and after every resource reload or font option change. Render thread only.
     */
    private static final Map<Fit, String> FITS = new HashMap<>();
    private static Font fitsFont;
    private static net.minecraft.network.chat.Style fitsStyle;

    private static String cachedFit(Font font, Fit key) {
        net.minecraft.network.chat.Style style = GuiFont.style();
        if (font != fitsFont || style != fitsStyle) {
            FITS.clear();
            fitsFont = font;
            fitsStyle = style;
        }
        return FITS.get(key);
    }

    private static String rememberFit(Fit key, String result) {
        // A text field being typed into adds one entry per value.
        if (FITS.size() >= 4096) FITS.clear();
        FITS.put(key, result);
        return result;
    }

    /**
     * Clears the cut texts once the glyphs may have changed: called from the client's reload
     * listener and when the font options (Force Unicode Font, glyph variants) change.
     */
    public static void onResourcesReloaded() {
        FITS.clear();
        fontGeneration++;
    }

    /**
     * Counts glyph changes (resource reloads, after the fonts, and font option changes): a width
     * measured and kept elsewhere is only good for the generation it was measured in.
     */
    public static int fontGeneration = 0;

    /** The config's slider track: a hairline, the accent up to the knob, and a round knob. */
    public static void sliderTrack(GuiGraphicsExtractor graphics, int x, int y, int w, double norm, boolean hover, boolean dragging) {
        sliderTrack(graphics, x, y, w, norm, hover || dragging ? 1.0f : 0.0f, dragging, 1.0f);
    }

    /** Slider track with smooth sub-pixel knob positioning, continuous hover sizing and transition alpha. */
    public static void sliderTrack(GuiGraphicsExtractor graphics, int x, int y, int w, double norm,
                                   float hoverProgress, boolean dragging, float alpha) {
        if (alpha < MIN_ALPHA) return;
        float hp = MenuAnimations.clamp01(dragging ? 1.0f : hoverProgress);
        double clamped = Math.max(0.0, Math.min(1.0, norm));
        int accent = ModernGuiUtils.getAccentColor();
        float exactX = x + (float) (clamped * w);
        int fillW = Math.max(0, Math.round(exactX - x));
        ModernGuiUtils.drawRect(graphics, x, y, w, 1, fade(TRACK, alpha));
        if (fillW > 0) ModernGuiUtils.drawRect(graphics, x, y, fillW, 1, fade(accent, alpha));

        int baseKnob = 6;
        float knobScale = 1.0f + hp * 0.22f;
        float topLeftX = exactX - baseKnob / 2.0f;
        int ix = (int) Math.floor(topLeftX);
        float fracX = topLeftX - ix;
        boolean transform = fracX > 0.001f || knobScale > 1.001f;
        if (transform) {
            graphics.pose().pushMatrix();
            if (knobScale > 1.001f) graphics.pose().scaleAround(knobScale, knobScale, exactX, y);
            if (fracX > 0.001f) graphics.pose().translate(fracX, 0.0f);
        }
        ModernGuiUtils.drawRoundedRect(graphics, ix, y - baseKnob / 2, baseKnob, baseKnob, baseKnob / 2, fade(accent, alpha));
        if (transform) graphics.pose().popMatrix();
    }

    /**
     * A color slider: the track shows the color from the slider's 0 to its end, and the knob is
     * filled with the color as it is now. The track is a pill whose round ends reach half its height
     * past {@code x} and {@code x + w}, so the knob at either end still sits inside it.
     */
    public static void gradientTrack(GuiGraphicsExtractor graphics, int x, int y, int w, int from, int to,
                                     double norm, int knobColor, boolean hover, boolean dragging) {
        int h = 6;
        int r = h / 2;
        int top = y - r;
        // The round ends are caps in the end colors, which is what the gradient starts and stops at.
        // Between them one quad whose left corners carry the start color and right corners the end
        // color, so the GPU blends it smoothly however wide the slider is drawn.
        int c0 = from | 0xFF000000;
        int c1 = to | 0xFF000000;
        ModernGuiUtils.drawRoundedRect(graphics, x - r, top, h, h, r, c0);
        ModernGuiUtils.drawRoundedRect(graphics, x + w - r, top, h, h, r, c1);
        net.alpaka.addons.features.wheel.WheelMesh mesh = scratchMesh(guiScale());
        mesh.quad(x, top, c0, x, top + h, c0, x + w, top + h, c1, x + w, top, c1);
        mesh.submit(graphics);
        ModernGuiUtils.drawRoundedOutline(graphics, x - r - 1, top - 1, w + h + 2, h + 2, r + 1, LINE);
        float knobX = x + (float) (Math.max(0.0, Math.min(1.0, norm)) * w);
        knob(graphics, knobX, y, hover || dragging ? 10 : 9, knobColor);
    }

    public static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
