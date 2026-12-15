package net.alpaka.addons.features.dungeon.terminal;

import net.alpaka.addons.features.dungeon.terminal.TerminalSolution.Mark;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which color each cell of the custom terminal window gets, and the words around the grid. */
class TerminalGuiPaletteTest {

    private static final TerminalGuiPalette PALETTE = new TerminalGuiPalette(
            0xFF00FF00, 0xFF0000FF, 0xFF8800FF, 0xFF11FF11, 0xFFFF7711, 0xFFFF00FF, 0xE0101014, 0x1FFFFFFF,
            0xFFEDEDED, 30);

    @Test
    void clickInOrderByItsMarks() {
        TerminalSolution s = TerminalSolution.builder(TerminalKind.NUMBERS)
                .mark(11, Mark.CLICK).mark(12, Mark.SECOND).mark(13, Mark.THIRD).mark(14, Mark.DONE)
                .loaded(true).build();
        assertEquals(PALETTE.solution(), PALETTE.fill(s, 11));
        assertEquals(PALETTE.next(), PALETTE.fill(s, 12));
        assertEquals(PALETTE.third(), PALETTE.fill(s, 13));
        assertEquals(0, PALETTE.fill(s, 14), "done");
        assertEquals(0, PALETTE.fill(s, 15), "other");
    }

    @Test
    void changeAllToSameColorByDirection() {
        TerminalSolution s = TerminalSolution.builder(TerminalKind.RUBIX)
                .mark(12, Mark.CLICK).clicks(12, 2)
                .mark(13, Mark.CLICK).clicks(13, -1)
                .mark(14, Mark.DONE)
                .loaded(true).build();
        assertEquals(PALETTE.rubixLeft(), PALETTE.fill(s, 12));
        assertEquals(PALETTE.rubixRight(), PALETTE.fill(s, 13));
        assertEquals(0, PALETTE.fill(s, 14));
    }

    @Test
    void clickTheButtonOnTimeIsSteady() {
        // Target column 3, lime pane in row 2 at column 1, the button of row 2.
        TerminalSolution apart = TerminalSolution.builder(TerminalKind.MELODY).melody(3, 1, 2, 25).loaded(true).build();
        // The same a moment later, with the pane lined up under the target.
        TerminalSolution lined = TerminalSolution.builder(TerminalKind.MELODY).melody(3, 3, 2, 25).loaded(true).build();
        assertTrue(lined.aligned());
        assertFalse(apart.aligned());

        assertEquals(PALETTE.melody(), PALETTE.fill(apart, 3), "top of the target column");
        assertEquals(PALETTE.melody(), PALETTE.fill(apart, 39), "bottom of the target column");
        assertEquals(PALETTE.melody(), PALETTE.fill(apart, 19), "the moving pane");
        assertEquals(PALETTE.solution(), PALETTE.fill(apart, 25), "the button");
        assertEquals(0, PALETTE.fill(apart, 21), "a red pane of the active row");
        assertEquals(0, PALETTE.fill(apart, 16), "another row's button");

        // Nothing changes color at the moment the pane lines up: no "click now" cue.
        assertEquals(PALETTE.fill(apart, 25), PALETTE.fill(lined, 25));
        assertEquals(PALETTE.fill(apart, 3), PALETTE.fill(lined, 3));
        assertEquals(PALETTE.fill(apart, 39), PALETTE.fill(lined, 39));
        assertEquals(PALETTE.fill(apart, 19), PALETTE.fill(lined, 21), "the moving pane wherever it is");
    }

    @Test
    void clickTheButtonOnTimeUnknownDrawsNothing() {
        TerminalSolution unknown = TerminalSolution.empty(TerminalKind.MELODY);
        for (int slot = 0; slot < TerminalSolution.MAX_SLOTS; slot++) assertEquals(0, PALETTE.fill(unknown, slot));
    }

