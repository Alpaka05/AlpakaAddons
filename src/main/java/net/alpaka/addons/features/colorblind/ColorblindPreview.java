package net.alpaka.addons.features.colorblind;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Arrays;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Colorblind Mode's swatches in its settings: a row of signal colors as they are now, and below it
 * the same colors with the mode on. With the mode off, a row for every kind, to compare before
 * picking one. The colors are the player's own settings, so a color they changed shows unchanged
 * until Also Adjust My Colors is ticked.
 */
public final class ColorblindPreview {

    private ColorblindPreview() {}

    /**
     * The colors shown, one of each family the mode moves: the solvers' Solution, Next and Wrong,
     * the terminals' Second and Melody, and Etherwarp's target.
     */
    private static final List<ToIntFunction<AlpakaConfig>> SAMPLES = List.of(
            c -> c.dungeonSolverColor, c -> c.dungeonSolverNextColor, c -> c.dungeonSolverWrongColor,
            c -> c.terminalNextColor, c -> c.terminalMelodyColor, c -> c.etherwarpOverlayColor);

    private static final String SWATCH = "█";

    /** The last preview and the colors it was built from: it is asked for every frame. */
    private static int[] builtFor = null;
    private static Component built = Component.empty();

    /** The swatches as they should look now. */
    public static Component text() {
        ColorblindMode.Vision chosen = ColorblindMode.vision();
        ColorblindMode.Vision[] all = ColorblindMode.Vision.ALL;
        int[] key = new int[2 + SAMPLES.size() * all.length];
        key[0] = chosen.ordinal();
        key[1] = AlpakaConfig.instance.colorblindAdjustOwnColors ? 1 : 0;
        for (ColorblindMode.Vision vision : all) {
            for (int i = 0; i < SAMPLES.size(); i++) {
                key[2 + vision.ordinal() * SAMPLES.size() + i] = vision == ColorblindMode.Vision.OFF
                        ? SAMPLES.get(i).applyAsInt(AlpakaConfig.instance)
                        : ColorblindMode.setting(SAMPLES.get(i), vision);
            }
        }
        if (Arrays.equals(key, builtFor)) return built;

        MutableComponent out = Component.empty();
        row(out, key, ColorblindMode.Vision.OFF);
        for (ColorblindMode.Vision vision : all) {
            if (vision == ColorblindMode.Vision.OFF || (chosen != ColorblindMode.Vision.OFF && vision != chosen)) continue;
            out.append("\n");
            row(out, key, vision);
        }
        builtFor = key;
        built = out;
        return out;
    }

    /** One row: the six swatches in that kind's colors, then its name. */
    private static void row(MutableComponent out, int[] key, ColorblindMode.Vision vision) {
        for (int i = 0; i < SAMPLES.size(); i++) {
            int rgb = key[2 + vision.ordinal() * SAMPLES.size() + i] & 0xFFFFFF;
            out.append(Component.literal(SWATCH).withStyle(Style.EMPTY.withColor(rgb)));
            out.append(" ");
        }
        out.append(Component.literal(" " + vision.label).withStyle(Style.EMPTY.withColor(LABEL)));
    }

    /** The row names, a quiet grey that reads on the preview's dark box. */
    private static final int LABEL = 0xA8A8A8;
}
