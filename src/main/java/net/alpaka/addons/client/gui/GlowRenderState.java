package net.alpaka.addons.client.gui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/**
 * One soft shape of light in the GUI - a glow, a ring, a ray or a sparkle - drawn by
 * {@link AlpakaGuiPipelines#glow()} from a single quad of any shape: the four corners are given in
 * GUI coordinates, so a ray can point any way, and the fragment shader draws the shape from where
 * each corner lies in the shape's own coordinates. No texture, so any number batch into one draw.
 *
 * The corners go round in order: (x0, y0) to (x3, y3), with (u, v) for each.
 */
public record GlowRenderState(
        Matrix3x2fc pose,
        float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3,
        float u0, float v0, float u1, float v1, float u2, float v2, float u3, float v3,
        int shape, int param, int extraX, int extraY, int color, int accentRgb,
        ScreenRectangle bounds
) implements GuiElementRenderState {

    public static final int GLOW = 0;
    public static final int RING = 1;
    public static final int RAY = 2;
    public static final int SPARKLE = 3;
    /**
     * An arc of rainbow bands at the edge of a disc, drawn from the left over the top as far as its
     * parameter in thousandths (0 left, 1000 right); the color only tints it.
     */
    public static final int RAINBOW = 4;
    /** Rotating Catacombs runic magic circle with procedural runes and hexagram seal. */
    public static final int RUNIC_CIRCLE = 6;
    /** Symmetrical layered guardian wings that unfurl and gently flap behind a pet drop. */
    public static final int PET_WINGS = 7;
    /** Curved luminous shooting star / comet tail for valuable drops; {@code accentRgb} is the tail tint. */
    public static final int COMET = 8;
    /** Crisp glowing taming heart particle for pet drops. */
    public static final int HEART = 9;
    /** Enderman slayer: 3D tilted astral gyroscope rings with racing comets (far and near halves). */
    public static final int SLAYER_ORRERY = 10;
    /** Wolf slayer: three jagged glowing claw tears raked diagonally behind the item. */
    public static final int SLAYER_CLAW = 11;
    /** Blaze slayer: 3D swirling abyssal hellfire cyclone erupting from a cracked magma crater (far + near pass). */
    public static final int SLAYER_INFERNO = 12;
    /** Spider slayer: shimmering crimson-silver catenary spiderweb weaving outward with venom dewdrops. */
    public static final int SLAYER_WEB = 13;
    /** Vampire slayer: textured crimson blood moon with lunar craters, scarlet corona and gothic mist. */
    public static final int SLAYER_BLOODMOON = 14;
    /** Zombie slayer: haunted emerald crypt mist & spectral soul aura behind the item. */
    public static final int SLAYER_NECROTIC = 15;
    /** Vampire slayer ambient particle: animated flapping gothic bat silhouette with scarlet rim glow. */
    public static final int BAT = 16;
    /** Zombie slayer ambient particle: rising undulating green spectral ghoul/wraith spirit. */
    public static final int GHOUL = 17;

    /** A glow, ring or sparkle: a square around (cx, cy), reaching out by radius. */
    public static GlowRenderState disc(Matrix3x2fc pose, float cx, float cy, float radius, int shape, int param, int color) {
        return disc(pose, cx, cy, radius, shape, param, 0, 0, color, 0xFFFFFF);
    }

    /** A square sculpted figure around (cx, cy) with animation parameters and a secondary accent color. */
    public static GlowRenderState disc(Matrix3x2fc pose, float cx, float cy, float radius,
                                       int shape, int param, int extraX, int extraY, int color, int accentRgb) {
        float l = cx - radius, r = cx + radius, t = cy - radius, b = cy + radius;
        return new GlowRenderState(pose, l, t, l, b, r, b, r, t,
                -1, -1, -1, 1, 1, 1, 1, -1, shape, param, extraX, extraY, color, accentRgb, boundsOf(pose, l, t, r, b));
    }

    /**
     * A rectangular sculpted figure around (cx, cy), reaching {@code halfW} horizontally and {@code halfH}
     * vertically, with isotropic UV coordinates ({@code u} scaled by {@code halfW / halfH}, {@code v} in -1..1).
     */
    public static GlowRenderState box(Matrix3x2fc pose, float cx, float cy, float halfW, float halfH,
                                      int shape, int param, int extraX, int extraY, int color, int accentRgb) {
        float l = cx - halfW, r = cx + halfW, t = cy - halfH, b = cy + halfH;
        float aspect = halfH > 0.0001f ? halfW / halfH : 1f;
        return new GlowRenderState(pose, l, t, l, b, r, b, r, t,
                -aspect, -1, -aspect, 1, aspect, 1, aspect, -1,
                shape, param, extraX, extraY, color, accentRgb, boundsOf(pose, l, t, r, b));
    }

    /**
     * A glow, ring or sparkle stretched into an ellipse around (cx, cy): {@code rx} along the
     * direction {@code angle} (radians), {@code ry} across it. A glow drawn long and thin is a soft
     * line or a petal.
     */
    public static GlowRenderState ellipse(Matrix3x2fc pose, float cx, float cy, float rx, float ry, float angle,
                                          int shape, int param, int color) {
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float ax = c * rx, ay = s * rx;
        float bx = -s * ry, by = c * ry;
        float x0 = cx - ax - bx, y0 = cy - ay - by;
        float x1 = cx - ax + bx, y1 = cy - ay + by;
        float x2 = cx + ax + bx, y2 = cy + ay + by;
        float x3 = cx + ax - bx, y3 = cy + ay - by;
        float l = Math.min(Math.min(x0, x1), Math.min(x2, x3));
        float r = Math.max(Math.max(x0, x1), Math.max(x2, x3));
        float t = Math.min(Math.min(y0, y1), Math.min(y2, y3));
        float b = Math.max(Math.max(y0, y1), Math.max(y2, y3));
        return new GlowRenderState(pose, x0, y0, x1, y1, x2, y2, x3, y3,
                -1, -1, -1, 1, 1, 1, 1, -1, shape, param, 0, 0, color, 0xFFFFFF, boundsOf(pose, l, t, r, b));
    }

    /**
     * A shooting star / comet tail anchored at its head (hx, hy) moving in unit direction (dx, dy),
     * trailing backward for {@code length} pixels with half-width {@code halfW}. {@code curveParam}
     * bends the tail gently across {@code v} (500 = straight); {@code timeMs} animates tail shimmer.
     */
    public static GlowRenderState comet(Matrix3x2fc pose, float hx, float hy, float dx, float dy,
                                        float length, float halfW, int curveParam, int timeMs,
                                        int color, int accentRgb) {
        float bx = -dx, by = -dy;
        float px = -dy, py = dx;
        float uMin = -0.14f;
        float fx = hx + bx * (uMin * length), fy = hy + by * (uMin * length);
        float ex = hx + bx * length, ey = hy + by * length;
        float x0 = fx - px * halfW, y0 = fy - py * halfW;
        float x1 = fx + px * halfW, y1 = fy + py * halfW;
        float x2 = ex + px * halfW, y2 = ey + py * halfW;
        float x3 = ex - px * halfW, y3 = ey - py * halfW;
        float l = Math.min(Math.min(x0, x1), Math.min(x2, x3));
        float r = Math.max(Math.max(x0, x1), Math.max(x2, x3));
        float t = Math.min(Math.min(y0, y1), Math.min(y2, y3));
        float b = Math.max(Math.max(y0, y1), Math.max(y2, y3));
        return new GlowRenderState(pose, x0, y0, x1, y1, x2, y2, x3, y3,
                uMin, -1, uMin, 1, 1, 1, 1, -1, COMET, curveParam, timeMs, 0, color, accentRgb, boundsOf(pose, l, t, r, b));
    }

    /**
     * A ray from (cx, cy) in the direction (dx, dy), a unit vector: from {@code from} to {@code to}
     * out, {@code width} wide at its root, narrowing to a third of that at its tip.
     */
    public static GlowRenderState ray(Matrix3x2fc pose, float cx, float cy, float dx, float dy,
                                      float from, float to, float width, int color) {
        float px = -dy, py = dx;
        float h0 = width / 2f, h1 = width / 6f;
        float ax = cx + dx * from, ay = cy + dy * from;
        float bx = cx + dx * to, by = cy + dy * to;
        float x0 = ax + px * h0, y0 = ay + py * h0;
        float x1 = ax - px * h0, y1 = ay - py * h0;
        float x2 = bx - px * h1, y2 = by - py * h1;
        float x3 = bx + px * h1, y3 = by + py * h1;
        float l = Math.min(Math.min(x0, x1), Math.min(x2, x3));
        float r = Math.max(Math.max(x0, x1), Math.max(x2, x3));
        float t = Math.min(Math.min(y0, y1), Math.min(y2, y3));
        float b = Math.max(Math.max(y0, y1), Math.max(y2, y3));
        return new GlowRenderState(pose, x0, y0, x1, y1, x2, y2, x3, y3,
                0, 1, 0, -1, 1, -1, 1, 1, RAY, 0, 0, 0, color, 0xFFFFFF, boundsOf(pose, l, t, r, b));
    }

    private static ScreenRectangle boundsOf(Matrix3x2fc pose, float l, float t, float r, float b) {
        int x = (int) Math.floor(l), y = (int) Math.floor(t);
        return new ScreenRectangle(x, y, (int) Math.ceil(r) - x + 1, (int) Math.ceil(b) - y + 1).transformMaxBounds(pose);
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        vertex(consumer, x0, y0, u0, v0);
        vertex(consumer, x1, y1, u1, v1);
        vertex(consumer, x2, y2, u2, v2);
        vertex(consumer, x3, y3, u3, v3);
    }

    private void vertex(VertexConsumer consumer, float x, float y, float u, float v) {
        float ar = ((accentRgb >> 16) & 0xFF) / 255.0f;
        float ag = ((accentRgb >> 8) & 0xFF) / 255.0f;
        float ab = (accentRgb & 0xFF) / 255.0f;
        consumer.addVertexWith2DPose(pose, x, y)
                .setColor(color)
                .setUv(u, v)
                .setUv1(extraX, extraY)
                .setUv2(shape, param)
                .setNormal(ar, ag, ab);
    }

    @Override
    public RenderPipeline pipeline() {
        return AlpakaGuiPipelines.glow();
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }

    @Override
    public ScreenRectangle scissorArea() {
        return null;
    }
}
