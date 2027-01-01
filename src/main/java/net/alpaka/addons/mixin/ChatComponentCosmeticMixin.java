package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.bridge.BridgeBotFormatter;
import net.alpaka.addons.features.chat.ChatHeadsFeature;
import net.alpaka.addons.features.guild.GuildPrefixFormatter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * How the chat's lines read: the guild and bridge formatting and the sender's head. Optional, as
 * it only changes the copy that is drawn; without it the lines show Hypixel's own wording. The
 * chat's features and its layout stay in {@link ChatComponentMixin}.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentCosmeticMixin {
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

        // Player Notes: the note in the hover of a noted player's name, the names read from the
        // message as Hypixel sent it.
        Component noted = net.alpaka.addons.features.playernotes.PlayerNotesChat.withNotes(original, component);
        if (noted != null) component = noted;

        // Last, in front of everything: the formatters above match the line's start, and the
        // sender is read from the message as Hypixel sent it.
        Component withHead = ChatHeadsFeature.withHead(original, component);
        if (withHead != null) component = withHead;

        if (component == original) return message;
        return new GuiMessage(message.addedTime(), component, message.signature(), message.source(), message.tag());
    }
}
