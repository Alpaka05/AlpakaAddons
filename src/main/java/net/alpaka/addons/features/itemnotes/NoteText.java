package net.alpaka.addons.features.itemnotes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * The text of a note being written: several lines, a caret and a selection, undo and redo.
 *
 * The mod's one-line field ({@code EditableText}) flattens a line break into nothing; a note keeps
 * them, so this is the same idea for a text that has lines. Lines the player starts are kept as
 * {@code '\n'} in the text; how a long line wraps in the box is worked out by {@link #wrap} for the
 * box's width, and the caret moves up and down through those wrapped lines as in any text box.
 *
 * Positions are indices into the text, from 0 to its length. {@link #caret()} is where typing
 * lands; the anchor is where the selection started and equals the caret when nothing is selected.
 * Nothing here knows about Minecraft: the screen hands in the keys' meaning, a way to measure text
 * and the clipboard's content, which keeps it testable.
 */
public final class NoteText {

    /** One line as the box shows it: the text from {@code start} up to, not including, {@code end}. */
    public record Line(int start, int end) {}

    /** How far a step goes: one character, one word, or to the end of the line. */
    public enum Step { CHAR, WORD, LINE }

    private final int maxChars;
    private final int maxLines;
    private String text = "";
    private int caret;
    private int anchor;
    /**
     * Where Up and Down aim, in pixels from the start of a line, so that moving through a short line
     * does not pull the caret to the left for good; -1 until a run of Up and Down starts.
     */
    private int goalX = -1;

    private record State(String text, int caret, int anchor) {}

    private enum Edit { NONE, TYPE, DELETE, OTHER }

    private static final int MAX_UNDO = 50;
    private final Deque<State> undo = new ArrayDeque<>();
    private final Deque<State> redo = new ArrayDeque<>();
    private Edit lastEdit = Edit.NONE;

    public NoteText(int maxChars, int maxLines) {
        this.maxChars = maxChars;
        this.maxLines = maxLines;
    }

    public String text() {
        return text;
    }

    public int caret() {
        return caret;
    }

    public boolean hasSelection() {
        return caret != anchor;
    }

    public int selectionStart() {
        return Math.min(caret, anchor);
    }

    public int selectionEnd() {
        return Math.max(caret, anchor);
    }

    public String selected() {
        return text.substring(selectionStart(), selectionEnd());
    }

    /** The lines the player started, one more than the line breaks. */
    public int lineCount() {
        return breaks(text) + 1;
    }

    /** Replaces the content outright, the caret at the end, with no undo history. */
    public void setText(String value) {
        text = value == null ? "" : value;
        if (text.length() > maxChars) text = text.substring(0, maxChars);
        caret = anchor = text.length();
        goalX = -1;
        undo.clear();
        redo.clear();
        lastEdit = Edit.NONE;
    }

    // ---- Typing ---------------------------------------------------------------------------------

    /** One typed character. False when it is not one a note takes, or the note is full. */
    public boolean type(int codePoint) {
        if (!ItemNotesFile.allowed(codePoint)) return false;
        return insert(new String(Character.toChars(codePoint)), codePoint == ' ' ? Edit.OTHER : Edit.TYPE);
    }

    /** Starts a new line. False when the note has all the lines it may have, or is full. */
    public boolean newline() {
        if (breaks(text) - breaks(selected()) >= maxLines - 1) return false;
        return insert("\n", Edit.OTHER);
    }

    /**
     * Pasted text: line breaks kept while the note has room for more lines (spaces after that),
     * tabs as spaces, anything a note does not take left out, cut to the room that is left.
     */
    public boolean paste(String clip) {
        if (clip == null || clip.isEmpty()) return false;
        String plain = clip.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ');
        int breaksLeft = maxLines - 1 - (breaks(text) - breaks(selected()));
        StringBuilder kept = new StringBuilder(plain.length());
        for (int i = 0; i < plain.length(); ) {
            int cp = plain.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                kept.append(breaksLeft-- > 0 ? '\n' : ' ');
            } else if (ItemNotesFile.allowed(cp)) {
                kept.appendCodePoint(cp);
            }
        }
        return kept.length() > 0 && insert(kept.toString(), Edit.OTHER);
    }

    /** Replaces the selection with {@code insertion}, cut to the room left; false when nothing went in. */
    private boolean insert(String insertion, Edit kind) {
        String before = text.substring(0, selectionStart());
        String after = text.substring(selectionEnd());
        int room = maxChars - before.length() - after.length();
        if (room <= 0) return false;
        if (insertion.length() > room) {
            int end = room;
            if (Character.isHighSurrogate(insertion.charAt(end - 1))) end--;
            if (end <= 0) return false;
            insertion = insertion.substring(0, end);
        }
        remember(kind);
        text = before + insertion + after;
        moveTo(before.length() + insertion.length(), false);
        return true;
    }

    /** Backspace: the selection, or the character, word or start of the line before the caret. */
    public boolean backspace(Step step) {
        if (hasSelection()) return deleteSelection(Edit.DELETE);
        if (caret == 0) return false;
        int from = switch (step) {
            case CHAR -> text.offsetByCodePoints(caret, -1);
            case WORD -> previousWord(caret);
            // Cmd+Backspace on a Mac: back to the start of the line, or over the break at its start.
            case LINE -> {
                int start = text.lastIndexOf('\n', caret - 1) + 1;
                yield start == caret ? caret - 1 : start;
            }
        };
        remember(Edit.DELETE);
        text = text.substring(0, from) + text.substring(caret);
        moveTo(from, false);
        return true;
    }

    /** Delete: the selection, or the character, word or rest of the line after the caret. */
    public boolean delete(Step step) {
        if (hasSelection()) return deleteSelection(Edit.DELETE);
        if (caret >= text.length()) return false;
        int to = switch (step) {
            case CHAR -> text.offsetByCodePoints(caret, 1);
            case WORD -> nextWord(caret);
            case LINE -> {
                int end = text.indexOf('\n', caret);
                yield end < 0 ? text.length() : end == caret ? caret + 1 : end;
            }
        };
        remember(Edit.DELETE);
        text = text.substring(0, caret) + text.substring(to);
        moveTo(caret, false);
        return true;
    }

    /** Takes the selection out, for cut; returns what it was ("" when nothing was selected). */
    public String cut() {
        String cut = selected();
        if (!cut.isEmpty()) deleteSelection(Edit.OTHER);
        return cut;
    }

    private boolean deleteSelection(Edit kind) {
        if (!hasSelection()) return false;
        remember(kind);
        int start = selectionStart();
        text = text.substring(0, start) + text.substring(selectionEnd());
        moveTo(start, false);
        return true;
    }

    // ---- Moving ---------------------------------------------------------------------------------

    /** Left: without Shift a selection collapses to its start; with a word step it jumps a word. */
    public void left(Step step, boolean extend) {
        endTypingRun();
        if (hasSelection() && !extend && step == Step.CHAR) {
            moveTo(selectionStart(), false);
        } else if (caret > 0) {
            moveTo(step == Step.WORD ? previousWord(caret) : text.offsetByCodePoints(caret, -1), extend);
        } else {
            moveTo(caret, extend);
        }
    }

    public void right(Step step, boolean extend) {
        endTypingRun();
        if (hasSelection() && !extend && step == Step.CHAR) {
            moveTo(selectionEnd(), false);
        } else if (caret < text.length()) {
            moveTo(step == Step.WORD ? nextWord(caret) : text.offsetByCodePoints(caret, 1), extend);
        } else {
            moveTo(caret, extend);
        }
    }

    /** Up a line as the box shows them, keeping to the same spot across; from the first line, to the start. */
    public void up(List<Line> lines, ToIntFunction<String> measure, boolean extend) {
        vertical(lines, measure, extend, -1);
    }

    /** Down a line as the box shows them; from the last line, to the end. */
    public void down(List<Line> lines, ToIntFunction<String> measure, boolean extend) {
        vertical(lines, measure, extend, 1);
    }

    private void vertical(List<Line> lines, ToIntFunction<String> measure, boolean extend, int direction) {
        endTypingRun();
        int index = lineOf(lines, caret);
        if (goalX < 0) goalX = xOf(text, lines.get(index), caret, measure);
        int target = index + direction;
        int goal = goalX;
        if (target < 0) moveTo(0, extend);
        else if (target >= lines.size()) moveTo(text.length(), extend);
        else moveTo(indexAt(text, lines.get(target), goal, measure), extend);
        goalX = goal;
    }

    /** Home: to the start of the line as the box shows it. */
    public void lineStart(List<Line> lines, boolean extend) {
        endTypingRun();
        moveTo(lines.get(lineOf(lines, caret)).start(), extend);
    }

    /** End: to the end of the line as the box shows it. */
    public void lineEnd(List<Line> lines, boolean extend) {
        endTypingRun();
        moveTo(lines.get(lineOf(lines, caret)).end(), extend);
    }

    /** To the start of the whole note. */
    public void start(boolean extend) {
        endTypingRun();
        moveTo(0, extend);
    }

    /** To the end of the whole note. */
    public void end(boolean extend) {
        endTypingRun();
        moveTo(text.length(), extend);
    }

    public void selectAll() {
        endTypingRun();
        anchor = 0;
        caret = text.length();
        goalX = -1;
    }

    /** The caret to a position, as a click puts it; with {@code extend} the selection runs there. */
    public void place(int index, boolean extend) {
        endTypingRun();
        moveTo(Math.max(0, Math.min(text.length(), index)), extend);
    }

    /** Selects the word at a position, as a double click does; the spaces around it stay out. */
    public void selectWord(int index) {
        endTypingRun();
        int i = Math.max(0, Math.min(text.length(), index));
        int start = i;
        int end = i;
        while (start > 0 && !isSpace(text.charAt(start - 1))) start--;
        while (end < text.length() && !isSpace(text.charAt(end))) end++;
        anchor = start;
        caret = end;
        goalX = -1;
    }

    private void moveTo(int position, boolean extend) {
        caret = position;
        if (!extend) anchor = caret;
        goalX = -1;
    }

    /** Moving by hand ends a run of typing, so the next letters are an undo step of their own. */
    private void endTypingRun() {
        lastEdit = Edit.NONE;
    }

    // ---- Undo -----------------------------------------------------------------------------------

    /** Keeps the state before a change, unless the change carries on the last one (a run of letters). */
    private void remember(Edit kind) {
        if (kind == Edit.OTHER || kind != lastEdit) {
            undo.push(new State(text, caret, anchor));
            while (undo.size() > MAX_UNDO) undo.removeLast();
        }
        redo.clear();
        lastEdit = kind;
    }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(new State(text, caret, anchor));
        restore(undo.pop());
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(new State(text, caret, anchor));
        restore(redo.pop());
        return true;
    }

    private void restore(State state) {
        text = state.text();
        caret = Math.min(state.caret(), text.length());
        anchor = Math.min(state.anchor(), text.length());
        goalX = -1;
        lastEdit = Edit.NONE;
    }

    // ---- Words ----------------------------------------------------------------------------------

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\n';
    }

    /** The start of the word left of {@code from}, past the spaces in between. */
    private int previousWord(int from) {
        int i = from;
        while (i > 0 && isSpace(text.charAt(i - 1))) i--;
        while (i > 0 && !isSpace(text.charAt(i - 1))) i--;
        return i;
    }

    /** The start of the next word right of {@code from}, past the spaces in between. */
    private int nextWord(int from) {
        int i = from;
        while (i < text.length() && !isSpace(text.charAt(i))) i++;
        while (i < text.length() && isSpace(text.charAt(i))) i++;
        return i;
    }

    private static int breaks(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') n++;
        }
        return n;
    }

    // ---- Layout ---------------------------------------------------------------------------------

    /**
     * The text broken into the lines a box {@code width} wide shows: at each line break, and where a
     * line runs too long at the last space that still fits (the space itself is not shown on either
     * line), or inside a word that is wider than the whole box. Never empty: an empty text, and an
     * empty line, is one line from and to the same position.
     */
    public static List<Line> wrap(String text, int width, ToIntFunction<String> measure) {
        List<Line> lines = new ArrayList<>();
        int from = 0;
        while (true) {
            int newline = text.indexOf('\n', from);
            int to = newline < 0 ? text.length() : newline;
            wrapLine(text, from, to, Math.max(1, width), measure, lines);
            if (newline < 0) return lines;
            from = newline + 1;
        }
    }

    private static void wrapLine(String text, int from, int to, int width, ToIntFunction<String> measure, List<Line> out) {
        int start = from;
        if (start == to) {
            out.add(new Line(start, start));
            return;
        }
        while (start < to) {
            int end = start;
            int lastSpace = -1;
            while (end < to) {
                int next = text.offsetByCodePoints(end, 1);
                if (measure.applyAsInt(text.substring(start, next)) > width) break;
                if (text.charAt(end) == ' ') lastSpace = end;
                end = next;
            }
            if (end >= to) {
                out.add(new Line(start, to));
                return;
            }
            int breakAt;
            if (text.charAt(end) == ' ') {
                breakAt = end;
            } else if (lastSpace > start) {
                breakAt = lastSpace;
            } else {
                // A word wider than the box: broken where it stops fitting, at least one character on.
                if (end == start) end = text.offsetByCodePoints(start, 1);
                out.add(new Line(start, end));
                start = end;
                continue;
            }
            out.add(new Line(start, breakAt));
            start = breakAt + 1;
            // A space at the very end that broke the line: the caret after it sits on a line of its own.
            if (start == to) out.add(new Line(to, to));
        }
    }

    /** The line a position is shown on: the last one starting at or before it. */
    public static int lineOf(List<Line> lines, int index) {
        int found = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).start() <= index) found = i;
            else break;
        }
        return found;
    }

    /** How far right a position is drawn on its line, in the measure's units. */
    public static int xOf(String text, Line line, int index, ToIntFunction<String> measure) {
        int clamped = Math.max(line.start(), Math.min(line.end(), index));
        return measure.applyAsInt(text.substring(line.start(), clamped));
    }

    /** The position on a line nearest to {@code x}: a click on the right half of a letter lands after it. */
    public static int indexAt(String text, Line line, int x, ToIntFunction<String> measure) {
        int best = line.start();
        int bestDistance = Math.abs(x);
        for (int i = line.start(); i < line.end(); ) {
            i = text.offsetByCodePoints(i, 1);
            int distance = Math.abs(measure.applyAsInt(text.substring(line.start(), i)) - x);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }
}