    @Test
    void numbersStayReadableOnTheirCell() {
        assertTrue(TerminalGuiPalette.dark(0xE0101014), "the default background");
        assertTrue(TerminalGuiPalette.dark(0xFF000000));
        assertFalse(TerminalGuiPalette.dark(0xFFF2F2F2));
        assertTrue(TerminalGuiPalette.dark(0x10FFFFFF), "almost see-through: the dimmed game shows");
        // Dark numbers on the default bright green, light ones on the default blue, purple and orange.
        assertEquals(TerminalGuiPalette.TEXT_ON_LIGHT, TerminalGuiPalette.labelOn(0xFF55FF55));
        assertEquals(TerminalGuiPalette.TEXT_ON_DARK, TerminalGuiPalette.labelOn(0xFF3FA8FF));
        assertEquals(TerminalGuiPalette.TEXT_ON_DARK, TerminalGuiPalette.labelOn(0xFF8E6BFF));
        assertEquals(TerminalGuiPalette.TEXT_ON_DARK, TerminalGuiPalette.labelOn(0xFFFF7A55));
        // The title and plain cells' numbers are the set text color.
        assertEquals(0xFFEDEDED, PALETTE.text());
        assertEquals(0x8CEDEDED, PALETTE.mutedText());
    }

    @Test
    void roundnessGoesFromSquareToRound() {
        TerminalGuiPalette square = new TerminalGuiPalette(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        TerminalGuiPalette round = new TerminalGuiPalette(0, 0, 0, 0, 0, 0, 0, 0, 0, 100);
        assertEquals(0, square.cellRadius(24));
        assertEquals(0, square.panelRadius(0, TerminalGuiLayout.PAD), "a square window around square cells");
        assertEquals(12, round.cellRadius(24), "a circle");
        assertEquals(4, PALETTE.cellRadius(24));
        // Out of range from a hand-edited config.
        assertEquals(100, new TerminalGuiPalette(0, 0, 0, 0, 0, 0, 0, 0, 0, 400).roundness());
        assertEquals(0, new TerminalGuiPalette(0, 0, 0, 0, 0, 0, 0, 0, 0, -3).roundness());
    }

    /** A full Click in Order: red panes 1..10 in its play slots (rows 1-2, columns 2-6). */
    private static java.util.List<TerminalItem> fullNumbers() {
        java.util.List<TerminalItem> items = new java.util.ArrayList<>();
        for (int slot = 0; slot < 36; slot++) items.add(TerminalItem.empty(slot));
        int n = 1;
        for (int slot : TerminalKind.NUMBERS.playSlots()) {
            items.set(slot, TerminalItem.of(slot, "red_stained_glass_pane", "" + n, n, false));
            n++;
        }
        return items;
    }

    @Test
    void theItemsComeBackOnlyWhereTheCellsWouldLeaveThePlayerStuck() {
        java.util.List<TerminalItem> full = fullNumbers();
        // The solver off (practice) or unable to read the terminal: nothing marked, so items.
        assertTrue(PALETTE.marksNothing(TerminalSolution.empty(TerminalKind.NUMBERS), full));
        // Solved normally: the window is about to close, no items.
        TerminalSolution solved = TerminalSolution.builder(TerminalKind.NUMBERS).loaded(true).solved(true).build();
        assertFalse(PALETTE.marksNothing(solved, full));
        // Anything marked, even only done: the cells tell the player enough.
        TerminalSolution marked = TerminalSolution.builder(TerminalKind.NUMBERS).mark(11, Mark.CLICK).loaded(true).build();
        assertFalse(PALETTE.marksNothing(marked, full));
        TerminalSolution done = TerminalSolution.builder(TerminalKind.NUMBERS).mark(11, Mark.DONE).loaded(true).build();
        assertFalse(PALETTE.marksNothing(done, full));
        // Still filling: wait for the solver rather than flash items.
        java.util.List<TerminalItem> filling = new java.util.ArrayList<>(full);
        filling.set(11, TerminalItem.empty(11));
        assertFalse(PALETTE.marksNothing(TerminalSolution.empty(TerminalKind.NUMBERS), filling));
    }

    @Test
    void theFallbackKeepsClickInOrdersNumbers() {
        // Every number of Click in Order, 1 included, since the order is all there is to see.
        assertEquals("1", TerminalGuiText.itemCount(TerminalKind.NUMBERS, 1));
        assertEquals("14", TerminalGuiText.itemCount(TerminalKind.NUMBERS, 14));
        // Elsewhere as the chest draws counts: only above one.
        assertNull(TerminalGuiText.itemCount(TerminalKind.SELECT_ALL, 1));
        assertEquals("3", TerminalGuiText.itemCount(TerminalKind.SELECT_ALL, 3));
        assertNull(TerminalGuiText.itemCount(TerminalKind.NUMBERS, 0));
    }

    @Test
    void lightTextGetsAShadowDarkTextNone() {
        assertTrue(TerminalGuiPalette.light(0xFFEDEDED));
        assertTrue(TerminalGuiPalette.light(0x8CEDEDED), "muted text: the color decides, not its alpha");
        assertFalse(TerminalGuiPalette.light(TerminalGuiPalette.TEXT_ON_LIGHT));
    }

    @Test
    void theMinecraftStyleUsesFixedVanillaColors() {
        TerminalGuiPalette mc = TerminalGuiPalette.minecraft();
        // Whatever the settings say, every color the solution can give is a dye with its own glass pane.
        for (int color : new int[]{mc.solution(), mc.next(), mc.third(), mc.rubixLeft(), mc.rubixRight(), mc.melody()}) {
            assertNotNull(TerminalGuiPalette.paneColor(color), Integer.toHexString(color));
        }
        assertEquals("lime", TerminalGuiPalette.paneColor(mc.solution()));
        assertEquals("light_blue", TerminalGuiPalette.paneColor(mc.next()));
        assertEquals("purple", TerminalGuiPalette.paneColor(mc.third()));
        assertEquals("orange", TerminalGuiPalette.paneColor(mc.rubixRight()));
        assertEquals("magenta", TerminalGuiPalette.paneColor(mc.melody()));
        assertNull(TerminalGuiPalette.paneColor(PALETTE.solution()), "a color of the player's own has no pane");
        assertEquals(0, mc.roundness());
    }

    @Test
    void theHeaderNamesAreShort() {
        for (TerminalKind kind : TerminalKind.values()) {
            String title = TerminalGuiText.title(kind);
            assertNotNull(title);
            assertTrue(title.length() <= 14, kind + ": " + title);
        }
    }

    @Test
    void alphaHelpers() {
        assertEquals(0x80123456, TerminalGuiPalette.withAlpha(0xFF123456, 0x80));
        assertEquals(0x00123456, TerminalGuiPalette.withAlpha(0xFF123456, -5));
        assertEquals(0xFF123456, TerminalGuiPalette.withAlpha(0x00123456, 300));
        assertEquals(0x80123456, TerminalGuiPalette.scaleAlpha(0xFF123456, 128 / 255.0f));
        assertEquals(0x00123456, TerminalGuiPalette.scaleAlpha(0xFF123456, -1.0f));
    }

    @Test
    void whatTheTerminalAsksFor() {
        assertEquals("'S'", TerminalGuiText.argument(TerminalKind.STARTS_WITH, "What starts with: 'S'?"));
        assertEquals("Red", TerminalGuiText.argument(TerminalKind.SELECT_ALL, "Select all the RED items!"));
        assertEquals("Light Blue", TerminalGuiText.argument(TerminalKind.SELECT_ALL, "Select all the LIGHT BLUE items!"));
        assertEquals("Silver (Light Gray)", TerminalGuiText.argument(TerminalKind.SELECT_ALL, "Select all the SILVER items!"));
        assertNull(TerminalGuiText.argument(TerminalKind.PANES, "Correct all the panes!"));
        assertNull(TerminalGuiText.argument(TerminalKind.MELODY, "Click the button on time!"));
        assertNull(TerminalGuiText.argument(TerminalKind.SELECT_ALL, "Click in order!"));
    }

    @Test
    void everyRefusalExplainsItself() {
        for (TerminalClicks.Verdict verdict : TerminalClicks.Verdict.values()) {
            if (verdict == TerminalClicks.Verdict.ALLOW) assertNull(TerminalGuiText.refusal(verdict));
            else assertNotNull(TerminalGuiText.refusal(verdict));
        }
        assertNull(TerminalGuiText.refusal(null));
    }
}
