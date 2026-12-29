package net.alpaka.addons.features.performance;

import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.HudPanel;
import net.alpaka.addons.client.hud.VisiblePlacement;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.worldage.WorldClockTracker;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The server's day, the frame rate, the ping and the server's tick rate on the HUD: on one line, or
 * one under the other with Vertical Layout on.
 */
public final class PerformanceHudRenderer {
    private static final int LABEL = 0xFFAAAAAA;
    private static final int GOOD = 0xFF55FF55;
    private static final int FAIR = 0xFFFFAA00;
    private static final int POOR = 0xFFFF5555;
    private static final int UNKNOWN = 0xFF777777;

    private static final int TEXT_HEIGHT = 9;
    /** From one line to the next in the vertical layout, as on the slayer HUD. */
    private static final int LINE_HEIGHT = 10;

    /**
     * The drawn lines (a single one unless the layout is vertical), kept between frames. Their numbers
     * change about once a second at most, so they are rebuilt only when one of them, the parts shown,
     * the layout or the font does; the box is measured from them.
     */
    private static long cachedDay = Long.MIN_VALUE;
    private static int cachedFps = Integer.MIN_VALUE;
    private static int cachedPing = Integer.MIN_VALUE;
    private static int cachedTenthTps = Integer.MIN_VALUE;
    private static int cachedParts = -1;
    private static Style cachedStyle = null;
    private static List<Component> cachedLines = null;

    /** The values of the four parts, in the order they are drawn, each rolling when it changes. */
    private static final RollingValue DAY = new RollingValue();
    private static final RollingValue FPS = new RollingValue();
    private static final RollingValue PING = new RollingValue();
    private static final RollingValue TPS = new RollingValue();
    private static final ShownTps SHOWN_TPS = new ShownTps();

    private PerformanceHudRenderer() {}

    private static List<Component> lines() {
        AlpakaConfig cfg = AlpakaConfig.instance;
        int parts = (cfg.performanceHudShowFps ? 1 : 0) | (cfg.performanceHudShowPing ? 2 : 0) | (cfg.performanceHudShowTps ? 4 : 0)
                | (cfg.performanceHudShowDay ? 8 : 0) | (cfg.performanceHudVertical ? VERTICAL : 0);
        long day = cfg.performanceHudShowDay ? worldDay() : 0L;
        int fps = cfg.performanceHudShowFps ? PerformanceStats.fps() : 0;
        int ping = cfg.performanceHudShowPing ? PerformanceStats.pingMs() : 0;
        float tps = cfg.performanceHudShowTps ? PerformanceStats.tps() : 0.0f;
        int tenthTps = SHOWN_TPS.update(TpsEstimator.shownTenths(tps), Util.getMillis());
        boolean smooth = cfg.smoothOn(cfg.performanceHudSmoothFont);
        Style style = smooth ? GuiFont.style() : Style.EMPTY;

        if (cachedLines == null || parts != cachedParts || day != cachedDay || fps != cachedFps || ping != cachedPing
                || tenthTps != cachedTenthTps || !style.equals(cachedStyle)) {
            cachedParts = parts;
            cachedDay = day;
            cachedFps = fps;
            cachedPing = ping;
            cachedTenthTps = tenthTps;
            cachedStyle = style;
            List<Component> lines = new ArrayList<>();
            for (Component line : build(parts, day, fps, ping, tenthTps)) lines.add(HudPanel.text(line, smooth));
            cachedLines = lines;
        }
        return cachedLines;
    }

    /** The bit for the vertical layout, next to those of the four parts shown. */
    private static final int VERTICAL = 16;

