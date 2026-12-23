package net.alpaka.addons.features.viewmodel;

import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Enchant Glow's shimmer on one hand's item: where the band of light is this frame, and where stars
 * twinkle behind it.
 *
 * The band runs over the item, not over the screen: it goes from the grip end to the tip, stays on
 * the item through every swing and sway, and on a flat item it moves in steps of the item's own
 * pixels. The shader draws in frame pixels, so it gets a matrix that takes a frame pixel back to
 * the place on the item's front it shows ({@link #toItem}), counted in item pixels (a sixteenth of
 * the model). An item with real depth, a block or a trident, has no such front. The band then runs
 * upward over a plane through the item's middle that faces the viewer, without steps.
 *
 * Collected while the hand is submitted, worked out when the glow is drawn.
 */
final class HandItemShimmer {
    /** Stars per sweep: one at the tip and the others spread along the item's outer edge. */
    static final int STARS = 4;
    /** How long the band takes from end to end at 1x, and how long a star lives. */
    private static final double SWEEP_SECONDS = 0.8;
    private static final double STAR_SECONDS = 0.55;
    /** From taking an item in hand to the first sweep: when the equip animation is about over. */
    private static final long FIRST_SWEEP_NANOS = 600_000_000L;
    /** The direction the band runs over an item with depth: up and a little toward the screen's middle. */
    private static final float DEEP_X = 0.35f, DEEP_Y = 0.94f;

    /** An item model's shape; what tells two models apart is the first and last quad and their number. */
    private record Shape(int size, BakedQuad last, boolean flat, float[] edge, float dirX, float dirY) {
    }

    /** Shapes by the model's first quad, as {@link SwingTrailFeature} keeps its tips. */
    private static final Map<BakedQuad, Shape> SHAPES = new IdentityHashMap<>();
    private static final int MAX_SHAPES = 64;

    private record Part(PoseStack.Pose pose, Shape shape, float[] points) {
    }

    /** Whether the item is held on the screen's right, so that up its length is to the left. */
    private boolean leftward;
    /** For the screenshot tour: the sweep frozen this many seconds in; below 0 it runs. */
    private static double devTime = -1.0;
    private final List<Part> parts = new ArrayList<>();
    private float texel = 1.0f;
    /** The model's first quad, or a special model, that is in this hand. */
    private Object item;
    private Object itemNow;
    private long startNanos;

    /** Takes a frame pixel (x, y, 1) to the item: item pixels, both times the third component. */
    final Matrix3f toItem = new Matrix3f();
    /** The direction the band runs in, in item pixels, and how far along it the band's middle is. */
    float dirX, dirY, at;
    /** Steps per item pixel, 0 for none. */
    float grid;
    /** Whether the band is on the item now. */
    boolean sweeping;
    /** Per star: its middle in frame pixels, its size (0..1) and its brightness (0 = not there). */
    final Vector4f[] stars = new Vector4f[STARS];

    static void devFreeze(double seconds) {
        devTime = seconds;
    }

    HandItemShimmer() {
        for (int i = 0; i < STARS; i++) stars[i] = new Vector4f();
    }

    /** Before a new frame's items are submitted. */
    void clear() {
        parts.clear();
        itemNow = null;
    }

    /** An item is about to be submitted. */
    void begin(boolean rightSide) {
        leftward = rightSide;
    }

    void add(ItemFeatureRenderer.Submit submit, float itemTexel) {
        if (submit.quads().isEmpty()) return;
        Shape shape = shapeOf(submit.quads());
        parts.add(new Part(submit.pose(), shape, shape.edge));
        if (itemNow == null) {
            itemNow = submit.quads().getFirst();
            texel = itemTexel;
        }
    }

    void add(ModelFeatureRenderer.Submit<?> submit) {
        PoseStack identity = new PoseStack();
        List<Float> corners = new ArrayList<>();
        submit.model().root().getExtentsForGui(identity, corner -> {
            corners.add(corner.x());
            corners.add(corner.y());
            corners.add(corner.z());
        });
        if (corners.isEmpty()) return;
        float[] points = new float[corners.size()];
        for (int i = 0; i < points.length; i++) points[i] = corners.get(i);
        parts.add(new Part(submit.pose(), null, points));
        if (itemNow == null) itemNow = submit.model();
    }

