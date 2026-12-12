package net.alpaka.addons.features.chat;

import net.alpaka.addons.client.gui.AlpakaGuiElementSink;
import net.alpaka.addons.client.gui.ChatBubbleRenderState;
import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;

import net.minecraft.client.multiplayer.chat.GuiMessage;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chat Bubbles: every message sits in a rounded bubble of its own, as wide as its text, with a
 * little room between one message and the next, as in a messenger. A message that wraps over
 * several lines stays in one bubble, so it is plain which lines belong together.
 *
 * As in a messenger, what the player wrote sits on the right with the bubble's tail on the right,
 * what someone else wrote (a player, an NPC) on the left with the tail on the left, and Hypixel's
 * own notices on the left without a tail ({@link #side}).
 *
 * ### Layout
 *
 * Vanilla stacks the lines at a fixed height each. With bubbles on, every message boundary below a
 * line lifts it by {@link #GAP} more pixels; {@code ChatComponentMixin} shifts each line by that
 * when it is drawn and when its clickable text is captured, so clicks and hovers land where the
 * text is. The chat's box keeps its height, so fewer lines fit: the lines laid out are the ones
 * that reach into the box ({@link #layout}), the top one cut off at the box's edge as in a
 * messenger, and the scroll range grows until the oldest message reaches the top
 * ({@link #maxScroll}).
 *
 * Rows count up from the box's bottom, 0 being the newest line shown; indices are the chat's own,
 * newest first, where a message's bottom line is the one marked as its end.
 */
public final class ChatBubbles {
    /**
     * How far a bubble reaches past its text, in chat pixels. Above, the line's own empty top row
     * comes on top of {@code PAD_TOP}. Enough that the smooth font's taller glyphs - brackets,
     * accents, descenders - stay inside; the right side covers the text's shadow too.
     */
    public static final int PAD_LEFT = 4;
    public static final int PAD_RIGHT = 4;
    public static final int PAD_TOP = 1;
    public static final int PAD_BOTTOM = 2;
    /** The extra room between two messages, in chat pixels: the bubbles' padding and two clear pixels. */
    public static final int GAP = PAD_TOP + PAD_BOTTOM + 2;
    /** Corner radius in chat pixels: rounder than the HUD panels, as bubbles are small. */
    public static final int RADIUS = 5;
    /** How far the tail reaches out of the bubble's side, in chat pixels. */
    public static final int TAIL = 6;
    /** The chat box's left edge, relative to where vanilla starts its text. */
    private static final int BOX_LEFT = -4;

    /** Who a message is from, which decides its side and tail. */
    public static final int NOTICE = 0;
    public static final int OTHER = 1;
    public static final int OWN = 2;

    /**
     * Who wrote a line: an optional channel, an optional SkyBlock level, an optional emblem, an
     * optional rank, the name, an optional guild rank, then the colon.
     */
    private static final Pattern SENDER = Pattern.compile(
            "^(?:(?:Party|Party Finder|Guild|Officer|Co-op) > )?(?:\\[\\d+\\] )?(?:\\S )?(?:\\[[^\\]]+\\] )?"
                    + "([A-Za-z0-9_]{1,16})(?: \\[[^\\]]+\\])?: ");
    /** The lift of the message under the mouse, as the glass panel lifts it. */
    private static final int HOVER = 0x22FFFFFF;

    /**
     * How much of a channel's color a tinted bubble keeps; the rest is the chat's black, so the
     * text stays readable on it.
     */
    static final float CHANNEL_SHADE = 0.5f;
    /**
     * Each message's side and tint, worked out once, as {@code side << 24 | tint}: sorting it runs
     * its text through patterns.
     */
    private static final Map<GuiMessage, Integer> INFO = new IdentityHashMap<>();
    private static final int INFO_LIMIT = 1024;

    private ChatBubbles() {}

    public static boolean isEnabled() {
        return AlpakaConfig.instance.betterChatOn(AlpakaConfig.instance.chatBubblesEnabled);
    }

    /** Whether the bubbles take their channel's color; see {@link #tint(GuiMessage)}. */
    public static boolean channelColors() {
        return AlpakaConfig.instance.chatBubbleChannelColors;
    }

    /**
     * The bubble color of a message's channel, as RGB: Hypixel's own color for that chat, darkened
     * ({@link #CHANNEL_SHADE}); 0, the chat's black, for public chat and notices. Sorted like the
     * chat tabs sort it, from the message as Hypixel sent it.
     */
    public static int tint(GuiMessage message) {
        return info(message) & 0xFFFFFF;
    }

    /** Who a message is from: {@link #OWN}, {@link #OTHER} or {@link #NOTICE}. */
    public static int side(GuiMessage message) {
        return info(message) >>> 24;
    }

    private static int info(GuiMessage message) {
        Integer known = INFO.get(message);
        if (known != null) return known;
        String text = ChatTab.strip(message.content().getString());
        int info = side(text, Minecraft.getInstance().getUser().getName()) << 24 | tint(ChatTab.classify(text));
        if (INFO.size() >= INFO_LIMIT) INFO.clear();
        INFO.put(message, info);
        return info;
    }

    /**
     * Who wrote a color-stripped line: the player ({@code me}) - their own messages in any chat
     * and the private messages they send - someone else, players and NPCs alike, or nobody, for
     * Hypixel's notices.
     */
    static int side(String text, String me) {
        if (text.startsWith("From stash: ")) return NOTICE;
        if (text.startsWith("To ") && text.indexOf(": ") > 0) return OWN;
        if (text.startsWith("From ") && text.indexOf(": ") > 0) return OTHER;
        if (text.startsWith("[NPC] ")) return OTHER;
        Matcher m = SENDER.matcher(text);
        if (!m.find()) return NOTICE;
        return m.group(1).equalsIgnoreCase(me) ? OWN : OTHER;
    }

    /**
     * Where a message's text starts, relative to where vanilla starts it, so its bubble and tail
     * sit on its side inside the chat box: on the left a tail's width in, on the right flush with
     * the box's right edge, as far as the text fits.
     *
     * @param width the chat's text width, which no line is wider than
     */
    public static int textShift(int side, int textWidth, int width) {
        int left = TAIL + PAD_LEFT + BOX_LEFT;
        if (side != OWN) return left;
        return Math.max(0, width - textWidth - left);
    }

    /** The tail's signed width for a side: to the left for others, to the right for the player, none for notices. */
    public static int tail(int side) {
        return side == OWN ? TAIL : side == OTHER ? -TAIL : 0;
    }

    /** The bubble color of a channel, as RGB; 0 for none. */
    static int tint(ChatTab tab) {
        int color = switch (tab) {
            case PARTY -> 0x5555FF;   // §9, Party >
            case GUILD -> 0x00AA00;   // §2, Guild >
            case COOP -> 0x55FFFF;    // §b, Co-op >
            case PRIVATE -> 0xFF55FF; // §d, From / To
            case NPC -> 0xFFFF55;     // §e, [NPC]
            case ALL -> 0;
        };
        return shade(color, CHANNEL_SHADE);
    }

    static int shade(int rgb, float keep) {
        int r = Math.round(((rgb >> 16) & 0xFF) * keep);
        int g = Math.round(((rgb >> 8) & 0xFF) * keep);
        int b = Math.round((rgb & 0xFF) * keep);
        return (r << 16) | (g << 8) | b;
    }

    /**
     * Lays out the rows from {@code scroll} up: fills {@code gaps[r]} with the message boundaries
     * between row 0 and row r, and returns how many rows reach below {@code height} pixels above
     * the box's bottom. {@code gaps} must hold {@code ceil(height / lineHeight) + 1} rows.
     *
     * @param endOfEntry whether the line at a chat index is the bottom line of its message
     */
    public static int layout(int scroll, int total, int lineHeight, float height, IntPredicate endOfEntry, int[] gaps) {
        int rows = 0;
        int boundaries = 0;
        while (scroll + rows < total && rows < gaps.length) {
            if (rows > 0 && endOfEntry.test(scroll + rows)) boundaries++;
            if (bottom(rows, boundaries, lineHeight) >= height) break;
            gaps[rows] = boundaries;
            rows++;
        }
        return rows;
    }

    /** How far above the box's bottom a row's bottom edge is, before any scroll or slide. */
    public static int bottom(int row, int gapsBelow, int lineHeight) {
        return row * lineHeight + gapsBelow * GAP;
    }

    /**
     * The furthest the chat may scroll: the newest line at the bottom with which the oldest line
     * still fits whole under {@code height}. Without the gaps that is vanilla's
     * {@code total - linesPerPage}; the oldest bubble's top padding may be cut off, rather than
     * the range losing a line for it.
     */
    public static int maxScroll(int total, int lineHeight, int height, IntPredicate endOfEntry) {
        if (total <= 0) return 0;
        int index = total - 1;
        int used = lineHeight;
        while (index > 0) {
            int next = used + lineHeight + (endOfEntry.test(index) ? GAP : 0);
            if (next > height) break;
            used = next;
            index--;
        }
        return index;
    }

    /**
     * The distance from row 0 to row 1, which one line of smooth scrolling moves the lines by:
     * a line, plus the gap when row 1 starts another message.
     */
    public static int step(int scroll, int total, int lineHeight, IntPredicate endOfEntry) {
        return lineHeight + (scroll + 1 < total && endOfEntry.test(scroll + 1) ? GAP : 0);
    }

    /**
     * The row whose line covers the point {@code up} pixels above the box's bottom, in the lines'
     * own place; -1 in a gap between messages or past the rows laid out.
     */
    public static int rowAt(float up, int rows, int lineHeight, int[] gaps) {
        if (up < 0.0f) return -1;
        for (int row = 0; row < rows; row++) {
            int bottom = bottom(row, gaps[row], lineHeight);
            if (up < bottom) return -1;
            if (up < bottom + lineHeight) return row;
        }
        return -1;
    }

    /**
     * The pixels of the box that the laid-out rows fill when every line left above them fits, so
     * a short chat gets a box of its own height; {@code height} otherwise.
     */
    public static float contentHeight(int rows, int scroll, int total, int lineHeight, int[] gaps, float height) {
        if (rows == 0) return 0.0f;
        if (scroll + rows < total) return height;
        int top = bottom(rows - 1, gaps[rows - 1], lineHeight) + lineHeight + PAD_TOP;
        return Math.min(height, top);
    }

    /**
     * Submits one bubble under the graphics' current pose, which is the lines' own: glass when the
     * chat's blurred background is on, the chat's flat background color otherwise. Over the world
     * the glass goes under the HUD with a veil in the bubble's place, as the chat's panel does.
     *
     * @param tail      the tail's signed width, see {@link #tail(int)}
     * @param strength  the bubble's alpha, 0..1: the line's fade times the text background opacity
     * @param rgb       the bubble's color, 0 for the chat's black
     * @param chatScale the chat's scale setting, which the pose already applies
     */
    public static void submit(int x0, int y0, int x1, int y1, int tail, float strength, int rgb, float chatScale,
                              boolean hovered) {
        GuiGraphicsExtractor graphics = ChatBlurFeature.graphics();
        if (!(graphics instanceof AlpakaGuiElementSink sink)) return;
        int alpha = Math.round(Mth.clamp(strength, 0.0f, 1.0f) * 255.0f);
        if (alpha <= 0 && !hovered) return;
        float toScreen = (float) Minecraft.getInstance().getWindow().getGuiScale() * chatScale;
        int radius = Math.round(RADIUS * toScreen);
        rgb &= 0xFFFFFF;
        Matrix3x2f pose = new Matrix3x2f(graphics.pose());
        ScreenRectangle scissor = sink.alpaka$currentScissor();
        if (alpha > 0) {
            if (!ChatBlurFeature.isEnabled()) {
                sink.alpaka$submitElement(new ChatBubbleRenderState(
                        pose, x0, y0, x1, y1, tail, radius, (alpha << 24) | rgb, toScreen, false, scissor));
            } else if (!ChatBlurFeature.glassUnderHud()) {
                ChatBubbleRenderState glass = new ChatBubbleRenderState(
                        pose, x0, y0, x1, y1, tail, radius, (alpha << 24) | rgb, toScreen, true, scissor);
                ChatBlurFeature.requestGlass(glass.bounds());
                sink.alpaka$submitElement(glass);
            } else {
                float tint = alpha / 255.0f;
                float veil = tint * ChatBlurFeature.VEIL_SHARE;
                int glassAlpha = Math.round(ChatBlurFeature.glassTint(tint, veil) * 255.0f);
                int veilAlpha = Math.round(veil * 255.0f);
                ChatBubbleRenderState glass = new ChatBubbleRenderState(
                        pose, x0, y0, x1, y1, tail, radius, (glassAlpha << 24) | rgb, toScreen, true, scissor);
                ChatBlurFeature.requestGlass(glass.bounds());
                sink.alpaka$submitUnderlay(glass);
                if (veilAlpha > 0) {
                    sink.alpaka$submitElement(new ChatBubbleRenderState(
                            pose, x0, y0, x1, y1, tail, radius, (veilAlpha << 24) | rgb, toScreen, false, scissor));
                }
            }
        }
        if (hovered) {
            sink.alpaka$submitElement(new ChatBubbleRenderState(pose, x0, y0, x1, y1, tail, radius, HOVER, toScreen, false, scissor));
        }
    }
}
