package net.alpaka.addons.client.gui;

import net.alpaka.addons.config.AlpakaConfig;

/**
 * Shared timing, easing, stagger and spring helpers for the Alpaka menus.
 *
 * The player picks between Off (everything snaps immediately), Smooth (lush, unhurried transitions
 * with staggered cascades, spring toggles and generous motion) and Fast (crisp, nimble transitions
 * that stay out of the way). Exponential damping and analytical springs keep motion consistent at
 * any framerate.
 */
public final class MenuAnimations {
    private MenuAnimations() {}

    /**
     * Choice labels for the Menu Animations config option, in menu order (Off, Fast, Smooth).
     * The config saves a mode's ordinal in {@link Mode} instead, so reordering the list never
     * changes an already saved choice.
     */
    public static final String[] NAMES = {"Off", "Fast", "Smooth"};

    /** Base duration of a window's opening animation, in milliseconds (Smooth mode). */
    public static final float OPEN_DURATION_MS = 400.0f;
    /** Base duration of a window's closing animation, in milliseconds (Smooth mode). */
    public static final float CLOSE_DURATION_MS = 250.0f;
    /** Base duration of the dimmed backdrop fade-in, in milliseconds (Smooth mode). */
    public static final float BACKDROP_DURATION_MS = 340.0f;
    /** Base duration of a section or feature switch cascade, in milliseconds (Smooth mode). */
    public static final float PANEL_SWITCH_MS = 380.0f;
    /** Base duration of a header title transition, in milliseconds (Smooth mode). */
    public static final float TITLE_SWITCH_MS = 330.0f;
    /** Base duration of a tooltip's entrance once its hover delay has passed, in milliseconds. */
    public static final float TOOLTIP_FADE_MS = 230.0f;
    /** Base duration of a tactile click press pulse, in milliseconds (Smooth mode). */
    public static final float PRESS_PULSE_MS = 230.0f;

    /**
     * How the menus animate. New modes go at the end, as the config saves the ordinal.
     */
    public enum Mode {
        OFF(0.0f, 0.0f, 0.0f, 0.0f),
        SMOOTH(1.0f, 1.0f, 1.0f, 1.0f),
        FAST(0.45f, 1.95f, 0.25f, 0.42f);

        /** Multiplier on timed transition durations. */
        public final float durationScale;
        /** Multiplier on exponential damping rates. */
        public final float speedScale;
        /** Multiplier on per-row cascade stagger delays. */
        public final float staggerScale;
        /** Multiplier on spatial slide distances and subtle hover/press motion. */
        public final float motionScale;

        Mode(float durationScale, float speedScale, float staggerScale, float motionScale) {
            this.durationScale = durationScale;
            this.speedScale = speedScale;
            this.staggerScale = staggerScale;
            this.motionScale = motionScale;
        }

        /** The modes in the order of {@link #NAMES}: Off, Fast, Smooth. */
        public static final Mode[] MENU_ORDER = {OFF, FAST, SMOOTH};

        public boolean enabled() {
            return this != OFF;
        }

