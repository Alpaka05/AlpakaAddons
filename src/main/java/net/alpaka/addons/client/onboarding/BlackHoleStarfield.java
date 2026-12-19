package net.alpaka.addons.client.onboarding;

import net.alpaka.addons.client.gui.AlpakaGuiElementSink;
import net.alpaka.addons.client.gui.GlowBatchRenderState;
import net.alpaka.addons.client.gui.GlowRenderState;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Random;

/**
 * A dark, dense field of small stars with an invisible black hole at the mouse: the onboarding's
 * backdrop.
 *
 * The hole itself is never drawn. It shows only in the stars around it: each one is moved to
 * where a point-mass lens would show it ({@link #lensedRadius}), out of a small empty disc and a
 * little round the hole. A star does not jump there but follows on a soft spring of its own, near
 * stars faster than far ones, so the field flows round the moving cursor.
 *
 * Every star is one soft quad of the GUI glow pipeline (as {@link GlowRenderState} draws it) at float
 * coordinates, so stars glide between pixels instead of stepping, and all of them batch into a
 * single draw. Sizes are in screen pixels, turned into GUI units with the GUI scale, so a star
 * looks the same at every scale.
 */
public final class BlackHoleStarfield {

    /** Stars per screen pixel of area, and the bounds on their number. */
    private static final float STARS_PER_PIXEL = 1.0f / 750.0f;
    private static final int MIN_STARS = 500;
    private static final int MAX_STARS = 2600;
    /** How far outside the screen the field reaches, in GUI units, so stars wrap round unseen. */
    private static final float MARGIN = 60.0f;
    /** The Einstein radius at full strength, as a share of the screen's shorter side. */
    private static final float HOLE_RADIUS = 0.11f;
    /** How far out the hole still moves stars, in Einstein radii. */
    private static final float REACH = 6.5f;
    /** How far the stars at the ring are turned round the hole, in radians. */
    private static final float SWIRL = 1.0f;

    /** Mostly white, some faintly blue or warm, and a few of the coloured specks deep skies have. */
    private static final int[] STAR_TINTS = {
            0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xF2F5FF, 0xF7F2EA, 0xC8D6FF, 0xB4C8FF, 0xFFE3BD,
            0xFFD0A0, 0x9FB8FF, 0xFFB3A0, 0xA8E0FF
    };

    private final long seed;

    // The stars, one array per property.
    private int count;
    private float[] homeX, homeY, depth, sizePx, bright, twinkleSpeed, twinklePhase, twinkleDepth;
    private int[] tint;
    private float[] offX, offY, velX, velY;

    private int fieldWidth = -1, fieldHeight = -1;
    private float time;

    private float holeX, holeY;
    private boolean holePlaced;
    private float strength;
    private float strengthTarget;

    public BlackHoleStarfield(long seed) {
        this.seed = seed;
    }

    /** How strongly the hole bends the stars, 0 to 1; it eases there on its own. */
    public void setStrength(float target) {
        this.strengthTarget = Math.max(0.0f, Math.min(1.0f, target));
    }

    /**
     * Moves the field on by {@code dt} seconds in a box of {@code width} by {@code height} GUI
     * units, with the mouse at ({@code mouseX}, {@code mouseY}) from the box's top left corner.
     */
    public void update(float dt, int width, int height, double guiScale, float mouseX, float mouseY) {
        if (width <= 0 || height <= 0) return;
        if (width != fieldWidth || height != fieldHeight) build(width, height, guiScale);
        dt = Math.max(0.0f, Math.min(dt, 0.1f));
        time += dt;

        if (!holePlaced) {
            holeX = mouseX;
            holeY = mouseY;
            holePlaced = true;
        }
        // The hole trails the mouse a little; the stars' own springs smooth the rest.
        float follow = 1.0f - (float) Math.exp(-dt * 14.0f);
        holeX += (mouseX - holeX) * follow;
        holeY += (mouseY - holeY) * follow;
        strength += (strengthTarget - strength) * (1.0f - (float) Math.exp(-dt * 2.4f));

        float fullRadius = HOLE_RADIUS * Math.min(width, height);
        float re = fullRadius * strength;
        float reach = fullRadius * REACH;
        float spanX = width + MARGIN * 2.0f, spanY = height + MARGIN * 2.0f;
        float[] lens = new float[2];

        // Small steps keep the springs stable at a low frame rate.
        int steps = Math.max(1, (int) Math.ceil(dt / (1.0f / 120.0f)));
        float h = dt / steps;
        for (int i = 0; i < count; i++) {
            float rx = baseX(i, spanX) - holeX, ry = baseY(i, spanY) - holeY;
            // Far stars sit further behind the lens and bend more, which gives the field depth.
            lens(rx, ry, re * (1.25f - 0.5f * depth[i]), reach, SWIRL * strength, lens);
            float tx = lens[0] - rx, ty = lens[1] - ry;
            float stiffness = 30.0f + 70.0f * depth[i];
            float damping = 2.0f * 0.85f * (float) Math.sqrt(stiffness);
            for (int s = 0; s < steps; s++) {
                velX[i] += ((tx - offX[i]) * stiffness - velX[i] * damping) * h;
                velY[i] += ((ty - offY[i]) * stiffness - velY[i] * damping) * h;
                offX[i] += velX[i] * h;
                offY[i] += velY[i] * h;
            }
        }
    }

