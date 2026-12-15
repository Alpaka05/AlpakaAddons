package net.alpaka.addons.features.itemnotes;

import net.alpaka.addons.features.itemnotes.NoteText.Line;
import net.alpaka.addons.features.itemnotes.NoteText.Step;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The editor's text: typing, limits, moving through wrapped lines, undo. Every letter 6 wide. */
class NoteTextTest {
    private static final ToIntFunction<String> MONO = s -> s.codePointCount(0, s.length()) * 6;

    private static NoteText note(String text) {
        NoteText t = new NoteText(ItemNotesFile.MAX_CHARS, ItemNotesFile.MAX_LINES);
        t.setText(text);
        return t;
    }

    private static void type(NoteText t, String s) {
        s.codePoints().forEach(t::type);
    }

    @Test
    void typingStopsAtTheLimit() {
        NoteText t = new NoteText(10, 3);
        type(t, "for Kuudra runs");
        assertEquals("for Kuudra", t.text());
        assertFalse(t.type('x'));
        t.selectAll();
        assertTrue(t.type('x'), "typing over a selection of a full note works");
        assertEquals("x", t.text());
    }

    @Test
    void whatANoteCantHoldIsNotTyped() {
        NoteText t = note("");
        assertFalse(t.type('§'));
        assertFalse(t.type(7));
        assertFalse(t.type(0x202E));
        assertTrue(t.type('é'));
        assertTrue(t.type(0x1F409));
        assertEquals("é🐉", t.text());
    }

    @Test
    void newLinesStopAtTheLineLimit() {
        NoteText t = new NoteText(200, 3);
        type(t, "a");
        assertTrue(t.newline());
        type(t, "b");
        assertTrue(t.newline());
        type(t, "c");
        assertFalse(t.newline(), "three lines is all");
        assertEquals("a\nb\nc", t.text());
        t.selectAll();
        assertTrue(t.newline(), "a selection with breaks in it gives them back");
        assertEquals("\n", t.text());
    }

    @Test
    void pasteKeepsBreaksWhileThereIsRoom() {
        NoteText t = new NoteText(200, 3);
        assertTrue(t.paste("one\r\ntwo\nthree\nfour\tfive§c"));
        assertEquals("one\ntwo\nthree four fivec", t.text());
        assertFalse(t.paste("\u0007"), "nothing a note takes");
    }

    @Test
    void pasteIsCutToTheRoomLeft() {
        NoteText t = new NoteText(8, 6);
        type(t, "abc");
        assertTrue(t.paste("defghijkl"));
        assertEquals("abcdefgh", t.text());
        NoteText emoji = new NoteText(4, 6);
        type(emoji, "abc");
        assertFalse(emoji.paste("🐉"), "half a character is not pasted");
        assertEquals("abc", emoji.text());
    }

    @Test
    void backspaceByCharacterWordAndLine() {
        NoteText t = note("for Kuudra\ndon't sell");
        assertTrue(t.backspace(Step.CHAR));
        assertEquals("for Kuudra\ndon't sel", t.text());
        assertTrue(t.backspace(Step.WORD));
        assertEquals("for Kuudra\ndon't ", t.text());
        assertTrue(t.backspace(Step.LINE));
        assertEquals("for Kuudra\n", t.text());
        assertTrue(t.backspace(Step.LINE), "at the start of a line it takes the break");
        assertEquals("for Kuudra", t.text());
        t.start(false);
        assertFalse(t.backspace(Step.CHAR));
    }

    @Test
    void deleteByCharacterWordAndLine() {
        NoteText t = note("for Kuudra\ndon't sell");
        t.start(false);
        assertTrue(t.delete(Step.WORD));
        assertEquals("Kuudra\ndon't sell", t.text());
        assertTrue(t.delete(Step.LINE));
        assertEquals("\ndon't sell", t.text());
        assertTrue(t.delete(Step.LINE), "at the end of a line it takes the break");
        assertEquals("don't sell", t.text());
        t.end(false);
        assertFalse(t.delete(Step.CHAR));
    }