        /** Position of this mode in {@link #MENU_ORDER} / {@link #NAMES}. */
        public int menuIndex() {
            for (int i = 0; i < MENU_ORDER.length; i++) {
                if (MENU_ORDER[i] == this) return i;
            }
            return MENU_ORDER.length - 1;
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

    /**
     * Sub-stepped damped harmonic spring for tactile controls (such as toggle switches in Smooth
     * mode). {@code state[0]} holds position, {@code state[1]} holds velocity. In Fast mode falls
     * back to crisp exponential damping; in Off mode snaps immediately.
     */
    public static void spring(float[] state, float target, float deltaSec, float stiffness, float damping, Mode mode) {
        if (!mode.enabled()) {
            state[0] = target;
            state[1] = 0.0f;
            return;
        }
        if (mode == Mode.FAST) {
            state[0] = damp(state[0], target, deltaSec, 11.0f, mode);
            state[1] = 0.0f;
            return;
        }
        float dt = Math.min(0.05f, Math.max(0.0f, deltaSec));
        if (dt <= 0.0f) return;
        // Fixed small substeps keep the spring stable even during frame hiccups.
        int steps = Math.max(1, (int) Math.ceil(dt / 0.008f));
        float h = dt / steps;
        float pos = state[0];
        float vel = state[1];
        for (int i = 0; i < steps; i++) {
            float force = (target - pos) * stiffness - vel * damping;
            vel += force * h;
            pos += vel * h;
        }
        if (Math.abs(target - pos) < 0.001f && Math.abs(vel) < 0.01f) {
            pos = target;
            vel = 0.0f;
        }
        state[0] = pos;
        state[1] = vel;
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

    /**
     * Staggered 0..1 progress for item {@code visibleIndex} in a cascading entrance. Caps the delay
     * after the first 10 visible items so long lists stay responsive.
     */
    public static float staggerProgress(long startMs, long nowMs, int visibleIndex,
                                        float baseDurationMs, float staggerDelayMs) {
        return staggerProgress(startMs, nowMs, visibleIndex, baseDurationMs, staggerDelayMs, current());
    }

    public static float staggerProgress(long startMs, long nowMs, int visibleIndex,
                                        float baseDurationMs, float staggerDelayMs, Mode mode) {
        if (!mode.enabled() || startMs <= 0L) return 1.0f;
        int capped = Math.max(0, Math.min(visibleIndex, 10));
        long delayedStart = startMs + Math.round(capped * staggerDelayMs * mode.staggerScale);
        return progress(delayedStart, nowMs, baseDurationMs, mode);
    }

    /**
     * Brief tactile click scale pulse: dips gently inward and rebounds smoothly to 1.0.
     */
    public static float pressScale(long pressedAtMs, long nowMs) {
        return pressScale(pressedAtMs, nowMs, current());
    }

    public static float pressScale(long pressedAtMs, long nowMs, Mode mode) {
        if (!mode.enabled() || pressedAtMs <= 0L) return 1.0f;
        float t = progress(pressedAtMs, nowMs, PRESS_PULSE_MS, mode);
        if (t >= 1.0f) return 1.0f;
        float wave = (float) Math.sin(Math.PI * easeOutCubic(t));
        return 1.0f - 0.028f * mode.motionScale * wave;
    }

    public static float clamp01(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    /** Fast start, gentle settle. */
    public static float easeOutCubic(float t) {
        float inv = 1.0f - clamp01(t);
        return 1.0f - inv * inv * inv;
    }

    /** Soft tail, good for spatial slides and window lifts. */
    public static float easeOutQuart(float t) {
        float inv = 1.0f - clamp01(t);
        float sq = inv * inv;
        return 1.0f - sq * sq;
    }

    /** Extra-velvety deceleration tail for prominent glides and cascades. */
    public static float easeOutQuint(float t) {
        float inv = 1.0f - clamp01(t);
        float sq = inv * inv;
        return 1.0f - sq * sq * inv;
    }

    /** Ease-out with a gentle spring settle at the end. */
    public static float easeOutBack(float t, float overshoot) {
        float x = clamp01(t) - 1.0f;
        return 1.0f + (overshoot + 1.0f) * x * x * x + overshoot * x * x;
    }

    /** Ease-in for closing animations so the window accelerates cleanly away. */
    public static float easeInCubic(float t) {
        float c = clamp01(t);
        return c * c * c;
    }

    /** Raw 0..1 opening progress; below 1 the window is still playing its open animation. */
    public static float openRawProgress(long openTimeMs, long nowMs) {
        return openRawProgress(openTimeMs, nowMs, current());
    }

    public static float openRawProgress(long openTimeMs, long nowMs, Mode mode) {
        return progress(openTimeMs, nowMs, OPEN_DURATION_MS, mode);
    }

    /** Window scale during its opening animation: 0.88 up to 1.0 in Smooth, 0.95 up to 1.0 in Fast. */
    public static float openScale(long openTimeMs, long nowMs) {
        return openScale(openTimeMs, nowMs, current());
    }

    public static float openScale(long openTimeMs, long nowMs, Mode mode) {
        float raw = openRawProgress(openTimeMs, nowMs, mode);
        if (raw >= 1.0f) return 1.0f;
        float delta = 0.12f * mode.motionScale;
        float overshoot = mode == Mode.SMOOTH ? 1.05f : 0.65f;
        return (1.0f - delta) + delta * easeOutBack(raw, overshoot);
    }

    /** Vertical float during a window's opening animation, in GUI pixels (+18 down to 0 in Smooth). */
    public static float openOffsetY(long openTimeMs, long nowMs) {
        return openOffsetY(openTimeMs, nowMs, current());
    }

    public static float openOffsetY(long openTimeMs, long nowMs, Mode mode) {
        float raw = openRawProgress(openTimeMs, nowMs, mode);
        if (raw >= 1.0f) return 0.0f;
        return 18.0f * mode.motionScale * (1.0f - easeOutQuint(raw));
    }

    /** Window alpha during opening: fades in cleanly over the first ~55% of the open animation. */
    public static float openAlpha(long openTimeMs, long nowMs) {
        return openAlpha(openTimeMs, nowMs, current());
    }

    public static float openAlpha(long openTimeMs, long nowMs, Mode mode) {
        if (!mode.enabled() || openTimeMs <= 0L) return 1.0f;
        return easeOutCubic(progress(openTimeMs, nowMs, OPEN_DURATION_MS * 0.55f, mode));
    }

    /** Raw 0..1 closing progress; reaches 1 when the screen may be dismissed. */
    public static float closeRawProgress(long closeTimeMs, long nowMs) {
        return closeRawProgress(closeTimeMs, nowMs, current());
    }

    public static float closeRawProgress(long closeTimeMs, long nowMs, Mode mode) {
        return progress(closeTimeMs, nowMs, CLOSE_DURATION_MS, mode);
    }

    /** Window scale during its closing animation: shrinks smoothly away. */
    public static float closeScale(long closeTimeMs, long nowMs) {
        return closeScale(closeTimeMs, nowMs, current());
    }

    public static float closeScale(long closeTimeMs, long nowMs, Mode mode) {
        float raw = closeRawProgress(closeTimeMs, nowMs, mode);
        if (raw <= 0.0f) return 1.0f;
        return 1.0f - 0.09f * mode.motionScale * easeOutCubic(raw);
    }

    /** Vertical drop during a window's closing animation, in GUI pixels (0 down to +14 in Smooth). */
    public static float closeOffsetY(long closeTimeMs, long nowMs) {
        return closeOffsetY(closeTimeMs, nowMs, current());
    }

    public static float closeOffsetY(long closeTimeMs, long nowMs, Mode mode) {
        float raw = closeRawProgress(closeTimeMs, nowMs, mode);
        if (raw <= 0.0f) return 0.0f;
        return 14.0f * mode.motionScale * easeOutCubic(raw);
    }

    /** Window and backdrop fade-out alpha during closing (1 down to 0). */
    public static float closeAlpha(long closeTimeMs, long nowMs) {
        return closeAlpha(closeTimeMs, nowMs, current());
    }

    public static float closeAlpha(long closeTimeMs, long nowMs, Mode mode) {
        float raw = closeRawProgress(closeTimeMs, nowMs, mode);
        return 1.0f - easeOutCubic(raw);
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
        return easeOutQuart(progress(shownAtMs, nowMs, TOOLTIP_FADE_MS, mode));
    }
}
