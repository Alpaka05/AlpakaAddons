package net.alpaka.addons.features.worldage;

import net.minecraft.client.Minecraft;

/** The server's day the Performance HUD shows, and the colour it is shown in. */
public final class WorldAgeFeature {

    private WorldAgeFeature() {}

    public static int getDayColor(long day) {
        if (day == WorldClockTracker.UNKNOWN_DAY) {
            return 0xFFAAAAAA; // Gray (unknown)
        } else if (day > 30) {
            return 0xFFFF5555; // Red (>30)
        } else if (day >= 25) {
            return 0xFFFFAA00; // Orange (25-30)
        } else {
            return 0xFF55FF55; // Green (<25)
        }
    }

    /** The server's day, or {@link WorldClockTracker#UNKNOWN_DAY}; see {@link WorldClockTracker}. */
    public static long getWorldDay() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return WorldClockTracker.UNKNOWN_DAY;
        return WorldClockTracker.getDay(mc.level);
    }
}
