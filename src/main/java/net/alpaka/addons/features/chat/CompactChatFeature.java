package net.alpaka.addons.features.chat;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Folds a message that repeats an earlier one into one line with a counter: "(x2)", "(x3)"...
 *
 * The same idea as CompactChat and Chatting: when a message arrives that is identical to one seen a
 * moment ago, that earlier copy is taken out of the chat and the new arrival goes in at the bottom
 * with the count appended, so the repeated line sits at the bottom with a single number instead of
 * piling up. Other messages may come in between - the earlier copy is simply lifted out from where
 * it sits - as long as it was added no longer ago than the Compact Chat Window allows. The window is
 * measured from the last identical message, so a line that keeps repeating keeps stacking for as
 * long as the gaps stay inside it. A window of zero folds back-to-back repeats only, which is how the
 * feature used to behave.
 *
 * ### What is never folded
 *
 * Hypixel frames level-ups, slayer rewards and other events with rows of dashes or "▬" and blank
 * lines. Those repeat by design - the box needs both its edges - so a line made of nothing but
 * separator characters or whitespace is always let through as it is.
 *
 * A boxed message that is folded takes its box along, though: when the earlier copy sat between two
 * separator lines (blank lines inside the box included), those edges are taken out with it. The new
 * copy arrives with a box of its own, so a message that keeps repeating ends up as one box with the
 * counter on its line, instead of an ever longer stack of empty boxes.
 *
 * ### Identity
 *
 * Two messages are the same when their text is the same and the components are equal as a whole,
 * hover and click events included. Text alone would fold the mod's own screenshot notices, which
 * read identically but each open a different file; comparing the whole component keeps those apart
 * while Hypixel's repeated notices, which are identical down to the hover, still fold.
 *
 * ### Where this runs
 *
 * On the constructor call in ChatComponent.addMessage, after every filter that may cancel a message
 * has had its say, and before the message reaches the stored history or the display lines. The
 * stored message carries the counter, so a chat re-wrap or a tab switch shows it again unchanged.
 */
public final class CompactChatFeature {

    private CompactChatFeature() {
    }

    private static final Style COUNTER_STYLE = Style.EMPTY
            .withColor(ChatFormatting.GRAY)
            .withBold(false).withItalic(false).withUnderlined(false).withStrikethrough(false).withObfuscated(false);

    /** How many recent messages are remembered as candidates, whatever the window says. */
    private static final int MAX_REMEMBERED = 64;

    /**
     * A message that may still be folded into. {@code message} is the instance that sits in the chat's
     * lists, {@code original} its content before any counter, {@code addedAt} the wall-clock time the
     * newest copy went in.
     */
    private record Entry(GuiMessage message, Component original, String text, int count, long addedAt) {
    }

    /** Recent foldable messages, newest first. */
    private static final ArrayDeque<Entry> recent = new ArrayDeque<>();
    /** The entry for the message {@link #compact} just prepared, completed by {@link #onAdded}. */
    private static Entry pending = null;

    public static boolean isEnabled() {
        return AlpakaConfig.instance.compactChatEnabled;
    }

    /** The window in milliseconds; zero means back-to-back repeats only. */
    private static long windowMillis() {
        return Math.max(0, AlpakaConfig.instance.compactChatWindowSeconds) * 1000L;
    }

    /**
     * The content to store for an arriving message: the same content, or - when it repeats a recent
     * message inside the window - the content with the counter, after that earlier copy has been
     * taken out of the given lists. {@link #onAdded} must be called with the message that is then
     * constructed.
     */
    public static Component compact(Component content, List<GuiMessage> allMessages, List<GuiMessage.Line> trimmedMessages) {
        pending = null;
        removedIndex = -1;
        removedCount = 0;
        if (!isEnabled()) {
            forget();
            return content;
        }
        String text = content.getString();
        if (!isFoldable(text)) {
            return content;
        }
        long now = System.currentTimeMillis();
        long window = windowMillis();
        prune(now, window);

        int count = 1;
        Entry match = find(content, text, window, allMessages);
        if (match != null) {
            recent.remove(match);
            if (removeWithFrame(match.message, allMessages, trimmedMessages)) {
                count = match.count + 1;
            }
        }
        pending = new Entry(null, content, text, count, now);
        return count > 1 ? withCounter(content, count) : content;
    }

    /** Remembers the message that was just constructed from {@link #compact}'s result. */
    public static void onAdded(GuiMessage message) {
        if (pending == null) return;
        recent.addFirst(new Entry(message, pending.original, pending.text, pending.count, pending.addedAt));
        while (recent.size() > MAX_REMEMBERED) {
            recent.removeLast();
        }
        pending = null;
    }

    /** Drops every remembered message, after the chat was cleared. */
    public static void forget() {
        recent.clear();
        pending = null;
    }

    private static boolean isSeparatorChar(char c) {
        return SkyblockUtils.isRegexSpace(c) || c == '-' || c == '─' || c == '═' || c == '▬'
                || c == '■' || c == '=' || c == '_' || c == '*' || c == '~'
                || c == '•' || c == '·' || c == '.';
    }

