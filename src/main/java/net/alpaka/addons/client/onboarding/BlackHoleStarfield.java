package net.alpaka.addons.client.onboarding;

import net.alpaka.addons.client.gui.AlpakaGuiElementSink;
import net.alpaka.addons.client.gui.GlowRenderState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2f;

import java.util.Random;

/**
 * A dark galaxy with a black hole at the mouse: the onboarding's backdrop.
 *
 * Stars lie in a few depths and drift slowly, the near ones faster, over faint nebulae. Around the
 * mouse each star is moved to where a point-mass lens would show it ({@link #lensedRadius}): pushed
 * out of a dark disc onto a ring, stretched along that ring and brightened, and turned a little
 * around the hole. A star does not jump there: it follows on a slightly soft spring of its own,
 * near stars faster than far ones, so the field flows around the moving cursor like a fluid.
 *
 * Everything is drawn through the GUI glow pipeline ({@link GlowRenderState}), one soft quad per
 * star at float coordinates, so stars glide between pixels instead of stepping, and all of them
 * batch into a single draw. Sizes are in screen pixels and turned into GUI units with the GUI
 * scale, so a star looks the same at every scale.
 */
public final class BlackHoleStarfield {

    /** Stars per screen pixel of area, and the bounds on their number. */
    private static final float STARS_PER_PIXEL = 1.0f / 1000.0f;
    private static final int MIN_STARS = 400;
    private static final int MAX_STARS = 2000;
    /** How far outside the screen the field reaches, in GUI units, so stars wrap round unseen. */
    private static final float MARGIN = 70.0f;
    /** The Einstein radius at full strength, as a share of the screen's shorter side. */
    private static final float HOLE_RADIUS = 0.08f;
    /** How far the stars at the ring are turned round the hole, in radians. */
    private static final float SWIRL = 1.1f;

    private static final int[] STAR_TINTS = {0xF2F5FF, 0xF2F5FF, 0xF7F3EC, 0xFFFFFF, 0xB9CCFF, 0xA9C1FF, 0xFFE0B5, 0xFFD2A6};
    private static final int[] NEBULA_TINTS = {0x4A2A8F, 0x1C2F82, 0x0F5363, 0x5C1F66, 0x2A1C6E, 0x173E7A};

    private final long seed;

    // The stars, one array per property.
    private int count;
    private float[] homeX, homeY, depth, sizePx, bright, twinkleSpeed, twinklePhase, twinkleDepth;
    private int[] tint;
    private float[] offX, offY, velX, velY;
    private boolean[] haloed;

    private float[] nebulaX, nebulaY, nebulaR, nebulaA, nebulaPhase;
    private int[] nebulaTint;

    private int fieldWidth = -1, fieldHeight = -1;
    private float time;

    private float holeX, holeY;
    private boolean holePlaced;
    private float strength;
    private float strengthTarget;

    private float panX, panY, panTargetX, panTargetY;
    /** 0 normal, 1 every star fallen into the hole; for leaving the onboarding. */
    private float collapse;

    private float meteorTimer = 3.5f;
    private float meteorAge = -1.0f, meteorLife, meteorX, meteorY, meteorDx, meteorDy, meteorLength;

    public BlackHoleStarfield(long seed) {
        this.seed = seed;
    }

    /** How strongly the hole bends the stars, 0 to 1; it eases there on its own. */
    public void setStrength(float target) {
        this.strengthTarget = Math.max(0.0f, Math.min(1.0f, target));
    }

    /** Where the camera looks, in GUI units: a change pans the field, near stars further. */
    public void setPan(float x, float y) {
        this.panTargetX = x;
        this.panTargetY = y;
    }

    /** How far the stars have fallen into the hole, 0 to 1. */
    public void setCollapse(float collapse) {
        this.collapse = Math.max(0.0f, Math.min(1.0f, collapse));
    }

    public float holeX() {
        return holeX;
    }

    public float holeY() {
        return holeY;
    }

