package net.alpaka.addons.features.dopamine;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * The settings' Test Effects button: a few seconds of made-up mining, so the coins, the combo and the
 * sounds can be judged without a vein. It runs on a combo of its own and never touches the best one.
 */
public final class DopaminePreview {

    private static final long HIT_MS = 180;
    private static final int HITS = 56;
    private static final String[] GEMSTONES = {"Jade", "Topaz", "Sapphire", "Ruby", "Amethyst"};

    private static final MiningCombo COMBO = new MiningCombo(DopamineMining.LISTENER);

    private static int hits = HITS;
    private static long nextAt;

    private DopaminePreview() {
    }

    /** Starts it; it waits until no menu is in the way. Without a world only the sounds are left to show. */
    public static void start() {
        if (Minecraft.getInstance().level == null) {
            MiningSounds.proc(3, 0);
            return;
        }
        COMBO.clear();
        hits = 0;
        nextAt = Util.getMillis();
    }

    static void stop() {
        COMBO.clear();
        hits = HITS;
    }

    /** The preview's combo while it runs or fades, else null. */
    static MiningCombo combo(long now) {
        return COMBO.count() > 0 || COMBO.endedCount(now) > 0 ? COMBO : null;
    }

    static void tick(long now) {
        if (hits < HITS && now >= nextAt && Minecraft.getInstance().gui.screen() == null) {
            nextAt = now + HIT_MS;
            hits++;
            COMBO.broke(new MiningRhythm.Break(hits % 9 == 5 ? MiningRhythm.Grade.CLEAN : MiningRhythm.Grade.PERFECT, hits % 3 != 0), 0, now);
            if (hits % 7 == 4) COMBO.spread("SPREAD", 0, now);
            // One of each size, the biggest last.
            if (hits % 10 == 2) {
                int size = Math.min(5, hits / 10 + 1);
                String gemstone = GEMSTONES[size - 1];
                COMBO.pristine(size, now);
                MiningSounds.proc(size, size - 1);
                if (AlpakaConfig.instance.dopamineCoins) {
                    CoinBursts.burst(DopamineMining.origin(now), gemstone, size, 25L * size * PristineProcs.price("Flawed", gemstone));
                }
            }
        }
        if (COMBO.count() > 0) COMBO.tick((int) HIT_MS, 3_000, now);
    }
}
