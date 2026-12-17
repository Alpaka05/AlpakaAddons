package net.alpaka.addons.features.deathrecap;

import java.util.List;

/**
 * A made-up death in the Glacite Tunnels, for the HUD editor before the first real one and for the
 * screenshot tour. Built through {@link DeathRecapBuilder} from a health history like the action bar
 * would have given it, so it looks exactly like a real card.
 */
public final class DeathRecapSample {
    private DeathRecapSample() {}

    private static final float MAX = 5_000.0f;

    /** The sample death, as if it had happened at {@code nowMs}. */
    public static DeathRecap recap(long nowMs) {
        HealthHistory history = new HealthHistory(256);
        float health = MAX;
        // Ten seconds of ticks: a nibble, regeneration, another nibble, a burn, a heavy hit, the hit
        // that ended it.
        for (int tick = -200; tick <= 0; tick++) {
            HitTag tag = HitTag.NONE;
            switch (tick) {
                case -164 -> health -= 380.0f;
                case -82 -> health -= 260.0f;
                case -52 -> {
                    health -= 1_460.0f;
                    tag = HitTag.FIRE;
                }
                case -24 -> health -= 2_140.0f;
                default -> {
                    if (tick % 20 == 0 && tick > -200) health = Math.min(MAX, health + 45.0f);
                }
            }
            history.add(nowMs + tick * 50L, health, MAX, HealthHistory.SKYBLOCK, tag);
        }
        DeathLine line = DeathLine.parse(" ☠ You were killed by Glacite Mutt.");
        return DeathRecapBuilder.build(history.window(nowMs - DeathRecapBuilder.WINDOW_MS, nowMs), nowMs, line, 0,
                HitTag.NONE, "Glacite Tunnels",
                List.of(new DeathRecap.Mob("Glacite Mutt", 2, 3.2f), new DeathRecap.Mob("Glacite Walker", 1, 7.9f)), 0);
    }
}