    /**
     * Moves the field on by {@code dt} seconds on a screen of {@code width} by {@code height} GUI
     * units, with the mouse at ({@code mouseX}, {@code mouseY}).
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
        float follow = 1.0f - (float) Math.exp(-dt * 16.0f);
        holeX += (mouseX - holeX) * follow;
        holeY += (mouseY - holeY) * follow;
        strength += (strengthTarget - strength) * (1.0f - (float) Math.exp(-dt * 2.6f));

        float panFollow = 1.0f - (float) Math.exp(-dt * 3.2f);
        panX += (panTargetX - panX) * panFollow;
        panY += (panTargetY - panY) * panFollow;

        float re = HOLE_RADIUS * Math.min(width, height) * strength;
        float reach = HOLE_RADIUS * Math.min(width, height) * 7.0f;
        float spanX = width + MARGIN * 2.0f, spanY = height + MARGIN * 2.0f;
        float[] lens = new float[2];

        // Small steps keep the springs stable at a low frame rate.
        int steps = Math.max(1, (int) Math.ceil(dt / (1.0f / 120.0f)));
        float h = dt / steps;
        float c = smooth(collapse);
        for (int i = 0; i < count; i++) {
            float bx = baseX(i, spanX), by = baseY(i, spanY);
            float rx = bx - holeX, ry = by - holeY;
            // Far stars sit further behind the lens and bend more, which gives the field depth.
            float depthLens = 1.25f - 0.5f * depth[i];
            lens(rx, ry, re * depthLens, reach, SWIRL * strength, lens);
            float tx = lens[0] - rx, ty = lens[1] - ry;
            if (c > 0.0f) {
                // Leaving: each star spirals into the hole, the near ones first.
                float k = Math.min(1.0f, c * (1.3f + 0.6f * depth[i]));
                float turn = k * 2.4f;
                float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
                float shrink = (1.0f - k) * (1.0f - k);
                float sx = (rx * cos - ry * sin) * shrink, sy = (rx * sin + ry * cos) * shrink;
                tx += (sx - rx - tx) * k;
                ty += (sy - ry - ty) * k;
            }
            float stiffness = 38.0f + 80.0f * depth[i];
            float damping = 2.0f * 0.8f * (float) Math.sqrt(stiffness);
            for (int s = 0; s < steps; s++) {
                velX[i] += ((tx - offX[i]) * stiffness - velX[i] * damping) * h;
                velY[i] += ((ty - offY[i]) * stiffness - velY[i] * damping) * h;
                offX[i] += velX[i] * h;
                offY[i] += velY[i] * h;
            }
        }

        updateMeteor(dt, width, height);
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
        float fadeOut = 1.0f / (1.0f + (float) Math.pow(r / reach, 4.0));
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
     * How much brighter and longer a star seen at {@code imageRadius} from a lens of Einstein radius
     * {@code re} looks: 1 far away, growing towards the ring. Capped, since it has no end at the ring.
     */
    static float magnification(float imageRadius, float re) {
        if (re <= 0.0001f || imageRadius <= 0.0001f) return 1.0f;
        float theta = imageRadius / re;
        float u = Math.abs(theta - 1.0f / theta);
        if (u < 0.05f) return 3.0f;
        float mu = (u * u + 2.0f) / (u * (float) Math.sqrt(u * u + 4.0f));
        return Math.max(1.0f, Math.min(3.0f, mu));
    }

