package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;

/**
 * Shared timing and easing for the Alpaka menus: opening pop and backdrop fade, gliding selection
 * indicators, hover fades, accordion expansions, switches, sliders and scrolling.
 *
 * The player picks between Off (everything snaps immediately), Smooth (fluid ease-out transitions)
 * and Fast (the same curves at roughly twice the pace). Exponential damping is used for continuous
 * state so the motion looks identical at 30 FPS and 300 FPS.
 */
public final class MenuAnimations {
    private MenuAnimations() {}

    /** Choice labels for the Menu Animations config option, in {@link Mode} order. */
    public static final String[] NAMES = {"Off", "Smooth", "Fast"};

    /** Base duration of a window's opening pop, in milliseconds (Smooth mode). */
    public static final float OPEN_DURATION_MS = 230.0f;
    /** Base duration of the dimmed backdrop fade-in, in milliseconds (Smooth mode). */
    public static final float BACKDROP_DURATION_MS = 190.0f;
    /** Base duration of a panel content switch (section or feature), in milliseconds. */
    public static final float PANEL_SWITCH_MS = 185.0f;
    /** Base duration of a tooltip's fade-in once its hover delay has passed, in milliseconds. */
    public static final float TOOLTIP_FADE_MS = 130.0f;

    /**
     * How the menus animate. New modes go at the end, as the config saves the ordinal.
     */
    public enum Mode {
        OFF(0.0f, 0.0f),
        SMOOTH(1.0f, 1.0f),
        FAST(0.55f, 1.85f);

        /** Multiplier on timed transition durations. */
        public final float durationScale;
        /** Multiplier on exponential damping rates. */
        public final float speedScale;

        Mode(float durationScale, float speedScale) {
            this.durationScale = durationScale;
            this.speedScale = speedScale;
        }

        public boolean enabled() {
            return this != OFF;
        }

        /** The mode saved under this index, defaulting to Smooth for anything unknown. */
        public static Mode of(int index) {
            Mode[] all = values();
            return index >= 0 && index < all.length ? all[index] : SMOOTH;
        }
    }

    /** The player's current Menu Animations setting. */
    public static Mode current() {
        return AlpakaConfig.instance == null ? Mode.SMOOTH : Mode.of(AlpakaConfig.instance.menuAnimations);
    }

    /** Whether menu animations are switched on (Smooth or Fast). */
    public static boolean isEnabled() {
        return current().enabled();
    }

    /**
     * Framerate-independent exponential damping from {@code current} toward {@code target}. Snaps
     * straight to {@code target} when animations are off or once within {@code 0.001}.
     */
    public static float damp(float current, float target, float deltaSec, float baseLambda) {
        return damp(current, target, deltaSec, baseLambda, current());
    }

    public static float damp(float current, float target, float deltaSec, float baseLambda, Mode mode) {
        if (!mode.enabled()) return target;
        if (Math.abs(target - current) < 0.001f) return target;
        if (deltaSec <= 0.0f) return current;
        float dt = Math.min(0.1f, deltaSec);
        float factor = 1.0f - (float) Math.exp(-baseLambda * mode.speedScale * dt);
        float next = current + (target - current) * factor;
        return Math.abs(target - next) < 0.001f ? target : next;
    }

    /**
     * Double-precision exponential damping, for pixel scroll offsets and slider display positions.
     */
    public static double damp(double current, double target, float deltaSec, double baseLambda, double snapEpsilon) {
        return damp(current, target, deltaSec, baseLambda, snapEpsilon, current());
    }

    public static double damp(double current, double target, float deltaSec, double baseLambda, double snapEpsilon, Mode mode) {
        if (!mode.enabled()) return target;
        if (Math.abs(target - current) < snapEpsilon) return target;
        if (deltaSec <= 0.0f) return current;
        double dt = Math.min(0.1, deltaSec);
        double factor = 1.0 - Math.exp(-baseLambda * mode.speedScale * dt);
        double next = current + (target - current) * factor;
        return Math.abs(target - next) < snapEpsilon ? target : next;
    }

    /** Linear 0..1 progress of a timed transition, or 1 when animations are off. */
    public static float progress(long startMs, long nowMs, float baseDurationMs) {
        return progress(startMs, nowMs, baseDurationMs, current());
    }

    public static float progress(long startMs, long nowMs, float baseDurationMs, Mode mode) {
        if (!mode.enabled() || startMs <= 0L) return 1.0f;
        float duration = baseDurationMs * mode.durationScale;
        if (duration <= 0.0f) return 1.0f;
        return clamp01((nowMs - startMs) / duration);
    }

    public static float clamp01(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    /** Fast start, gentle settle. */
    public static float easeOutCubic(float t) {
        float inv = 1.0f - clamp01(t);
        return 1.0f - inv * inv * inv;
    }

    /** Even softer tail than cubic, good for spatial slides and window lifts. */
    public static float easeOutQuart(float t) {
        float inv = 1.0f - clamp01(t);
        float sq = inv * inv;
        return 1.0f - sq * sq;
    }

    /** Ease-out with a subtle spring overshoot at the end. */
    public static float easeOutBack(float t, float overshoot) {
        float x = clamp01(t) - 1.0f;
        return 1.0f + (overshoot + 1.0f) * x * x * x + overshoot * x * x;
    }

    /** Raw 0..1 opening progress; below 1 the window is still playing its open animation. */
    public static float openRawProgress(long openTimeMs, long nowMs) {
        return openRawProgress(openTimeMs, nowMs, current());
    }

    public static float openRawProgress(long openTimeMs, long nowMs, Mode mode) {
        return progress(openTimeMs, nowMs, OPEN_DURATION_MS, mode);
    }

    /** Window scale during its opening animation: 0.945 up to 1.0 with a gentle settle. */
    public static float openScale(long openTimeMs, long nowMs) {
        return openScale(openTimeMs, nowMs, current());
    }

    public static float openScale(long openTimeMs, long nowMs, Mode mode) {
        float raw = openRawProgress(openTimeMs, nowMs, mode);
        if (raw >= 1.0f) return 1.0f;
        return 0.945f + 0.055f * easeOutBack(raw, 0.75f);
    }

    /** Vertical lift during a window's opening animation, in GUI pixels (+6 down to 0). */
    public static float openOffsetY(long openTimeMs, long nowMs) {
        return openOffsetY(openTimeMs, nowMs, current());
    }

    public static float openOffsetY(long openTimeMs, long nowMs, Mode mode) {
        float raw = openRawProgress(openTimeMs, nowMs, mode);
        if (raw >= 1.0f) return 0.0f;
        return 6.0f * (1.0f - easeOutQuart(raw));
    }

    /** 0..1 strength of the dimmed backdrop as a window fades in. */
    public static float backdropAlpha(long openTimeMs, long nowMs) {
        return backdropAlpha(openTimeMs, nowMs, current());
    }

    public static float backdropAlpha(long openTimeMs, long nowMs, Mode mode) {
        return easeOutCubic(progress(openTimeMs, nowMs, BACKDROP_DURATION_MS, mode));
    }

    /** 0..1 fade-in progress of a tooltip once its hover delay has elapsed. */
    public static float tooltipAlpha(long shownAtMs, long nowMs) {
        return tooltipAlpha(shownAtMs, nowMs, current());
    }

    public static float tooltipAlpha(long shownAtMs, long nowMs, Mode mode) {
        return easeOutCubic(progress(shownAtMs, nowMs, TOOLTIP_FADE_MS, mode));
    }
}
