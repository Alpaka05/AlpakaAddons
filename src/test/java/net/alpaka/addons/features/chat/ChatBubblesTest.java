package net.alpaka.addons.features.chat;

import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ChatBubblesTest {
    private static final int LH = 9;
    private static final int G = ChatBubbles.GAP;

    /** A chat, newest line first, where {@code true} marks a message's bottom line. */
    private static IntPredicate chat(boolean... endOfEntry) {
        return index -> endOfEntry[index];
    }

    @Test
    void oneLineMessagesAreLiftedByAGapEach() {
        IntPredicate ends = chat(true, true, true, true);
        int[] gaps = new int[10];
        int rows = ChatBubbles.layout(0, 4, LH, 100, ends, gaps);
        assertEquals(4, rows);
        assertArrayEquals(new int[]{0, 1, 2, 3}, java.util.Arrays.copyOf(gaps, 4));
        assertEquals(3 * LH + 3 * G, ChatBubbles.bottom(3, gaps[3], LH));
    }

    @Test
    void aWrappedMessageHasNoGapInside() {
        // Newest: a three-line message (bottom line at 0), then a one-line one.
        IntPredicate ends = chat(true, false, false, true);
        int[] gaps = new int[10];
        int rows = ChatBubbles.layout(0, 4, LH, 100, ends, gaps);
        assertEquals(4, rows);
        assertArrayEquals(new int[]{0, 0, 0, 1}, java.util.Arrays.copyOf(gaps, 4));
    }

    @Test
    void onlyRowsReachingIntoTheBoxAreLaidOut() {
        IntPredicate ends = index -> true;
        int[] gaps = new int[10];
        // Rows start at 0, LH + G, 2 (LH + G), ...: a box reaches into those starting below its top.
        assertEquals(3, ChatBubbles.layout(0, 100, LH, 2 * (LH + G) + 1, ends, gaps));
        assertEquals(4, ChatBubbles.layout(0, 100, LH, 3 * (LH + G) + 1, ends, gaps));
    }

    @Test
    void theOldestLineFitsWholeAtTheTop() {
        IntPredicate ends = index -> index % 5 == 0;
        // Every fifth line starts a message: at the furthest scroll the oldest line fits whole,
        // gaps included, and one more line would not. Without any gap it is vanilla's range.
        int max = ChatBubbles.maxScroll(50, LH, 20 * LH, ends);
        int used = LH;
        for (int i = 49; i > max; i--) used += LH + (ends.test(i) ? G : 0);
        assertEquals(true, used <= 20 * LH);
        assertEquals(true, used + LH + (ends.test(max) ? G : 0) > 20 * LH);
        assertEquals(30, ChatBubbles.maxScroll(50, LH, 20 * LH, index -> false));
    }

    @Test
    void aShortChatDoesNotScroll() {
        assertEquals(0, ChatBubbles.maxScroll(3, LH, 20 * LH, index -> true));
        assertEquals(0, ChatBubbles.maxScroll(0, LH, 20 * LH, index -> true));
    }

    @Test
    void theScrollStepIncludesTheGapAboveTheBottomMessage() {
        assertEquals(LH + G, ChatBubbles.step(0, 5, LH, index -> true));
        assertEquals(LH, ChatBubbles.step(0, 5, LH, chat(true, false, true, true, true)));
        assertEquals(LH, ChatBubbles.step(4, 5, LH, index -> true));
    }

    @Test
    void theMouseFindsRowsAndMissesTheGaps() {
        int[] gaps = {0, 1, 2};
        assertEquals(0, ChatBubbles.rowAt(0.0f, 3, LH, gaps));
        assertEquals(0, ChatBubbles.rowAt(8.9f, 3, LH, gaps));
        assertEquals(-1, ChatBubbles.rowAt(10.0f, 3, LH, gaps));
        assertEquals(1, ChatBubbles.rowAt(LH + G, 3, LH, gaps));
        assertEquals(2, ChatBubbles.rowAt(2 * LH + 2 * G + 1, 3, LH, gaps));
        assertEquals(-1, ChatBubbles.rowAt(100.0f, 3, LH, gaps));
        assertEquals(-1, ChatBubbles.rowAt(-1.0f, 3, LH, gaps));
    }

    @Test
    void aShortChatsBoxIsAsTallAsItsBubbles() {
        int[] gaps = {0, 1, 2};
        assertEquals(3 * LH + 2 * G + ChatBubbles.PAD_TOP, ChatBubbles.contentHeight(3, 0, 3, LH, gaps, 180.0f));
        // More lines above: the box keeps the chat's height.
        assertEquals(180.0f, ChatBubbles.contentHeight(3, 0, 10, LH, gaps, 180.0f));
        assertEquals(0.0f, ChatBubbles.contentHeight(0, 0, 0, LH, gaps, 180.0f));
    }

    @Test
    void channelsGetHypixelsColorsDarkened() {
        assertEquals(0x005500, ChatBubbles.tint(ChatTab.GUILD));
        assertEquals(0x2B2B80, ChatBubbles.tint(ChatTab.PARTY));
        assertEquals(0, ChatBubbles.tint(ChatTab.ALL));
        assertEquals(ChatBubbles.tint(ChatTab.GUILD), ChatBubbles.tint(ChatTab.classify("Guild > [VIP] Someone [MEMBER]: gg")));
        assertEquals(ChatBubbles.tint(ChatTab.PARTY), ChatBubbles.tint(ChatTab.classify("Party > [MVP+] Alpaka: ready?")));
        assertEquals(0, ChatBubbles.tint(ChatTab.classify("[MVP+] Alpaka: anyone selling a hyperion")));
    }

    @Test
    void ownMessagesAreTheirsInEveryChannel() {
        assertEquals(ChatBubbles.OWN, ChatBubbles.side("[MVP+] Alpaka: anyone selling a hyperion", "Alpaka"));
        assertEquals(ChatBubbles.OWN, ChatBubbles.side("Party > [MVP+] alpaka: ready?", "Alpaka"));
        assertEquals(ChatBubbles.OWN, ChatBubbles.side("Guild > [312] [VIP] Alpaka [MEMBER]: gg", "Alpaka"));
        assertEquals(ChatBubbles.OWN, ChatBubbles.side("To [MVP+] Someone: hi", "Alpaka"));
    }

    @Test
    void othersAndNoticesAreToldApart() {
        assertEquals(ChatBubbles.OTHER, ChatBubbles.side("[MVP+] Someone: wts hyperion", "Alpaka"));
        assertEquals(ChatBubbles.OTHER, ChatBubbles.side("From [VIP] Someone: hi", "Alpaka"));
        assertEquals(ChatBubbles.OTHER, ChatBubbles.side("[NPC] Elle: Talk to me to begin!", "Alpaka"));
        assertEquals(ChatBubbles.OTHER, ChatBubbles.side("Co-op > Someone: gm", "Alpaka"));
        assertEquals(ChatBubbles.NOTICE, ChatBubbles.side("RARE DROP! Enchanted Diamond (+123 Magic Find)", "Alpaka"));
        assertEquals(ChatBubbles.NOTICE, ChatBubbles.side("You are playing on profile: Apple", "Alpaka"));
        assertEquals(ChatBubbles.NOTICE, ChatBubbles.side("From stash: You picked up 3 items", "Alpaka"));
    }

    @Test
    void bubblesSitOnTheirSpeakersSide() {
        int left = ChatBubbles.TAIL + ChatBubbles.PAD_LEFT - 4;
        assertEquals(left, ChatBubbles.textShift(ChatBubbles.OTHER, 50, 320));
        assertEquals(left, ChatBubbles.textShift(ChatBubbles.NOTICE, 50, 320));
        // On the right the bubble's tail ends as far inside the box as it starts on the left.
        assertEquals(320 - 50 - left, ChatBubbles.textShift(ChatBubbles.OWN, 50, 320));
        assertEquals(0, ChatBubbles.textShift(ChatBubbles.OWN, 320, 320));
        assertEquals(-ChatBubbles.TAIL, ChatBubbles.tail(ChatBubbles.OTHER));
        assertEquals(ChatBubbles.TAIL, ChatBubbles.tail(ChatBubbles.OWN));
        assertEquals(0, ChatBubbles.tail(ChatBubbles.NOTICE));
    }
}