    /** Classifies {@code text} ignoring legacy §-codes without allocating: 0=blank, 1=separator, 2=foldable. */
    private static int lineKind(String text) {
        int len = text.length();
        boolean hasNonBlank = false;
        boolean allSep = true;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < len && SkyblockUtils.isFormatCode(text.charAt(i + 1))) {
                i++;
                continue;
            }
            if (!Character.isWhitespace(c)) hasNonBlank = true;
            if (!isSeparatorChar(c)) {
                allSep = false;
                if (hasNonBlank) return 2;
            }
        }
        if (!hasNonBlank) return 0;
        return allSep ? 1 : 2;
    }

    private static boolean isFoldable(String text) {
        return lineKind(text) == 2;
    }

    /**
     * The remembered message this content repeats, if any. With a window it is the newest identical
     * message added inside the window; without one it has to be the newest message in the chat.
     */
    private static Entry find(Component content, String text, long window, List<GuiMessage> allMessages) {
        GuiMessage newest = window == 0 ? newestFoldable(allMessages) : null;
        for (Entry entry : recent) {
            if (!entry.text.equals(text) || !entry.original.equals(content)) continue;
            if (window == 0) {
                return entry.message == newest ? entry : null;
            }
            return entry;
        }
        return null;
    }

    /**
     * The newest message in the chat that is not a separator or blank line. A boxed repeat arrives
     * after its own opening edge, so back-to-back has to look past the edges.
     */
    private static GuiMessage newestFoldable(List<GuiMessage> allMessages) {
        for (GuiMessage message : allMessages) {
            if (isFoldable(message.content().getString())) return message;
        }
        return null;
    }

    /** The index of the separator line next to the message in the given direction, past blank lines; -1 if there is none. */
    private static int frameEdge(List<GuiMessage> allMessages, int index, int step) {
        for (int i = index + step; i >= 0 && i < allMessages.size(); i += step) {
            int kind = lineKind(allMessages.get(i).content().getString());
            if (kind == 0) continue;
            return kind == 1 ? i : -1;
        }
        return -1;
    }

    /** Forgets entries that fell out of the window, so a stale line is never folded into. */
    private static void prune(long now, long window) {
        if (window == 0) return;
        Iterator<Entry> it = recent.iterator();
        while (it.hasNext()) {
            if (now - it.next().addedAt > window) it.remove();
        }
    }

    /** Where the last fold took lines out of the display list, and how many; -1 when it took none. */
    private static int removedIndex = -1;
    private static int removedCount = 0;

    /**
     * How many display lines the last {@link #compact} took out, and from which index of the
     * newest-first list, read once by the smooth chat so an in-place fold does not slide the chat.
     * Returns {index, count}, or null when nothing was removed.
     */
    public static int[] takeRemovedLines() {
        if (removedIndex < 0) return null;
        int[] result = {removedIndex, removedCount};
        removedIndex = -1;
        removedCount = 0;
        return result;
    }

    /**
     * Takes {@code message} (together with its complete separator box, if any) out of both lists.
     * Returns false when {@code message} was already gone from {@code allMessages}.
     */
    private static boolean removeWithFrame(GuiMessage message, List<GuiMessage> allMessages, List<GuiMessage.Line> trimmedMessages) {
        int index = -1;
        for (int i = 0, n = allMessages.size(); i < n; i++) {
            if (allMessages.get(i) == message) {
                index = i;
                break;
            }
        }
        if (index < 0) return false;

        int newer = frameEdge(allMessages, index, -1);
        int older = frameEdge(allMessages, index, 1);
        int start = (newer >= 0 && older >= 0) ? newer : index;
        int end = (newer >= 0 && older >= 0) ? older : index;

        if (start == end) {
            allMessages.remove(start);
            removeTrimmedSingle(message, trimmedMessages);
            return true;
        }

        Set<GuiMessage> doomed = Collections.newSetFromMap(new IdentityHashMap<>(end - start + 2));
        for (int i = start; i <= end; i++) doomed.add(allMessages.get(i));
        allMessages.subList(start, end + 1).clear();
        removeTrimmedSet(doomed, trimmedMessages);
        return true;
    }

    private static void removeTrimmedSingle(GuiMessage target, List<GuiMessage.Line> trimmedMessages) {
        int first = -1;
        int last = -1;
        int count = 0;
        for (int i = 0, n = trimmedMessages.size(); i < n; i++) {
            if (trimmedMessages.get(i).parent() == target) {
                if (first < 0) first = i;
                last = i;
                count++;
            }
        }
        if (count == 0) return;
        if (last - first + 1 == count) {
            trimmedMessages.subList(first, last + 1).clear();
        } else {
            trimmedMessages.removeIf(line -> line.parent() == target);
        }
        removedIndex = first;
        removedCount = count;
    }

    private static void removeTrimmedSet(Set<GuiMessage> doomed, List<GuiMessage.Line> trimmedMessages) {
        int first = -1;
        int last = -1;
        int count = 0;
        for (int i = 0, n = trimmedMessages.size(); i < n; i++) {
            if (doomed.contains(trimmedMessages.get(i).parent())) {
                if (first < 0) first = i;
                last = i;
                count++;
            }
        }
        if (count == 0) return;
        if (last - first + 1 == count) {
            trimmedMessages.subList(first, last + 1).clear();
        } else {
            trimmedMessages.removeIf(line -> doomed.contains(line.parent()));
        }
        removedIndex = first;
        removedCount = count;
    }

    /** The content without the counter {@link #withCounter} added, or the content itself when it has none. */
    public static Component withoutCounter(Component content) {
        List<Component> parts = content.getSiblings();
        if (parts.size() == 2 && content.getContents() == net.minecraft.network.chat.contents.PlainTextContents.EMPTY
                && COUNTER_STYLE.equals(parts.get(1).getStyle())) {
            return parts.get(0);
        }
        return content;
    }

    private static Component withCounter(Component content, int count) {
        MutableComponent line = Component.empty();
        line.append(content);
        line.append(Component.literal(" (x" + count + ")").withStyle(COUNTER_STYLE));
        return line;
    }
}