    /** Draws the field over the whole screen at {@code alpha}. */
    public void draw(GuiGraphicsExtractor graphics, int width, int height, double guiScale, float alpha) {
        if (!(graphics instanceof AlpakaGuiElementSink sink) || count == 0 || alpha <= 0.002f) return;
        Matrix3x2f pose = new Matrix3x2f(graphics.pose());
        float px = 1.0f / (float) Math.max(1.0, guiScale);
        float shortSide = Math.min(width, height);
        float re = HOLE_RADIUS * shortSide * strength;
        float c = smooth(collapse);

        // Nebulae: a few wide, faint clouds, barely moving.
        for (int i = 0; i < nebulaX.length; i++) {
            float wobble = (float) Math.sin(time * 0.05f + nebulaPhase[i]);
            float x = nebulaX[i] * width + wobble * width * 0.03f - panX * 0.08f;
            float y = nebulaY[i] * height + (float) Math.cos(time * 0.04f + nebulaPhase[i]) * height * 0.03f - panY * 0.08f;
            float a = nebulaA[i] * (0.85f + 0.15f * wobble) * alpha * (1.0f - c);
            sink.alpaka$submitElement(GlowRenderState.disc(pose, x, y, nebulaR[i] * Math.max(width, height),
                    GlowRenderState.GLOW, 0, argb(a, nebulaTint[i])));
        }

        // The hole's shadow, darker than the clouds behind it.
        if (re > 0.5f) {
            float shadow = Math.min(1.0f, strength * 1.2f) * alpha;
            sink.alpaka$submitElement(GlowRenderState.disc(pose, holeX, holeY, re * 1.9f,
                    GlowRenderState.GLOW, 0, argb(0.95f * shadow, 0x000000)));
        }

        float spanX = width + MARGIN * 2.0f, spanY = height + MARGIN * 2.0f;
        for (int i = 0; i < count; i++) {
            float x = baseX(i, spanX) + offX[i];
            float y = baseY(i, spanY) + offY[i];
            if (x < -12 || y < -12 || x > width + 12 || y > height + 12) continue;

            float twinkle = 1.0f - twinkleDepth[i] * (0.5f + 0.5f * (float) Math.sin(time * twinkleSpeed[i] + twinklePhase[i]));
            float dx = x - holeX, dy = y - holeY;
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            float mu = magnification(dist, re * (1.25f - 0.5f * depth[i]));
            float a = bright[i] * twinkle * alpha * (float) Math.pow(mu, 0.55f) * (1.0f - c * c);
            if (a <= 0.01f) continue;
            float radius = sizePx[i] * px;
            int color = argb(Math.min(1.0f, a), tint[i]);
            if (mu > 1.08f && dist > 0.001f) {
                // Stretched along the ring, as a lensed star is.
                float stretch = (float) Math.pow(mu, 0.8f);
                float angle = (float) Math.atan2(dy, dx) + (float) (Math.PI / 2.0);
                sink.alpaka$submitElement(GlowRenderState.ellipse(pose, x, y, radius * stretch, radius, angle,
                        GlowRenderState.GLOW, 0, color));
            } else {
                sink.alpaka$submitElement(GlowRenderState.disc(pose, x, y, radius, GlowRenderState.GLOW, 0, color));
            }
            if (haloed[i]) {
                sink.alpaka$submitElement(GlowRenderState.disc(pose, x, y, radius * 4.0f,
                        GlowRenderState.GLOW, 0, argb(Math.min(1.0f, a) * 0.16f, tint[i])));
            }
        }

        // The photon ring: a thin pale circle where the light bends the most, and a warm haze outside.
        if (re > 0.5f) {
            float ring = Math.min(1.0f, strength) * alpha * (1.0f - c);
            float breathe = 0.85f + 0.15f * (float) Math.sin(time * 1.3f);
            sink.alpaka$submitElement(GlowRenderState.disc(pose, holeX, holeY, re * 1.08f,
                    GlowRenderState.RING, 55, argb(0.10f * ring * breathe, 0xD8E6FF)));
            sink.alpaka$submitElement(GlowRenderState.disc(pose, holeX, holeY, re * 1.7f,
                    GlowRenderState.RING, 420, argb(0.06f * ring, 0xFFC890)));
        }

        drawMeteor(sink, pose, px, alpha * (1.0f - c));
    }

    private float baseX(int i, float span) {
        float drift = time * (1.4f + 5.0f * depth[i]);
        float parallax = 0.25f + 0.75f * depth[i];
        return wrap(homeX[i] * span - drift - panX * parallax, span) - MARGIN;
    }

    private float baseY(int i, float span) {
        float drift = time * (0.4f + 1.4f * depth[i]);
        float parallax = 0.25f + 0.75f * depth[i];
        return wrap(homeY[i] * span - drift - panY * parallax, span) - MARGIN;
    }

