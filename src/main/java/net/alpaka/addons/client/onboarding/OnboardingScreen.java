package net.alpaka.addons.client.onboarding;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaConfigScreen;
import net.alpaka.addons.client.DevScreenshotTour;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

import java.util.List;

/**
 * The welcome shown the first time the config menu opens, after a fresh install or an update that
 * brings a newer onboarding ({@link #VERSION}): a few pages over a dark galaxy whose stars bend
 * round the mouse like light round a black hole ({@link BlackHoleStarfield}).
 *
 * The config screen hands over to it on its first frame and gets it back at the end, so every way
 * into the menu (command, pause menu, OneConfig) passes through it once. Finishing, skipping and
 * Escape all count as seen; closing the game halfway does not.
 */
public final class OnboardingScreen extends Screen {

    /** Raised when the onboarding gets something new that existing players should see too. */
    public static final int VERSION = 1;

    private static final long FADE_IN_MS = 450L;
    private static final long CONTENT_DELAY_MS = 650L;
    private static final long PAGE_OUT_MS = 230L;
    private static final long PAGE_IN_MS = 520L;
    private static final long FINISH_MS = 950L;
    /** How far the camera pans per page, in GUI units, so turning a page travels through space. */
    private static final float PAN_PER_PAGE = 140.0f;

    private record Page(String eyebrow, String title, String body) {}

    private static List<Page> pages() {
        String find = Util.getPlatform() == Util.OS.OSX ? "Cmd+F" : "Ctrl+F";
        return List.of(
                new Page("Alpaka Addons", "Welcome Aboard",
                        "Your companion for Hypixel SkyBlock. Here is a short look around before you dive in."),
                new Page("The Menu", "Three Columns",
                        "Pick a page on the left and a feature in the middle. Everything it can do shows up on the right."),
                new Page("Search", "Find Any Setting",
                        "Just start typing, or press " + find + ", to search every setting. /aa followed by a word opens the menu already searching for it."),
                new Page("Your HUD", "Put It Anywhere",
                        "/alpakahud opens the HUD editor. Drag anything into place and scroll over it to change its size."),
                new Page("Ready", "You're All Set",
                        "Open this menu any time with /aa. Have fun out there.")
        );
    }

    /** Whether the next config menu to open should show the onboarding first. */
    public static boolean pending() {
        AlpakaConfig config = AlpakaConfig.instance;
        return config != null && config.onboardingVersion < VERSION && !DevScreenshotTour.holdsOnboardingBack();
    }

    private final AlpakaConfigScreen config;
    private final List<Page> pages = pages();
    private final BlackHoleStarfield field = new BlackHoleStarfield(0xA19A_CA5EL);

    private long openMs;
    private long lastFrameMs;
    private int page;
    private int previousPage = -1;
    private long pageSwitchMs;
    private int direction = 1;
    private long finishMs;
    private boolean handedBack;
    private boolean mouseMoved;
    private float firstMouseX = Float.NaN, firstMouseY = Float.NaN;

    private float hoverNext, hoverBack, hoverSkip;
    private final float[] hoverDots = new float[8];

    // Hit boxes of the last frame.
    private int nextX, nextY, nextW, backX, skipX, skipY, skipW, buttonsY, dotsY, dotsX, dotStep;
    private static final int BUTTON_W = 92;
    private static final int BUTTON_H = 20;

    public OnboardingScreen(AlpakaConfigScreen config) {
        super(GuiFont.text("Welcome to Alpaka Addons"));
        this.config = config;
    }

