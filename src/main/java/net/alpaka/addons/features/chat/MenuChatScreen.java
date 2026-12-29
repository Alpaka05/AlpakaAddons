package net.alpaka.addons.features.chat;

import net.alpaka.addons.compliance.Outbound;
import net.alpaka.addons.features.shortcuts.CommandShortcuts;
import net.minecraft.client.gui.components.ChatComponent;
import net.alpaka.addons.mixin.ChatScreenAccessor;
import net.alpaka.addons.mixin.CommandSuggestionsAccessor;
import net.alpaka.addons.mixin.SuggestionsListAccessor;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;

/**
 * The chat screen Chat in Menus lays over an open menu. Never the game's screen: the menu stays
 * that, and {@link MenuChatFeature} hands this one the keys, the mouse and a place to draw.
 *
 * It is vanilla's chat screen - input line, history, command suggestions, and the mod's own
 * additions to it (tabs, search, Copy Chat) - with the three ways out of it changed, because each
 * of vanilla's would close the menu underneath: Enter and Escape only ask the feature to take this
 * screen away, sending goes through {@link Outbound}, and a click on a chat line does what it would
 * do in the chat screen as far as that keeps the menu open.
 */
public final class MenuChatScreen extends ChatScreen {

    /** Set once Enter or Escape has finished with this screen; the feature closes it after the event. */
    private ExitReason requestedExit;

    public MenuChatScreen(String initial, boolean isDraft) {
        // Not closing on submit: vanilla closes by clearing the game's screen, which is the menu.
        super(initial, isDraft, false);
    }

    /** Whether Enter or Escape has finished with this screen. */
    boolean isFinished() {
        return this.requestedExit != null;
    }

    /** Takes the screen away after Enter or Escape: vanilla's draft rules for either. */
    void closeFinished() {
        this.close(this.requestedExit != null ? this.requestedExit : ExitReason.INTENTIONAL);
    }

    /** Takes the screen away because the menu under it went: what was typed stays as the draft. */
    void closeInterrupted() {
        this.close(ExitReason.INTERRUPTED);
    }

    private void close(ExitReason reason) {
        this.exitReason = reason;
        this.removed();
        // The input line never loses its focus, which is what would switch text input off; the
        // menu stays, so no screen change does it either.
        this.minecraft.textInputManager().stopTextInput(this.input);
    }

    /**
     * Keeps typed characters coming (26.3: only while text input is on). The input line switches
     * it on when it takes the focus, but setting a screen switches it off - the next menu, when
     * the chat moves on to it.
     */
    void keepTextInput() {
        this.minecraft.textInputManager().startTextInput(this.input);
    }

    /**
     * Since 26.4 only the left button counts as a click on the input line or the suggestions. Any
     * other one on them is still the chat's: the menu behind would take it for a click on the slot
     * there, or beside itself.
     */
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return super.mouseClicked(event, doubleClick) || this.input.isMouseOver(event.x(), event.y())
                || this.isOverSuggestions(event.x(), event.y());
    }

    private boolean isOverSuggestions(double x, double y) {
        CommandSuggestions suggestions = ((ChatScreenAccessor) (Object) this).alpaka$commandSuggestions();
        CommandSuggestions.SuggestionsList list = suggestions == null ? null
                : ((CommandSuggestionsAccessor) suggestions).alpaka$suggestions();
        return list != null && ((SuggestionsListAccessor) list).alpaka$rect().contains((int) x, (int) y);
    }

    /** Escape: vanilla would clear the game's screen here. */
    @Override
    public void onClose() {
        this.requestedExit = ExitReason.INTENTIONAL;
    }

    /**
     * Enter. Does what vanilla's chat screen does with the line - a channel tab's prefix and
     * Command Shortcuts included - only through {@link Outbound}, the one place the mod sends from.
     */
    @Override
    public void handleChatInput(String message, boolean addToRecent) {
        this.requestedExit = ExitReason.DONE;
        String normalized = this.normalizeChatMessage(message);
        if (normalized.isEmpty()) return;
        if (addToRecent) {
            this.minecraft.gui.hud.getChat().addRecentChat(normalized);
        }
        String channel = ChatTabsFeature.channelCommand(normalized);
        if (channel != null) {
            Outbound.command(channel, Outbound.Cause.CHAT_INPUT);
        } else if (normalized.startsWith("/")) {
            String command = normalized.substring(1);
            if (!CommandShortcuts.expandTyped(command)) {
                Outbound.command(command, Outbound.Cause.CHAT_INPUT);
            }
        } else {
            Outbound.chat(normalized, Outbound.Cause.CHAT_INPUT);
        }
    }

    /**
     * A click on a chat line's click action. Commands, suggestions, copying and NPC dialog choices
     * do what they do in the chat screen. Links, files, dialogs and book pages are left alone: each
     * opens a window of its own in place of the menu, and the menu would not come back.
     */
    public boolean handleClickEvent(ClickEvent event) {
        if (event == null) return false;
        switch (event) {
            case ClickEvent.RunCommand run ->
                    Outbound.clickAction(Commands.trimOptionalPrefix(run.command()), Outbound.Cause.CHAT_CLICK);
            case ClickEvent.SuggestCommand suggest -> this.insertText(suggest.command(), true);
            case ClickEvent.CopyToClipboard copy -> this.minecraft.keyboardHandler.setClipboard(copy.value());
            case ClickEvent.Custom custom when custom.id().equals(ChatComponent.QUEUE_EXPAND_ID) -> {
                ChatListener listener = this.minecraft.gui.chatListener();
                if (listener.queueSize() != 0L) listener.acceptNextDelayedMessage();
            }
            case ClickEvent.Custom custom when Outbound.DIALOGUE_RESPONSE.equals(custom.id()) ->
                    Outbound.dialogueResponse(custom, Outbound.Cause.CHAT_CLICK);
            default -> {
            }
        }
        return true;
    }
}
