package net.alpaka.addons.features.deathrecap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Turns the last seconds of health history into a {@link DeathRecap} when a death line arrives.
 *
 * <p>SkyBlock never kills the player the vanilla way: there is no death screen, Hypixel moves the
 * player to the island's spawn (or turns them into a dungeon ghost) and fills the health back up.
 * So the history's last samples may already be the respawn, an action bar with full health. A climb
 * of {@link #REFILL} of the maximum in the last second before the line is that refill and is cut
 * off; a heal that large that late does not happen. A teleport is no sign of it: an Etherwarp or an
 * Aspect of the Void jump shortly before the death would cut off its last hits.
 *
 * <p>The death itself is added as a last step to 0. The drop to it is the fatal hit: whatever health
 * the last action bar still showed. Its damage event can come in the same tick as the death line,
 * before the next sample saw it, so the caller passes what that event said.
 */
public final class DeathRecapBuilder {
    private DeathRecapBuilder() {}

    /** How far back the card looks. */
    public static final long WINDOW_MS = 10_000L;

    /** A climb this large, as a share of the maximum, in the last second is the respawn's refill. */
    static final float REFILL = 0.4f;

    /** How close before the death line a refill can be. */
    static final long REFILL_TAIL_MS = 1_000L;

    /** How many hits the card lists. */
    public static final int MAX_HITS = 3;

    /** Drops below this share of the maximum are not hits: the small steps of regeneration noise. */
    static final float MIN_HIT = 0.005f;

    /**
     * @param window      the history up to the death line
     * @param deathMs     when the death line arrived
     * @param killerColor the color Hypixel gave the killer's name in the line, or 0
     * @param fatalTag    what a damage event no sample has seen yet said, for the fatal hit
     * @param mobs        the mobs in sight, or null when the setting is off
     */
    public static DeathRecap build(HealthHistory.Window window, long deathMs, DeathLine line, int killerColor,
                                   HitTag fatalTag, String place, List<DeathRecap.Mob> mobs, int moreMobs) {
        int n = 0;
        while (n < window.size() && window.times()[n] <= deathMs) n++;

        boolean absolute = n > 0;
        for (int i = 0; i < n; i++) {
            if (!window.skyblock(i)) {
                absolute = false;
                break;
            }
        }
        float[] value = new float[n];
        float[] max = new float[n];
        for (int i = 0; i < n; i++) {
            float m = window.max()[i];
            max[i] = absolute ? m : 100.0f;
            value[i] = absolute ? window.health()[i] : (m > 0.0f ? window.health()[i] / m * 100.0f : 0.0f);
        }
        for (int i = 1; i < n; i++) {
            if (window.times()[i] >= deathMs - REFILL_TAIL_MS && value[i] - value[i - 1] >= REFILL * max[i]) {
                n = i;
                break;
            }
        }

        if (n == 0) {
            return new DeathRecap(deathMs, line, killerColor, place, absolute, 0.0f, 1.0f,
                    List.of(new DeathRecap.Step(0L, 0.0f)), List.of(), 0.0f, 0L, WINDOW_MS, mobs, moreMobs);
        }

        List<DeathRecap.Step> steps = new ArrayList<>();
        List<DeathRecap.Hit> hits = new ArrayList<>();
        steps.add(new DeathRecap.Step(window.times()[0] - deathMs, value[0]));
        int lastChange = 0;
        for (int i = 1; i < n; i++) {
            if (value[i] == value[i - 1]) continue;
            long offset = window.times()[i] - deathMs;
            steps.add(new DeathRecap.Step(offset, value[i]));
            float drop = value[i - 1] - value[i];
            if (drop > MIN_HIT * max[i]) hits.add(new DeathRecap.Hit(offset, drop, tag(window, lastChange, i), false));
            lastChange = i;
        }
        float last = value[n - 1];
        if (last > 0.0f) {
            steps.add(new DeathRecap.Step(0L, 0.0f));
            HitTag tag = tag(window, lastChange, n - 1);
            hits.add(new DeathRecap.Hit(0L, last, tag != HitTag.NONE ? tag : fatalTag, true));
        }
        // Biggest first; of two the same, the later one, which is closer to what killed.
        hits.sort(Comparator.comparingDouble((DeathRecap.Hit h) -> -h.amount())
                .thenComparing(Comparator.comparingLong(DeathRecap.Hit::offsetMs).reversed()));
        List<DeathRecap.Hit> top = List.copyOf(hits.subList(0, Math.min(MAX_HITS, hits.size())));

        float peak = 0.0f;
        for (int i = 0; i < n; i++) peak = Math.max(peak, value[i]);
        int lastPeak = 0;
        for (int i = 0; i < n; i++) if (value[i] == peak) lastPeak = i;
        long leftPeakAt = deathMs;
        for (int i = lastPeak + 1; i < n; i++) {
            if (value[i] != peak) {
                leftPeakAt = window.times()[i];
                break;
            }
        }
        float maxHealth = max[n - 1];
        return new DeathRecap(deathMs, line, killerColor, place, absolute, maxHealth, Math.max(maxHealth, peak),
                List.copyOf(steps), top, peak, deathMs - leftPeakAt, WINDOW_MS, mobs, moreMobs);
    }

    /**
     * What was tagged after the health's last change, up to this one, the latest tag first: the
     * damage event comes with the hit, the action bar with the new health only a moment later.
     */
    private static HitTag tag(HealthHistory.Window window, int afterIndex, int upToIndex) {
        for (int i = upToIndex; i > afterIndex; i--) {
            HitTag tag = window.tag(i);
            if (tag != HitTag.NONE) return tag;
        }
        return HitTag.NONE;
    }
}
