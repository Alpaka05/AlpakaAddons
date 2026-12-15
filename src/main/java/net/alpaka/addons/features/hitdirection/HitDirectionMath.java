package net.alpaka.addons.features.hitdirection;

/**
 * The arithmetic behind Hit Direction, apart from the game so it can be tested on its own: where on
 * the ring a world direction lands, how strong a hit shows, how an arc moves over its life, its
 * shape, and the tests that pick the projectile or the mob a hit came from.
 *
 * Directions use Minecraft's axes (x east, z south) and its yaw (0 facing south, 90 facing west).
 * Ring angles are degrees seen from the player: 0 straight ahead at the top of the ring, positive
 * clockwise, so 90 is the right, -90 the left and 180 behind.
 */
final class HitDirectionMath {

    /** A hit that takes this share of the maximum health or more shows at full strength. */
    static final double FULL_STRENGTH_SHARE = 0.25;

    /** How far apart, in blocks, the hitboxes of a mob and the player may be for the mob to have hit. */
    static final double MELEE_REACH = 3.0;

    /**
     * The same while the player burns, falls or drowns: then only a mob that is swinging this close
     * counts, because the hit may just as well have been the fire.
     */
    static final double SWING_REACH = 2.5;

    /** How long an arc takes to slide onto the ring and to fade in. */
    static final long SLIDE_MS = 150L;
    static final long FADE_IN_MS = 90L;

    /** The part of the arc, out from its middle, that the arrowhead on its outer edge spans. */
    static final float TIP_WIDTH = 0.22f;

    private HitDirectionMath() {
    }

    /**
     * The ring angle of a direction from the player, seen with the given camera yaw; see the class
     * comment. The direction needs no length of its own, only a heading.
     */
    static double ringAngle(double dx, double dz, double yawDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        // The view's forward is (-sin, cos) and its right hand (-cos, -sin): facing south, west is
        // to the right.
        double forward = -dx * sin + dz * cos;
        double right = -dx * cos - dz * sin;
        double angle = Math.toDegrees(Math.atan2(right, forward));
        return angle <= -180.0 ? angle + 360.0 : angle;
    }

    /** The other way round: the world direction, as a unit x/z pair into {@code out}, that lands on a ring angle. */
    static void worldDirection(double ringAngle, double yawDegrees, double[] out) {
        double yaw = Math.toRadians(yawDegrees);
        double angle = Math.toRadians(ringAngle);
        double forward = Math.cos(angle);
        double right = Math.sin(angle);
        out[0] = -forward * Math.sin(yaw) - right * Math.cos(yaw);
        out[1] = forward * Math.cos(yaw) - right * Math.sin(yaw);
    }

    /**
     * How strong a hit shows, 0 to 1, from the share of the maximum health it took. The root spreads
     * the everyday hits of a few percent apart instead of leaving them all faint.
     */
    static float strength(double share) {
        if (!(share > 0.0)) return 0.0f;
        return (float) Math.sqrt(Math.min(1.0, share / FULL_STRENGTH_SHARE));
    }

    /** Whether a hit that took this share of the maximum health passes Minimum Damage, in percent. */
    static boolean passes(double share, double minPercent) {
        if (!(minPercent > 0.0)) return true;
        return share * 100.0 >= minPercent - 1.0e-6;
    }

    /** When an arc starts to fade: after its first third, but never before it has slid in. */
    static long fadeStart(long durationMs) {
        return Math.max(SLIDE_MS, Math.round(durationMs * 0.3));
    }

    /** An arc's opacity at an age: a quick fade in, held, then eased out to nothing at its duration. */
    static float opacity(long ageMs, long durationMs) {
        if (ageMs < 0 || ageMs >= durationMs) return 0.0f;
        float in = easeOutCubic(ageMs / (float) FADE_IN_MS);
        long start = fadeStart(durationMs);
        if (ageMs <= start) return in;
        float out = (ageMs - start) / (float) Math.max(1L, durationMs - start);
        return in * (1.0f - smoothstep(out));
    }

    /**
     * How far outside the ring an arc still is, as a share of its slide: it comes in from the side
     * the hit came from and settles on the ring.
     */
    static float slide(long ageMs) {
        return 1.0f - easeOutCubic(ageMs / (float) SLIDE_MS);
    }

    /** An arc's length over its life: it unfolds with a slight overshoot and draws in as it fades. */
    static float spanScale(long ageMs, long durationMs) {
        float unfold = 0.6f + 0.4f * easeOutBack(ageMs / 200.0f);
        long start = fadeStart(durationMs);
        if (ageMs <= start) return unfold;
        float out = (ageMs - start) / (float) Math.max(1L, durationMs - start);
        return unfold * (1.0f - 0.12f * smoothstep(out));
    }

