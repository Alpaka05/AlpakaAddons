package net.alpaka.addons.features.photomode;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.features.wheel.WheelMesh;
import net.alpaka.addons.utils.MouseButtons;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Photo Mode's overlay: the world fills the screen, filtered live, and one small panel at the right
 * edge holds the controls. The panel fades away while the mouse rests or the camera is being turned
 * and comes back as soon as the mouse moves.
 *
 * The panel is drawn here rather than with AlpakaStyle's helpers because it fades as a whole: every
 * color goes through {@link #fade}, which those helpers have no way to take. It keeps their shapes,
 * sizes and colors, and the config's grammar for a choice (a dot and the name, in the accent once
 * chosen).
 *
 * Dragging over the picture turns the player's head at the game's own mouse sensitivity, F5 cycles
 * the perspective as in the game, Space or F2 takes the photo and Esc or the Photo Mode key closes.
 */
final class PhotoModeScreen extends Screen {
    private static final int PANEL_W = 200;
    private static final int MARGIN = 10;
    private static final int PAD = AlpakaStyle.PAD;
    private static final int HEADER_H = AlpakaStyle.HEADER_H;
    private static final int TAB_H = 14;
    private static final int CHOICE_H = 15;
    private static final int SLIDER_H = 24;
    private static final int RESET_SIZE = 14;

    // The rows, from the panel's top.
    private static final int TABS_Y = HEADER_H + 5;
    private static final int GROUP_Y = TABS_Y + TAB_H + 6;
    private static final int CHOICES_Y = GROUP_Y + 11;
    private static final int SLIDERS_Y = CHOICES_Y + CHOICE_H + 3;
    private static final int BUTTON_Y = SLIDERS_Y + 4 * SLIDER_H + 6;
    private static final int HINT_Y = BUTTON_Y + AlpakaStyle.BUTTON_H + 7;
    private static final int PANEL_H = HINT_Y + 10 + 9 + 7;

    /** After this long without the mouse moving, the panel fades away. */
    private static final long IDLE_MS = 1800L;
    private static final float FADE_IN_S = 0.12f;
    private static final float FADE_OUT_S = 0.45f;
    /** Below this the panel is not drawn, and a click wakes it instead of pressing what is there. */
    private static final float DRAW_ALPHA = 0.04f;
    private static final float CLICK_ALPHA = 0.3f;
    private static final long FLASH_MS = 220L;

    private static final String[] TABS = {"Color", "Camera"};
    /** values() makes a new array on every call; these are made once. */
    private static final PhotoLook[] LOOKS = PhotoLook.values();
    private static final PhotoAspect[] ASPECTS = PhotoAspect.values();
    private static final PhotoSettings.Slider[][] SLIDERS = {
            {PhotoSettings.Slider.STRENGTH, PhotoSettings.Slider.EXPOSURE, PhotoSettings.Slider.CONTRAST, PhotoSettings.Slider.SATURATION},
            {PhotoSettings.Slider.DEPTH_OF_FIELD, PhotoSettings.Slider.FOCUS, PhotoSettings.Slider.VIGNETTE, PhotoSettings.Slider.GRAIN},
    };

    private final PhotoSettings settings;
    private final int[] frame = new int[4];
    /**
     * The choice row's layout, see {@link #layoutChoices}: where each choice starts, how wide it is,
     * and where its clickable part begins.
     */
    private final int[] choiceItemX = new int[Math.max(LOOKS.length, ASPECTS.length)];
    private final int[] choiceItemW = new int[choiceItemX.length];
    private final int[] choiceHitX = new int[choiceItemX.length + 1];

    /** The panel's visibility, 0..1; starts shown so the controls are seen at once. */
    private float alpha = 1.0f;
    /** The rule-of-thirds grid, shown while the camera is being turned. */
    private float gridAlpha = 0.0f;
    private long openedMs;
    private long lastActivityMs;
    private long lastFrameMs;