    /**
     * Works out this frame's band and stars.
     *
     * @param projection what the hand is projected with
     * @param view       what its poses are still taken through before that
     * @param width      half the band's width, item pixels
     * @param speed      1 for a sweep of {@link #SWEEP_SECONDS}
     * @param pause      seconds between two sweeps
     * @param stepped    whether the band moves in the item's own pixels where it can
     * @return false if there is nothing to draw
     */
    boolean update(Matrix4fc projection, Matrix4fc view, int frameWidth, int frameHeight, long now,
                   float width, float speed, float pause, boolean stepped) {
        sweeping = false;
        for (Vector4f star : stars) star.zero();
        if (parts.isEmpty()) return false;
        if (itemNow != item) {
            item = itemNow;
            startNanos = now + FIRST_SWEEP_NANOS;
        }
        if (now < startNanos && devTime < 0.0) return false;
        double sweep = SWEEP_SECONDS / speed;
        // A star is lit until the end of its life, so the pause has to be longer than one.
        double period = sweep + Math.max(pause, STAR_SECONDS);
        double elapsed = (now - startNanos) / 1.0e9;
        long cycle = (long) (elapsed / period);
        double time = elapsed - cycle * period;
        if (devTime >= 0.0) time = devTime;
        if (time > sweep + STAR_SECONDS) return false;

        boolean flat = true;
        for (Part part : parts) flat &= part.shape != null && part.shape.flat;
        Matrix4f first = new Matrix4f(view).mul(parts.getFirst().pose.pose());
        Matrix4f plane = flat ? front(first) : facing(first, view);
        if (flat) {
            dirX = parts.getFirst().shape.dirX;
            dirY = parts.getFirst().shape.dirY;
            grid = stepped ? 1.0f / texel : 0.0f;
        } else {
            dirX = leftward ? -DEEP_X : DEEP_X;
            dirY = DEEP_Y;
            grid = 0.0f;
        }
        if (!invert(new Matrix4f(projection).mul(plane), frameWidth, frameHeight, toItem)) return false;

        // Every point of the item's edge that is on the frame, and along and across the band's way.
        int count = 0;
        for (Part part : parts) count += part.points.length / 3;
        float[] shown = new float[count * 2];
        float[] hidden = new float[count * 2];
        int shownCount = 0, hiddenCount = 0;
        float middleX = 0.0f, middleY = 0.0f;
        Vector4f clip = new Vector4f();
        for (Part part : parts) {
            Matrix4f all = new Matrix4f(projection).mul(view).mul(part.pose.pose());
            for (int k = 0; k < part.points.length; k += 3) {
                all.transform(part.points[k], part.points[k + 1], part.points[k + 2], 1.0f, clip);
                if (clip.w <= 1.0e-4f) continue;
                float x = (clip.x / clip.w * 0.5f + 0.5f) * frameWidth;
                float y = (clip.y / clip.w * 0.5f + 0.5f) * frameHeight;
                if (x >= 0.0f && y >= 0.0f && x <= frameWidth && y <= frameHeight) {
                    shown[shownCount++] = x;
                    shown[shownCount++] = y;
                    middleX += x;
                    middleY += y;
                } else {
                    hidden[hiddenCount++] = x;
                    hidden[hiddenCount++] = y;
                }
            }
        }
        if (shownCount == 0) return false;
        middleX /= shownCount / 2.0f;
        middleY /= shownCount / 2.0f;

        // The band only runs over what is on the frame: much of a held item is below it or beside
        // it, and the band would seem to come late. A point off the frame counts where the way to it
        // leaves the frame.
        float low = Float.POSITIVE_INFINITY, high = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < shownCount; i += 2) {
            float along = along(shown[i], shown[i + 1]);
            low = Math.min(low, along);
            high = Math.max(high, along);
        }
        for (int i = 0; i < hiddenCount; i += 2) {
            float inside = Math.min(leaves(middleX, hidden[i], frameWidth), leaves(middleY, hidden[i + 1], frameHeight));
            float along = along(middleX + (hidden[i] - middleX) * inside, middleY + (hidden[i + 1] - middleY) * inside);
            low = Math.min(low, along);
            high = Math.max(high, along);
        }
        if (!Float.isFinite(low) || !Float.isFinite(high)) return false;

