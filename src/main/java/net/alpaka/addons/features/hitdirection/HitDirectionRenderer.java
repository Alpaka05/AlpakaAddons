package net.alpaka.addons.features.hitdirection;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.wheel.WheelMesh;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

import java.util.List;

/**
 * Draws Hit Direction's arcs on a ring around the crosshair.
 *
 * Each hit is a crescent: its inner edge lies on the ring, its outer edge swells toward the middle
 * into a small arrowhead pointing out at the attacker, and both ends taper and fade to nothing. It
 * slides in from outside the ring with a short swell, as if the hit were arriving, holds, and fades
 * out while drawing in a little. A soft dark shadow lies under it so it reads on snow and sky too.
 * How hard the hit was sets how long, thick and opaque the crescent is.
 *
 * The angle is worked out every frame from the camera's yaw, so an arc turns with the view while it
 * shows. The shapes are quads whose edges fade out over one screen pixel ({@link WheelMesh}), so
 * there are no stair steps at any GUI scale or angle.
 */
final class HitDirectionRenderer {

    /** The default ring radius, at which the arcs have their base size. */
    private static final float BASE_RADIUS = 42.0f;

    /** How far outside the ring, in GUI pixels at the base size, an arc starts its slide. */
    private static final float SLIDE_DISTANCE = 9.0f;

    /** The shadow's opacity next to the arc's, and the share of the arc's color left in it. */
    private static final float SHADOW_ALPHA = 0.4f;
    private static final float SHADOW_BRIGHTNESS = 0.18f;

    /** Per arc and frame: angle, radius, half span, thickness, tip, opacity. */
    private static final int FIELDS = 6;
    private static final float[] ARCS = new float[16 * FIELDS];

    private static WheelMesh mesh;
    private static int meshScale;
    private static long lastFrameMs;

    private HitDirectionRenderer() {
    }

    static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        List<HitIndicator> indicators = HitDirectionFeature.indicators();
        if (indicators.isEmpty() || !AlpakaConfig.instance.hitDirectionEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gui.hud.isHidden()) return;

        long now = Util.getMillis();
        float frameMs = Mth.clamp(now - lastFrameMs, 0L, 100L);
        lastFrameMs = now;

        int scale = (int) Math.max(1, mc.getWindow().getGuiScale());
        if (mesh == null || meshScale != scale) {
            mesh = new WheelMesh(1.0f / scale);
            meshScale = scale;
        }
        mesh.reset();

        float partial = deltaTracker.getGameTimeDeltaPartialTick(true);
        double px = Mth.lerp(partial, player.xo, player.getX());
        double pz = Mth.lerp(partial, player.zo, player.getZ());
        float yaw = mc.gameRenderer.mainCamera().yRot();

        AlpakaConfig cfg = AlpakaConfig.instance;
        int color = cfg.hitDirectionColor;
        float colorAlpha = (color >>> 24) / 255.0f;
        float radius = Mth.clamp(cfg.hitDirectionRadius, 16.0f, 120.0f);
        // Bigger rings get somewhat bolder arcs, so they keep their weight without turning heavy.
        float size = (float) Math.sqrt(Mth.clamp(radius / BASE_RADIUS, 0.6f, 2.0f));
        long duration = HitDirectionFeature.durationMs();
        // The middle of vanilla's crosshair, which sits on whole pixels: half a pixel off the
        // screen's middle on an even width.
        float cx = (graphics.guiWidth() - 15) / 2 + 7.5f;
        float cy = (graphics.guiHeight() - 15) / 2 + 7.5f;

        int count = 0;
        for (HitIndicator indicator : indicators) {
            if (count * FIELDS >= ARCS.length) break;
            long age = now - indicator.bornMs;
            float opacity = HitDirectionMath.opacity(age, duration);
            if (opacity <= 0.003f) continue;

            if (indicator.shownStrength < 0.0f) {
                indicator.shownStrength = indicator.strength;
            } else {
                indicator.shownStrength += (indicator.strength - indicator.shownStrength) * (1.0f - (float) Math.exp(-frameMs / 70.0f));
            }
            float strength = indicator.shownStrength;

            double dx = indicator.sourceX - px;
            double dz = indicator.sourceZ - pz;
            double angle = dx * dx + dz * dz < 0.09 && !Double.isNaN(indicator.lastAngle)
                    ? indicator.lastAngle : HitDirectionMath.ringAngle(dx, dz, yaw);
            indicator.lastAngle = angle;

            int k = count++ * FIELDS;
            // WheelMesh measures angles from the right, clockwise; the ring's 0 is at the top.
            ARCS[k] = (float) Math.toRadians(angle - 90.0);
            ARCS[k + 1] = radius + SLIDE_DISTANCE * size * HitDirectionMath.slide(age);
            ARCS[k + 2] = (float) Math.toRadians(17.0f + 13.0f * strength) * HitDirectionMath.spanScale(age, duration);
            ARCS[k + 3] = (2.2f + 1.6f * strength) * size * HitDirectionMath.thicknessScale(age);
            ARCS[k + 4] = (0.9f + 1.1f * strength) * size;
            ARCS[k + 5] = opacity * (0.55f + 0.45f * strength) * colorAlpha;
        }
        if (count == 0) return;