    private PhotoSettings.Slider draggedSlider;
    /** The mouse button turning the camera, or -1. */
    private int turningButton = -1;
    private PhotoSettings.Slider hoveredSlider;
    private long hoverSinceMs;

    /** Where the panel is this frame, and the scale it is drawn at when the screen is too short. */
    private float panelX;
    private float panelY;
    private float scale = 1.0f;

    private WheelMesh mesh;
    private int meshScale;

    PhotoModeScreen(PhotoSettings settings) {
        super(Component.literal("Photo Mode"));
        this.settings = settings;
    }

    @Override
    public void added() {
        super.added();
        long now = Util.getMillis();
        openedMs = now;
        lastActivityMs = now;
        PhotoModeFeature.begin();
    }

    @Override
    public void removed() {
        PhotoModeFeature.end();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No dimming and no blur: the picture is what this screen is for. */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
    }

    // ---- Drawing ------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float dt = lastFrameMs == 0L ? 0.0f : Math.min(0.1f, (now - lastFrameMs) / 1000.0f);
        lastFrameMs = now;
        layout();
        double lx = localX(mouseX);
        double ly = localY(mouseY);
        boolean overPanel = insidePanel(lx, ly);
        boolean turning = turningButton >= 0;

        boolean show = !turning && (draggedSlider != null || overPanel || now - lastActivityMs < IDLE_MS);
        alpha = show ? Math.min(1.0f, alpha + dt / FADE_IN_S) : Math.max(0.0f, alpha - dt / FADE_OUT_S);
        gridAlpha = turning ? Math.min(1.0f, gridAlpha + dt / FADE_IN_S) : Math.max(0.0f, gridAlpha - dt / FADE_OUT_S);