    /**
     * Where a star at ({@code rx}, {@code ry}) from the hole is seen: moved out to the lensed radius
     * and turned round the hole by up to {@code swirl} radians, most at the ring. Beyond
     * {@code reach} the bend fades out, so far stars keep still.
     */
    static void lens(float rx, float ry, float einsteinRadius, float reach, float swirl, float[] out) {
        float r = (float) Math.sqrt(rx * rx + ry * ry);
        if (einsteinRadius <= 0.0001f || r > reach * 2.0f) {
            out[0] = rx;
            out[1] = ry;
            return;
        }
        float lensed = lensedRadius(r, einsteinRadius);
        // (r / reach)^4 by hand: this runs for every star on every frame, and Math.pow is slow.
        float q = r / reach, q2 = q * q;
        float fadeOut = 1.0f / (1.0f + q2 * q2);
        float target = r + (lensed - r) * fadeOut;
        float dirX, dirY;
        if (r < 0.0001f) {
            dirX = 1.0f;
            dirY = 0.0f;
        } else {
            dirX = rx / r;
            dirY = ry / r;
        }
        float ring = einsteinRadius * einsteinRadius / (target * target + einsteinRadius * einsteinRadius);
        float angle = swirl * ring * 2.0f * fadeOut;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float x = dirX * target, y = dirY * target;
        out[0] = x * cos - y * sin;
        out[1] = x * sin + y * cos;
    }

    /**
     * The radius of the outer image of a point at radius {@code r} behind a point-mass lens of
     * Einstein radius {@code re}: never inside {@code re}, which is what empties the disc round the
     * hole, and closer to {@code r} the further out the point is.
     */
    static float lensedRadius(float r, float re) {
        return 0.5f * (r + (float) Math.sqrt(r * r + 4.0f * re * re));
    }

    /**
     * Draws the stars into the box at ({@code boxX}, {@code boxY}) at {@code alpha}. Stars fade out
     * towards its edges, so the box needs no clipping and its rounded corners stay clean.
     */
    public void draw(GuiGraphicsExtractor graphics, int boxX, int boxY, int width, int height, double guiScale, float alpha) {
        if (!(graphics instanceof AlpakaGuiElementSink sink) || count == 0 || alpha <= 0.002f) return;
        // One element for the whole field: thousands of single ones each get tested against every
        // other one in their layer when vanilla files them (see GlowBatchRenderState).
        GlowBatchRenderState batch = new GlowBatchRenderState(graphics.pose(), boxX, boxY, width, height);
        float px = 1.0f / (float) Math.max(1.0, guiScale);
        float spanX = width + MARGIN * 2.0f, spanY = height + MARGIN * 2.0f;
        for (int i = 0; i < count; i++) {
            float x = baseX(i, spanX) + offX[i];
            float y = baseY(i, spanY) + offY[i];
            float edge = Math.min(Math.min(x, y), Math.min(width - x, height - y));
            if (edge <= 1.0f) continue;
            float edgeFade = Math.min(1.0f, (edge - 1.0f) / 12.0f);
            float twinkle = 1.0f - twinkleDepth[i] * (0.5f + 0.5f * (float) Math.sin(time * twinkleSpeed[i] + twinklePhase[i]));
            float a = bright[i] * twinkle * alpha * edgeFade * edgeFade;
            if (a <= 0.01f) continue;
            batch.disc(boxX + x, boxY + y, sizePx[i] * px, argb(a, tint[i]));
        }
        if (!batch.isEmpty()) sink.alpaka$submitElement(batch);
    }

    private float baseX(int i, float span) {
        return wrap(homeX[i] * span - time * (0.8f + 3.0f * depth[i]), span) - MARGIN;
    }

    private float baseY(int i, float span) {
        return wrap(homeY[i] * span - time * (0.25f + 0.9f * depth[i]), span) - MARGIN;
    }

    private static float wrap(float value, float span) {
        float r = value % span;
        return r < 0 ? r + span : r;
    }

    private static int argb(float alpha, int rgb) {
        int a = Math.round(Math.max(0.0f, Math.min(1.0f, alpha)) * 255.0f);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** Lays the stars out for this screen; the same seed gives the same sky after a resize. */
    private void build(int width, int height, double guiScale) {
        fieldWidth = width;
        fieldHeight = height;
        double pixels = (width + MARGIN * 2.0) * (height + MARGIN * 2.0) * guiScale * guiScale;
        count = (int) Math.max(MIN_STARS, Math.min(MAX_STARS, pixels * STARS_PER_PIXEL));
        Random random = new Random(seed);
        homeX = new float[count];
        homeY = new float[count];
        depth = new float[count];
        sizePx = new float[count];
        bright = new float[count];
        twinkleSpeed = new float[count];
        twinklePhase = new float[count];
        twinkleDepth = new float[count];
        tint = new int[count];
        offX = new float[count];
        offY = new float[count];
        velX = new float[count];
        velY = new float[count];
        for (int i = 0; i < count; i++) {
            homeX[i] = random.nextFloat();
            homeY[i] = random.nextFloat();
            // Mostly far, tiny and faint; a few nearer and brighter.
            float d = (float) Math.pow(random.nextFloat(), 2.6);
            depth[i] = 0.15f + 0.85f * d;
            sizePx[i] = 1.4f + 2.0f * d + random.nextFloat() * 0.5f;
            bright[i] = 0.26f + 0.64f * d + random.nextFloat() * 0.16f;
            twinkleSpeed[i] = 0.5f + random.nextFloat() * 2.0f;
            twinklePhase[i] = random.nextFloat() * 6.2831855f;
            twinkleDepth[i] = random.nextFloat() < 0.4f ? 0.15f + random.nextFloat() * 0.4f : 0.05f;
            tint[i] = STAR_TINTS[random.nextInt(STAR_TINTS.length)];
        }
    }
}
