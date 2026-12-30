package net.alpaka.addons.features.dopamine;

import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.HudPanel;
import net.alpaka.addons.client.hud.VisiblePlacement;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.wheel.WheelMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws the combo: the count and the rank on a panel with the time left as a bar under them, and the
 * feed under it. Milestones, a new best and a rank take over the panel's small line for a moment
 * and throw confetti; while a pickaxe ability runs, a rainbow goes round the panel.
 */
public final class MiningComboHud {

    /** The panel, in the HUD's own pixels. The feed hangs under it. */
    static final int WIDTH = 112;
    static final int HEIGHT = 43;

    private static final int PAD = 7;
    private static final int BIG_Y = 5;
    private static final float BIG_SCALE = 2.0f;
    private static final int SMALL_Y = 26;
    private static final int BAR_Y = 37;
    private static final int BAR_H = 2;
    private static final int RANK_BAR_W = 34;
    private static final int RANK_BAR_Y = 22;

    private static final int FEED_GAP = 5;
    private static final int FEED_LINE = 10;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int TRACK = 0x40FFFFFF;

    private static final long BUMP_MS = 160;
    private static final long RANK_WORD_MS = 1_200;
    private static final long CELEBRATE_MS = 1_800;

    private static final RandomSource RANDOM = RandomSource.create();

    private static final class Confetti {
        float x, y, vx, vy;
        final float size = 1.2f + RANDOM.nextFloat() * 1.4f;
        final float spin = (RANDOM.nextFloat() - 0.5f) * 16f;
        final int rgb = CoinBursts.rainbow(RANDOM.nextFloat());
        final long bornAt;

        Confetti(long now) {
            bornAt = now;
            x = PAD + RANDOM.nextFloat() * (WIDTH - 2 * PAD);
            y = HEIGHT / 2f;
            vx = (x - WIDTH / 2f) * 1.4f + (RANDOM.nextFloat() - 0.5f) * 60f;
            vy = -40f - RANDOM.nextFloat() * 70f;
        }
    }

    private static final long CONFETTI_MS = 1_100;
    private static final List<Confetti> CONFETTI = new ArrayList<>();

    private static String message;
    private static int messageColor;
    private static long messageUntil;
    private static int rankShown;
    private static long rankAt;
    private static long lastFrameNs;

    private static WheelMesh mesh;
    private static float meshFeather;

    private MiningComboHud() {
    }

    static void rankUp(int rank) {
        long now = Util.getMillis();
        rankAt = now;
        rankShown = rank;
        // A milestone's message is the bigger news.
        if (message != null && now < messageUntil && messageColor == 0) return;
        message = MiningCombo.RANK_WORDS[rank] + "!";
        messageColor = MiningCombo.RANK_COLORS[rank];
        messageUntil = now + RANK_WORD_MS;
    }

    static void celebrate(String text) {
        long now = Util.getMillis();
        message = text;
        messageColor = 0;
        messageUntil = now + CELEBRATE_MS;
        CONFETTI.clear();
        for (int i = 0; i < 28; i++) CONFETTI.add(new Confetti(now));
    }

    public static void render(GuiGraphicsExtractor graphics) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        long now = Util.getMillis();
        MiningCombo preview = DopaminePreview.combo(now);
        if (preview == null && !(cfg.dopamineMiningEnabled && cfg.dopamineComboHud)) return;
        MiningCombo combo = preview != null ? preview : DopamineMining.COMBO;
        if (combo.count() == 0 && combo.endedCount(now) == 0) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return;
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return;

        VisiblePlacement placement = MiningComboHudElement.INSTANCE.visiblePlacement(
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        int efficiency = preview != null ? 97 : DopamineMining.RHYTHM.efficiency(now);
        long timeout = preview != null ? 3_000 : DopamineMining.timeoutMs();
        boolean ability = preview != null ? preview.count() > 30 : DopamineMining.abilityRunning(now);
        draw(graphics, placement.getAnchorX(), placement.getAnchorY(), cfg.dopamineHudScale, combo, efficiency, timeout,
                ability, now);
    }

