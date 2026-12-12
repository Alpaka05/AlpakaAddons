package net.alpaka.addons.mixin;

import net.alpaka.addons.config.AlpakaConfig;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.alpaka.addons.features.chat.AlpakaChatGraphicsClip;
import net.alpaka.addons.features.bridge.BridgeBotFormatter;
import net.alpaka.addons.features.chat.AlpakaChatScroll;
import net.alpaka.addons.features.chat.ChatBlurFeature;
import net.alpaka.addons.features.chat.ChatBubbles;
import net.alpaka.addons.features.chat.ChatCopyFeature;
import net.alpaka.addons.features.chat.ChatHeadsFeature;
import net.alpaka.addons.features.chat.ChatHudElement;
import net.alpaka.addons.features.chat.ChatScrollbar;
import net.alpaka.addons.client.hud.VisiblePlacement;
import net.alpaka.addons.features.chat.ChatPeekFeature;
import net.alpaka.addons.features.chat.MenuChatFeature;
import net.alpaka.addons.features.chat.ChatOpenAnimation;
import net.alpaka.addons.features.chat.ChatScrollAnimator;
import net.alpaka.addons.features.chat.ChatSearchFeature;
import net.alpaka.addons.features.chat.ChatTabsFeature;
import net.alpaka.addons.features.chat.CompactChatFeature;
import net.alpaka.addons.features.chat.SmoothChatFeature;
import net.alpaka.addons.features.guild.GuildPrefixFormatter;
import net.alpaka.addons.features.slayer.SlayerChatFilter;
import net.alpaka.addons.features.slayer.SlayerDropTracker;
import net.alpaka.addons.utils.AlpakaPerf;
import net.alpaka.addons.client.gui.TextWidths;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin implements AlpakaChatScroll {
    private static final String EXTRACT_PUBLIC =
        "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V";
    private static final String EXTRACT_PRIVATE =
        "extractRenderState(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;)V";
    private static final String FOR_EACH_LINE =
        "Lnet/minecraft/client/gui/components/ChatComponent;forEachLine(Lnet/minecraft/client/gui/components/ChatComponent$AlphaCalculator;Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;)I";

    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private List<GuiMessage> allMessages;
    @Shadow @Final private List<GuiMessage.Line> trimmedMessages;
    @Shadow @Final private List<?> messageDeletionQueue;
    @Shadow private int chatScrollbarPos;
    @Shadow private boolean newMessageSinceScroll;

    @Shadow private int getLineHeight() { throw new AssertionError("replaced by mixin"); }
    @Shadow private double getScale() { throw new AssertionError("replaced by mixin"); }
    @Shadow private int getWidth() { throw new AssertionError("replaced by mixin"); }
    @Shadow public abstract int getLinesPerPage();

    /** Lines a live message has added at the front of the display list so far; see smooth chat below. */
    @Unique private int alpaka$liveLines;

    /** The graphics the chat is being extracted into, while it is; null during clickable-text capture. */
    @Unique private GuiGraphicsExtractor alpaka$graphics;

    // The constant's value rather than the constant itself, so a mod that changes the same limit is
    // chained with this one instead of finding its hook gone.
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
        method = {"<init>", "addMessageToDisplayQueue", "addMessageToQueue", "addRecentChat"},
        at = @At(value = "CONSTANT", args = "intValue=100")
    )
    private int modifyMaxChatHistory(int original) {
        return AlpakaConfig.instance.chatHistoryLength();
    }

    /**
     * Applies our guild-chat formatting to the lines of the message that get drawn.
     *
     * ### Why the display queue and not addMessage
     *
     * The obvious place is the Component argument of addMessage, and that is where this used to sit.
     * It breaks chat-tab mods. Vanilla builds the GuiMessage there and only then runs it past
     * {@code visibleMessageFilter}, the hook a mod like Chatting or Hypixel Chat Tabs uses to decide
     * which tab a line belongs to - and those mods recognise guild chat by the line starting with
     * "Guild >". Rewriting the message first handed the filter a line that no longer looked like
     * guild chat, so the guild tab stayed empty.
     *
     * addMessageToDisplayQueue runs after every one of those decisions. Checked against the actual
     * bytecode of this version: the filter is consulted in exactly two places, addMessage and
     * refreshTrimmedMessages, and both test the message before calling this method. So the stored
     * history, the written chat log and every filter keep Hypixel's original wording, while only
     * the wrapped lines that reach the screen carry our formatting.
     *
     * Only the wrapping sees the formatted copy: the lines are cut from it, while each line keeps
     * the stored message as its parent, and the message itself goes on to addMessageToQueue
     * untouched. Anything that finds a message's lines by their parent depends on that. With the
     * copy as the parent, Compact Chat could not find the lines of an earlier guild or bridge message
     * and left it on screen next to the folded one.
     *
     * The cost of living here is that the work repeats whenever the chat is re-wrapped, since
     * refreshTrimmedMessages replays the stored messages through this method. That is a window
     * resize, not a per-frame path, and each replay starts from the original text, so it cannot
     * compound.
     */
    @WrapOperation(
        method = "addMessageToDisplayQueue",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/chat/GuiMessage;splitLines(Lnet/minecraft/client/gui/Font;I)Ljava/util/List;")
    )
    private List<FormattedCharSequence> alpaka$wrapFormattedGuildMessage(GuiMessage message, Font font, int width,
                                                                      Operation<List<FormattedCharSequence>> original) {
        return original.call(alpaka$formatGuildMessage(message), font, width);
    }

    /**
     * The message with our guild and bridge formatting and its sender's head, or the message itself
     * when none of them applies.
     */
    @Unique
    private static GuiMessage alpaka$formatGuildMessage(GuiMessage message) {
        Component original = message.content();
        Component component = original;

        // Bridge formatting first, on purpose. It recognises a relay by the line starting with
        // Hypixel's "Guild > " marker, so swapping that marker out beforehand would leave it with
        // nothing to match. It puts the marker back on the line it rebuilds, which is what lets the
        // guild tag below reach a relay too - so a relay carries the same tag as everything else.
        Component reformatted = BridgeBotFormatter.reformat(component);
        if (reformatted != null) component = reformatted;

        Component retagged = GuildPrefixFormatter.rewrite(component);
        if (retagged != null) component = retagged;

        // Last, in front of everything: the formatters above match the line's start, and the
        // sender is read from the message as Hypixel sent it.
        Component withHead = ChatHeadsFeature.withHead(original, component);
        if (withHead != null) component = withHead;

        if (component == original) return message;
        return new GuiMessage(message.addedTime(), component, message.signature(), message.source(), message.tag());
    }

    /** Times one message's way into the chat, every hook of the mod on it included. */
    @WrapMethod(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V", require = 0)
    private void alpaka$timeMessage(Component component, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag,
                                    Operation<Void> original) {
        long t = AlpakaPerf.begin(AlpakaPerf.Section.CHAT_MESSAGE);
        try {
            original.call(component, signature, source, tag);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.CHAT_MESSAGE, t);
        }
    }

    @Inject(
        method = "addMessage",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onAddMessage(Component component, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag, CallbackInfo ci) {
        // Cancelling here rather than in a receive event is deliberate for both of these: this runs
        // downstream of every listener, so the message is kept out of the visible log while the
        // slayer tracking that reads it still sees it.
        // The filter's own switch is read here too, so the message is not flattened to a String
        // for every line of chat while the filter is off.
        if (SlayerDropTracker.shouldHideDropMessage(component)
                || (AlpakaConfig.instance.messageFilterEnabled
                    && SlayerChatFilter.shouldCancelChatMessage(component.getString()))) {
            ci.cancel();
            return;
        }
        // Only messages that actually reach the chat count towards a tab's unread number.
        ChatTabsFeature.onMessage(component);
    }

    /**
     * Compact chat, on the one place the record for a new message is built. Every filter that may
     * cancel the message has run by now, and nothing has stored or laid it out yet - so a repeat can
     * still take the previous copy out of both lists and go in with the counter in its place.
     */
    @WrapOperation(
        method = "addMessage",
        at = @At(value = "NEW", target = "net/minecraft/client/multiplayer/chat/GuiMessage")
    )
    private GuiMessage alpaka$compactRepeats(int addedTime, Component content, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag, Operation<GuiMessage> original) {
        Component stored = CompactChatFeature.compact(content, this.allMessages, this.trimmedMessages);
        GuiMessage message = original.call(addedTime, stored, signature, source, tag);
        CompactChatFeature.onAdded(message);
        return message;
    }

    /**
     * Keeps the chat across a disconnect while Expand Chat History is on.
     *
     * Leaving a server runs onDisconnected, whose clearMessages(true) wipes both the messages and
     * the sent-message history; F3+D clears with false and is left alone, so the player can still
     * empty the chat on purpose. The two things the call did besides clearing - flushing the delayed
     * message queue and dropping pending deletions - still happen here.
     */
    @Inject(method = "clearMessages", at = @At("HEAD"), cancellable = true)
    private void alpaka$keepHistoryAcrossServers(boolean history, CallbackInfo ci) {
        if (history && AlpakaConfig.instance.expandChatHistory) {
            this.minecraft.gui.chatListener().flushQueue();
            this.messageDeletionQueue.clear();
            ci.cancel();
        }
    }

    @Inject(method = "clearMessages", at = @At("TAIL"))
    private void alpaka$forgetCompactedMessage(boolean history, CallbackInfo ci) {
        CompactChatFeature.forget();
        SmoothChatFeature.clear();
        this.alpaka$smoothScroll = 0.0;
        this.alpaka$targetScroll = 0.0;
    }

    // ------------------------------------------------------------------ smooth chat

    /**
     * Smooth chat counts the lines a live message adds. A message is laid out into lines that go
     * in at the front of the display list one by one; the count is reported once the message is in,
     * so the slide covers the whole message at once.
     */
    @Inject(method = "addMessageToDisplayQueue", at = @At("HEAD"))
    private void alpaka$beginCountingLines(GuiMessage message, CallbackInfo ci) {
        this.alpaka$liveLines = 0;
    }

    @WrapOperation(
        method = "addMessageToDisplayQueue",
        at = @At(value = "INVOKE", target = "Ljava/util/List;addFirst(Ljava/lang/Object;)V")
    )
    private void alpaka$countAddedLine(List<GuiMessage.Line> lines, Object line, Operation<Void> original) {
        if (this.alpaka$replayLines != null) {
            this.alpaka$replayLines.add((GuiMessage.Line) line);
        } else {
            original.call(lines, line);
        }
        this.alpaka$liveLines++;
    }

    @Inject(method = "addMessageToDisplayQueue", at = @At("RETURN"))
    private void alpaka$reportAddedLines(GuiMessage message, CallbackInfo ci) {
        int added = this.alpaka$liveLines;
        this.alpaka$liveLines = 0;
        // A compacted repeat took its earlier copy out first. Taken out of the newest line, the new
        // copy simply replaces it: only the difference in height slides, usually nothing.
        // With Chat Bubbles a new message also brings the room above it, unless it is the only one
        // or takes the newest message's place.
        int gaps = this.trimmedMessages.size() > added ? 1 : 0;
        int[] removed = CompactChatFeature.takeRemovedLines();
        if (removed != null) {
            SmoothChatFeature.onLinesRemoved(removed[0], removed[1]);
            if (removed[0] == 0) {
                added = Math.max(0, added - removed[1]);
                gaps = 0;
            }
        }
        SmoothChatFeature.onLinesAdded(added, gaps);
    }

    /**
     * Vanilla keeps a scrolled-up chat still when a message arrives only while the chat screen is
     * open. Peeking counts too, so reading history while peeking is not pushed along by new lines.
     */
    @WrapOperation(
        method = "addMessageToDisplayQueue",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;isChatFocused()Z")
    )
    private boolean alpaka$peekCountsAsFocused(ChatComponent chat, Operation<Boolean> original) {
        return original.call(chat) || ChatPeekFeature.isPeeking();
    }

    /**
     * The lines a re-layout produces, oldest first, while it runs; null otherwise.
     *
     * Vanilla puts every line in at the front of the display list, which shifts the whole list each
     * time: harmless for 100 lines, but quadratic for an expanded history, and a re-layout runs on
     * every tab switch and every key typed into the chat search. Collected here instead and put in
     * at once when the re-layout ends.
     */
    @Unique private java.util.ArrayList<GuiMessage.Line> alpaka$replayLines;

    /**
     * A re-layout replays every stored message through the queue; none of that is a new arrival.
     * Also times the whole re-layout.
     *
     * The end runs in a finally: if anything in the replay throws (a message filter, the line
     * wrapping, another mod's hook), the collected lines stay pending otherwise, every later
     * message goes into them instead of the chat, and the chat shows nothing until the next
     * re-layout that gets through. Not required: without it the lines go in one by one, as in
     * vanilla.
     */
    @WrapMethod(method = "refreshTrimmedMessages", require = 0)
    private void alpaka$replay(Operation<Void> original) {
        long t = AlpakaPerf.begin(AlpakaPerf.Section.CHAT_REPLAY);
        this.alpaka$replayLines = new java.util.ArrayList<>(Math.max(16, this.trimmedMessages.size()));
        SmoothChatFeature.clear();
        SmoothChatFeature.beginReplay();
        try {
            original.call();
        } finally {
            java.util.ArrayList<GuiMessage.Line> lines = this.alpaka$replayLines;
            this.alpaka$replayLines = null;
            if (lines != null) {
                // Newest first, as vanilla keeps them, cut to the same limit it trims to line by
                // line. After a failure these are the lines laid out before it, as vanilla would
                // have left them.
                java.util.Collections.reverse(lines);
                int limit = AlpakaConfig.instance.chatHistoryLength();
                this.trimmedMessages.addAll(lines.size() > limit ? lines.subList(0, limit) : lines);
            }
            SmoothChatFeature.endReplay();
            AlpakaPerf.end(AlpakaPerf.Section.CHAT_REPLAY, t);
        }
    }

    /**
     * The arrival slide for this frame, in chat pixels: how far the lines are drawn below their
     * resting place while new ones rise in. Taken once per layout in beginPass. Only at the bottom
     * of the chat - scrolled up, the arriving lines are off screen anyway.
     *
     * Applied to the lines alone, with the scroll fraction, inside the chat's box. It used to move
     * the whole chat, box and clip included, so the arriving lines drew over the hearts and the
     * input, and the top line popped out instead of leaving through the top edge.
     */
    @Unique private float alpaka$slide;

    /**
     * Opening Animation: how many lines of the open chat are unrolled in this layout, fractions
     * included, or -1 when the chat is not opening. The box's top edge, and with it the panel's,
     * sits that many lines above the input; the line at the edge fades in as it is uncovered.
     */
    @Unique private float alpaka$reveal = -1.0f;

    // ------------------------------------------------------------------ smooth scrolling

    /**
     * The smooth scroll owns the chat's scroll position while it is on. {@code alpaka$targetScroll}
     * is where the wheel wants to be, {@code alpaka$smoothScroll} glides towards it; the whole part
     * of the smooth position is what the chat lays out ({@code chatScrollbarPos}), the fraction
     * shifts the lines. That way a notch is one continuous glide in which lines enter and leave
     * the box one at a time, instead of a jump of seven lines that then slides.
     */
    @Unique private double alpaka$smoothScroll;
    @Unique private double alpaka$targetScroll;
    @Unique private long alpaka$scrollNanos;
    /** Which of the two line passes of a layout is running: 0 backgrounds, 1 text. */
    @Unique private int alpaka$pass;

    /**
     * The fraction of a line the drawn lines are shifted down by, in chat pixels. With Chat Bubbles
     * a line's step includes the room above it when the next line up starts another message, so
     * the lines arrive exactly in place when the scroll reaches the next whole line.
     */
    @Unique
    private float alpaka$drawOffset() {
        double fraction = this.alpaka$smoothScroll - Math.floor(this.alpaka$smoothScroll);
        int step = this.alpaka$bubbles
                ? ChatBubbles.step(this.chatScrollbarPos, this.trimmedMessages.size(), this.getLineHeight(), this.alpaka$endOfEntry)
                : this.getLineHeight();
        return (float) (fraction * step);
    }

    /**
     * Sets the target, clamps both positions to the chat's range, and keeps the layout position in
     * step. The range's top is taken from vanilla's own clamp, by asking it to clamp a position far
     * beyond it; the smooth position is clamped to that same top, not to the target - a scroll
     * towards newer lines has the target below the smooth position, and clamping to the target
     * there snapped the glide straight to its end.
     */
    @Unique
    private void alpaka$setScrollTarget(double target) {
        this.chatScrollbarPos = Integer.MAX_VALUE / 2;
        this.alpaka$vanillaScrollChat(0);
        int max = this.chatScrollbarPos;
        this.alpaka$targetScroll = Math.max(0.0, Math.min(max, target));
        this.alpaka$smoothScroll = Math.max(0.0, Math.min(max, this.alpaka$smoothScroll));
        this.chatScrollbarPos = (int) Math.floor(this.alpaka$smoothScroll);
        if (this.alpaka$targetScroll <= 0.0 && this.alpaka$smoothScroll <= 0.0) {
            // Vanilla clears the "new message" marker whenever the position reaches the bottom.
            this.alpaka$vanillaScrollChat(0);
        }
    }

    @Unique private boolean alpaka$inVanillaScroll;

    /** Runs vanilla's scrollChat for its clamp only, without re-entering the smooth path. */
    @Unique
    private void alpaka$vanillaScrollChat(int delta) {
        this.alpaka$inVanillaScroll = true;
        try {
            ((ChatComponent) (Object) this).scrollChat(delta);
        } finally {
            this.alpaka$inVanillaScroll = false;
        }
    }

    /** Every scroll request - wheel, peek, other mods - becomes a change of the smooth target. */
    @WrapMethod(method = "scrollChat")
    private void alpaka$smoothScrollChat(int delta, Operation<Void> original) {
        if (this.alpaka$inVanillaScroll || !ChatScrollAnimator.isEnabled()) {
            original.call(delta);
            if (!this.alpaka$inVanillaScroll) this.alpaka$smoothScroll = this.alpaka$targetScroll = this.chatScrollbarPos;
            return;
        }
        this.alpaka$setScrollTarget(this.alpaka$targetScroll + delta);
    }

    /**
     * A message arriving while scrolled up: vanilla bumps the position by a line so the view stays
     * still. Both the smooth and the target position follow at once, so it does not read as a scroll.
     */
    @WrapOperation(
        method = "addMessageToDisplayQueue",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;scrollChat(I)V")
    )
    private void alpaka$followInsertScroll(ChatComponent chat, int delta, Operation<Void> original) {
        if (!ChatScrollAnimator.isEnabled()) {
            original.call(chat, delta);
            return;
        }
        this.alpaka$smoothScroll += delta;
        this.alpaka$setScrollTarget(this.alpaka$targetScroll + delta);
    }

    @Override
    public double alpaka$scrollPosition() {
        return ChatScrollAnimator.isEnabled() ? this.alpaka$smoothScroll : this.chatScrollbarPos;
    }

    /** The scrollbar's drag: the chat follows the mouse at once, to the fraction of a line. */
    @Override
    public void alpaka$scrollTo(double lines) {
        if (ChatScrollAnimator.isEnabled()) {
            this.alpaka$setScrollTarget(lines);
            this.alpaka$smoothScroll = this.alpaka$targetScroll;
            this.chatScrollbarPos = (int) Math.floor(this.alpaka$smoothScroll);
            return;
        }
        this.chatScrollbarPos = (int) Math.round(lines);
        this.alpaka$vanillaScrollChat(0);
    }

    @Inject(method = "resetChatScroll", at = @At("TAIL"))
    private void alpaka$resetSmoothScroll(CallbackInfo ci) {
        this.alpaka$smoothScroll = 0.0;
        this.alpaka$targetScroll = 0.0;
    }

    /**
     * While the lines are shifted down, enough older lines are laid out above the box's top to fill
     * the gap, so lines leave through the top edge instead of vanishing.
     */
    @ModifyVariable(method = "forEachLine", at = @At("STORE"), name = "perPage")
    private int alpaka$oneMoreLineWhileMoving(int perPage) {
        // Chat Bubbles lay out the rows that reach into the box, their gaps and motion included.
        if (this.alpaka$bubbles) return this.alpaka$bubbleRows;
        float shift = this.alpaka$drawOffset() + this.alpaka$slide;
        return shift > 0.01f ? perPage + Mth.ceil(shift / this.getLineHeight()) : perPage;
    }

    /**
     * Around each of the two line passes: the chat is clipped to its box - the graphics' scissor
     * for the line fills, the text collector's own clip for the glyphs, which the scissor does not
     * reach - and the lines are shifted by the fraction of a line the smooth scroll is at. Before
     * the text pass the blurred panel goes in, unshifted, so it is the box the lines move inside.
     */
    @WrapOperation(method = EXTRACT_PRIVATE, at = @At(value = "INVOKE", target = FOR_EACH_LINE))
    private int alpaka$wrapLinePass(ChatComponent chat, @Coerce Object alphaCalculator, @Coerce Object lineConsumer, Operation<Integer> original,
                                    @Local(argsOnly = true) ChatComponent.ChatGraphicsAccess access,
                                    @Local(argsOnly = true, ordinal = 0) int guiHeight) {
        int pass = this.alpaka$pass++;
        float offset = this.alpaka$drawOffset() + this.alpaka$slide;
        float scale = (float) this.getScale();
        int lineHeight = this.getLineHeight();
        int chatBottom = Mth.floor((guiHeight - 40) / scale);
        int width = Mth.ceil(this.getWidth() / scale);
        int shownLines = Math.max(0, Math.min(this.trimmedMessages.size() - this.chatScrollbarPos, this.getLinesPerPage()));
        float shownHeight = shownLines * lineHeight;
        if (this.alpaka$bubbles) {
            if (pass == 0) this.alpaka$layoutBubbles(offset, lineHeight);
            // The gaps make the lines taller than vanilla's count says: a short chat's box is the
            // height its bubbles take, a full one keeps the chat's height.
            shownHeight = ChatBubbles.contentHeight(this.alpaka$bubbleRows, this.chatScrollbarPos, this.trimmedMessages.size(),
                    lineHeight, this.alpaka$bubbleGaps, this.getLinesPerPage() * (float) lineHeight);
            shownLines = Mth.ceil(shownHeight / lineHeight);
        }
        this.alpaka$reveal = this.alpaka$opening ? ChatOpenAnimation.revealedLines(shownLines, this.alpaka$openProgress) : -1.0f;
        float boxLines = this.alpaka$reveal >= 0.0f ? Math.min(this.alpaka$reveal, shownHeight / lineHeight) : shownHeight / lineHeight;

        // The panel goes in before the box's scissor is set: the panel is the box anyway, and its
        // drop shadow reaches past it.
        if (pass == 1) {
            ChatBlurFeature.setScrollOffset(offset);
            ChatBlurFeature.limitPanel(shownLines);
            ChatBlurFeature.submitPanel(scale);
        }
        AlpakaChatGraphicsClip clip = access instanceof AlpakaChatGraphicsClip c ? c : null;
        if (clip != null) {
            // At rest the box is allowed a little slack for underlines and accents; in motion it is exact.
            boolean moving = offset > 0.01f;
            int pad = ChatBlurFeature.PADDING + 1 + (moving ? 0 : 2);
            int x0 = -4 - pad;
            int x1 = width + 8 + pad;
            // Bubbles have no panel around them: the top one is cut off right at the box's edge,
            // where the next line would start.
            int y0 = Mth.floor(chatBottom - boxLines * lineHeight) - (this.alpaka$bubbles ? 0 : pad);
            int y1 = chatBottom + pad;
            clip.alpaka$setTextClip(x0, x1, y0, y1);
            clip.alpaka$graphics().enableScissor(x0, y0, x1, y1);
        }
        if (pass == 1) {
            // Vanilla keeps the newest line first and marks the last line of each message.
            int first = this.chatScrollbarPos;
            ChatBlurFeature.submitHoverHighlight(scale, row -> {
                int index = first + row;
                return index > 0 && index < this.trimmedMessages.size()
                        && !this.trimmedMessages.get(index).endOfEntry();
            });
        }
        GuiMessage underMouse = null;
        if (pass == 1 && clip != null) {
            underMouse = this.alpaka$messageUnderMouse(clip.alpaka$graphics(), offset, chatBottom, width, lineHeight, boxLines);
            ChatCopyFeature.setHovered(ChatCopyFeature.isEnabled() ? underMouse : null);
        }
        if (offset > 0.01f) {
            access.updatePose(pose -> pose.translate(0.0f, offset));
        }
        if (pass == 1 && this.alpaka$bubbles) {
            // Under the lines' pose and inside the box, before the text, so the text lands on top.
            this.alpaka$submitBubbles(scale, chatBottom, lineHeight, underMouse);
        }

        this.alpaka$access = access;
        int result;
        try {
            result = original.call(chat, alphaCalculator, lineConsumer);
        } finally {
            this.alpaka$access = null;
        }

        if (offset > 0.01f) {
            access.updatePose(pose -> pose.translate(0.0f, -offset));
        }
        if (clip != null) {
            clip.alpaka$graphics().disableScissor();
            clip.alpaka$clearTextClip();
        }
        return result;
    }

    /**
     * Copy Chat: the message under the mouse, taken from the drawing pass, which is the one place
     * the chat's pose - scale, Movable Chat, the scroll's fraction of a line - is at hand. Only
     * while the chat screen is open: peeking holds the chat open too, but there the mouse is the
     * hidden cursor that moves with the camera.
     */
    @Unique
    private final Matrix3x2f alpaka$scratchMatrix = new Matrix3x2f();
    @Unique
    private final Vector2f alpaka$scratchVector = new Vector2f();

    @Unique
    private GuiMessage alpaka$messageUnderMouse(GuiGraphicsExtractor graphics, float offset, int chatBottom, int width,
                                                int lineHeight, float boxLines) {
        if (!this.alpaka$foreground || ChatPeekFeature.isPeeking()) return null;
        if (!ChatCopyFeature.isEnabled() && !this.alpaka$bubbles) return null;
        if (!MenuChatFeature.isChatUp() || lineHeight <= 0) return null;
        // The box stays put while the lines scroll inside it; the row is read in the lines' own place.
        // Kept scratch objects rather than new ones every frame; render thread only.
        Vector2f inBox = this.alpaka$scratchMatrix.set(graphics.pose()).invert()
                .transformPosition(this.alpaka$scratchVector.set(this.alpaka$mouseX, this.alpaka$mouseY));
        if (inBox.x < -4 || inBox.x > width + 8 || inBox.y > chatBottom || inBox.y < chatBottom - boxLines * lineHeight) {
            return null;
        }
        Vector2f inLines = this.alpaka$scratchMatrix.set(graphics.pose()).translate(0.0f, offset).invert()
                .transformPosition(this.alpaka$scratchVector.set(this.alpaka$mouseX, this.alpaka$mouseY));
        int row;
        if (this.alpaka$bubbles) {
            row = ChatBubbles.rowAt(chatBottom - inLines.y, this.alpaka$bubbleRows, lineHeight, this.alpaka$bubbleGaps);
            if (row < 0) return null;
        } else {
            row = Mth.floor((chatBottom - inLines.y) / lineHeight);
        }
        int index = this.chatScrollbarPos + row;
        if (index < 0 || index >= this.trimmedMessages.size()) return null;
        return this.trimmedMessages.get(index).parent();
    }

    // ------------------------------------------------------------------ chat bubbles

    /** Whether this layout draws Chat Bubbles; taken once per layout so every hook agrees. */
    @Unique private boolean alpaka$bubbles;
    /**
     * Per row laid out: the message boundaries below it, its alpha from the background pass, how
     * far its text moves right to sit on its side, and its whole message's width and side.
     */
    @Unique private int[] alpaka$bubbleGaps = new int[0];
    @Unique private float[] alpaka$bubbleAlpha = new float[0];
    @Unique private int[] alpaka$bubbleShift = new int[0];
    @Unique private int[] alpaka$bubbleWidth = new int[0];
    @Unique private int[] alpaka$bubbleSide = new int[0];
    @Unique private int alpaka$bubbleRows;
    /** The access the current line pass draws into, while it runs. */
    @Unique private ChatComponent.ChatGraphicsAccess alpaka$access;
    /** How far the next pose update moves a line; kept in fields so the update allocates nothing. */
    @Unique private float alpaka$lineShiftX;
    @Unique private float alpaka$lineShift;
    @Unique private final Consumer<Matrix3x2f> alpaka$shiftLine = pose -> pose.translate(this.alpaka$lineShiftX, this.alpaka$lineShift);
    @Unique private final IntPredicate alpaka$endOfEntry = index -> this.trimmedMessages.get(index).endOfEntry();

    /** Lays out the rows reaching into the box, its height plus the lines' current shift. */
    @Unique
    private void alpaka$layoutBubbles(float shift, int lineHeight) {
        float height = this.getLinesPerPage() * lineHeight + Math.max(0.0f, shift);
        int capacity = Mth.ceil(height / lineHeight) + 1;
        if (this.alpaka$bubbleGaps.length < capacity) {
            this.alpaka$bubbleGaps = new int[capacity];
            this.alpaka$bubbleAlpha = new float[capacity];
            this.alpaka$bubbleShift = new int[capacity];
            this.alpaka$bubbleWidth = new int[capacity];
            this.alpaka$bubbleSide = new int[capacity];
        }
        int rows = ChatBubbles.layout(this.chatScrollbarPos, this.trimmedMessages.size(), lineHeight, height,
                this.alpaka$endOfEntry, this.alpaka$bubbleGaps);
        this.alpaka$bubbleRows = rows;
        Arrays.fill(this.alpaka$bubbleAlpha, 0.0f);

        // Each message's width and side, for all of its rows: the bubble is as wide as its widest
        // line, also one past the box, and its text moves to its side as one block.
        int scroll = this.chatScrollbarPos;
        int total = this.trimmedMessages.size();
        int chatWidth = Mth.floor(this.getWidth() / this.getScale());
        Font font = this.minecraft.font;
        int row = 0;
        while (row < rows) {
            int top = row;
            while (top + 1 < rows && !this.trimmedMessages.get(scroll + top + 1).endOfEntry()) top++;
            int low = scroll + row;
            while (low > 0 && !this.trimmedMessages.get(low).endOfEntry()) low--;
            int high = scroll + top;
            while (high + 1 < total && !this.trimmedMessages.get(high + 1).endOfEntry()) high++;
            int textWidth = 0;
            for (int i = low; i <= high; i++) {
                textWidth = Math.max(textWidth, TextWidths.of(font, this.trimmedMessages.get(i).content()));
            }
            int side = ChatBubbles.side(this.trimmedMessages.get(scroll + row).parent());
            int textShift = ChatBubbles.textShift(side, textWidth, chatWidth);
            for (int r = row; r <= top; r++) {
                this.alpaka$bubbleShift[r] = textShift;
                this.alpaka$bubbleWidth[r] = textWidth;
                this.alpaka$bubbleSide[r] = side;
            }
            row = top + 1;
        }
    }

    /**
     * One bubble per message among the rows laid out, as wide as the message's widest line and as
     * tall as all of its lines, also those past the box, which the box then cuts off; on its
     * speaker's side, with the tail at its bottom.
     */
    @Unique
    private void alpaka$submitBubbles(float scale, int chatBottom, int lineHeight, GuiMessage hovered) {
        int rows = this.alpaka$bubbleRows;
        int scroll = this.chatScrollbarPos;
        int total = this.trimmedMessages.size();
        float opacity = this.minecraft.options.textBackgroundOpacity().get().floatValue();
        int row = 0;
        while (row < rows) {
            int top = row;
            while (top + 1 < rows && !this.trimmedMessages.get(scroll + top + 1).endOfEntry()) top++;
            float alpha = 0.0f;
            for (int r = row; r <= top; r++) alpha = Math.max(alpha, this.alpaka$bubbleAlpha[r]);
            if (alpha > 0.0f) {
                // The message's first and last line in the chat, wherever the rows shown end.
                int low = scroll + row;
                while (low > 0 && !this.trimmedMessages.get(low).endOfEntry()) low--;
                int high = scroll + top;
                while (high + 1 < total && !this.trimmedMessages.get(high + 1).endOfEntry()) high++;
                int y1 = chatBottom - ChatBubbles.bottom(row, this.alpaka$bubbleGaps[row], lineHeight)
                        + (scroll + row - low) * lineHeight + ChatBubbles.PAD_BOTTOM;
                int y0 = chatBottom - ChatBubbles.bottom(top, this.alpaka$bubbleGaps[top], lineHeight) - lineHeight
                        - (high - scroll - top) * lineHeight - ChatBubbles.PAD_TOP;
                int x = this.alpaka$bubbleShift[row];
                GuiMessage message = this.trimmedMessages.get(scroll + row).parent();
                boolean lifted = hovered != null && message == hovered;
                int rgb = ChatBubbles.channelColors() ? ChatBubbles.tint(message) : 0;
                // A bubble whose bottom is past the box shows no tail: it would point at nothing.
                int tail = low < scroll ? 0 : ChatBubbles.tail(this.alpaka$bubbleSide[row]);
                ChatBubbles.submit(x - ChatBubbles.PAD_LEFT, y0, x + this.alpaka$bubbleWidth[row] + ChatBubbles.PAD_RIGHT, y1,
                        tail, alpha * opacity, rgb, scale, lifted);
            }
            row = top + 1;
        }
    }

    /**
     * The scroll range with Chat Bubbles: the gaps take room, so it reaches on until the oldest
     * message fits at the top. Wheel, peek and drag all go through vanilla's clamp here.
     */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
        method = "scrollChat",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;getLinesPerPage()I")
    )
    private int alpaka$bubblePageForScroll(int perPage) {
        if (!ChatBubbles.isEnabled()) return perPage;
        return this.trimmedMessages.size() - this.alpaka$maxBubbleScroll(perPage);
    }

    @Unique
    private int alpaka$maxBubbleScroll(int perPage) {
        return ChatBubbles.maxScroll(this.trimmedMessages.size(), this.getLineHeight(), perPage * this.getLineHeight(),
                this.alpaka$endOfEntry);
    }

    /**
     * The fade: an arriving line is drawn with the slide's progress as its alpha, on top of the
     * time fade vanilla already applies. The alpha stays just above zero rather than at it, so a
     * line at the very start of its fade is invisible instead of undefined. Only the alpha changes,
     * so only that argument is hooked: @ModifyArgs would box all three into an Args object for
     * every drawn line, every frame, even with smooth chat off.
     */
    @ModifyArg(
        method = "forEachLine",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;accept(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;IF)V"
        ),
        index = 2
    )
    private float alpaka$fadeArrivingLines(GuiMessage.Line line, int index, float alpha) {
        if (this.alpaka$reveal >= 0.0f) {
            // In both passes: the panel's height is the sum of the line boxes' alphas, so it grows
            // with the lines instead of standing at full height behind them.
            float uncovered = Mth.clamp(this.alpaka$reveal - (index - this.chatScrollbarPos), 0.0f, 1.0f);
            if (uncovered < 1.0f) alpha *= Math.max(uncovered, 0.001f);
        }
        if (this.chatScrollbarPos != 0 || !SmoothChatFeature.isEnabled()) return alpha;
        // With the glass panel on, the background pass only measures the panel: an arriving line's
        // box counts in full there, or the panel's top edge would dip and rise with every message.
        // A bubble, though, fades in with its message.
        if (ChatBlurFeature.isEnabled() && !this.alpaka$bubbles && this.alpaka$pass == 1) return alpha;
        float factor = SmoothChatFeature.lineAlpha(index);
        return factor < 1.0f ? alpha * Math.max(factor, 0.001f) : alpha;
    }

    /** Whether this layout is of the chat while it opens. */
    @Unique private boolean alpaka$opening;
    @Unique private float alpaka$openProgress = 1.0f;

    /**
     * How many lines the HUD chat shows right now: the newest lines vanilla has not faded out yet
     * (it fades a line out over its first 200 ticks), at most as many as the closed chat holds.
     */
    @Unique
    private int alpaka$hudVisibleLines(int ticks) {
        int perPage = ChatComponent.getHeight(this.minecraft.options.chatHeightUnfocused().get()) / this.getLineHeight();
        int limit = Math.min(this.trimmedMessages.size() - this.chatScrollbarPos, perPage);
        int count = 0;
        while (count < limit && ticks - this.trimmedMessages.get(this.chatScrollbarPos + count).addedTime() < 200) {
            count++;
        }
        return count;
    }

    @Override
    public int alpaka$fadeWhileOpening(int color) {
        if (!this.alpaka$opening) return color;
        int alpha = Math.round((color >>> 24) * this.alpaka$openProgress);
        return (alpha << 24) | (color & 0xFFFFFF);
    }

    // ------------------------------------------------------------------ blurred background

    /** Times the chat's extraction for the frame, every hook of the mod in it included. */
    @WrapMethod(method = EXTRACT_PUBLIC, require = 0)
    private void alpaka$timeExtraction(GuiGraphicsExtractor graphics, Font font, int ticks, int mouseX, int mouseY,
                                       ChatComponent.DisplayMode mode, boolean focused, Operation<Void> original) {
        long t = AlpakaPerf.begin(AlpakaPerf.Section.CHAT_EXTRACT);
        try {
            original.call(graphics, font, ticks, mouseX, mouseY, mode, focused);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.CHAT_EXTRACT, t);
        }
    }

    @Inject(method = EXTRACT_PUBLIC, at = @At("HEAD"))
    private void alpaka$beginBlurExtraction(GuiGraphicsExtractor graphics, Font font, int ticks, int mouseX, int mouseY,
                                            ChatComponent.DisplayMode mode, boolean focused, CallbackInfo ci) {
        ChatBlurFeature.beginExtraction(graphics, mouseX, mouseY);
        this.alpaka$graphics = graphics;
        this.alpaka$mouseX = mouseX;
        this.alpaka$mouseY = mouseY;
    }

    @Unique private int alpaka$mouseX;
    /** Whether the current layout pass draws the chat as open. */
    @Unique private boolean alpaka$foreground;
    @Unique private int alpaka$mouseY;

    // ------------------------------------------------------------------ movable chat and scrollbar

    /**
     * Movable Chat: the whole layout is shifted from vanilla's place to the player's, before vanilla
     * scales it. Every pass goes through here - drawing, and the capture that finds the clicked or
     * hovered text - and everything the mod adds to the chat is drawn under this pose, so the
     * lines, their clicks, the blurred panel and the scrollbar all move together.
     */
    @Inject(method = EXTRACT_PRIVATE, at = @At("HEAD"))
    private void alpaka$moveChat(ChatComponent.ChatGraphicsAccess access, int guiHeight, int ticks, ChatComponent.DisplayMode mode, CallbackInfo ci) {
        if (access instanceof AlpakaChatGraphicsClip) ChatScrollbar.beginLayout();
        if (!ChatHudElement.INSTANCE.isFeatureEnabled()) return;
        int screenWidth = this.minecraft.getWindow().getGuiScaledWidth();
        VisiblePlacement placement = ChatHudElement.INSTANCE.visiblePlacement(screenWidth, guiHeight);
        float dx = placement.getAnchorX();
        float dy = placement.getAnchorY() - (guiHeight - 40);
        if (dx != 0.0f || dy != 0.0f) access.updatePose(pose -> pose.translate(dx, dy));
    }

    /**
     * Better Chat's scrollbar, after the lines, in the chat's own coordinates. Only while the chat
     * is drawn in the foreground, where vanilla draws its own, which the hook below then leaves out.
     */
    @Inject(method = EXTRACT_PRIVATE, at = @At("RETURN"))
    private void alpaka$drawScrollbar(ChatComponent.ChatGraphicsAccess access, int guiHeight, int ticks, ChatComponent.DisplayMode mode, CallbackInfo ci) {
        if (!mode.foreground || !ChatScrollbar.isEnabled()) return;
        if (!(access instanceof AlpakaChatGraphicsClip clip)) return;
        float scale = (float) this.getScale();
        int chatBottom = Mth.floor((guiHeight - 40) / scale);
        int boxRight = Mth.ceil(this.getWidth() / scale) + 8;
        int perPage = this.getLinesPerPage();
        int max = this.alpaka$bubbles ? this.alpaka$maxBubbleScroll(perPage) : Math.max(0, this.trimmedMessages.size() - perPage);
        ChatScrollbar.draw(clip.alpaka$graphics(), scale, boxRight, chatBottom, this.getLineHeight(),
                this.trimmedMessages.size(), perPage, max, this.alpaka$scrollPosition(),
                this.newMessageSinceScroll, this.alpaka$mouseX, this.alpaka$mouseY);
    }

    @Inject(method = EXTRACT_PUBLIC, at = @At("RETURN"))
    private void alpaka$endBlurExtraction(GuiGraphicsExtractor graphics, Font font, int ticks, int mouseX, int mouseY,
                                          ChatComponent.DisplayMode mode, boolean focused, CallbackInfo ci) {
        ChatBlurFeature.endExtraction();
        this.alpaka$graphics = null;
    }

    /**
     * Start of a layout pass: the smooth scroll advances and decides the layout position, and the
     * blurred panel's measurements start afresh.
     */
    @Inject(method = EXTRACT_PRIVATE, at = @At("HEAD"))
    private void alpaka$beginPass(ChatComponent.ChatGraphicsAccess access, int guiHeight, int ticks, ChatComponent.DisplayMode mode, CallbackInfo ci) {
        this.alpaka$pass = 0;
        this.alpaka$bubbles = ChatBubbles.isEnabled();
        this.alpaka$bubbleRows = 0;
        this.alpaka$foreground = mode.foreground;
        ChatBlurFeature.resetPanel(mode.foreground);
        // Taken once per layout, so both line passes and the scrollbar agree on the height.
        this.alpaka$openProgress = mode.foreground && !ChatPeekFeature.isPeeking() ? ChatOpenAnimation.progress() : 1.0f;
        this.alpaka$opening = this.alpaka$openProgress < 1.0f;
        this.alpaka$reveal = -1.0f;
        if (this.alpaka$opening && ChatOpenAnimation.needsStartLines()) {
            ChatOpenAnimation.setStartLines(this.alpaka$hudVisibleLines(ticks));
        }
        this.alpaka$slide = this.chatScrollbarPos == 0 && SmoothChatFeature.isEnabled()
                ? SmoothChatFeature.slideOffset(this.getLineHeight(), this.alpaka$bubbles ? ChatBubbles.GAP : 0) : 0.0f;

        long now = System.nanoTime();
        float dt = this.alpaka$scrollNanos == 0 ? 0.0f : Math.min(0.1f, (now - this.alpaka$scrollNanos) / 1_000_000_000.0f);
        this.alpaka$scrollNanos = now;
        if (!ChatScrollAnimator.isEnabled()) {
            this.alpaka$smoothScroll = this.alpaka$targetScroll = this.chatScrollbarPos;
            return;
        }
        this.alpaka$smoothScroll += (this.alpaka$targetScroll - this.alpaka$smoothScroll) * (1.0 - Math.exp(-dt * ChatScrollAnimator.RATE));
        if (Math.abs(this.alpaka$targetScroll - this.alpaka$smoothScroll) * this.getLineHeight() < 0.1) {
            this.alpaka$smoothScroll = this.alpaka$targetScroll;
        }
        this.chatScrollbarPos = (int) Math.floor(this.alpaka$smoothScroll);
    }

    /** The background pass's line box, as vanilla hands it to its box drawing; see alpaka$measureLineBox. */
    @Unique private int alpaka$boxBottom;
    @Unique private int alpaka$boxLineHeight;
    @Unique private int alpaka$boxWidth;
    @Unique private float alpaka$boxOpacity;

    /** Takes the line box's measures right before the background pass runs. */
    @Inject(method = EXTRACT_PRIVATE, at = @At(value = "INVOKE", target = FOR_EACH_LINE, ordinal = 0))
    private void alpaka$takeLineBox(ChatComponent.ChatGraphicsAccess access, int screenHeight, int ticks, ChatComponent.DisplayMode mode,
                                    CallbackInfo ci,
                                    @Local(name = "chatBottom") int chatBottom, @Local(name = "entryHeight") int entryHeight,
                                    @Local(name = "maxWidth") int maxWidth, @Local(name = "backgroundOpacity") float backgroundOpacity) {
        this.alpaka$boxBottom = chatBottom;
        this.alpaka$boxLineHeight = entryHeight;
        this.alpaka$boxWidth = maxWidth;
        this.alpaka$boxOpacity = backgroundOpacity;
    }

    /**
     * Vanilla's background pass draws one flat box per line. With the blurred panel on, each box is
     * measured instead and the fill is skipped; the panel goes in for all of them just before the
     * text pass. Clickable-text capture runs the same code without a graphics to draw into, and is
     * left alone.
     *
     * Hooked where forEachLine hands each line on rather than inside vanilla's box lambda: the
     * lambda's generated name changes with Minecraft versions, and the hook with it.
     */
    @WrapOperation(method = "forEachLine", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;accept(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;IF)V"))
    private void alpaka$measureLineBox(@Coerce Object consumer, GuiMessage.Line line, int index, float alpha, Operation<Void> original) {
        if (this.alpaka$bubbles) {
            boolean laidOut = index >= 0 && index < this.alpaka$bubbleRows;
            if (this.alpaka$pass == 1) {
                // The bubble takes the line box's place; only its alpha is kept.
                if (laidOut) this.alpaka$bubbleAlpha[index] = alpha;
                return;
            }
            // Lifted by the room between the messages below it and moved to its speaker's side,
            // while drawn and while its clickable text is captured, so clicks land on the text.
            int gaps = laidOut ? this.alpaka$bubbleGaps[index] : 0;
            int dx = laidOut ? this.alpaka$bubbleShift[index] : 0;
            ChatComponent.ChatGraphicsAccess access = this.alpaka$access;
            if ((gaps == 0 && dx == 0) || access == null) {
                original.call(consumer, line, index, alpha);
                return;
            }
            float shift = gaps * (float) ChatBubbles.GAP;
            this.alpaka$lineShiftX = dx;
            this.alpaka$lineShift = -shift;
            access.updatePose(this.alpaka$shiftLine);
            try {
                original.call(consumer, line, index, alpha);
            } finally {
                this.alpaka$lineShiftX = -dx;
                this.alpaka$lineShift = shift;
                access.updatePose(this.alpaka$shiftLine);
            }
            return;
        }
        // The background pass is the first of the two, while alpaka$pass reads 1.
        if (this.alpaka$pass == 1 && ChatBlurFeature.collectLine(
                this.alpaka$boxBottom, this.alpaka$boxLineHeight, this.alpaka$boxWidth, this.alpaka$boxOpacity, alpha)) {
            return;
        }
        original.call(consumer, line, index, alpha);
    }

    /**
     * The chat tabs' filter, wrapped around both places a message is laid out into visible lines:
     * on arrival and on the replay that rebuilds the lines after a resize or a tab switch.
     *
     * Wrapping the call rather than the method matters: this way the check sees the message as it
     * is stored, before the formatGuildMessage hook above rewrites the copy that gets drawn, which
     * is what lets a tab recognise guild chat that carries the custom guild tag on screen. The
     * stored history is untouched either way, so switching tabs never loses a message.
     */
    @WrapOperation(
        method = {"addMessage", "refreshTrimmedMessages"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;addMessageToDisplayQueue(Lnet/minecraft/client/multiplayer/chat/GuiMessage;)V")
    )
    private void alpaka$onlyActiveTab(ChatComponent chat, GuiMessage message, Operation<Void> original) {
        if (ChatTabsFeature.accepts(message) && ChatSearchFeature.accepts(message)) {
            original.call(chat, message);
        }
    }

    /**
     * Chat in Menus: the chat open over a menu is a focused chat, as vanilla's chat screen is - the
     * focused height, and a scrolled-up chat kept still while messages arrive.
     */
    @Inject(method = "isChatFocused", at = @At("HEAD"), cancellable = true)
    private void alpaka$menuChatIsFocused(CallbackInfoReturnable<Boolean> cir) {
        if (MenuChatFeature.isOpen()) {
            cir.setReturnValue(true);
        }
    }

    /**
     * Chat peek: while the key is held the HUD chat takes the focused height, so as many lines show
     * as the chat screen would show.
     */
    @Inject(method = "getHeight()I", at = @At("HEAD"), cancellable = true)
    private void alpaka$peekHeight(CallbackInfoReturnable<Integer> cir) {
        if (ChatPeekFeature.isPeeking()) {
            cir.setReturnValue(ChatComponent.getHeight(this.minecraft.options.chatHeightFocused().get()));
        }
    }

    /**
     * Chat peek: the HUD's background draw becomes the foreground one, which is every line at full
     * opacity plus the scrollbar - the chat screen's look, without the chat screen.
     */
    @ModifyVariable(
        method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V",
        at = @At("HEAD"),
        argsOnly = true
    )
    private ChatComponent.DisplayMode alpaka$peekDisplayMode(ChatComponent.DisplayMode mode) {
        if (mode == ChatComponent.DisplayMode.BACKGROUND && ChatPeekFeature.isPeeking()) {
            return ChatComponent.DisplayMode.FOREGROUND;
        }
        return mode;
    }
}
