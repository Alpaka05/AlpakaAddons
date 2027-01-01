package net.alpaka.addons.features.hitmarker;

/**
 * The X around the crosshair over time: which kind of hit it shows, how far its arms are pushed
 * out, and how opaque it is. No game code, so the rules that keep it from flickering are tested on
 * their own.
 *
 * A hit pops the arms outward and lets them snap back in, holds, then fades. Hits that follow each
 * other quickly do not restart that from scratch, which would make the arms jump every few frames
 * in a fast fight: the marker stays up, and each new hit only nudges the arms out again from where
 * they are. A crit or a kill takes over a plain hit right away; a plain hit that comes in while a
 * crit or kill is still having its moment leaves it on screen instead of turning it white again.
 */
final class HitMarkerAnimation {

    /** What the marker shows, lowest first: a later, higher kind takes over a lower one. */
    enum Kind { HIT, CRIT, KILL }

    /**
     * One frame of the marker: its kind, its opacity (0 to 1), how far its arms are pushed out in
     * GUI pixels, and for a kill how much of the white flash at its start is left (0 to 1).
     */
    record Frame(Kind kind, float alpha, float push, float flash) {}

    /** How long the arms take to snap back in after a hit pushed them out. */
    static final float POP_MS = 90f;
    /** How far a hit pushes the arms out, in GUI pixels, by kind. */
    private static final float[] FULL_KICK = {2.0f, 2.5f, 3.0f};
    /** The nudge for a hit right after another, so a stream of hits does not shake the marker. */
    static final float SMALL_KICK = 1.0f;
    /** Hits closer together than this count as one stream. */
    static final long STREAM_MS = 120L;

    /** The kill's second beat: when it starts after the kill, how long it takes, how far it swells. */
    private static final float PULSE_DELAY_MS = 70f;
    private static final float PULSE_MS = 150f;
    private static final float PULSE_PUSH = 1.0f;
    /** How long the white flash at the start of a kill takes to fade into its color. */
    private static final float FLASH_MS = 100f;

    /** The share of its time a marker stays fully opaque before it fades. */
    private static final float HOLD_SHARE = 0.5f;
    /** A kill stays this much longer than a hit, so its pulse can play out. */
    private static final float KILL_LENGTH = 1.5f;
    /**
     * The share of a crit's or kill's time in which a plain hit leaves it on screen. Afterwards the
     * plain hit shows as one again.
     */
    private static final float KIND_HOLD_SHARE = 0.5f;

    private Kind kind;
    /** When the opacity's clock last started: the latest hit. */
    private long shownAt;
    /** When the current kind took over. */
    private long kindAt;
    /** When the arms were last pushed out, and how far. */
    private long kickAt;
    private float kickFrom;
    /** When the current kill's pulse started. */
    private long pulseAt;
    private long lastTriggerAt;

    /** How long a marker of this kind stays, given the configured duration for a hit. */
    static long duration(Kind kind, long hitMs) {
        return kind == Kind.KILL ? Math.round(hitMs * KILL_LENGTH) : hitMs;
    }

    /** A hit of this kind landed at {@code now}. */
    void trigger(Kind hit, long now, long hitMs) {
        if (frame(now, hitMs) == null) {
            kind = hit;
            shownAt = kindAt = kickAt = pulseAt = now;
            kickFrom = FULL_KICK[hit.ordinal()];
            lastTriggerAt = now;
            return;
        }
        float pushNow = popPush(now);
        boolean stream = now - lastTriggerAt < STREAM_MS;
        if (hit.ordinal() > kind.ordinal()) {
            // A crit or kill takes over at once, with its own, bigger pop.
            kind = hit;
            kindAt = pulseAt = now;
            kick(now, Math.max(pushNow, FULL_KICK[hit.ordinal()]));
        } else if (hit == kind) {
            kick(now, Math.max(pushNow, stream ? SMALL_KICK : FULL_KICK[hit.ordinal()]));
            // Another kill a moment later beats again; kills in one stream (one sweep) beat once.
            if (hit == Kind.KILL && !stream) kindAt = pulseAt = now;
        } else if (now - kindAt < KIND_HOLD_SHARE * duration(kind, hitMs)) {
            // A plain hit while the crit or kill is still fresh keeps it up, in its color.
            kick(now, Math.max(pushNow, SMALL_KICK));
        } else {
            kind = hit;
            kindAt = now;
            kick(now, Math.max(pushNow, SMALL_KICK));
        }
        shownAt = now;
        lastTriggerAt = now;
    }

    private void kick(long now, float push) {
        kickAt = now;
        kickFrom = push;
    }

    /** The marker at {@code now}, or null when none is showing. */
    Frame frame(long now, long hitMs) {
        if (kind == null) return null;
        long length = duration(kind, hitMs);
        long age = now - shownAt;
        if (age < 0 || age >= length) return null;

        float hold = HOLD_SHARE * length;
        float alpha = 1f;
        if (age > hold) {
            float fade = (age - hold) / (length - hold);
            alpha = 1f - fade * fade;
        }
        float push = popPush(now);
        float flash = 0f;
        if (kind == Kind.KILL) {
            push += pulse(now);
            flash = Math.max(0f, 1f - (now - kindAt) / FLASH_MS);
        }
        return new Frame(kind, alpha, push, flash);
    }

    /** The push left from the last kick: all of it at first, none once the arms have snapped back. */
    private float popPush(long now) {
        float t = Math.min(1f, Math.max(0f, (now - kickAt) / POP_MS));
        float rest = 1f - t;
        return kickFrom * rest * rest * rest;
    }

    /** The kill's second beat, a soft swell out and back in. */
    private float pulse(long now) {
        float t = (now - pulseAt - PULSE_DELAY_MS) / PULSE_MS;
        if (t <= 0f || t >= 1f) return 0f;
        return PULSE_PUSH * (float) Math.sin(Math.PI * t);
    }

    /** Takes the marker off the screen at once, as for a new world. */
    void clear() {
        kind = null;
    }
}