    /** An arc's thickness over its life: a short swell at the moment of the hit. */
    static float thicknessScale(long ageMs) {
        float rest = 1.0f - Math.min(1.0f, Math.max(0.0f, ageMs / 240.0f));
        return 1.0f + 0.4f * rest * rest;
    }

    /**
     * The crescent's thickness along the arc, u running from -1 at one tip to 1 at the other: full in
     * the middle and tapering to nothing at the tips.
     */
    static float taper(float u) {
        float a = 1.0f - u * u;
        return a <= 0.0f ? 0.0f : (float) Math.pow(a, 0.7);
    }

    /** The arrowhead's rise on the outer edge at u: a point in the middle, nothing outside it. */
    static float tip(float u) {
        float a = 1.0f - Math.abs(u) / TIP_WIDTH;
        return a <= 0.0f ? 0.0f : a;
    }

    /** The arc's opacity along its length: full over the middle, dissolving into the tips. */
    static float endFade(float u) {
        return 1.0f - smoothstep((Math.abs(u) - 0.45f) / 0.55f);
    }

    /**
     * Whether a projectile's path from (x0, y0, z0) to (x1, y1, z1) runs into the box, coming from
     * outside it. A path that starts inside is a projectile that set off from the player: our own
     * arrow, just shot.
     */
    static boolean pathEnters(double x0, double y0, double z0, double x1, double y1, double z1,
                              double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (x0 >= minX && x0 <= maxX && y0 >= minY && y0 <= maxY && z0 >= minZ && z0 <= maxZ) return false;
        double[] range = {0.0, 1.0};
        return clipSlab(x0, x1 - x0, minX, maxX, range)
                && clipSlab(y0, y1 - y0, minY, maxY, range)
                && clipSlab(z0, z1 - z0, minZ, maxZ, range);
    }

    /** Narrows the segment's [enter, leave] range to one axis's slab; false once nothing is left. */
    private static boolean clipSlab(double start, double delta, double min, double max, double[] range) {
        if (Math.abs(delta) < 1.0e-9) return start >= min && start <= max;
        double t0 = (min - start) / delta;
        double t1 = (max - start) / delta;
        if (t0 > t1) {
            double swap = t0;
            t0 = t1;
            t1 = swap;
        }
        range[0] = Math.max(range[0], t0);
        range[1] = Math.min(range[1], t1);
        return range[0] <= range[1];
    }

    /** The distance between two boxes, 0 when they touch or overlap. */
    static double boxGap(double aMinX, double aMinY, double aMinZ, double aMaxX, double aMaxY, double aMaxZ,
                         double bMinX, double bMinY, double bMinZ, double bMaxX, double bMaxY, double bMaxZ) {
        double dx = Math.max(0.0, Math.max(aMinX - bMaxX, bMinX - aMaxX));
        double dy = Math.max(0.0, Math.max(aMinY - bMaxY, bMinY - aMaxY));
        double dz = Math.max(0.0, Math.max(aMinZ - bMaxZ, bMinZ - aMaxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * How likely a mob is the one that hit, lower being likelier; NaN when it cannot have been.
     *
     * @param gap      blocks between its hitbox and the player's
     * @param swinging whether it is swinging an arm right now
     * @param facing   the cosine between where it looks and the way to the player, 1 looking straight at them
     * @param hostile  whether it is a kind that attacks: a monster, a wolf, a player-shaped mob.
     *                 Others are not ruled out, since SkyBlock makes fighters of all kinds of animals
     * @param strict   whether the hit may as well have been fire, a fall or drowning; then only a
     *                 swinging mob close by counts
     */
    static double meleeScore(double gap, boolean swinging, double facing, boolean hostile, boolean strict) {
        if (!(gap >= 0.0) || gap > MELEE_REACH) return Double.NaN;
        if (strict && (!swinging || gap > SWING_REACH)) return Double.NaN;
        return gap - (swinging ? 1.5 : 0.0) - 0.5 * Math.max(0.0, facing) - (hostile ? 0.5 : 0.0);
    }

    static float easeOutCubic(float t) {
        float c = 1.0f - clamp01(t);
        return 1.0f - c * c * c;
    }

    /** Ease out with a small overshoot past 1 before it settles. */
    static float easeOutBack(float t) {
        float x = clamp01(t) - 1.0f;
        float s = 1.4f;
        return 1.0f + x * x * ((s + 1.0f) * x + s);
    }

    static float smoothstep(float t) {
        float x = clamp01(t);
        return x * x * (3.0f - 2.0f * x);
    }

    static float clamp01(float t) {
        return t < 0.0f ? 0.0f : (t > 1.0f ? 1.0f : t);
    }
}