    /** The HUD with sample values, for the editor. */
    static void renderSample(GuiGraphicsExtractor graphics, int x, int y, float scale) {
        long now = Util.getMillis();
        draw(graphics, x, y, scale, sample(now), 96, 10_000, false, now);
    }

    /** A combo of a few blocks that never ages, built again only for the clock's sake. */
    private static MiningCombo sample(long now) {
        MiningCombo combo = new MiningCombo(new MiningCombo.Listener() {
            @Override public void rankUp(int rank) { }
            @Override public void milestone(int count) { }
            @Override public void newBest(int count) { }
        });
        long at = now - 3_000 + 1_500;
        for (int i = 0; i < 24; i++) combo.broke(new MiningRhythm.Break(MiningRhythm.Grade.PERFECT, i % 2 == 0), 0, at);
        combo.spread("SPREAD", 0, at);
        combo.pristine(2, at);
        return combo;
    }

    private static void draw(GuiGraphicsExtractor graphics, int x, int y, float scale, MiningCombo combo, int efficiency,
                             long timeout, boolean ability, long now) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        Font font = Minecraft.getInstance().font;
        boolean running = combo.count() > 0;
        float opacity = running ? 1f : combo.endedFade(now);
        int count = running ? combo.count() : combo.endedCount(now);
        if (opacity <= 0.04f) return;
        boolean smooth = cfg.smoothOn(cfg.dopamineSmoothFont);

        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);

        if (cfg.blurOn(cfg.dopamineBlur)) {
            HudPanel.submit(graphics, 0, 0, WIDTH, HEIGHT, scale, HudPanel.TINT, opacity);
        }

        int rank = combo.rank();
        int rankColor = running ? MiningCombo.RANK_COLORS[rank] : GRAY;
        WheelMesh m = mesh(scale);
        if (running) {
            float left = combo.timeLeft(timeout, now);
            bar(m, PAD, BAR_Y, WIDTH - 2 * PAD, BAR_H, left, left < 0.25f ? 0xFFFF5555 : rankColor);
            if (cfg.dopamineShowRank) {
                bar(m, WIDTH - PAD - RANK_BAR_W, RANK_BAR_Y, RANK_BAR_W, 1, combo.rankProgress(), rankColor);
            }
            if (ability || combo.beatBest()) rainbowFrame(m, now);
        }
        confetti(m, now);
        m.submit(graphics);

        // The count jumps with every block.
        float bump = running ? 1f - Math.clamp((now - combo.lastHitAt()) / (float) BUMP_MS, 0f, 1f) : 0f;
        big(graphics, font, component(count + "x", smooth), PAD, BIG_Y, BIG_SCALE * (1f + 0.18f * bump), false,
                alpha(running ? WHITE : GRAY, opacity));
        if (running && cfg.dopamineShowRank) {
            float grown = rank == rankShown ? 1f - Math.clamp((now - rankAt) / 260f, 0f, 1f) : 0f;
            big(graphics, font, component(MiningCombo.RANKS[rank], smooth), WIDTH - PAD, BIG_Y, BIG_SCALE * (1f + 0.4f * grown),
                    true, rankColor);
        }

        if (running && message != null && now < messageUntil) {
            int color = messageColor != 0 ? messageColor : 0xFF000000 | CoinBursts.rainbow(now / 1400.0);
            graphics.text(font, component(message, smooth), PAD, SMALL_Y, color, HudPanel.TEXT_SHADOW);
        } else if (cfg.dopamineShowBest) {
            int best = Math.max(cfg.dopamineBestCombo, running ? combo.count() : count);
            graphics.text(font, component("Best " + best, smooth), PAD, SMALL_Y, alpha(GRAY, opacity), HudPanel.TEXT_SHADOW);
        }
        if (running && cfg.dopamineShowEfficiency && efficiency >= 0) {
            Component text = component(efficiency + "%", smooth);
            int color = efficiency >= 90 ? 0xFF55FF55 : efficiency >= 70 ? 0xFFFFAA00 : 0xFFFF5555;
            graphics.text(font, text, WIDTH - PAD - width(font, text), SMALL_Y, color, HudPanel.TEXT_SHADOW);
        }
        if (cfg.dopamineShowFeed) feed(graphics, font, combo, y, scale, smooth, now);
        pose.popMatrix();
    }

    /** Under the panel, or over it in the lower half of the screen. */
    private static void feed(GuiGraphicsExtractor graphics, Font font, MiningCombo combo, int y, float scale, boolean smooth, long now) {
        boolean above = y + HEIGHT * scale / 2 > graphics.guiHeight() / 2f;
        int row = 0;
        for (MiningCombo.FeedLine line : combo.feed()) {
            float in = Math.clamp((now - line.bornAt) / 140f, 0f, 1f);
            float out = Math.clamp((MiningCombo.FEED_MS - (now - line.at)) / 500f, 0f, 1f);
            float opacity = in * out;
            int lineY = above ? -FEED_GAP - ++row * FEED_LINE + 1 : HEIGHT + FEED_GAP + row++ * FEED_LINE;
            if (opacity <= 0.04f) continue;
            float slide = (1f - in) * (1f - in) * -8f;
            Component text = component(line.count > 1 ? line.text + " x" + line.count : line.text, smooth);
            float lineX = PAD + slide;
            // White for a moment whenever it counts up.
            float flash = 1f - Math.clamp((now - line.at) / 200f, 0f, 1f);
            graphics.pose().pushMatrix();
            graphics.pose().translate(lineX, lineY);
            graphics.text(font, text, 0, 0, alpha(ARGB.srgbLerp(flash * 0.7f, line.color, WHITE), opacity), HudPanel.TEXT_SHADOW);
            graphics.pose().popMatrix();
        }
    }

    /** Text at a scale of its own that grows from the middle of its line, from the left edge or up to the right one. */
    private static void big(GuiGraphicsExtractor graphics, Font font, Component text, float x, float y, float scale, boolean right, int color) {
        var pose = graphics.pose();
        pose.pushMatrix();
        // Seven pixels of a glyph's height are drawn; growing keeps their middle in place.
        pose.translate(x, y + 3.5f * BIG_SCALE);
        pose.scale(scale, scale);
        pose.translate(right ? -width(font, text) : 0, -3.5f);
        graphics.text(font, text, 0, 0, color, HudPanel.TEXT_SHADOW);
        pose.popMatrix();
    }

    private static void bar(WheelMesh m, float x, float y, float w, float h, float share, int color) {
        m.convexQuad(x, y, x + w, y, x + w, y + h, x, y + h, TRACK);
        if (share > 0) m.convexQuad(x, y, x + w * share, y, x + w * share, y + h, x, y + h, color);
    }

    /** A rainbow running round the panel's edge. */
    private static void rainbowFrame(WheelMesh m, long now) {
        float r = HudPanel.RADIUS;
        float length = 2 * (WIDTH + HEIGHT);
        float px = r, py = 0;
        float walked = 0;
        // Along each side in short steps, then round its corner.
        for (int side = 0; side < 4; side++) {
            float sideLength = (side % 2 == 0 ? WIDTH : HEIGHT) - 2 * r;
            int straight = Math.max(1, Math.round(sideLength / 5f));
            for (int i = 1; i <= straight + 4; i++) {
                float qx, qy;
                if (i <= straight) {
                    float along = r + sideLength * i / straight;
                    qx = switch (side) { case 0 -> along; case 1 -> WIDTH; case 2 -> WIDTH - along; default -> 0; };
                    qy = switch (side) { case 0 -> 0; case 1 -> along; case 2 -> HEIGHT; default -> HEIGHT - along; };
                } else {
                    float angle = (side - 1) * Mth.HALF_PI + Mth.HALF_PI * (i - straight) / 4f;
                    float cx = side == 0 || side == 1 ? WIDTH - r : r;
                    float cy = side == 1 || side == 2 ? HEIGHT - r : r;
                    qx = cx + r * Mth.cos(angle);
                    qy = cy + r * Mth.sin(angle);
                }
                float dx = qx - px, dy = qy - py;
                float step = Mth.sqrt(dx * dx + dy * dy);
                if (step > 0.01f) {
                    int c0 = 0xFF000000 | CoinBursts.rainbow(walked / length - now / 1600.0);
                    int c1 = 0xFF000000 | CoinBursts.rainbow((walked + step) / length - now / 1600.0);
                    float ox = -dy / step * 0.6f, oy = dx / step * 0.6f;
                    m.quad(px - ox, py - oy, c0, qx - ox, qy - oy, c1, qx + ox, qy + oy, c1, px + ox, py + oy, c0);
                    walked += step;
                }
                px = qx;
                py = qy;
            }
        }
    }

    private static void confetti(WheelMesh m, long now) {
        long ns = Util.getNanos();
        float dt = Math.min(0.05f, (ns - lastFrameNs) / 1e9f);
        lastFrameNs = ns;
        if (CONFETTI.isEmpty()) return;
        CONFETTI.removeIf(c -> now - c.bornAt > CONFETTI_MS);
        for (Confetti c : CONFETTI) {
            c.vy += 190f * dt;
            c.vx *= 1f - 1.2f * dt;
            c.x += c.vx * dt;
            c.y += c.vy * dt;
            float age = (now - c.bornAt) / 1000f;
            float fade = Math.clamp((CONFETTI_MS / 1000f - age) / 0.4f, 0f, 1f);
            // A piece of paper turning over: its width comes and goes.
            float a = c.spin * age;
            float w = c.size * (0.35f + 0.65f * Math.abs(Mth.cos(a * 1.7f)));
            float ca = Mth.cos(a), sa = Mth.sin(a);
            float ux = ca * w, uy = sa * w, vx = -sa * c.size, vy = ca * c.size;
            m.convexQuad(c.x - ux - vx, c.y - uy - vy, c.x + ux - vx, c.y + uy - vy,
                    c.x + ux + vx, c.y + uy + vy, c.x - ux + vx, c.y - uy + vy, ARGB.color((int) (255 * fade), c.rgb));
        }
    }

    private static WheelMesh mesh(float scale) {
        float feather = 1f / (Math.max(1, Minecraft.getInstance().getWindow().getGuiScale()) * scale);
        if (mesh == null || meshFeather != feather) {
            mesh = new WheelMesh(feather);
            meshFeather = feather;
        }
        mesh.reset();
        return mesh;
    }

    private static int alpha(int color, float opacity) {
        return ARGB.color(Math.round((color >>> 24) * opacity), color);
    }

    // ------------------------------------------------------------------ text, kept between frames

    private static final int TEXTS_KEPT = 96;
    private static final Map<String, Component> TEXTS = new HashMap<>();
    private static final Map<Component, Integer> WIDTHS = new java.util.IdentityHashMap<>();
    private static Style textStyle;
    private static int textGeneration;

    private static Component component(String text, boolean smooth) {
        Style style = smooth ? GuiFont.style() : Style.EMPTY;
        // The count makes a new text with every block, so the lot is dropped now and then.
        if (!style.equals(textStyle) || textGeneration != AlpakaStyle.fontGeneration || TEXTS.size() > TEXTS_KEPT) {
            TEXTS.clear();
            WIDTHS.clear();
            textStyle = style;
            textGeneration = AlpakaStyle.fontGeneration;
        }
        return TEXTS.computeIfAbsent(text, t -> HudPanel.text(Component.literal(t), smooth));
    }

    private static int width(Font font, Component text) {
        return WIDTHS.computeIfAbsent(text, font::width);
    }
}