    private static List<MutableComponent> build(int parts, long day, int fps, int ping, int tenthTps) {
        long now = Util.getMillis();
        boolean vertical = (parts & VERTICAL) != 0;
        List<MutableComponent> lines = new ArrayList<>();
        if ((parts & 8) != 0) {
            if (day == WorldClockTracker.UNKNOWN_DAY) part(lines, vertical, "Day ", DAY, "--", UNKNOWN, Double.NaN, now);
            else part(lines, vertical, "Day ", DAY, Long.toString(day), dayColor(day), day, now);
        }
        if ((parts & 1) != 0) {
            part(lines, vertical, "FPS ", FPS, Integer.toString(fps), fps >= 60 ? GOOD : fps >= 30 ? FAIR : POOR, fps, now);
        }
        if ((parts & 2) != 0) {
            if (ping < 0) part(lines, vertical, "Ping ", PING, "--", UNKNOWN, Double.NaN, now);
            else part(lines, vertical, "Ping ", PING, ping + "ms", ping <= 150 ? GOOD : ping <= 250 ? FAIR : POOR, ping, now);
        }
        if ((parts & 4) != 0) {
            if (tenthTps < 0) part(lines, vertical, "TPS ", TPS, "--", UNKNOWN, Double.NaN, now);
            else part(lines, vertical, "TPS ", TPS, String.format(Locale.ROOT, "%.1f", tenthTps / 10.0f),
                    tenthTps >= 180 ? GOOD : tenthTps >= 150 ? FAIR : POOR, tenthTps, now);
        }
        return lines;
    }

