package net.alpaka.addons.features.hitdirection;

/**
 * One arc on the ring: where the hit came from and how hard it was.
 *
 * The source is a point in the world, not an angle, so the arc turns as the player turns and walks.
 * For a projectile it is far out along the way the projectile came, which no step of the player's
 * moves noticeably.
 */
final class HitIndicator {
    double sourceX;
    double sourceZ;
    final long bornMs;
    /** 0 to 1, from the share of the maximum health the hit took; it can still grow while the health arrives. */
    float strength;
    /** The strength as drawn, easing toward {@link #strength} so a late health update does not jump. */
    float shownStrength = -1.0f;
    /** The ring angle drawn last, for a source the player is standing on top of. */
    double lastAngle = Double.NaN;

    HitIndicator(double sourceX, double sourceZ, long bornMs, float strength) {
        this.sourceX = sourceX;
        this.sourceZ = sourceZ;
        this.bornMs = bornMs;
        this.strength = strength;
    }
}