        float feather = 1.0f / scale;
        int shadow = scaleRgb(color, SHADOW_BRIGHTNESS);
        // All shadows first, then all arcs, so no arc's shadow lies over another arc.
        for (int i = 0; i < count; i++) {
            int k = i * FIELDS;
            crescent(cx, cy, ARCS[k], ARCS[k + 1], ARCS[k + 2], ARCS[k + 3], ARCS[k + 4],
                    shadow, ARCS[k + 5] * SHADOW_ALPHA, 2.4f * size, true, scale);
        }
        for (int i = 0; i < count; i++) {
            int k = i * FIELDS;
            crescent(cx, cy, ARCS[k], ARCS[k + 1], ARCS[k + 2], ARCS[k + 3], ARCS[k + 4],
                    color, ARCS[k + 5], feather, false, scale);
        }
        mesh.submit(graphics);
    }

    /**
     * One crescent around (cx, cy), as columns across the arc, each column four points out from the
     * ring: where the inner edge starts to show, the body's inner and outer side, where the outer
     * edge has faded out.
     *
     * For the arc itself ({@code halo} false) the edges fade over {@code soft}, one screen pixel,
     * centered on the edge; where the crescent is thinner than that, toward the tips, it becomes a
     * hairline that fades with its thickness. For the shadow the fade lies wholly outside the edges,
     * {@code soft} wide, a soft rim around the arc.
     */
    private static void crescent(float cx, float cy, float angle, float radius, float halfSpan, float thickness,
                                 float tip, int rgb, float alpha, float soft, boolean halo, int scale) {
        if (alpha <= 0.0f || halfSpan <= 0.0f) return;
        // A column about every two screen pixels along the outer edge.
        int steps = Mth.clamp((int) Math.ceil((radius + thickness) * 2.0f * halfSpan * scale / 2.0f), 12, 96);
        int clear = withAlpha(rgb, 0.0f);
        float[] previous = COLUMN_A;
        float[] current = COLUMN_B;
        int previousSolid = clear;
        for (int i = 0; i <= steps; i++) {
            float u = -1.0f + 2.0f * i / steps;
            float a = angle + u * halfSpan;
            float cos = Mth.cos(a);
            float sin = Mth.sin(a);
            float width = thickness * HitDirectionMath.taper(u) + tip * HitDirectionMath.tip(u);
            float body = alpha * HitDirectionMath.endFade(u);
            float inner = radius;
            float outer = radius + width;
            float r0;
            float r1;
            float r2;
            float r3;
            if (halo) {
                r0 = inner - soft;
                r1 = inner;
                r2 = outer;
                r3 = outer + soft;
            } else if (width >= soft) {
                r0 = inner - soft / 2.0f;
                r1 = inner + soft / 2.0f;
                r2 = outer - soft / 2.0f;
                r3 = outer + soft / 2.0f;
            } else {
                float middle = (inner + outer) / 2.0f;
                r0 = middle - soft / 2.0f;
                r1 = middle;
                r2 = middle;
                r3 = middle + soft / 2.0f;
                body *= width / soft;
            }
            current[0] = cx + r0 * cos;
            current[1] = cy + r0 * sin;
            current[2] = cx + r1 * cos;
            current[3] = cy + r1 * sin;
            current[4] = cx + r2 * cos;
            current[5] = cy + r2 * sin;
            current[6] = cx + r3 * cos;
            current[7] = cy + r3 * sin;
            int solid = withAlpha(rgb, body);
            if (i > 0) {
                mesh.quad(previous[0], previous[1], clear, previous[2], previous[3], previousSolid,
                        current[2], current[3], solid, current[0], current[1], clear);
                mesh.quad(previous[2], previous[3], previousSolid, previous[4], previous[5], previousSolid,
                        current[4], current[5], solid, current[2], current[3], solid);
                mesh.quad(previous[4], previous[5], previousSolid, previous[6], previous[7], clear,
                        current[6], current[7], clear, current[4], current[5], solid);
            }
            previousSolid = solid;
            float[] swap = previous;
            previous = current;
            current = swap;
        }
    }

    /** Two neighbouring columns of a crescent: four points across it, x and y each. */
    private static final float[] COLUMN_A = new float[8];
    private static final float[] COLUMN_B = new float[8];

    private static int withAlpha(int rgb, float alpha) {
        int a = Math.round(Mth.clamp(alpha, 0.0f, 1.0f) * 255.0f);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static int scaleRgb(int argb, float factor) {
        int r = Math.round(((argb >> 16) & 0xFF) * factor);
        int g = Math.round(((argb >> 8) & 0xFF) * factor);
        int b = Math.round((argb & 0xFF) * factor);
        return (r << 16) | (g << 8) | b;
    }
}
