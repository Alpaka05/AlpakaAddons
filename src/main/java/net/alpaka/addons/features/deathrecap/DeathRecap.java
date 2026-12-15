package net.alpaka.addons.features.deathrecap;

import java.util.List;

/**
 * One death, worked out once when it happens: everything the card shows, and nothing it has to
 * compute again while it is up.
 *
 * @param timeMs      when the death line arrived, wall clock
 * @param line        what the death line said
 * @param killerColor the color Hypixel gave the killer's name, or 0 for none worth keeping
 * @param place       the sidebar's location line at the time ("Glacite Tunnels"), or null
 * @param absolute    whether the values are SkyBlock health; otherwise percent of the maximum, from
 *                    vanilla's hearts, for want of an action bar
 * @param maxHealth   the maximum health at the end, in the values' unit
 * @param top         the top of the graph's scale: the maximum, or more while absorption lifted the
 *                    health above it
 * @param steps       the health over the last seconds as steps, the last one the death itself at 0
 * @param hits        the biggest drops, biggest first
 * @param peak        the highest health in the window
 * @param fallMs      how long it took from the last time at that peak to the death
 * @param windowMs    how far back the graph reaches
 * @param mobs        the mobs the player could see, nearest first; null when the setting is off
 * @param moreMobs    how many further kinds of mob were in sight beyond {@code mobs}
 */
public record DeathRecap(long timeMs, DeathLine line, int killerColor, String place, boolean absolute,
                         float maxHealth, float top, List<Step> steps, List<Hit> hits, float peak, long fallMs,
                         long windowMs, List<Mob> mobs, int moreMobs) {

    /**
     * From {@code offsetMs} on (negative: before the death) the health was {@code value}, until the
     * next step.
     */
    public record Step(long offsetMs, float value) {}

    /**
     * A drop of {@code amount} at {@code offsetMs} (negative: before the death). {@code fatal} is the
     * last one, from the last health seen down to the death.
     */
    public record Hit(long offsetMs, float amount, HitTag tag, boolean fatal) {}

    /** A kind of mob in sight, how many of them, and how far the nearest was. */
    public record Mob(String name, int count, float distance) {}

    /** Whether there is any health to draw at all. */
    public boolean hasHealth() {
        return steps.size() > 1;
    }
}
