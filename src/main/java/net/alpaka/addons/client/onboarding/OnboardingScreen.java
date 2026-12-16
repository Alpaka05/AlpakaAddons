package net.alpaka.addons.client.onboarding;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaConfigScreen;
import net.alpaka.addons.client.DevScreenshotTour;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.MenuAnimations;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The welcome shown the first time the config menu opens, after a fresh install or an update that
 * brings a newer onboarding ({@link #VERSION}). It sits in the config window's own place and size,
 * on a dark sky whose stars give way round the mouse as if a black hole sat there
 * ({@link BlackHoleStarfield}), and takes three short steps: a welcome, the menu's look (theme and
 * animations, applied at once) and which features to start with.
 *
 * The config screen hands over to it on its first frame and gets it back at the end, so every way
 * into the menu (command, pause menu, OneConfig) passes through it once. Finishing and Escape both
 * count as seen; only Finish applies the feature choice. Closing the game halfway counts as nothing.
 */
public final class OnboardingScreen extends Screen {

    /** Raised when the onboarding gets something new that existing players should see too. */
    public static final int VERSION = 1;

    private static final int WELCOME = 0, LOOK = 1, FEATURES = 2, PAGES = 3;

    /** Which features to start with. */
    private enum Start {
        RECOMMENDED("Recommended", "A good start"),
        KEEP("Keep Current", "Change nothing"),
        FRESH("Fresh Start", "All off");

        final String title;
        final String hint;

        Start(String title, String hint) {
            this.title = title;
            this.hint = hint;
        }
    }

    private static final long OPEN_MS = 450L;
    private static final long LEAVE_MS = 420L;
    private static final long PAGE_OUT_MS = 200L;
    private static final long PAGE_IN_MS = 520L;
    private static final int BUTTON_H = 16;
    private static final int WHITE = 0xFFF4F4F5;
    private static final int INK = 0xFF0B0B0D;
    private static final int SOFT = 0xFFA3A6AE;
    private static final int MUTED = 0xFF6C6F78;

    /** Whether the next config menu to open should show the onboarding first. */
    public static boolean pending() {
        AlpakaConfig config = AlpakaConfig.instance;
        return config != null && config.onboardingVersion < VERSION && !DevScreenshotTour.holdsOnboardingBack();
    }

    /**
     * A control's hover and press: it grows a little under the mouse, and a click dips it and lets
     * it spring back past its size and settle, so every press is felt.
     */
    private static final class Press {
        float hover;
        long pressedMs;

        void hover(boolean over, float dt) {
            hover = approach(hover, over ? 1.0f : 0.0f, dt, 18.0f);
        }

        void press() {
            pressedMs = System.currentTimeMillis();
        }

        /** The scale of a control {@code size} GUI units wide: it grows and dips by a few pixels, whatever its size. */
        float scale(long now, float size) {
            float grow = Math.min(0.03f, 3.0f / Math.max(1.0f, size));
            float depth = Math.min(0.08f, 7.0f / Math.max(1.0f, size));
            float s = 1.0f + grow * hover;
            if (pressedMs != 0L) {
                float t = (now - pressedMs) / 1000.0f;
                float dip;
                if (t < 0.07f) {
                    dip = t / 0.07f;
                } else {
                    float u = t - 0.07f;
                    dip = (float) (Math.exp(-u * 10.0) * Math.cos(u * 21.0));
                }
                if (t > 0.7f) {
                    pressedMs = 0L;
                    dip = 0.0f;
                }
                s -= depth * dip;
            }
            return s;
        }
    }

    private record Rect(int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final AlpakaConfigScreen config;
    private final BlackHoleStarfield field = new BlackHoleStarfield(0xA19A_CA5EL);

    private long openMs;
    private long lastFrameMs;
    private long leaveMs;
    private boolean handedBack;

    private int page = WELCOME;
    private int previousPage = -1;
    private long pageSwitchMs;
    private int direction = 1;

    private Start start;

    private final Press primary = new Press();
    private final Press back = new Press();
    private final Press[] themeCards = {new Press(), new Press(), new Press(), new Press()};
    private final Press[] animCells = {new Press(), new Press(), new Press()};
    private final Press[] startRows = {new Press(), new Press(), new Press()};
    private final float[] themeSelected = new float[4];
    private final float[] startSelected = new float[3];
    private final float[] dots = new float[PAGES];
    private float knob = Float.NaN, knobVelocity;
    private float primaryX = Float.NaN, primaryY, primaryW;
    private float backShown;
    private String primaryLabel = "", previousPrimaryLabel = "";
    private long primaryLabelMs;

    // Where the controls were drawn this frame, for the mouse.
    private Rect primaryRect, backRect;
    private final Rect[] themeRects = new Rect[4];
    private final Rect[] animRects = new Rect[3];
    private final Rect[] startRects = new Rect[3];

    public OnboardingScreen(AlpakaConfigScreen config) {
        super(GuiFont.text("Welcome to Alpaka Addons"));
        this.config = config;
        // A new player gets the recommended set; someone updating keeps what they have.
        this.start = AlpakaConfig.existedAtStart() ? Start.KEEP : Start.RECOMMENDED;
    }

    @Override
    protected void init() {
        if (openMs == 0L) {
            openMs = System.currentTimeMillis();
            pageSwitchMs = openMs + 250L;
        }
        lastFrameMs = System.currentTimeMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    // ---- The window -----------------------------------------------------------------------------

    /** The config window's own size and place, so the onboarding is exactly where the menu will be. */
    private int panelW() {
        return Math.max(240, Math.min(Math.min(640, this.width - 16), this.width - 8));
    }

    private int panelH() {
        return Math.max(160, Math.min(Math.min(380, this.height - 16), this.height - 8));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastFrameMs) / 1000.0f);
        lastFrameMs = now;

        float leave = leaveMs == 0L ? 0.0f : clamp01((now - leaveMs) / (float) LEAVE_MS);
        if (leave >= 1.0f) {
            handBack();
            return;
        }

        int pw = panelW(), ph = panelH();
        int px = (this.width - pw) / 2, py = (this.height - ph) / 2;

        if (this.minecraft != null && this.minecraft.level == null) this.extractPanorama(graphics, partialTick);
        float open = clamp01((now - openMs) / (float) OPEN_MS);
        AlpakaStyle.backdrop(graphics, this.width, this.height, easeOut(open));

        // The window opens with a small pop. On leaving it stays: only what is in it fades, and the
        // config menu takes the empty black window over in the same place (takeOverFromOnboarding).
        float windowAlpha = easeOut(clamp01(open * 1.4f));
        float scale = 0.94f + 0.06f * MenuAnimations.easeOutBack(open, 1.1f);
        graphics.pose().pushMatrix();
        graphics.pose().scaleAround(scale, scale, this.width / 2.0f, this.height / 2.0f);

        ModernGuiUtils.drawPanelShadow(graphics, px, py, pw, ph, AlpakaStyle.PANEL_RADIUS, windowAlpha);
        ModernGuiUtils.drawRoundedRect(graphics, px, py, pw, ph, AlpakaStyle.PANEL_RADIUS, AlpakaStyle.fade(0xFF000000, windowAlpha));
        ModernGuiUtils.drawRoundedOutline(graphics, px, py, pw, ph, AlpakaStyle.PANEL_RADIUS, AlpakaStyle.fade(0x1CFFFFFF, windowAlpha));

        boolean inside = mouseX >= px && mouseX < px + pw && mouseY >= py && mouseY < py + ph;
        field.setStrength(inside && now - openMs > 300L ? 1.0f : 0.0f);
        double guiScale = this.minecraft != null ? this.minecraft.getWindow().getGuiScale() : 2.0;
        field.update(dt, pw, ph, guiScale, mouseX - px, mouseY - py);
        float stars = easeOut(clamp01((now - openMs - 100L) / 1200.0f)) * windowAlpha * (1.0f - easeOut(clamp01(leave / 0.9f)));
        field.draw(graphics, px, py, pw, ph, guiScale, stars);

        float content = windowAlpha * (1.0f - easeOut(clamp01(leave / 0.6f)));
        boolean live = leaveMs == 0L;
        clearRects();
        drawPages(graphics, px, py, pw, ph, mouseX, mouseY, now, dt, content, live);
        drawControls(graphics, px, py, pw, ph, mouseX, mouseY, now, dt, content, live);

        graphics.pose().popMatrix();
    }

    private void clearRects() {
        primaryRect = null;
        backRect = null;
        java.util.Arrays.fill(themeRects, null);
        java.util.Arrays.fill(animRects, null);
        java.util.Arrays.fill(startRects, null);
    }

    // ---- Pages ----------------------------------------------------------------------------------

    private void drawPages(GuiGraphicsExtractor graphics, int px, int py, int pw, int ph,
                           int mouseX, int mouseY, long now, float dt, float alpha, boolean live) {
        long since = now - pageSwitchMs;
        if (previousPage >= 0 && since < PAGE_OUT_MS) {
            float t = clamp01(since / (float) PAGE_OUT_MS);
            drawPage(graphics, previousPage, px, py, pw, ph, mouseX, mouseY, now, dt,
                    alpha * (1.0f - t), -direction * 22.0f * easeIn(t), -1.0f, false);
        }
        long inStart = previousPage >= 0 ? PAGE_OUT_MS - 50L : 0L;
        float progress = since < inStart ? -1.0f : (since - inStart) / (float) PAGE_IN_MS;
        if (progress >= 0.0f) {
            drawPage(graphics, page, px, py, pw, ph, mouseX, mouseY, now, dt, alpha, direction * 26.0f, progress,
                    live && progress > 0.25f);
        }
    }

    /**
     * One page. Coming in ({@code progress} 0 to 1 and beyond) its parts arrive one after another
     * from {@code shift} away; going out ({@code progress} -1) it is drawn whole, shifted.
     */
    private void drawPage(GuiGraphicsExtractor graphics, int index, int px, int py, int pw, int ph,
                          int mouseX, int mouseY, long now, float dt, float alpha, float shift, float progress,
                          boolean interactive) {
        if (alpha < AlpakaStyle.MIN_ALPHA) return;
        int cx = px + pw / 2;
        int contentTop = py + 12;
        int contentBottom = py + ph - BUTTON_H - 22;
        switch (index) {
            case WELCOME -> {
                int top = py + ph / 2 - 30;
                title(graphics, "Welcome to Alpaka Addons", cx, top, alpha, shift, progress, 0);
                text(graphics, "Let's set things up.", cx, top + 22, SOFT, alpha, shift, progress, 1);
            }
            case LOOK -> {
                int rowW = Math.min(280, pw - 40);
                int cardGap = 8;
                int cardW = (rowW - cardGap * 3) / 4;
                int cardH = Math.min(34, Math.max(24, (int) (cardW * 0.62f)));
                int blockH = 14 + 14 + 9 + 5 + cardH + 4 + 9 + 12 + 9 + 5 + BUTTON_H;
                int top = contentTop + Math.max(0, (contentBottom - contentTop - blockH) / 2);
                title(graphics, "Your Look", cx, top, alpha, shift, progress, 0);

                int y = top + 28;
                int left = cx - rowW / 2;
                label(graphics, "Theme", left, y, alpha, shift, progress, 1);
                y += 14;
                int selectedTheme = java.util.Arrays.asList(AlpakaStyle.Theme.MENU_ORDER)
                        .indexOf(AlpakaStyle.Theme.of(AlpakaConfig.instance.menuTheme));
                for (int i = 0; i < 4; i++) {
                    int x = left + i * (cardW + cardGap);
                    Rect rect = new Rect(x, y, cardW, cardH);
                    boolean over = interactive && rect.contains(mouseX, mouseY);
                    themeCards[i].hover(over, dt);
                    themeSelected[i] = approach(themeSelected[i], i == selectedTheme ? 1.0f : 0.0f, dt, 14.0f);
                    if (interactive) themeRects[i] = rect;
                    float k = stage(progress, 2 + i * 0.5f);
                    themeCard(graphics, AlpakaStyle.Theme.MENU_ORDER[i], AlpakaStyle.THEME_NAMES[i], rect,
                            themeSelected[i], themeCards[i], now, alpha * k, shift * (1.0f - k));
                }
                y += cardH + 4 + 9 + 12;
                label(graphics, "Animations", left, y, alpha, shift, progress, 4);
                y += 14;
                segmented(graphics, new Rect(left, y, rowW, BUTTON_H), mouseX, mouseY, now, dt,
                        alpha, shift, progress, interactive);
            }
            case FEATURES -> {
                int rowW = Math.min(260, pw - 40);
                int rowH = 22, gap = 6;
                int blockH = 14 + 16 + 3 * rowH + 2 * gap;
                int top = contentTop + Math.max(0, (contentBottom - contentTop - blockH) / 2);
                title(graphics, "Your Features", cx, top, alpha, shift, progress, 0);
                int y = top + 30;
                Start[] starts = Start.values();
                for (int i = 0; i < starts.length; i++) {
                    Rect rect = new Rect(cx - rowW / 2, y + i * (rowH + gap), rowW, rowH);
                    boolean over = interactive && rect.contains(mouseX, mouseY);
                    startRows[i].hover(over, dt);
                    startSelected[i] = approach(startSelected[i], starts[i] == start ? 1.0f : 0.0f, dt, 14.0f);
                    if (interactive) startRects[i] = rect;
                    float k = stage(progress, 1 + i);
                    startRow(graphics, starts[i], rect, startSelected[i], startRows[i], now,
                            alpha * k, shift * (1.0f - k));
                }
            }
            default -> {
            }
        }
    }

    /** How far part {@code step} of a page coming in has arrived: each a little after the last. */
    private static float stage(float progress, float step) {
        if (progress < 0.0f) return 1.0f;
        return easeOut(clamp01((progress - step * 0.07f) / 0.75f));
    }

    private void title(GuiGraphicsExtractor graphics, String text, int cx, int y, float alpha, float shift, float progress, int step) {
        Component title = GuiFont.title(text);
        if (title == null) title = GuiFont.text(text);
        float k = stage(progress, step);
        int color = AlpakaStyle.fadeText(0xFFFFFFFF, alpha * k);
        if (color == 0) return;
        graphics.pose().pushMatrix();
        graphics.pose().translate(shift * (1.0f - k), 4.0f * (1.0f - k));
        ModernGuiUtils.centeredText(graphics, this.font, title, cx, y, color);
        graphics.pose().popMatrix();
    }

    private void text(GuiGraphicsExtractor graphics, String text, int cx, int y, int rgb, float alpha, float shift, float progress, int step) {
        float k = stage(progress, step);
        int color = AlpakaStyle.fadeText(rgb, alpha * k);
        if (color == 0) return;
        graphics.pose().pushMatrix();
        graphics.pose().translate(shift * (1.0f - k), 4.0f * (1.0f - k));
        ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(text), cx, y, color);
        graphics.pose().popMatrix();
    }

    private void label(GuiGraphicsExtractor graphics, String text, int x, int y, float alpha, float shift, float progress, int step) {
        float k = stage(progress, step);
        int color = AlpakaStyle.fadeText(MUTED, alpha * k);
        if (color == 0) return;
        graphics.pose().pushMatrix();
        graphics.pose().translate(shift * (1.0f - k), 0.0f);
        graphics.text(this.font, GuiFont.text(text), x, y, color, false);
        graphics.pose().popMatrix();
    }

    /** A small picture of a theme: a window with a title line, two rows and a switch in the accent. */
    private void themeCard(GuiGraphicsExtractor graphics, AlpakaStyle.Theme theme, String name, Rect r,
                           float selected, Press press, long now, float alpha, float shift) {
        if (alpha < AlpakaStyle.MIN_ALPHA) return;
        graphics.pose().pushMatrix();
        graphics.pose().translate(shift, -1.5f * press.hover);
        float s = press.scale(now, r.w);
        graphics.pose().scaleAround(s, s, r.x + r.w / 2.0f, r.y + r.h / 2.0f);
        int accent = AlpakaStyle.accent() & 0xFFFFFF;
        if (selected > 0.01f) {
            ModernGuiUtils.drawRoundedRect(graphics, r.x - 2, r.y - 2, r.w + 4, r.h + 4, 7,
                    AlpakaStyle.fade(accent | 0xFF000000, alpha * selected));
            ModernGuiUtils.drawRoundedRect(graphics, r.x - 1, r.y - 1, r.w + 2, r.h + 2, 6, AlpakaStyle.fade(0xFF000000, alpha * selected));
        }
        ModernGuiUtils.drawRoundedRect(graphics, r.x, r.y, r.w, r.h, 5, AlpakaStyle.fade(theme.panel(), alpha));
        int sideW = Math.max(6, r.w / 4);
        ModernGuiUtils.drawRoundedRect(graphics, r.x, r.y, sideW, r.h, 5, AlpakaStyle.fade(theme.sidebar(), alpha));
        int inner = r.x + sideW + 4;
        int innerW = r.x + r.w - 4 - inner;
        ModernGuiUtils.drawRoundedRect(graphics, inner, r.y + 5, Math.max(4, innerW / 2), 2, 1, AlpakaStyle.fade(theme.text(), alpha));
        int rowH = Math.max(4, (r.h - 14) / 2 - 1);
        ModernGuiUtils.drawRoundedRect(graphics, inner, r.y + 10, innerW, rowH, 2, AlpakaStyle.fade(theme.row(), alpha));
        ModernGuiUtils.drawRoundedRect(graphics, inner, r.y + 12 + rowH, innerW, rowH, 2, AlpakaStyle.fade(theme.row(), alpha));
        ModernGuiUtils.drawRoundedRect(graphics, inner + innerW - 8, r.y + 10 + (rowH - 3) / 2, 6, 3, 1, AlpakaStyle.fade(accent | 0xFF000000, alpha));
        ModernGuiUtils.drawRoundedOutline(graphics, r.x, r.y, r.w, r.h, 5,
                AlpakaStyle.fade(ModernGuiUtils.lerpColor(0x26FFFFFF, 0x4DFFFFFF, press.hover), alpha));
        graphics.pose().popMatrix();

        int color = AlpakaStyle.fadeText(ModernGuiUtils.lerpColor(SOFT, 0xFFFFFFFF, Math.max(selected, press.hover)), alpha);
        if (color != 0) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(shift, 0.0f);
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(name), r.x + r.w / 2, r.y + r.h + 5, color);
            graphics.pose().popMatrix();
        }
    }

    /** Off, Fast, Smooth: a track with a white knob that springs to the chosen one. */
    private void segmented(GuiGraphicsExtractor graphics, Rect r, int mouseX, int mouseY, long now, float dt,
                           float alpha, float shift, float progress, boolean interactive) {
        float k = stage(progress, 5);
        float a = alpha * k;
        int target = MenuAnimations.current().menuIndex();
        if (Float.isNaN(knob)) knob = target;
        // A spring with a little overshoot; small steps keep it steady at a low frame rate.
        int steps = Math.max(1, (int) Math.ceil(dt / (1.0f / 240.0f)));
        float h = dt / steps;
        for (int i = 0; i < steps; i++) {
            knobVelocity += ((target - knob) * 260.0f - knobVelocity * 2.0f * 0.72f * (float) Math.sqrt(260.0f)) * h;
            knob += knobVelocity * h;
        }
        if (a < AlpakaStyle.MIN_ALPHA) return;

        graphics.pose().pushMatrix();
        graphics.pose().translate(shift * (1.0f - k), 0.0f);
        ModernGuiUtils.drawRoundedRect(graphics, r.x, r.y, r.w, r.h, r.h / 2, AlpakaStyle.fade(0x1FFFFFFF, a));
        float cellW = r.w / 3.0f;
        for (int i = 0; i < 3; i++) {
            Rect cell = new Rect(Math.round(r.x + i * cellW), r.y, Math.round(cellW), r.h);
            boolean over = interactive && cell.contains(mouseX, mouseY);
            animCells[i].hover(over, dt);
            if (interactive) animRects[i] = cell;
            if (animCells[i].hover > 0.01f && i != target) {
                ModernGuiUtils.drawRoundedRect(graphics, cell.x + 2, cell.y + 2, cell.w - 4, cell.h - 4, (cell.h - 4) / 2,
                        AlpakaStyle.fade(0x14FFFFFF, a * animCells[i].hover));
            }
        }
        // The knob: drawn at a fraction of a cell, so it glides, squeezed a little while it moves.
        float stretch = Math.min(0.25f, Math.abs(knobVelocity) * 0.012f);
        float knobW = (cellW - 4) * (1.0f + stretch);
        float knobX = r.x + knob * cellW + 2 - (knobW - (cellW - 4)) / 2;
        graphics.pose().pushMatrix();
        graphics.pose().translate(knobX - (float) Math.floor(knobX), 0.0f);
        float press = animCells[Math.max(0, Math.min(2, target))].scale(now, knobW);
        graphics.pose().scaleAround(press, press, knobX + knobW / 2, r.y + r.h / 2.0f);
        ModernGuiUtils.drawRoundedRect(graphics, (int) Math.floor(knobX), r.y + 2, Math.round(knobW), r.h - 4, (r.h - 4) / 2,
                AlpakaStyle.fade(WHITE, a));
        graphics.pose().popMatrix();
        for (int i = 0; i < 3; i++) {
            float on = clamp01(1.0f - Math.abs(i - knob));
            int color = AlpakaStyle.fadeText(ModernGuiUtils.lerpColor(
                    ModernGuiUtils.lerpColor(SOFT, 0xFFFFFFFF, animCells[i].hover), INK, on), a);
            if (color != 0) {
                ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(MenuAnimations.NAMES[i]),
                        Math.round(r.x + (i + 0.5f) * cellW), r.y + (r.h - 8) / 2, color);
            }
        }
        graphics.pose().popMatrix();
    }

    /** One way to start: a round mark that fills in, the name, and a word on the right. */
    private void startRow(GuiGraphicsExtractor graphics, Start option, Rect r, float selected, Press press,
                          long now, float alpha, float shift) {
        if (alpha < AlpakaStyle.MIN_ALPHA) return;
        int accent = AlpakaStyle.accent() & 0xFFFFFF;
        graphics.pose().pushMatrix();
        graphics.pose().translate(shift, 0.0f);
        float s = press.scale(now, r.w);
        graphics.pose().scaleAround(s, s, r.x + r.w / 2.0f, r.y + r.h / 2.0f);
        int fill = ModernGuiUtils.lerpColor(ModernGuiUtils.lerpColor(0x0FFFFFFF, 0x1CFFFFFF, press.hover),
                accent | 0x2E000000, selected);
        ModernGuiUtils.drawRoundedRect(graphics, r.x, r.y, r.w, r.h, 7, AlpakaStyle.fade(fill, alpha));
        ModernGuiUtils.drawRoundedOutline(graphics, r.x, r.y, r.w, r.h, 7,
                AlpakaStyle.fade(ModernGuiUtils.lerpColor(0x1FFFFFFF, accent | 0xB0000000, selected), alpha));

        int ringX = r.x + 8, ringY = r.y + (r.h - 10) / 2;
        ModernGuiUtils.drawRoundedOutline(graphics, ringX, ringY, 10, 10, 5,
                AlpakaStyle.fade(ModernGuiUtils.lerpColor(0x66FFFFFF, accent | 0xFF000000, selected), alpha));
        float dot = MenuAnimations.easeOutBack(selected, 2.2f);
        if (dot > 0.02f) {
            graphics.pose().pushMatrix();
            graphics.pose().scaleAround(dot, dot, ringX + 5.0f, ringY + 5.0f);
            ModernGuiUtils.drawRoundedRect(graphics, ringX + 2, ringY + 2, 6, 6, 3, AlpakaStyle.fade(accent | 0xFF000000, alpha));
            graphics.pose().popMatrix();
        }

        int title = AlpakaStyle.fadeText(ModernGuiUtils.lerpColor(0xFFD8DAE0, 0xFFFFFFFF, Math.max(selected, press.hover)), alpha);
        if (title != 0) graphics.text(this.font, GuiFont.text(option.title), ringX + 16, r.y + (r.h - 8) / 2, title, false);
        int hint = AlpakaStyle.fadeText(MUTED, alpha);
        if (hint != 0) {
            Component text = GuiFont.text(option.hint);
            graphics.text(this.font, text, r.x + r.w - 10 - this.font.width(text), r.y + (r.h - 8) / 2, hint, false);
        }
        graphics.pose().popMatrix();
    }

    // ---- Bottom row -----------------------------------------------------------------------------

    private String primaryText() {
        return switch (page) {
            case WELCOME -> "Get Started";
            case FEATURES -> "Finish";
            default -> "Next";
        };
    }

    private void drawControls(GuiGraphicsExtractor graphics, int px, int py, int pw, int ph,
                              int mouseX, int mouseY, long now, float dt, float alpha, boolean live) {
        float k = easeOut(clamp01((now - openMs - 450L) / 600.0f));
        float a = alpha * k;
        int bottomY = py + ph - BUTTON_H - 12;

        // The main button: under the welcome in the middle, then bottom right; it glides between.
        String label = primaryText();
        if (!label.equals(primaryLabel)) {
            previousPrimaryLabel = primaryLabel;
            primaryLabel = label;
            primaryLabelMs = now;
        }
        float wantW = this.font.width(GuiFont.text(label)) + 22;
        float wantX = page == WELCOME ? px + pw / 2.0f - wantW / 2.0f : px + pw - 14 - wantW;
        float wantY = page == WELCOME ? py + ph / 2.0f + 10 : bottomY;
        if (Float.isNaN(primaryX)) {
            primaryX = wantX;
            primaryY = wantY;
            primaryW = wantW;
        }
        primaryX = approach(primaryX, wantX, dt, 10.0f);
        primaryY = approach(primaryY, wantY, dt, 10.0f);
        primaryW = approach(primaryW, wantW, dt, 12.0f);
        Rect primaryHit = new Rect(Math.round(primaryX), Math.round(primaryY), Math.round(primaryW), BUTTON_H);
        boolean overPrimary = live && k > 0.5f && primaryHit.contains(mouseX, mouseY);
        primary.hover(overPrimary, dt);
        if (live && k > 0.5f) primaryRect = primaryHit;
        if (a > AlpakaStyle.MIN_ALPHA) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(primaryX - (float) Math.floor(primaryX), primaryY - (float) Math.floor(primaryY));
            float s = primary.scale(now, primaryW);
            int bx = (int) Math.floor(primaryX), by = (int) Math.floor(primaryY), bw = Math.round(primaryW);
            graphics.pose().scaleAround(s, s, bx + bw / 2.0f, by + BUTTON_H / 2.0f);
            int fill = ModernGuiUtils.lerpColor(WHITE, 0xFFFFFFFF, primary.hover);
            if (primary.hover > 0.01f) {
                ModernGuiUtils.drawRoundedRect(graphics, bx - 2, by - 2, bw + 4, BUTTON_H + 4, BUTTON_H / 2 + 2,
                        AlpakaStyle.fade(0x2EFFFFFF, a * primary.hover));
            }
            ModernGuiUtils.drawRoundedRect(graphics, bx, by, bw, BUTTON_H, BUTTON_H / 2, AlpakaStyle.fade(fill, a));
            // The label crossfades when it changes, as the button glides.
            float swap = clamp01((now - primaryLabelMs) / 260.0f);
            int cx = bx + bw / 2, ty = by + (BUTTON_H - 8) / 2;
            if (swap < 1.0f && !previousPrimaryLabel.isEmpty()) {
                int old = AlpakaStyle.fadeText(INK, a * (1.0f - swap));
                if (old != 0) ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(previousPrimaryLabel), cx, ty, old);
            }
            int ink = AlpakaStyle.fadeText(INK, a * (previousPrimaryLabel.isEmpty() ? 1.0f : easeOut(swap)));
            if (ink != 0) ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(label), cx, ty, ink);
            graphics.pose().popMatrix();
        }

        // Back: plain text, there from the second step on.
        backShown = approach(backShown, page > WELCOME ? 1.0f : 0.0f, dt, 10.0f);
        Component backText = GuiFont.text("Back");
        int backW = this.font.width(backText) + 16;
        Rect backHit = new Rect(px + 10, bottomY, backW, BUTTON_H);
        boolean overBack = live && backShown > 0.6f && backHit.contains(mouseX, mouseY);
        back.hover(overBack, dt);
        if (live && backShown > 0.6f) backRect = backHit;
        float ba = a * backShown;
        if (ba > AlpakaStyle.MIN_ALPHA) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(-6.0f * (1.0f - backShown), 0.0f);
            float s = back.scale(now, backW);
            graphics.pose().scaleAround(s, s, backHit.x + backW / 2.0f, bottomY + BUTTON_H / 2.0f);
            if (back.hover > 0.01f) {
                ModernGuiUtils.drawRoundedRect(graphics, backHit.x, bottomY, backW, BUTTON_H, BUTTON_H / 2,
                        AlpakaStyle.fade(0x1AFFFFFF, ba * back.hover));
            }
            int color = AlpakaStyle.fadeText(ModernGuiUtils.lerpColor(SOFT, 0xFFFFFFFF, back.hover), ba);
            if (color != 0) ModernGuiUtils.centeredText(graphics, this.font, backText, backHit.x + backW / 2, bottomY + (BUTTON_H - 8) / 2, color);
            graphics.pose().popMatrix();
        }

        // Where you are: three small dots, the current one longer.
        int dotsY = bottomY + BUTTON_H / 2 - 2;
        int cx = px + pw / 2;
        float total = 0;
        for (int i = 0; i < PAGES; i++) {
            dots[i] = approach(dots[i], i == page ? 1.0f : 0.0f, dt, 12.0f);
            total += 4 + 8 * dots[i] + (i < PAGES - 1 ? 5 : 0);
        }
        float x = cx - total / 2.0f;
        for (int i = 0; i < PAGES; i++) {
            float w = 4 + 8 * dots[i];
            int color = ModernGuiUtils.lerpColor(0x40FFFFFF, 0xE6FFFFFF, dots[i]);
            graphics.pose().pushMatrix();
            graphics.pose().translate(x - (float) Math.floor(x), 0.0f);
            ModernGuiUtils.drawRoundedRect(graphics, (int) Math.floor(x), dotsY, Math.round(w), 4, 2, AlpakaStyle.fade(color, a));
            graphics.pose().popMatrix();
            x += w + 5;
        }
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (leaveMs != 0L) return true;
        double mx = event.x(), my = event.y();
        if (primaryRect != null && primaryRect.contains(mx, my)) {
            primary.press();
            AlpakaStyle.click();
            next();
            return true;
        }
        if (backRect != null && backRect.contains(mx, my)) {
            back.press();
            AlpakaStyle.click();
            goTo(page - 1);
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (themeRects[i] != null && themeRects[i].contains(mx, my)) {
                themeCards[i].press();
                AlpakaStyle.click();
                AlpakaConfig.instance.menuTheme = AlpakaStyle.Theme.MENU_ORDER[i].ordinal();
                AlpakaConfig.save();
                AlpakaConfig.applyMenuTheme();
                return true;
            }
        }
        for (int i = 0; i < 3; i++) {
            if (animRects[i] != null && animRects[i].contains(mx, my)) {
                animCells[i].press();
                AlpakaStyle.click();
                AlpakaConfig.instance.menuAnimations = MenuAnimations.Mode.MENU_ORDER[i].ordinal();
                AlpakaConfig.save();
                return true;
            }
        }
        for (int i = 0; i < 3; i++) {
            if (startRects[i] != null && startRects[i].contains(mx, my)) {
                startRows[i].press();
                AlpakaStyle.click();
                start = Start.values()[i];
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            leave(false);
            return true;
        }
        if (leaveMs != 0L) return true;
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            primary.press();
            next();
            return true;
        }
        if (key == InputConstants.KEY_LEFT && page > WELCOME) {
            back.press();
            goTo(page - 1);
            return true;
        }
        if (key == InputConstants.KEY_RIGHT && page < FEATURES) {
            goTo(page + 1);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        leave(false);
    }

    private void next() {
        if (page >= FEATURES) {
            leave(true);
        } else {
            goTo(page + 1);
        }
    }

    private void goTo(int target) {
        if (target == page || target < 0 || target >= PAGES) return;
        previousPage = page;
        direction = target > page ? 1 : -1;
        page = target;
        pageSwitchMs = System.currentTimeMillis();
    }

    /**
     * Seen, saved at once; with {@code finished}, the chosen features are applied too. Then the
     * window closes and the config menu opens in its place.
     */
    private void leave(boolean finished) {
        if (leaveMs != 0L) return;
        leaveMs = System.currentTimeMillis();
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (cfg == null) return;
        if (finished) {
            switch (start) {
                case RECOMMENDED -> cfg.applyRecommendedFeatures();
                case FRESH -> cfg.disableAllFeatures();
                case KEEP -> {
                }
            }
        }
        if (cfg.onboardingVersion < VERSION) {
            cfg.onboardingVersion = VERSION;
            AlpakaConfig.save();
        }
    }

    private void handBack() {
        if (handedBack || this.minecraft == null) return;
        handedBack = true;
        config.takeOverFromOnboarding();
        this.minecraft.gui.setScreen(config);
    }

    // ---- For the screenshot tour ----------------------------------------------------------------

    /** Presses the main button. */
    public void devNext() {
        primary.press();
        next();
    }

    // ---- Helpers --------------------------------------------------------------------------------

    private static float approach(float current, float target, float dt, float speed) {
        return current + (target - current) * (1.0f - (float) Math.exp(-speed * dt));
    }

    private static float clamp01(float v) {
        return v < 0.0f ? 0.0f : Math.min(1.0f, v);
    }

    private static float easeOut(float t) {
        float u = 1.0f - t;
        return 1.0f - u * u * u;
    }

    private static float easeIn(float t) {
        return t * t * t;
    }
}
