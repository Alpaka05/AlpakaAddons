package net.alpaka.addons.features.healthbar;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/**
 * One long row of hearts in place of two short ones and the hunger bar.
 *
 * SkyBlock has no hunger, yet vanilla keeps the hunger bar on the right and stacks the player's
 * forty health points into two rows of ten hearts on the left, with absorption from effects on a
 * third row above. Here a row holds twenty hearts: the left ten stay exactly where vanilla puts them,
 * the right ten take the hunger bar's exact place, and the gap between the two halves is left for the
 * experience level number. The absorption hearts drop a row to sit directly on top of the health, the
 * air bubbles follow, and the armor bar goes too: SkyBlock reports defence in the action bar, so its
 * icons only took space.
 *
 * Centred, the row is one piece over the middle of the hotbar instead of two halves around the
 * level number, which then moves down onto the experience bar; every row, absorption's included, is
 * centred on its own length. Absorption can also go gold over the
 * first hearts - used up before the red ones, as it is in the game - or be left out.
 *
 * The hearts themselves are vanilla's: damage blink, regeneration bounce, low-health shake, the
 * poison, wither and frozen tints and the hardcore variants all behave exactly as before, and a
 * resource pack that recolors the vanilla hearts recolors these too.
 */
public final class WideHealthBarFeature {
    /** The ten hearts vanilla draws on the left plus the ten that take the hunger bar's place. */
    public static final int HEARTS_PER_ROW = 20;
    private static final int HEART_SIZE = 9;
    private static final int HEART_STEP = 8;
    /** Where vanilla puts the lowest row of hearts, up from the bottom of the screen. */
    private static final int FIRST_ROW_TOP = 39;
    /** Icons in a right-hand vanilla bar run from its right edge leftwards, nine wide and eight apart. */
    private static final int RIGHT_BAR_WIDTH = (HEARTS_PER_ROW / 2 - 1) * HEART_STEP + HEART_SIZE;

    /** The absorption modes, by {@link AlpakaConfig#wideHealthBarAbsorption}. */
    public static final String[] ABSORPTION_NAMES = {"Own Row", "On Hearts", "Hidden"};
    private static final int ABSORPTION_MERGED = 1;
    private static final int ABSORPTION_HIDDEN = 2;

    private WideHealthBarFeature() {
    }

    public static boolean centered() {
        return AlpakaConfig.instance.wideHealthBarEnabled && AlpakaConfig.instance.wideHealthBarCentered;
    }

    /** Whether absorption takes rows of its own, as vanilla does. */
    private static boolean absorptionOwnRow() {
        int mode = AlpakaConfig.instance.wideHealthBarAbsorption;
        return mode != ABSORPTION_MERGED && mode != ABSORPTION_HIDDEN;
    }

    /**
     * Where a column sits: the first ten hearts at vanilla's own positions, the next ten in the hunger
     * bar's slots, reading left to right so the row fills the way one bar would.
     */
    public static int columnX(int column, int xLeft, int xRight) {
        if (column < HEARTS_PER_ROW / 2) {
            return xLeft + column * HEART_STEP;
        }
        return xRight - RIGHT_BAR_WIDTH + (column - HEARTS_PER_ROW / 2) * HEART_STEP;
    }

    /**
     * How many rows of twenty the hearts take. Mirrors vanilla's own count, including the way the
     * max health is widened to whatever the current or displayed health happens to be.
     */
    public static int rows(Player player, int displayHealth) {
        int currentHealth = Mth.ceil(player.getHealth());
        float maxHealth = Math.max((float) player.getAttributeValue(Attributes.MAX_HEALTH), Math.max(displayHealth, currentHealth));
        return rows(maxHealth, Mth.ceil(player.getAbsorptionAmount()));
    }

    private static int rows(float maxHealth, int absorption) {
        int extra = absorptionOwnRow() ? absorption : 0;
        if (centered() && extra > 0) {
            // Centred, absorption starts a row of its own instead of filling up the last health row.
            return Mth.ceil(Mth.ceil(maxHealth / 2.0F) / (float) HEARTS_PER_ROW)
                    + Mth.ceil(Mth.ceil(extra / 2.0F) / (float) HEARTS_PER_ROW);
        }
        return Mth.ceil((maxHealth + extra) / 2.0F / HEARTS_PER_ROW);
    }

    /** Vanilla's row pitch: ten pixels, squeezed once a player somehow needs more than two rows. */
    public static int rowHeight(int rows) {
        return Math.max(10 - (rows - 2), 3);
    }

    /** How far up from the bottom of the screen the hearts reach, with the air bubbles above them if shown. */
    public static int stackTop(int rows, boolean airShown) {
        int top = FIRST_ROW_TOP + (rows - 1) * rowHeight(rows);
        return airShown ? top + 10 : top;
    }