    @Override
    protected void init() {
        if (openMs == 0L) {
            openMs = System.currentTimeMillis();
            pageSwitchMs = openMs + CONTENT_DELAY_MS;
        }
        lastFrameMs = System.currentTimeMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    // ---- Drawing --------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastFrameMs) / 1000.0f);
        lastFrameMs = now;
        if (Float.isNaN(firstMouseX)) {
            firstMouseX = mouseX;
            firstMouseY = mouseY;
        } else if (!mouseMoved && Math.abs(mouseX - firstMouseX) + Math.abs(mouseY - firstMouseY) > 2) {
            mouseMoved = true;
        }

        float finish = finishMs == 0L ? 0.0f : clamp01((now - finishMs) / (float) FINISH_MS);
        if (finish >= 1.0f) {
            handBack();
            return;
        }

        // The hole wakes once the welcome is up, or as soon as the mouse moves.
        long since = now - openMs;
        field.setStrength(mouseMoved || since > 1600L ? 1.0f : 0.0f);
        field.setPan(page * PAN_PER_PAGE, page * PAN_PER_PAGE * 0.18f);
        field.setCollapse(clamp01(finish / 0.8f));
        double guiScale = this.minecraft != null ? this.minecraft.getWindow().getGuiScale() : 2.0;
        field.update(dt, this.width, this.height, guiScale, mouseX, mouseY);

        // Black fades in over whatever was behind, and back out at the very end.
        float black = easeOut(clamp01(since / (float) FADE_IN_MS)) * (1.0f - easeIn(clamp01((finish - 0.62f) / 0.38f)));
        graphics.pose().pushMatrix();
        graphics.pose().identity();
        graphics.fill(0, 0, this.width, this.height, argb(black, 0x000000));
        graphics.pose().popMatrix();

        float stars = easeOut(clamp01((since - 150L) / 1300.0f)) * black;
        field.draw(graphics, this.width, this.height, guiScale, stars);

        drawContent(graphics, mouseX, mouseY, now, dt, 1.0f - easeOut(clamp01(finish / 0.3f)));
    }