    /** The server's day, or {@link WorldClockTracker#UNKNOWN_DAY}; see {@link WorldClockTracker}. */
    private static long worldDay() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? WorldClockTracker.UNKNOWN_DAY : WorldClockTracker.getDay(mc.level);
    }

    /** Green below day 25, orange to 30, red above. */
    private static int dayColor(long day) {
        return day > 30 ? POOR : day >= 25 ? FAIR : GOOD;
    }

    /** Adds a part: on a line of its own in the vertical layout, else at the end of the only line. */
    private static void part(List<MutableComponent> lines, boolean vertical, String label, RollingValue rolling,
                             String value, int color, double number, long now) {
        rolling.set(value, color, number, now);
        MutableComponent line;
        if (vertical || lines.isEmpty()) {
            line = Component.empty();
            lines.add(line);
        } else {
            line = lines.getFirst();
            line.append(Component.literal("  "));
        }
        line.append(Component.literal(label).withColor(LABEL));
        line.append(Component.literal(value).withColor(color));
    }

    /**
     * Draws the HUD part by part while a value is still rolling, if Animate Changes is on. Outside a roll the cached lines
     * are drawn in one go, so the HUD costs nothing extra between changes.
     */
    private static boolean drawRolling(GuiGraphicsExtractor graphics, Font font, Style style, boolean shadow) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        long now = Util.getMillis();
        if (!cfg.performanceHudAnimate) return false;
        if (!(cfg.performanceHudShowDay && DAY.animating(now) || cfg.performanceHudShowFps && FPS.animating(now)
                || cfg.performanceHudShowPing && PING.animating(now) || cfg.performanceHudShowTps && TPS.animating(now))) {
            return false;
        }
        float x = 0.0f;
        boolean first = true;
        if (cfg.performanceHudShowDay) { x = drawPart(graphics, font, style, shadow, x, first, "Day ", DAY, now); first = false; }
        if (cfg.performanceHudShowFps) { x = drawPart(graphics, font, style, shadow, x, first, "FPS ", FPS, now); first = false; }
        if (cfg.performanceHudShowPing) { x = drawPart(graphics, font, style, shadow, x, first, "Ping ", PING, now); first = false; }
        if (cfg.performanceHudShowTps) drawPart(graphics, font, style, shadow, x, first, "TPS ", TPS, now);
        return true;
    }

    /**
     * Draws one part and returns where the next one starts on the line. In the vertical layout that is
     * the left edge again, and the pose moves down a line; the caller restores it.
     */
    private static float drawPart(GuiGraphicsExtractor graphics, Font font, Style style, boolean shadow, float x,
                                  boolean first, String label, RollingValue rolling, long now) {
        boolean vertical = AlpakaConfig.instance.performanceHudVertical;
        if (vertical && !first) graphics.pose().translate(0.0f, LINE_HEIGHT);
        String text = first || vertical ? label : SPACED.computeIfAbsent(label, l -> "  " + l);
        x += RollingValue.label(graphics, font, text, style, LABEL, x, shadow);
        float width = rolling.draw(graphics, font, style, x, now, shadow);
        return vertical ? 0.0f : x + width;
    }

    /** "  FPS " and the like, built once rather than on every frame of a roll. */
    private static final java.util.Map<String, String> SPACED = new java.util.HashMap<>();

    private static boolean anyPartShown() {
        AlpakaConfig cfg = AlpakaConfig.instance;
        return cfg.performanceHudShowDay || cfg.performanceHudShowFps || cfg.performanceHudShowPing || cfg.performanceHudShowTps;
    }

    public static void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (!cfg.performanceHudEnabled || !anyPartShown()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return;
        // Hidden in menus, as the other HUDs are; the chat screen keeps it.
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return;

        PerformanceStats.markShown();
        int screenWidth = mc.getWindow().getGuiScaledWidth();
        int screenHeight = mc.getWindow().getGuiScaledHeight();
        VisiblePlacement placement = PerformanceHudElement.INSTANCE.visiblePlacement(screenWidth, screenHeight);
        renderHud(graphics, placement.getAnchorX(), placement.getAnchorY(), cfg.performanceHudScale);
    }

    public static void renderHud(GuiGraphicsExtractor graphics, int x, int y, float scale) {
        Font font = Minecraft.getInstance().font;
        if (font == null || !anyPartShown()) return;

        List<Component> lines = lines();
        graphics.pose().pushMatrix();
        graphics.pose().translate((float) x, (float) y);
        graphics.pose().scale(scale, scale);
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (cfg.blurOn(cfg.performanceHudBlur)) {
            HudPanel.aroundText(graphics, width(font, lines), height(lines.size()), scale);
        }
        Style style = cfg.smoothOn(cfg.performanceHudSmoothFont) ? GuiFont.style() : Style.EMPTY;
        if (!drawRolling(graphics, font, style, HudPanel.TEXT_SHADOW)) {
            for (int i = 0; i < lines.size(); i++) {
                graphics.text(font, lines.get(i), 0, i * LINE_HEIGHT, 0xFFFFFFFF, HudPanel.TEXT_SHADOW);
            }
        }
        graphics.pose().popMatrix();
    }

    /**
     * The widest line's width, measured once per set of lines: they are cached and rebuilt only when a
     * number changes, but would be measured again every frame (twice with blur on).
     */
    private static int width(Font font, List<Component> lines) {
        if (lines != widthOf || font != widthFont || widthGeneration != net.alpaka.addons.client.gui.AlpakaStyle.fontGeneration) {
            widthOf = lines;
            widthFont = font;
            widthGeneration = net.alpaka.addons.client.gui.AlpakaStyle.fontGeneration;
            measuredWidth = 0;
            for (Component line : lines) measuredWidth = Math.max(measuredWidth, font.width(line));
        }
        return measuredWidth;
    }

    private static List<Component> widthOf;
    private static Font widthFont;
    private static int widthGeneration;
    private static int measuredWidth;

    public static int getWidth(Font font, float scale) {
        return anyPartShown() ? (int) Math.ceil(width(font, lines()) * scale) : 0;
    }

    public static int getHeight(float scale) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        int lines = !cfg.performanceHudVertical ? 1
                : (cfg.performanceHudShowDay ? 1 : 0) + (cfg.performanceHudShowFps ? 1 : 0)
                + (cfg.performanceHudShowPing ? 1 : 0) + (cfg.performanceHudShowTps ? 1 : 0);
        return (int) Math.ceil(height(Math.max(1, lines)) * scale);
    }

    /** The height of that many lines, without the gap under the last one. */
    private static int height(int lines) {
        return (lines - 1) * LINE_HEIGHT + TEXT_HEIGHT;
    }
}
