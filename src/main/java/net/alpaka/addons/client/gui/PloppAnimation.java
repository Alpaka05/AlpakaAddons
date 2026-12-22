package net.alpaka.addons.client.gui;

public final class PloppAnimation {
    private PloppAnimation() {}

    /**
     * Elastic ease-out pop curve for menu opening, scaled by {@link MenuAnimations}.
     * Returns 1.0 immediately when menu animations are turned off.
     */
    public static float getOpenScale(long openTimeMs) {
        return MenuAnimations.openScale(openTimeMs, System.currentTimeMillis());
    }

    /**
     * Framerate-independent exponential damping for hover, selection and layout progress.
     * Snaps straight to {@code target} when menu animations are turned off.
     */
    public static float interpolate(float current, float target, float deltaSec, float speed) {
        return MenuAnimations.damp(current, target, deltaSec, speed);
    }
}
