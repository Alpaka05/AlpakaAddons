package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.KeyRepeat;
import net.alpaka.addons.compat.MacOSInputFixesCompat;
import net.alpaka.addons.features.chat.ChatTabsFeature;
import net.alpaka.addons.features.chat.MenuChatFeature;
import net.alpaka.addons.features.party.PartyInviteFeature;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Key presses the mod answers before the game sees them: the party prompts' Y and N, the keys of
 * an NPC prompt, the letters of a notice's buttons, Tab cycling the chat tabs while the chat is
 * held open with Peek Chat, and every key while the chat is open over a menu (Chat in Menus).
 *
 * Taken at the very front of the keyboard handler, so a consumed press never reaches a key mapping
 * or the open screen - which is what keeps Tab from also bringing up the player list, and Y or N
 * from doing whatever else they may be bound to while the prompt is up. Each hook decides for
 * itself whether the moment is right; a press that neither wants goes through untouched.
 */
@Mixin(KeyboardHandler.class)
public class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void alpaka$interceptKeys(long window, int action, KeyEvent event, CallbackInfo ci) {
        // For the screens down the line, which hear a repeat as one more press.
        KeyRepeat.note(action == InputConstants.REPEAT);
        // Chat in Menus: while its chat is open, a key is typing, never a key of the menu's or of
        // a mapping - q would drop an item, a number swap one, e close the menu.
        if (MenuChatFeature.onKey(action, event)) {
            ci.cancel();
            return;
        }
        if (action == InputConstants.RELEASE) return;
        // On a Mac with MacOS Input Fixes, Tab comes in twice and the game keeps only the second.
        if (MacOSInputFixesCompat.isDiscardedCopy(event.key())) return;
        // A held key repeats, and vanilla treats a repeat like a press: it would set the key
        // mapping down - the player list's, for Tab - even though the press itself was taken. So a
        // repeat of a taken key is swallowed too, without acting on it again.
        boolean repeat = action == InputConstants.REPEAT;
        if (PartyInviteFeature.onKey(event.key(), event.keycode(), repeat)) {
            ci.cancel();
            return;
        }
        // Ahead of the other prompts: only the first three to answer a Vanguard call get in.
        if (net.alpaka.addons.features.vanguard.VanguardHelper.onKey(event.key(), event.keycode(), repeat)) {
            ci.cancel();
            return;
        }
        if (net.alpaka.addons.features.party.PartyCommandsFeature.onKey(event.key(), event.keycode(), repeat)) {
            ci.cancel();
            return;
        }
        if (net.alpaka.addons.features.prompts.ChatPromptsFeature.onKey(event.key(), event.keycode(), repeat)) {
            ci.cancel();
            return;
        }
        // The letter keys of a notice's buttons, such as the Break Reminder's Done and Snooze.
        if (net.alpaka.addons.features.notification.AlpakaNotifications.onKey(event.key(), event.keycode(), repeat)) {
            ci.cancel();
            return;
        }
        if (ChatTabsFeature.onPeekKey(event.key(), event.hasShiftDown(), repeat)) {
            ci.cancel();
            return;
        }
    }

    /**
     * Command Shortcuts' keys, after the hooks above: injected at the same spot, they run in the
     * order they are declared, so a pending party prompt still gets its Y and N first.
     */
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void alpaka$commandShortcutKeys(long window, int action, KeyEvent event, CallbackInfo ci) {
        // A doubled Tab or Escape from MacOS Input Fixes is taken whole; Outbound drops the
        // second, identical command.
        if (action == InputConstants.RELEASE || ci.isCancelled()) return;
        if (net.alpaka.addons.features.shortcuts.CommandShortcuts.onKey(event, action == InputConstants.REPEAT)) {
            ci.cancel();
        }
    }

    /** Chat in Menus: what is typed goes into its chat, not into the menu. */
    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void alpaka$menuChatCharacters(long window, CharacterEvent event, CallbackInfo ci) {
        if (MenuChatFeature.onCharacter(event)) {
            ci.cancel();
        }
    }

    /**
     * Chat in Menus: the chat or command key opens the chat over a menu - only once the menu has
     * passed on the key, so a menu's own use of it (a market's keys) comes first.
     */
    @WrapOperation(
            method = "keyPress",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;keyPressed(Lnet/minecraft/client/input/KeyEvent;)Z")
    )
    private boolean alpaka$openChatOverMenu(Screen screen, KeyEvent event, Operation<Boolean> original) {
        return original.call(screen, event) || MenuChatFeature.tryOpen(screen, event);
    }
}