        drawGuides(graphics);
        if (alpha > DRAW_ALPHA) drawPanel(graphics, lx, ly, now);
        drawNotice(graphics, now);
        drawFlash(graphics, now);
        if (turning) graphics.requestCursor(CursorTypes.RESIZE_ALL);
    }

    /** Where the panel goes: at the right edge, centred, smaller if the screen is too short for it. */
    private void layout() {
        scale = Math.min(1.0f, Math.min((height - 2.0f * MARGIN) / PANEL_H, (width - 2.0f * MARGIN) / PANEL_W));
        scale = Math.max(0.5f, scale);
        panelX = width - MARGIN - PANEL_W * scale;
        panelY = Math.max(0.0f, (height - PANEL_H * scale) / 2.0f);
    }

    private double localX(double mouseX) {
        return (mouseX - panelX) / scale;
    }

    private double localY(double mouseY) {
        return (mouseY - panelY) / scale;
    }

    private static boolean insidePanel(double lx, double ly) {
        return lx >= 0 && ly >= 0 && lx < PANEL_W && ly < PANEL_H;
    }

    private int fade(int color) {
        return AlpakaStyle.fade(color, alpha);
    }

    /**
     * The rule-of-thirds grid in the photo's frame while the camera turns, and the focus mark in
     * its middle while the depth of field focuses on what is there.
     */
    private void drawGuides(GuiGraphicsExtractor graphics) {
        boolean autoFocus = settings.depthOfField > 0.0f && settings.focus <= 0.0f;
        float markAlpha = autoFocus ? Math.max(alpha, gridAlpha) : 0.0f;
        if (gridAlpha <= 0.0f && markAlpha <= 0.0f) return;
        Window window = minecraft.getWindow();
        int pixelW = Math.max(1, window.getWidth());
        int pixelH = Math.max(1, window.getHeight());
        settings.aspect.fit(pixelW, pixelH, frame);
        float x0 = frame[0] * (float) width / pixelW;
        float y0 = frame[1] * (float) height / pixelH;
        float w = frame[2] * (float) width / pixelW;
        float h = frame[3] * (float) height / pixelH;
        if (gridAlpha > 0.0f) {
            int line = AlpakaStyle.fade(0x48FFFFFF, gridAlpha);
            for (int i = 1; i <= 2; i++) {
                int gx = Math.round(x0 + w * i / 3.0f);
                int gy = Math.round(y0 + h * i / 3.0f);
                graphics.fill(gx, Math.round(y0), gx + 1, Math.round(y0 + h), line);
                graphics.fill(Math.round(x0), gy, Math.round(x0 + w), gy + 1, line);
            }
        }
        if (markAlpha > 0.0f) {
            // Four corners around the middle, where the shader looks for the nearest thing.
            int color = AlpakaStyle.fade(0xD0FFFFFF, markAlpha);
            int cx = Math.round(x0 + w / 2.0f);
            int cy = Math.round(y0 + h / 2.0f);
            int hw = 10;
            int hh = 7;
            int arm = 4;
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    int x = cx + sx * hw;
                    int y = cy + sy * hh;
                    int ax = sx < 0 ? x : x - arm + 1;
                    int ay = sy < 0 ? y : y - arm + 1;
                    graphics.fill(ax, y, ax + arm, y + 1, color);
                    graphics.fill(x, ay, x + 1, ay + arm, color);
                }
            }
        }
    }

    private void drawPanel(GuiGraphicsExtractor graphics, double lx, double ly, long now) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(panelX, panelY);
        if (scale != 1.0f) graphics.pose().scale(scale, scale);

        ModernGuiUtils.drawPanelShadow(graphics, 0, 0, PANEL_W, PANEL_H, AlpakaStyle.PANEL_RADIUS, alpha);
        ModernGuiUtils.drawRoundedRect(graphics, 0, 0, PANEL_W, PANEL_H, AlpakaStyle.PANEL_RADIUS, fade(AlpakaStyle.PANEL));
        if (AlpakaStyle.HEADER != AlpakaStyle.PANEL) {
            // The header's own tone, the panel's rounded top cut off where the header ends.
            graphics.enableScissor(0, 0, PANEL_W, HEADER_H);
            ModernGuiUtils.drawRoundedRect(graphics, 0, 0, PANEL_W, HEADER_H + AlpakaStyle.PANEL_RADIUS * 2,
                    AlpakaStyle.PANEL_RADIUS, fade(AlpakaStyle.HEADER));
            graphics.disableScissor();
        } else {
            ModernGuiUtils.drawRect(graphics, PAD, HEADER_H - 1, PANEL_W - PAD * 2, 1, fade(AlpakaStyle.LINE));
        }
        text(graphics, "Photo Mode", PAD + 2, (HEADER_H - 8) / 2, AlpakaStyle.TEXT);
        int resetX = PANEL_W - PAD - RESET_SIZE;
        int resetY = (HEADER_H - RESET_SIZE) / 2;
        boolean canReset = !settings.isDefault();
        drawReset(graphics, resetX, resetY, canReset && AlpakaStyle.inside(lx, ly, resetX, resetY, RESET_SIZE, RESET_SIZE), canReset);

        // The two pages, named like the config's sections: a dot and the name, in the accent once open.
        int tabX = PAD + 2;
        for (int i = 0; i < TABS.length; i++) {
            int w = tabWidth(i);
            boolean open = settings.tab == i;
            boolean hover = !open && AlpakaStyle.inside(lx, ly, tabX - 3, TABS_Y, w + 6, TAB_H);
            int color = open ? AlpakaStyle.accent() : hover ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_SOFT;
            ModernGuiUtils.drawRoundedRect(graphics, tabX + 1, TABS_Y + 6, 2, 2, 1, fade(color));
            text(graphics, TABS[i], tabX + 7, TABS_Y + 3, color);
            tabX += w + 12;
        }

        boolean color = settings.tab == 0;
        text(graphics, color ? "Look" : "Frame", PAD + 2, GROUP_Y, AlpakaStyle.TEXT_MUTED);
        int choices = layoutChoices();
        for (int i = 0; i < choices; i++) {
            int hitX = choiceHitX[i];
            int hitW = choiceHitX[i + 1] - hitX;
            boolean chosen = color ? settings.look == LOOKS[i] : settings.aspect == ASPECTS[i];
            boolean hover = !chosen && AlpakaStyle.inside(lx, ly, hitX, CHOICES_Y, hitW, CHOICE_H);
            if (hover) ModernGuiUtils.drawRoundedRect(graphics, hitX, CHOICES_Y, hitW, CHOICE_H, AlpakaStyle.ROW_RADIUS, fade(AlpakaStyle.ROW_HOVER));
            int textColor = chosen ? AlpakaStyle.accent() : hover ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_SOFT;
            int start = choiceItemX[i];
            ModernGuiUtils.drawRoundedRect(graphics, start + 1, CHOICES_Y + 6, 2, 2, 1, fade(textColor));
            text(graphics, choiceLabel(i), start + 7, CHOICES_Y + 4, textColor);
        }

        PhotoSettings.Slider hovered = null;
        PhotoSettings.Slider[] sliders = SLIDERS[settings.tab];
        for (int i = 0; i < sliders.length; i++) {
            PhotoSettings.Slider slider = sliders[i];
            int rowY = SLIDERS_Y + i * SLIDER_H;
            boolean enabled = enabled(slider);
            boolean hover = enabled && draggedSlider == null && AlpakaStyle.inside(lx, ly, PAD, rowY, PANEL_W - PAD * 2, SLIDER_H);
            if (hover) hovered = slider;
            drawSlider(graphics, slider, PAD, rowY, PANEL_W - PAD * 2, enabled, hover, draggedSlider == slider);
        }
        if (hovered != hoveredSlider) {
            hoveredSlider = hovered;
            hoverSinceMs = now;
        }

        int buttonW = PANEL_W - PAD * 2;
        boolean buttonHover = AlpakaStyle.inside(lx, ly, PAD, BUTTON_Y, buttonW, AlpakaStyle.BUTTON_H);
        int accent = AlpakaStyle.accent();
        int buttonBg = (accent & 0x00FFFFFF) | (buttonHover ? 0x59000000 : 0x33000000);
        ModernGuiUtils.drawRoundedRect(graphics, PAD, BUTTON_Y, buttonW, AlpakaStyle.BUTTON_H, AlpakaStyle.ROW_RADIUS, fade(buttonBg));
        centered(graphics, "Take Photo", PANEL_W / 2, BUTTON_Y + (AlpakaStyle.BUTTON_H - 8) / 2, buttonHover ? AlpakaStyle.TEXT : accent);

        if (PhotoModePass.isBroken()) {
            centered(graphics, "Filters are unavailable here", PANEL_W / 2, HINT_Y, AlpakaStyle.DANGER_SOFT);
            centered(graphics, "Space or F2 still takes a photo", PANEL_W / 2, HINT_Y + 10, AlpakaStyle.TEXT_MUTED);
        } else {
            centered(graphics, "Drag to look · F5 changes view", PANEL_W / 2, HINT_Y, AlpakaStyle.TEXT_MUTED);
            centered(graphics, "Space or F2 shoots · Esc closes", PANEL_W / 2, HINT_Y + 10, AlpakaStyle.TEXT_MUTED);
        }
        graphics.pose().popMatrix();

        if (hoveredSlider != null && alpha >= 1.0f && now - hoverSinceMs >= AlpakaStyle.TOOLTIP_DELAY_MS) {
            int mouseX = Math.round(panelX + (float) lx * scale);
            int mouseY = Math.round(panelY + (float) ly * scale);
            AlpakaStyle.tooltip(graphics, font, width, height, mouseX, mouseY, description(hoveredSlider));
        }
    }

    /** One slider row as the config draws it: name and value above, the track below. */
    private void drawSlider(GuiGraphicsExtractor graphics, PhotoSettings.Slider slider, int x, int y, int w,
                            boolean enabled, boolean hover, boolean dragging) {
        String value = slider.format(settings);
        int valueW = GuiFont.width(font, value);
        int labelColor = enabled ? (hover || dragging ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_SOFT) : AlpakaStyle.TEXT_MUTED;
        text(graphics, AlpakaStyle.ellipsize(font, slider.label, w - valueW - 16), x + 4, y + 4, labelColor);
        text(graphics, value, x + w - 4 - valueW, y + 4, enabled ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_MUTED);
        int trackX = x + 4;
        int trackW = w - 8;
        int trackY = y + 17;
        int knobX = trackX + (int) Math.round(Math.max(0.0, Math.min(1.0, slider.norm(settings))) * trackW);
        int fill = enabled ? AlpakaStyle.accent() : AlpakaStyle.TRACK;
        ModernGuiUtils.drawRect(graphics, trackX, trackY, trackW, 1, fade(AlpakaStyle.TRACK));
        ModernGuiUtils.drawRect(graphics, trackX, trackY, knobX - trackX, 1, fade(fill));
        int knob = enabled && (hover || dragging) ? 7 : 6;
        ModernGuiUtils.drawRoundedRect(graphics, knobX - knob / 2, trackY - knob / 2, knob, knob, knob / 2,
                fade(enabled ? AlpakaStyle.accent() : AlpakaStyle.DIVIDER));
    }

    /** AlpakaStyle's reset button, faded with the panel; dimmed while there is nothing to reset. */
    private void drawReset(GuiGraphicsExtractor graphics, int x, int y, boolean hover, boolean enabled) {
        if (hover) ModernGuiUtils.drawRoundedRect(graphics, x, y, RESET_SIZE, RESET_SIZE, AlpakaStyle.FIELD_RADIUS, fade(AlpakaStyle.ROW_SELECTED));
        int color = fade(!enabled ? AlpakaStyle.DIVIDER : hover ? AlpakaStyle.accent() : AlpakaStyle.TEXT_MUTED);
        int guiScale = Math.max(1, minecraft.getWindow().getGuiScale());
        if (mesh == null || meshScale != guiScale) {
            mesh = new WheelMesh(1.0f / guiScale);
            meshScale = guiScale;
        }
        mesh.reset();
        float cx = x + RESET_SIZE / 2.0f;
        float cy = y + RESET_SIZE / 2.0f + 0.5f;
        float radius = RESET_SIZE * 0.3f;
        float line = Math.max(1.0f, Math.max(1.5f, guiScale * 0.6f) / guiScale);
        float start = (float) (-Math.PI / 2);
        float end = start + (float) (2 * Math.PI) - 1.1f;
        mesh.ringSector(cx, cy, radius - line / 2, radius + line / 2, start, end, start, end, color, color, false);
        float head = line * 1.8f;
        float tipY = cy - radius;
        mesh.convexPolygon(new float[] {cx - head * 1.1f, tipY, cx + head * 0.4f, tipY - head, cx + head * 0.4f, tipY + head}, color);
        mesh.submit(graphics);
    }

    /** The notice after a photo, at the top of the screen; it fades on its own, not with the panel. */
    private void drawNotice(GuiGraphicsExtractor graphics, long now) {
        String text = PhotoModeFeature.noticeText;
        long at = PhotoModeFeature.noticeMs;
        if (text == null || at < openedMs) return;
        long age = now - at;
        if (age < 0 || age >= PhotoModeFeature.NOTICE_MS) return;
        float a = Math.min(Math.min(1.0f, age / 120.0f), Math.min(1.0f, (PhotoModeFeature.NOTICE_MS - age) / 400.0f));
        if (a <= DRAW_ALPHA) return;
        boolean ok = PhotoModeFeature.noticeOk;
        int textW = GuiFont.width(font, text);
        int w = textW + 7 + 16;
        int h = 18;
        // In the middle of the picture beside the panel, where the panel never covers it.
        int x = Math.max(4, Math.round((panelX - w) / 2.0f));
        int y = 10;
        ModernGuiUtils.drawPanelShadow(graphics, x, y, w, h, AlpakaStyle.ROW_RADIUS + 2, a * 0.8f);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.ROW_RADIUS + 2, AlpakaStyle.fade(AlpakaStyle.PANEL, a));
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.ROW_RADIUS + 2, AlpakaStyle.fade(AlpakaStyle.LINE, a));
        int color = AlpakaStyle.fade(ok ? AlpakaStyle.accent() : AlpakaStyle.DANGER, a);
        ModernGuiUtils.drawRoundedRect(graphics, x + 8, y + 8, 2, 2, 1, color);
        graphics.text(font, GuiFont.text(text), x + 15, y + 5, AlpakaStyle.fade(ok ? AlpakaStyle.TEXT : AlpakaStyle.DANGER, a), false);
    }

    /** A short white flash over the screen when the shutter goes off. Never part of the photo. */
    private void drawFlash(GuiGraphicsExtractor graphics, long now) {
        long age = now - PhotoModeFeature.shutterMs;
        if (PhotoModeFeature.shutterMs < openedMs || age < 0 || age >= FLASH_MS) return;
        float t = 1.0f - age / (float) FLASH_MS;
        int a = Math.round(0x70 * t * t);
        if (a > 0) graphics.fill(0, 0, width, height, (a << 24) | 0xFFFFFF);
    }

    private void text(GuiGraphicsExtractor graphics, String text, int x, int y, int color) {
        graphics.text(font, GuiFont.text(text), x, y, fade(color), false);
    }

    private void centered(GuiGraphicsExtractor graphics, String text, int centerX, int y, int color) {
        String shown = AlpakaStyle.ellipsize(font, text, PANEL_W - PAD * 2);
        graphics.text(font, GuiFont.text(shown), centerX - GuiFont.width(font, shown) / 2, y, fade(color), false);
    }

    // ---- Layout of the rows -------------------------------------------------------------------

    private int tabWidth(int i) {
        return 7 + GuiFont.width(font, TABS[i]);
    }

    private int choiceCount() {
        return settings.tab == 0 ? LOOKS.length : ASPECTS.length;
    }

    private String choiceLabel(int i) {
        return settings.tab == 0 ? LOOKS[i].label : ASPECTS[i].label;
    }

    /**
     * Lays the open page's choices out along their row: the first at the sliders' left edge, the
     * last ending at their right one, the same gap between every two. Each one's clickable part
     * reaches halfway into the gaps beside it. Returns how many there are.
     */
    private int layoutChoices() {
        int count = choiceCount();
        int left = PAD + 4;
        int right = PANEL_W - PAD - 4;
        int total = 0;
        for (int i = 0; i < count; i++) {
            choiceItemW[i] = 7 + GuiFont.width(font, choiceLabel(i));
            total += choiceItemW[i];
        }
        float gap = count > 1 ? Math.max(3.0f, (right - left - total) / (float) (count - 1)) : 0.0f;
        float x = left;
        for (int i = 0; i < count; i++) {
            choiceItemX[i] = Math.round(x);
            x += choiceItemW[i] + gap;
        }
        choiceHitX[0] = PAD;
        for (int i = 1; i < count; i++) choiceHitX[i] = Math.round(choiceItemX[i] - gap / 2.0f);
        choiceHitX[count] = PANEL_W - PAD;
        return count;
    }

    private boolean enabled(PhotoSettings.Slider slider) {
        return switch (slider) {
            case STRENGTH -> settings.look != PhotoLook.NONE;
            case FOCUS -> settings.depthOfField > 0.0f;
            default -> true;
        };
    }

    private static String description(PhotoSettings.Slider slider) {
        return switch (slider) {
            case STRENGTH -> "How much of the look is applied.";
            case EXPOSURE -> "Brightens or darkens the picture, in stops.";
            case CONTRAST -> "Flattens the picture to the left, gives it more punch to the right.";
            case SATURATION -> "From black and white on the left to vivid colors on the right.";
            case DEPTH_OF_FIELD -> "Blurs what is nearer or farther than the focus, like a wide-open lens.";
            case FOCUS -> "The distance that stays sharp. Auto focuses on whatever is in the middle of the frame.";
            case VIGNETTE -> "Darkens the corners of the frame.";
            case GRAIN -> "Adds film grain.";
        };
    }

    // ---- Input --------------------------------------------------------------------------------

    /** Shows the panel again, as a moving mouse does. */
    void wake() {
        lastActivityMs = Util.getMillis();
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (turningButton < 0) wake();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        layout();
        double lx = localX(event.x());
        double ly = localY(event.y());
        int button = event.button();
        boolean onPanel = insidePanel(lx, ly);
        boolean awake = alpha >= CLICK_ALPHA;
        wake();
        if (onPanel && awake) {
            if (button == MouseButtons.LEFT) clickPanel(lx, ly, doubleClick);
            return true;
        }
        if (onPanel) return true;
        if (button == MouseButtons.LEFT || button == MouseButtons.RIGHT) {
            turningButton = button;
            return true;
        }
        return false;
    }

    private void clickPanel(double lx, double ly, boolean doubleClick) {
        int resetX = PANEL_W - PAD - RESET_SIZE;
        int resetY = (HEADER_H - RESET_SIZE) / 2;
        if (AlpakaStyle.inside(lx, ly, resetX, resetY, RESET_SIZE, RESET_SIZE)) {
            if (!settings.isDefault()) {
                settings.reset();
                PhotoModeFeature.changed();
                AlpakaStyle.click();
            }
            return;
        }
        int tabX = PAD + 2;
        for (int i = 0; i < TABS.length; i++) {
            int w = tabWidth(i);
            if (AlpakaStyle.inside(lx, ly, tabX - 3, TABS_Y, w + 6, TAB_H)) {
                if (settings.tab != i) {
                    settings.tab = i;
                    AlpakaStyle.click();
                }
                return;
            }
            tabX += w + 12;
        }
        if (ly >= CHOICES_Y && ly < CHOICES_Y + CHOICE_H) {
            int count = layoutChoices();
            for (int i = 0; i < count; i++) {
                if (lx >= choiceHitX[i] && lx < choiceHitX[i + 1]) {
                    choose(i);
                    return;
                }
            }
            return;
        }
        PhotoSettings.Slider slider = sliderAt(lx, ly);
        if (slider != null) {
            if (doubleClick) {
                slider.reset(settings);
                draggedSlider = null;
            } else {
                draggedSlider = slider;
                setFromMouse(slider, lx);
            }
            PhotoModeFeature.changed();
            return;
        }
        if (AlpakaStyle.inside(lx, ly, PAD, BUTTON_Y, PANEL_W - PAD * 2, AlpakaStyle.BUTTON_H)) {
            PhotoModeFeature.takePhoto();
        }
    }

    private void choose(int i) {
        if (settings.tab == 0) {
            PhotoLook look = LOOKS[i];
            if (settings.look == look) return;
            settings.look = look;
        } else {
            PhotoAspect aspect = ASPECTS[i];
            if (settings.aspect == aspect) return;
            settings.aspect = aspect;
        }
        PhotoModeFeature.changed();
        AlpakaStyle.click();
    }

    /** The slider row under the point, if it can be used now. */
    private PhotoSettings.Slider sliderAt(double lx, double ly) {
        if (lx < PAD || lx >= PANEL_W - PAD || ly < SLIDERS_Y) return null;
        int row = (int) ((ly - SLIDERS_Y) / SLIDER_H);
        PhotoSettings.Slider[] sliders = SLIDERS[settings.tab];
        if (row < 0 || row >= sliders.length) return null;
        return enabled(sliders[row]) ? sliders[row] : null;
    }

    private void setFromMouse(PhotoSettings.Slider slider, double lx) {
        double trackX = PAD + 4;
        double trackW = PANEL_W - PAD * 2 - 8;
        slider.setNorm(settings, (lx - trackX) / trackW);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggedSlider != null) {
            layout();
            setFromMouse(draggedSlider, localX(event.x()));
            PhotoModeFeature.changed();
            wake();
            return true;
        }
        if (turningButton >= 0 && event.button() == turningButton) {
            turn(dx, dy);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggedSlider != null && event.button() == MouseButtons.LEFT) {
            draggedSlider = null;
            return true;
        }
        if (turningButton >= 0 && event.button() == turningButton) {
            turningButton = -1;
            wake();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        layout();
        double lx = localX(mouseX);
        double ly = localY(mouseY);
        wake();
        if (scrollY == 0.0 || !insidePanel(lx, ly) || alpha < CLICK_ALPHA) return false;
        PhotoSettings.Slider slider = sliderAt(lx, ly);
        if (slider != null) {
            slider.nudge(settings, scrollY > 0 ? 1 : -1);
            PhotoModeFeature.changed();
        } else if (ly >= CHOICES_Y && ly < CHOICES_Y + CHOICE_H) {
            int count = choiceCount();
            int current = settings.tab == 0 ? settings.look.ordinal() : settings.aspect.ordinal();
            int next = Math.max(0, Math.min(count - 1, current + (scrollY > 0 ? -1 : 1)));
            if (next != current) choose(next);
        }
        return true;
    }

    /**
     * Turns the player's head by a drag of {@code dx}, {@code dy} GUI units, exactly as far as the
     * same mouse movement turns it in the game: back to screen pixels, then the game's sensitivity
     * curve and invert options. Pitch stays within the game's limits; that is up to turn().
     */
    private void turn(double dx, double dy) {
        LocalPlayer player = minecraft.player;
        if (player == null) return;
        Window window = minecraft.getWindow();
        double rawX = dx * window.getScreenWidth() / Math.max(1, window.getGuiScaledWidth());
        double rawY = dy * window.getScreenHeight() / Math.max(1, window.getGuiScaledHeight());
        double ss = minecraft.options.sensitivity().get() * 0.6 + 0.2;
        double sensitivity = ss * ss * ss;
        // Vanilla drops the factor of 8 while looking through a spyglass in first person.
        if (!(minecraft.options.getCameraType().isFirstPerson() && player.isScoping())) sensitivity *= 8.0;
        double xo = rawX * sensitivity;
        double yo = rawY * sensitivity;
        if (minecraft.options.invertMouseX().get()) xo = -xo;
        if (minecraft.options.invertMouseY().get()) yo = -yo;
        player.turn(xo, yo);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        wake();
        if (event.isEscape() || (PhotoModeFeature.PHOTO_KEY != null && PhotoModeFeature.PHOTO_KEY.matches(event))) {
            onClose();
            return true;
        }
        if (event.key() == InputConstants.KEY_SPACE) {
            PhotoModeFeature.takePhoto();
            return true;
        }
        if (minecraft.options.keyTogglePerspective.matches(event)) {
            cyclePerspective();
            return true;
        }
        if (event.key() == InputConstants.KEY_TAB) {
            settings.tab = settings.tab == 0 ? 1 : 0;
            return true;
        }
        return super.keyPressed(event);
    }

    /** F5, as the game handles it: the next perspective, and the spectator's mob view only in first person. */
    private void cyclePerspective() {
        CameraType previous = minecraft.options.getCameraType();
        minecraft.options.setCameraType(previous.cycle());
        boolean firstPerson = minecraft.options.getCameraType().isFirstPerson();
        if (previous.isFirstPerson() != firstPerson) {
            minecraft.gameRenderer.checkEntityPostEffect(firstPerson ? minecraft.getCameraEntity() : null);
        }
    }
}