    /**
     * Draws the hearts in rows of twenty. Takes exactly what vanilla's own heart pass takes, so the
     * mixin swaps one for the other; the logic is vanilla's with the row length changed and the
     * right half moved into the hunger bar's slots.
     */
    public static void renderHearts(GuiGraphicsExtractor graphics, Player player, int xLeft, int xRight, int yLineBase,
                                    int heartOffsetIndex, float maxHealth, int currentHealth, int oldHealth,
                                    int absorption, boolean blink, RandomSource random) {
        HeartStyle style = HeartStyle.forPlayer(player);
        HeartStyle absorbing = style == HeartStyle.WITHERED ? style : HeartStyle.ABSORBING;
        boolean hardcore = player.level().getLevelData().isHardcore();
        int healthContainers = Mth.ceil(maxHealth / 2.0);
        int maxHealthHalves = healthContainers * 2;
        boolean ownRow = absorptionOwnRow();
        // Gold over the first hearts: as much of the absorption as the health row can show.
        int goldHalves = AlpakaConfig.instance.wideHealthBarAbsorption == ABSORPTION_MERGED
                ? Math.min(absorption, maxHealthHalves) : 0;
        int absorptionContainers = ownRow ? Mth.ceil(absorption / 2.0) : 0;
        int rowHeight = rowHeight(rows(maxHealth, absorption));

        boolean centered = centered();
        int healthRows = Mth.ceil(healthContainers / (float) HEARTS_PER_ROW);

        for (int index = healthContainers + absorptionContainers - 1; index >= 0; index--) {
            int x;
            int row;
            if (centered) {
                // Health and absorption each in rows of their own, every row centred on its own length.
                boolean health = index < healthContainers;
                int i = health ? index : index - healthContainers;
                int total = health ? healthContainers : absorptionContainers;
                int inRow = Math.min(HEARTS_PER_ROW, total - (i / HEARTS_PER_ROW) * HEARTS_PER_ROW);
                int width = (inRow - 1) * HEART_STEP + HEART_SIZE;
                x = (xLeft + xRight) / 2 - width / 2 + (i % HEARTS_PER_ROW) * HEART_STEP;
                row = (health ? 0 : healthRows) + i / HEARTS_PER_ROW;
            } else {
                x = columnX(index % HEARTS_PER_ROW, xLeft, xRight);
                row = index / HEARTS_PER_ROW;
            }
            int y = yLineBase - row * rowHeight;
            if (currentHealth + absorption <= 4) {
                y += random.nextInt(2);
            }
            if (index < healthContainers && index == heartOffsetIndex) {
                y -= 2;
            }

            blit(graphics, HeartStyle.CONTAINER.sprite(hardcore, false, blink), x, y);
            int halves = index * 2;
            if (index >= healthContainers) {
                int absorptionHalves = halves - maxHealthHalves;
                if (absorptionHalves < absorption) {
                    blit(graphics, absorbing.sprite(hardcore, absorptionHalves + 1 == absorption, false), x, y);
                }
            }
            if (blink && halves < oldHealth) {
                blit(graphics, style.sprite(hardcore, halves + 1 == oldHealth, true), x, y);
            }
            if (halves < currentHealth) {
                blit(graphics, style.sprite(hardcore, halves + 1 == currentHealth, false), x, y);
            }
            if (index < healthContainers && halves < goldHalves) {
                blit(graphics, absorbing.sprite(hardcore, halves + 1 == goldHalves, false), x, y);
            }
        }
    }

    private static void blit(GuiGraphicsExtractor graphics, Identifier sprite, int x, int y) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, HEART_SIZE, HEART_SIZE);
    }

    /** Vanilla's heart sprites by name; its own enum for them is private, so this mirrors it. */
    private enum HeartStyle {
        CONTAINER("container", "container", "container_hardcore", "container_hardcore"),
        NORMAL("full", "half", "hardcore_full", "hardcore_half"),
        POISONED("poisoned_full", "poisoned_half", "poisoned_hardcore_full", "poisoned_hardcore_half"),
        WITHERED("withered_full", "withered_half", "withered_hardcore_full", "withered_hardcore_half"),
        ABSORBING("absorbing_full", "absorbing_half", "absorbing_hardcore_full", "absorbing_hardcore_half"),
        FROZEN("frozen_full", "frozen_half", "frozen_hardcore_full", "frozen_hardcore_half");

        /** Indexed by hardcore, half and blinking; see {@link #sprite}. */
        private final Identifier[] sprites = new Identifier[8];

        HeartStyle(String full, String half, String hardcoreFull, String hardcoreHalf) {
            String[] names = {full, half, hardcoreFull, hardcoreHalf};
            for (int i = 0; i < names.length; i++) {
                sprites[i * 2] = Identifier.withDefaultNamespace("hud/heart/" + names[i]);
                sprites[i * 2 + 1] = Identifier.withDefaultNamespace("hud/heart/" + names[i] + "_blinking");
            }
        }

        Identifier sprite(boolean hardcore, boolean half, boolean blinking) {
            return sprites[((hardcore ? 2 : 0) + (half ? 1 : 0)) * 2 + (blinking ? 1 : 0)];
        }

        static HeartStyle forPlayer(Player player) {
            if (player.hasEffect(MobEffects.POISON)) return POISONED;
            if (player.hasEffect(MobEffects.WITHER)) return WITHERED;
            if (player.isFullyFrozen()) return FROZEN;
            return NORMAL;
        }
    }
}