    private static float wrap(float value, float span) {
        float r = value % span;
        return r < 0 ? r + span : r;
    }

    private static float smooth(float t) {
        return t * t * (3.0f - 2.0f * t);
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
        haloed = new boolean[count];
        offX = new float[count];
        offY = new float[count];
        velX = new float[count];
        velY = new float[count];
        for (int i = 0; i < count; i++) {
            homeX[i] = random.nextFloat();
            homeY[i] = random.nextFloat();
            // Mostly far, small and faint; a few near and bright.
            float d = (float) Math.pow(random.nextFloat(), 2.4);
            depth[i] = 0.15f + 0.85f * d;
            sizePx[i] = 1.5f + 2.6f * d + random.nextFloat() * 0.8f;
            bright[i] = 0.28f + 0.55f * d + random.nextFloat() * 0.17f;
            twinkleSpeed[i] = 0.6f + random.nextFloat() * 2.4f;
            twinklePhase[i] = random.nextFloat() * 6.2831855f;
            twinkleDepth[i] = random.nextFloat() < 0.45f ? 0.15f + random.nextFloat() * 0.45f : 0.05f;
            tint[i] = STAR_TINTS[random.nextInt(STAR_TINTS.length)];
            haloed[i] = d > 0.55f && random.nextFloat() < 0.55f;
        }
        int clouds = NEBULA_TINTS.length;
        nebulaX = new float[clouds];
        nebulaY = new float[clouds];
        nebulaR = new float[clouds];
        nebulaA = new float[clouds];
        nebulaPhase = new float[clouds];
        nebulaTint = new int[clouds];
        for (int i = 0; i < clouds; i++) {
            nebulaX[i] = 0.1f + random.nextFloat() * 0.8f;
            nebulaY[i] = 0.1f + random.nextFloat() * 0.8f;
            nebulaR[i] = 0.32f + random.nextFloat() * 0.3f;
            nebulaA[i] = 0.13f + random.nextFloat() * 0.09f;
            nebulaPhase[i] = random.nextFloat() * 6.2831855f;
            nebulaTint[i] = NEBULA_TINTS[i];
        }
    }

    // ---- Shooting stars -------------------------------------------------------------------------

    private void updateMeteor(float dt, int width, int height) {
        if (meteorAge >= 0.0f) {
            meteorAge += dt;
            if (meteorAge > meteorLife) {
                meteorAge = -1.0f;
                meteorTimer = 6.0f + (float) Math.random() * 7.0f;
            }
            return;
        }
        meteorTimer -= dt;
        if (meteorTimer > 0.0f || collapse > 0.0f) return;
        meteorAge = 0.0f;
        meteorLife = 0.9f + (float) Math.random() * 0.5f;
        meteorX = width * (0.15f + (float) Math.random() * 0.85f);
        meteorY = height * (float) Math.random() * 0.45f;
        double angle = Math.toRadians(140.0 + Math.random() * 25.0);
        meteorDx = (float) Math.cos(angle);
        meteorDy = (float) Math.sin(angle);
        meteorLength = Math.min(width, height) * (0.16f + (float) Math.random() * 0.1f);
    }

    private void drawMeteor(AlpakaGuiElementSink sink, Matrix3x2f pose, float px, float alpha) {
        if (meteorAge < 0.0f || alpha <= 0.0f) return;
        float t = meteorAge / meteorLife;
        float speed = meteorLength * 2.6f;
        float hx = meteorX + meteorDx * speed * meteorAge;
        float hy = meteorY + meteorDy * speed * meteorAge;
        float envelope = (float) Math.sin(Math.PI * Math.min(1.0f, t));
        float length = meteorLength * (0.4f + 0.6f * Math.min(1.0f, t * 2.0f));
        sink.alpaka$submitElement(GlowRenderState.comet(pose, hx, hy, meteorDx, meteorDy, length, 7.0f * px,
                500, (int) (time * 1000.0f), argb(0.75f * envelope * alpha, 0xFFFFFF), 0x8FB4FF));
    }
}
