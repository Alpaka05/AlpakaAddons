package net.alpaka.addons.features.chat;

import net.alpaka.addons.client.gui.AlpakaGuiElementSink;
import net.alpaka.addons.client.gui.RoundedRectRenderState;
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

/**
 * Chat Bubbles: every message sits in a rounded bubble of its own, as wide as its text, with a
 * little room between one message and the next, as in a messenger. A message that wraps over
 * several lines stays in one bubble, so it is plain which lines belong together.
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
     * The extra room between two messages, in chat pixels: one for the bubble's own pixel under its
     * text and two of clear space between the bubbles.
     */
    public static final int GAP = 3;
    /** How far a bubble reaches past its text on either side, in chat pixels; the right one covers the shadow too. */
    public static final int PAD_LEFT = 3;
    public static final int PAD_RIGHT = 3;
    /** The pixel a bubble reaches below its last line; the pixel above its first is the font's own empty row. */
    public static final int PAD_BOTTOM = 1;
    /** Corner radius in chat pixels: rounder than the HUD panels, as bubbles are small. */
    public static final int RADIUS = 3;
    /** The lift of the message under the mouse, as the glass panel lifts it. */
    private static final int HOVER = 0x22FFFFFF;

    /**
     * How much of a channel's color a tinted bubble keeps; the rest is the chat's black, so the
     * text stays readable on it.
     */
    static final float CHANNEL_SHADE = 0.5f;
    /** Each message's tint, worked out once: sorting it into a channel runs its text through patterns. */
    private static final Map<GuiMessage, Integer> TINTS = new IdentityHashMap<>();
    private static final int TINT_LIMIT = 1024;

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
        Integer known = TINTS.get(message);
        if (known != null) return known;
        int tint = tint(ChatTab.classify(message.content()));
        if (TINTS.size() >= TINT_LIMIT) TINTS.clear();
        TINTS.put(message, tint);
        return tint;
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
     * {@code total - linesPerPage}.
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
        int top = bottom(rows - 1, gaps[rows - 1], lineHeight) + lineHeight;
        return Math.min(height, top);
    }

    /**
     * Submits one bubble under the graphics' current pose, which is the lines' own: glass when the
     * chat's blurred background is on, the chat's flat background color otherwise.
     *
     * @param strength  the bubble's alpha, 0..1: the line's fade times the text background opacity
     * @param rgb       the bubble's color, 0 for the chat's black
     * @param chatScale the chat's scale setting, which the pose already applies
     */
    public static void submit(int x0, int y0, int x1, int y1, float strength, int rgb, float chatScale, boolean hovered) {
        GuiGraphicsExtractor graphics = ChatBlurFeature.graphics();
        if (!(graphics instanceof AlpakaGuiElementSink sink)) return;
        int alpha = Math.round(Mth.clamp(strength, 0.0f, 1.0f) * 255.0f);
        if (alpha <= 0 && !hovered) return;
        float toScreen = (float) Minecraft.getInstance().getWindow().getGuiScale() * chatScale;
        int radius = Math.round(RADIUS * toScreen);
        int edge = Math.max(1, Math.round(toScreen));
        Matrix3x2f pose = new Matrix3x2f(graphics.pose());
        ScreenRectangle scissor = sink.alpaka$currentScissor();
        if (alpha > 0) {
            if (ChatBlurFeature.isEnabled()) {
                // No drop shadow: it would darken the gaps that keep the bubbles apart.
                ChatBlurFeature.submitGlass(sink, pose, x0, y0, x1, y1, radius, alpha, rgb, toScreen, 0, scissor);
            } else {
                sink.alpaka$submitElement(new RoundedRectRenderState(
                        pose, x0, y0, x1, y1, radius, 0, (alpha << 24) | (rgb & 0xFFFFFF), edge, scissor));
            }
        }
        if (hovered) {
            sink.alpaka$submitElement(new RoundedRectRenderState(pose, x0, y0, x1, y1, radius, 0, HOVER, edge, scissor));
        }
    }
}
