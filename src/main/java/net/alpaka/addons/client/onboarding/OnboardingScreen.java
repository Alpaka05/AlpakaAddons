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

import java.util.List;

/**
 * The welcome shown the first time the config menu opens, after a fresh install or an update that
 * brings a newer onboarding ({@link #VERSION}): a title, two lines and one small button on a dark
 * sky whose stars give way round the mouse as if a black hole sat there ({@link BlackHoleStarfield}).
 *
 * The config screen hands over to it on its first frame and gets it back at the end, so every way
 * into the menu (command, pause menu, OneConfig) passes through it once. The button, Enter and
 * Escape all count as seen; closing the game while it shows does not.
 */
public final class OnboardingScreen extends Screen {

    /** Raised when the onboarding gets something new that existing players should see too. */
    public static final int VERSION = 1;

    private static final String TITLE = "Welcome to Alpaka Addons";
    private static final String TEXT = "Your companion for Hypixel SkyBlock, with every setting in one place.";
    private static final String BUTTON = "Continue to Settings";

    private static final long FADE_IN_MS = 500L;
    private static final long TEXT_DELAY_MS = 700L;
    private static final long LEAVE_MS = 650L;
    private static final int BUTTON_H = 16;

    /** Whether the next config menu to open should show the onboarding first. */
    public static boolean pending() {
        AlpakaConfig config = AlpakaConfig.instance;
        return config != null && config.onboardingVersion < VERSION && !DevScreenshotTour.holdsOnboardingBack();
    }

    private final AlpakaConfigScreen config;
    private final BlackHoleStarfield field = new BlackHoleStarfield(0xA19A_CA5EL);

    private long openMs;
    private long lastFrameMs;
    private long leaveMs;
    private boolean handedBack;
    private float hover;
    private int buttonX, buttonY, buttonW;

    public OnboardingScreen(AlpakaConfigScreen config) {
        super(GuiFont.text(TITLE));
        this.config = config;
    }

    @Override
    protected void init() {
        if (openMs == 0L) openMs = System.currentTimeMillis();
        lastFrameMs = System.currentTimeMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return true;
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

        long since = now - openMs;
        field.setStrength(since > 300L ? 1.0f : 0.0f);
        double guiScale = this.minecraft != null ? this.minecraft.getWindow().getGuiScale() : 2.0;
        field.update(dt, this.width, this.height, guiScale, mouseX, mouseY);

        // Black fades in over whatever was behind, and back out on leaving.
        float black = easeOut(clamp01(since / (float) FADE_IN_MS)) * (1.0f - easeInOut(clamp01((leave - 0.35f) / 0.65f)));
        graphics.pose().pushMatrix();
        graphics.pose().identity();
        graphics.fill(0, 0, this.width, this.height, argb(black, 0x000000));
        graphics.pose().popMatrix();

        float stars = easeOut(clamp01((since - 150L) / 1400.0f)) * black * (1.0f - easeOut(clamp01(leave / 0.7f)));
        field.draw(graphics, this.width, this.height, guiScale, stars);

        float text = 1.0f - easeOut(clamp01(leave / 0.4f));
        drawText(graphics, mouseX, mouseY, now, dt, text);
    }

    private void drawText(GuiGraphicsExtractor graphics, int mouseX, int mouseY, long now, float dt, float alpha) {
        int cx = this.width / 2;
        Component title = GuiFont.title(TITLE);
        int titleH = title != null ? 14 : 9;
        if (title == null) title = GuiFont.text(TITLE);
        List<FormattedCharSequence> lines = this.font.split(GuiFont.text(TEXT), Math.min(210, this.width - 40));
        int blockH = titleH + 8 + lines.size() * 10 + 16 + BUTTON_H;
        int top = this.height / 2 - blockH / 2;

        // Title, text and button rise into place one after the other.
        long since = now - openMs - TEXT_DELAY_MS;
        float t0 = rise(since, 0L), t1 = rise(since, 140L), t2 = rise(since, 280L);

        int titleColor = AlpakaStyle.fadeText(0xFFFFFFFF, alpha * t0);
        if (titleColor != 0) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(0.0f, 6.0f * (1.0f - t0));
            ModernGuiUtils.centeredText(graphics, this.font, title, cx, top, titleColor);
            graphics.pose().popMatrix();
        }

        int textColor = AlpakaStyle.fadeText(0xFFA3A6AE, alpha * t1);
        if (textColor != 0) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(0.0f, 6.0f * (1.0f - t1));
            int y = top + titleH + 8;
            for (FormattedCharSequence line : lines) {
                graphics.text(this.font, line, cx - this.font.width(line) / 2, y, textColor, false);
                y += 10;
            }
            graphics.pose().popMatrix();
        }

        // One small white pill, as plain as the rest.
        Component label = GuiFont.text(BUTTON);
        buttonW = this.font.width(label) + 20;
        buttonX = cx - buttonW / 2;
        buttonY = top + titleH + 8 + lines.size() * 10 + 16;
        boolean over = leaveMs == 0L && t2 > 0.5f && inside(mouseX, mouseY, buttonX, buttonY, buttonW, BUTTON_H);
        hover += ((over ? 1.0f : 0.0f) - hover) * (1.0f - (float) Math.exp(-16.0f * dt));
        float a = alpha * t2;
        if (a > AlpakaStyle.MIN_ALPHA) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(0.0f, 6.0f * (1.0f - t2));
            int fill = ModernGuiUtils.lerpColor(0xFFF4F4F5, 0xFFD9DADF, hover);
            ModernGuiUtils.drawRoundedRect(graphics, buttonX, buttonY, buttonW, BUTTON_H, BUTTON_H / 2, AlpakaStyle.fade(fill, a));
            int labelColor = AlpakaStyle.fadeText(0xFF0B0B0D, a);
            if (labelColor != 0) {
                ModernGuiUtils.centeredText(graphics, this.font, label, cx, buttonY + (BUTTON_H - 8) / 2, labelColor);
            }
            graphics.pose().popMatrix();
        }
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (leaveMs == 0L && System.currentTimeMillis() - openMs > TEXT_DELAY_MS
                && inside(event.x(), event.y(), buttonX, buttonY, buttonW, BUTTON_H)) {
            AlpakaStyle.click();
            leave();
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            leave();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        leave();
    }

    /** Seen: saved at once, then everything fades and the config menu opens. */
    private void leave() {
        if (leaveMs != 0L) return;
        leaveMs = System.currentTimeMillis();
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

    /** For the screenshot tour: presses the button. */
    public void devContinue() {
        leave();
    }

    // ---- Helpers --------------------------------------------------------------------------------

    private static float rise(long sinceMs, long delayMs) {
        return easeOut(clamp01((sinceMs - delayMs) / 700.0f));
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static float clamp01(float v) {
        return v < 0.0f ? 0.0f : Math.min(1.0f, v);
    }

    private static float easeOut(float t) {
        float u = 1.0f - t;
        return 1.0f - u * u * u;
    }

    private static float easeInOut(float t) {
        return t * t * (3.0f - 2.0f * t);
    }

    private static int argb(float alpha, int rgb) {
        int a = Math.round(clamp01(alpha) * 255.0f);
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