        float from = low - width - 1.0f;
        float way = high + width + 1.0f - from;
        at = from + (float) (time / sweep) * way;
        sweeping = time <= sweep;
        // With the points off the frame after the others: where the outer edge is out of sight, the
        // furthest point still in sight is somewhere on the item, and no place for a star.
        System.arraycopy(hidden, 0, shown, shownCount, hiddenCount);
        int all = shownCount + hiddenCount;
        for (int s = 0; s < STARS; s++) {
            int point = s == 0 ? furthest(shown, all, high, 0.0f, 1.0f, 0.0f)
                    // Spread over the item's length, a bit off each time, on one side and the other.
                    : furthest(shown, all, low + (high - low) * (s - 0.5f + 0.6f * (random(cycle, s) - 0.5f)) / (STARS - 1.0f),
                            (s + cycle & 1L) == 0L ? 1.0f : -1.0f, 0.0f, 2.0f);
            if (point < 0 || point >= shownCount) continue;
            float x = shown[point], y = shown[point + 1];
            double age = (time - (along(x, y) - from) / way * sweep) / STAR_SECONDS;
            if (age <= 0.0 || age >= 1.0) continue;
            float light = Mth.sin((float) (Math.pow(age, 0.6) * Math.PI));
            stars[s].set(Math.round(x), Math.round(y), light * (s == 0 ? 1.0f : 0.6f + 0.3f * random(cycle, s + STARS)), Math.min(1.0f, light * 1.5f));
        }
        return true;
    }

    /** How much of the way from a place on the frame to one at {@code to} is on the frame, on one axis. */
    private static float leaves(float middle, float to, float size) {
        if (to < 0.0f) return middle / (middle - to);
        if (to > size) return (size - middle) / (to - middle);
        return 1.0f;
    }

    /**
     * The point that is furthest across the band's way, to the side {@code across}, or furthest along
     * it, of those no more than {@code reach} item pixels from {@code near} along it; 0 looks at all.
     */
    private int furthest(float[] points, int count, float near, float across, float along, float reach) {
        int found = -1;
        float best = Float.NEGATIVE_INFINITY;
        Vector3f on = new Vector3f();
        for (int i = 0; i < count; i += 2) {
            toItem.transform(points[i], points[i + 1], 1.0f, on);
            float x = on.x / on.z, y = on.y / on.z;
            float way = x * dirX + y * dirY;
            if (reach > 0.0f && Math.abs(way - near) > reach) continue;
            float far = across * (y * dirX - x * dirY) + along * way;
            if (far > best) {
                best = far;
                found = i;
            }
        }
        return found;
    }

    /** How far along the band's way a frame pixel is, in item pixels. */
    private float along(float x, float y) {
        Vector3f on = toItem.transform(x, y, 1.0f, new Vector3f());
        return (on.x * dirX + on.y * dirY) / on.z;
    }

    /**
     * The plane of the front or back of a flat item, whichever the viewer sees: takes item pixels
     * (x, y, 0) into the view.
     */
    private static Matrix4f front(Matrix4f pose) {
        Vector3f viewer = new Matrix4f(pose).invert().transformPosition(new Vector3f());
        return new Matrix4f(pose).translate(0.0f, 0.0f, (viewer.z >= 0.5f ? 8.5f : 7.5f) / 16.0f).scale(1.0f / 16.0f);
    }

    /** The plane through the item's middle that faces the viewer, in pixels the size of the item's. */
    private Matrix4f facing(Matrix4f pose, Matrix4fc view) {
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
        Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
        Vector3f point = new Vector3f();
        for (Part part : parts) {
            Matrix4f toView = new Matrix4f(view).mul(part.pose.pose());
            for (int k = 0; k < part.points.length; k += 3) {
                toView.transformPosition(part.points[k], part.points[k + 1], part.points[k + 2], point);
                min.min(point);
                max.max(point);
            }
        }
        float scale = pose.transformDirection(1.0f, 0.0f, 0.0f, point).length() / 16.0f;
        return new Matrix4f().translate(min.add(max).mul(0.5f)).scale(Math.max(scale, 1.0e-5f));
    }

    /**
     * The way back from the frame onto a plane.
     *
     * @param plane takes a point (x, y, 0) of the plane to clip space
     * @return false if the plane is seen exactly from the side
     */
    static boolean invert(Matrix4fc plane, int frameWidth, int frameHeight, Matrix3f out) {
        // Without the third column (z is 0) and row (depth) this is a plain 3x3 matrix.
        out.set(plane.m00(), plane.m01(), plane.m03(),
                plane.m10(), plane.m11(), plane.m13(),
                plane.m30(), plane.m31(), plane.m33());
        float det = out.determinant();
        if (!Float.isFinite(det) || Math.abs(det) < 1.0e-12f) return false;
        out.invert();
        // Frame pixels to clip space first: x * 2 / width - 1.
        out.mul(new Matrix3f(2.0f / frameWidth, 0.0f, 0.0f, 0.0f, 2.0f / frameHeight, 0.0f, -1.0f, -1.0f, 1.0f));
        return out.isFinite();
    }

    /** 0..1, the same through one sweep. */
    private static float random(long cycle, int star) {
        long h = cycle * 0x9E3779B97F4A7C15L + star * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 32;
        h *= 0xD6E8FEB86659FD93L;
        return (h >>> 40) / (float) (1 << 24);
    }

    private static Shape shapeOf(List<BakedQuad> quads) {
        int size = quads.size();
        BakedQuad last = quads.get(size - 1);
        Shape known = SHAPES.get(quads.getFirst());
        if (known != null && known.size == size && known.last == last) return known;
        float[] corners = new float[size * 12];
        boolean[] rim = new boolean[size * 4];
        boolean flat = true;
        int rims = 0;
        int count = 0;
        for (BakedQuad quad : quads) {
            boolean sideways = quad.direction() != Direction.NORTH && quad.direction() != Direction.SOUTH;
            for (int vertex = 0; vertex < 4; vertex++, count++) {
                Vector3fc position = quad.position(vertex);
                corners[count * 3] = position.x();
                corners[count * 3 + 1] = position.y();
                corners[count * 3 + 2] = position.z();
                rim[count] = sideways;
                if (sideways) rims++;
                flat &= Math.abs(position.z() - 0.5f) <= 0.5f / 16.0f + 1.0e-3f;
            }
        }
        flat &= rims > 0;
        // Of a flat item only the faces around its rim are on its edge: the two large ones are the
        // whole texture, empty corners included.
        float[] edge = corners;
        if (flat) {
            edge = new float[rims * 3];
            int k = 0;
            for (int i = 0; i < count; i++) {
                if (!rim[i]) continue;
                System.arraycopy(corners, i * 3, edge, k, 3);
                k += 3;
            }
        }
        float dirX = Mth.SQRT_OF_TWO / 2.0f, dirY = dirX;
        SwingTrailTip tip = flat ? SwingTrailTip.locate(corners, rim, count) : null;
        if (tip != null) {
            float x = tip.tipX - tip.gripX, y = tip.tipY - tip.gripY;
            float length = Mth.sqrt(x * x + y * y);
            if (length > 1.0e-3f) {
                dirX = x / length;
                dirY = y / length;
            }
        }
        if (SHAPES.size() >= MAX_SHAPES) SHAPES.clear();
        Shape shape = new Shape(size, last, flat, edge, dirX, dirY);
        SHAPES.put(quads.getFirst(), shape);
        return shape;
    }
}