    private void drawContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, long now, float dt, float alpha) {
        if (alpha <= 0.01f) return;
        int cx = this.width / 2;
        int columnW = Math.min(300, this.width - 40);
        int centerY = this.height / 2 - 18;

        // The page going out slides away; the new one comes in from the other side.
        long sinceSwitch = now - pageSwitchMs;
        if (previousPage >= 0 && sinceSwitch < PAGE_OUT_MS) {
            drawPage(graphics, pages.get(previousPage), cx, centerY, columnW, true,
                    clamp01(sinceSwitch / (float) PAGE_OUT_MS), alpha);
        }
        long inStart = previousPage >= 0 ? PAGE_OUT_MS - 60L : 0L;
        if (sinceSwitch >= inStart) {
            drawPage(graphics, pages.get(page), cx, centerY, columnW, false,
                    (sinceSwitch - inStart) / (float) PAGE_IN_MS, alpha);
        }

        float controls = alpha * easeOut(clamp01((now - openMs - CONTENT_DELAY_MS - 250L) / 500.0f));
        if (controls <= 0.01f) return;
        drawControls(graphics, mouseX, mouseY, cx, centerY, dt, controls);
    }

    /**
     * One page around ({@code cx}, {@code centerY}). Going out, {@code t} is how far it has gone;
     * coming in, how far it has come, its three parts (label, title, text) following a little apart.
     */
    private void drawPage(GuiGraphicsExtractor graphics, Page p, int cx, int centerY, int columnW,
                          boolean outgoing, float t, float alpha) {
        List<FormattedCharSequence> body = this.font.split(GuiFont.text(p.body()), columnW);
        Component title = GuiFont.title(p.title());
        int titleH = title != null ? 14 : 9;
        if (title == null) title = GuiFont.text(p.title());
        int blockH = 15 + titleH + 10 + body.size() * 11;
        int top = centerY - blockH / 2;

        float[] stagger = {0.0f, 0.1f, 0.22f};
        for (int part = 0; part < 3; part++) {
            float a;
            float dx;
            if (outgoing) {
                a = alpha * (1.0f - t);
                dx = -direction * 26.0f * easeIn(t);
            } else {
                float k = easeOut(clamp01((t - stagger[part]) / (1.0f - stagger[part])));
                a = alpha * k;
                dx = direction * 30.0f * (1.0f - k);
            }
            if (a < 0.02f) continue;
            graphics.pose().pushMatrix();
            graphics.pose().translate(dx, 0.0f);
            if (part == 0) {
                int color = AlpakaStyle.fadeText((AlpakaStyle.accent() & 0xFFFFFF) | 0xFF000000, a);
                if (color != 0) {
                    ModernGuiUtils.centeredText(graphics, this.font,
                            GuiFont.text(p.eyebrow().toUpperCase(java.util.Locale.ROOT)), cx, top, color);
                }
            } else if (part == 1) {
                int color = AlpakaStyle.fadeText(0xFFFFFFFF, a);
                if (color != 0) ModernGuiUtils.centeredText(graphics, this.font, title, cx, top + 15, color);
            } else {
                int color = AlpakaStyle.fadeText(0xFFB9BDC8, a);
                if (color != 0) {
                    int y = top + 15 + titleH + 10;
                    for (FormattedCharSequence line : body) {
                        graphics.text(this.font, line, cx - this.font.width(line) / 2, y, color, false);
                        y += 11;
                    }
                }
            }
            graphics.pose().popMatrix();
        }
    }

    private void drawControls(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int cx, int centerY,
                              float dt, float alpha) {
        boolean last = page == pages.size() - 1;
        boolean first = page == 0;

        buttonsY = Math.min(this.height - 52, centerY + 62);
        nextW = last ? 116 : BUTTON_W;
        int gap = 8;
        if (first) {
            nextX = cx - nextW / 2;
        } else {
            int total = BUTTON_W + gap + nextW;
            backX = cx - total / 2;
            nextX = backX + BUTTON_W + gap;
        }
        nextY = buttonsY;

        boolean overNext = finishMs == 0L && inside(mouseX, mouseY, nextX, nextY, nextW, BUTTON_H);
        boolean overBack = finishMs == 0L && !first && inside(mouseX, mouseY, backX, buttonsY, BUTTON_W, BUTTON_H);
        hoverNext = approach(hoverNext, overNext ? 1.0f : 0.0f, dt, 14.0f);
        hoverBack = approach(hoverBack, overBack ? 1.0f : 0.0f, dt, 14.0f);

        if (!first) {
            button(graphics, backX, buttonsY, BUTTON_W, "Back", hoverBack, false, alpha);
        }
        button(graphics, nextX, nextY, nextW, last ? "Open Settings" : "Next", hoverNext, true, alpha);

        // Page dots: the current one longer and in the accent.
        dotStep = 12;
        dotsY = buttonsY + BUTTON_H + 14;
        dotsX = cx - (pages.size() - 1) * dotStep / 2;
        int accent = AlpakaStyle.accent();
        for (int i = 0; i < pages.size(); i++) {
            boolean over = finishMs == 0L && inside(mouseX, mouseY, dotsX + i * dotStep - 5, dotsY - 5, 10, 10);
            hoverDots[i] = approach(hoverDots[i], i == page ? 1.0f : over ? 0.5f : 0.0f, dt, 12.0f);
            float h = hoverDots[i];
            int w = Math.round(4 + 6 * (i == page ? h : 0));
            int color = ModernGuiUtils.lerpColor(0x55FFFFFF, (accent & 0xFFFFFF) | 0xFF000000, h);
            ModernGuiUtils.drawRoundedRect(graphics, dotsX + i * dotStep - w / 2, dotsY - 2, w, 4, 2, AlpakaStyle.fade(color, alpha));
        }

        // Skip, top right; gone on the last page, where Open Settings does the same.
        if (!last) {
            Component skip = GuiFont.text("Skip");
            skipW = this.font.width(skip) + 12;
            skipX = this.width - skipW - 12;
            skipY = 12;
            boolean overSkip = finishMs == 0L && inside(mouseX, mouseY, skipX, skipY, skipW, 16);
            hoverSkip = approach(hoverSkip, overSkip ? 1.0f : 0.0f, dt, 14.0f);
            int color = ModernGuiUtils.lerpColor(0xFF8A8F9C, 0xFFFFFFFF, hoverSkip);
            if (hoverSkip > 0.01f) {
                ModernGuiUtils.drawRoundedRect(graphics, skipX, skipY, skipW, 16, 4, AlpakaStyle.fade(0x22FFFFFF, hoverSkip * alpha));
            }
            int c = AlpakaStyle.fadeText(color, alpha);
            if (c != 0) graphics.text(this.font, skip, skipX + 6, skipY + 4, c, false);
        } else {
            skipW = 0;
        }

        if (first && !mouseMoved) {
            int hint = AlpakaStyle.fadeText(0xFF6E7383, alpha * easeOut(clamp01((System.currentTimeMillis() - openMs - 1800L) / 900.0f)));
            if (hint != 0) {
                ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("Move your mouse to bend the stars."), cx, this.height - 22, hint);
            }
        }
    }

    /** A glassy button on the black: a faint fill and edge, the primary one tinted with the accent. */
    private void button(GuiGraphicsExtractor graphics, int x, int y, int w, String label, float hover, boolean primary, float alpha) {
        int accent = (AlpakaStyle.accent() & 0xFFFFFF);
        int fill = primary
                ? ModernGuiUtils.lerpColor(accent | 0x38000000, accent | 0x66000000, hover)
                : ModernGuiUtils.lerpColor(0x14FFFFFF, 0x26FFFFFF, hover);
        int edge = primary
                ? ModernGuiUtils.lerpColor(accent | 0x70000000, accent | 0xC0000000, hover)
                : ModernGuiUtils.lerpColor(0x26FFFFFF, 0x4DFFFFFF, hover);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, BUTTON_H, BUTTON_H / 2, AlpakaStyle.fade(fill, alpha));
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, BUTTON_H, BUTTON_H / 2, AlpakaStyle.fade(edge, alpha));
        int text = AlpakaStyle.fadeText(ModernGuiUtils.lerpColor(primary ? 0xFFEFEFF4 : 0xFFB9BDC8, 0xFFFFFFFF, hover), alpha);
        if (text != 0) ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(label), x + w / 2, y + (BUTTON_H - 8) / 2, text);
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (finishMs != 0L || !contentShown()) return true;
        double mx = event.x(), my = event.y();
        if (inside(mx, my, nextX, nextY, nextW, BUTTON_H)) {
            AlpakaStyle.click();
            next();
            return true;
        }
        if (page > 0 && inside(mx, my, backX, buttonsY, BUTTON_W, BUTTON_H)) {
            AlpakaStyle.click();
            back();
            return true;
        }
        if (skipW > 0 && inside(mx, my, skipX, skipY, skipW, 16)) {
            AlpakaStyle.click();
            finish();
            return true;
        }
        for (int i = 0; i < pages.size(); i++) {
            if (i != page && inside(mx, my, dotsX + i * dotStep - 5, dotsY - 5, 10, 10)) {
                AlpakaStyle.click();
                goTo(i);
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            finish();
            return true;
        }
        if (finishMs != 0L) return true;
        if (key == InputConstants.KEY_RIGHT || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER
                || key == InputConstants.KEY_SPACE) {
            next();
            return true;
        }
        if (key == InputConstants.KEY_LEFT) {
            back();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        finish();
    }

    private boolean contentShown() {
        return System.currentTimeMillis() - openMs > CONTENT_DELAY_MS;
    }

    private void next() {
        if (page >= pages.size() - 1) {
            finish();
        } else {
            goTo(page + 1);
        }
    }

    private void back() {
        if (page > 0) goTo(page - 1);
    }

    private void goTo(int target) {
        if (target == page || target < 0 || target >= pages.size()) return;
        long now = System.currentTimeMillis();
        previousPage = page;
        direction = target > page ? 1 : -1;
        page = target;
        pageSwitchMs = now;
    }

    /** Seen: saved at once, then the stars fall into the hole and the config menu opens. */
    private void finish() {
        if (finishMs != 0L) return;
        finishMs = System.currentTimeMillis();
        AlpakaConfig config = AlpakaConfig.instance;
        if (config != null && config.onboardingVersion < VERSION) {
            config.onboardingVersion = VERSION;
            AlpakaConfig.save();
        }
    }

    private void handBack() {
        if (handedBack || this.minecraft == null) return;
        handedBack = true;
        config.restartOpenAnimation();
        this.minecraft.gui.setScreen(config);
    }

    // ---- For the screenshot tour ----------------------------------------------------------------

    /** Turns the page as the Next button would. */
    public void devNext() {
        next();
    }

    // ---- Helpers --------------------------------------------------------------------------------

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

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

    private static int argb(float alpha, int rgb) {
        int a = Math.round(clamp01(alpha) * 255.0f);
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