    @Test
    void wrapsAtSpacesAndBreaksLongWords() {
        // 30 wide: five letters a line.
        assertEquals(List.of(new Line(0, 5), new Line(6, 11)), NoteText.wrap("hello world", 30, MONO));
        assertEquals(List.of(new Line(0, 5), new Line(5, 10), new Line(10, 12)), NoteText.wrap("abcdefghijkl", 30, MONO));
        assertEquals(List.of(new Line(0, 2), new Line(3, 3), new Line(4, 6)), NoteText.wrap("ab\n\ncd", 30, MONO));
        assertEquals(List.of(new Line(0, 0)), NoteText.wrap("", 30, MONO));
        // A space that broke the line at the very end: the caret after it is on a line of its own.
        assertEquals(List.of(new Line(0, 5), new Line(6, 6)), NoteText.wrap("hello ", 30, MONO));
    }

    @Test
    void positionsOnWrappedLines() {
        String text = "hello world";
        List<Line> lines = NoteText.wrap(text, 30, MONO);
        assertEquals(0, NoteText.lineOf(lines, 5), "the end of the first line");
        assertEquals(1, NoteText.lineOf(lines, 6));
        assertEquals(12, NoteText.xOf(text, lines.get(1), 8, MONO));
        assertEquals(8, NoteText.indexAt(text, lines.get(1), 13, MONO));
        assertEquals(9, NoteText.indexAt(text, lines.get(1), 16, MONO), "the right half of a letter is after it");
        assertEquals(11, NoteText.indexAt(text, lines.get(1), 500, MONO));
    }

    @Test
    void upAndDownKeepTheirSpotAcrossShortLines() {
        NoteText t = note("abcdefgh\nab\nabcdefgh");
        List<Line> lines = NoteText.wrap(t.text(), 600, MONO);
        t.start(false);
        for (int i = 0; i < 6; i++) t.right(Step.CHAR, false);
        assertEquals(6, t.caret());
        t.down(lines, MONO, false);
        assertEquals(11, t.caret(), "the short line's end");
        t.down(lines, MONO, false);
        assertEquals(18, t.caret(), "back to the same spot as before");
        t.down(lines, MONO, false);
        assertEquals(t.text().length(), t.caret(), "down from the last line goes to the end");
        t.up(lines, MONO, false);
        t.up(lines, MONO, false);
        t.up(lines, MONO, false);
        t.up(lines, MONO, false);
        assertEquals(0, t.caret(), "up from the first line goes to the start");
    }

    @Test
    void shiftExtendsTheSelection() {
        NoteText t = note("for Kuudra");
        t.start(false);
        t.right(Step.WORD, true);
        assertEquals("for ", t.selected());
        t.right(Step.CHAR, false);
        assertFalse(t.hasSelection());
        assertEquals(4, t.caret(), "an arrow drops the selection at its end");
    }

    @Test
    void doubleClickSelectsAWord() {
        NoteText t = note("gift from\nTechnoblade");
        t.selectWord(12);
        assertEquals("Technoblade", t.selected());
        t.selectWord(2);
        assertEquals("gift", t.selected());
    }

    @Test
    void undoTakesBackWholeWordsAndRedoBringsThemBack() {
        NoteText t = note("");
        type(t, "for");
        type(t, " Kuudra");
        assertEquals("for Kuudra", t.text());
        assertTrue(t.undo());
        assertEquals("for ", t.text());
        assertTrue(t.undo());
        assertEquals("for", t.text());
        assertTrue(t.undo());
        assertEquals("", t.text());
        assertFalse(t.undo());
        assertTrue(t.redo());
        assertTrue(t.redo());
        assertTrue(t.redo());
        assertEquals("for Kuudra", t.text());
        assertFalse(t.redo());
        t.undo();
        type(t, "x");
        assertFalse(t.redo(), "a new edit drops what could be redone");
    }

    @Test
    void cutTakesTheSelectionOut() {
        NoteText t = note("don't sell");
        t.selectWord(0);
        assertEquals("don't", t.cut());
        assertEquals(" sell", t.text());
        assertEquals("", t.cut());
    }
}
