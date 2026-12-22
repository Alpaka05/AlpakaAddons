package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import net.alpaka.addons.compliance.Outbound;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla sends a clicked command and then sets the screen it was clicked in again, made for its
 * own chat screen. A command clicked in the chat over a menu (Chat in Menus) would set the menu onto
 * itself: closed and opened again in place, dropping the Item Value popup or a pinned storage
 * preview. For a command sent through {@link Outbound#clickAction} the screen already shown stays as
 * it is. Only how the menu looks depends on it, so a miss leaves vanilla's behaviour.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerKeepScreenMixin {

    @WrapWithCondition(method = "sendUnattendedCommand",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;setScreen(Lnet/minecraft/client/gui/screens/Screen;)V"))
    private boolean alpaka$keepShownScreen(Gui gui, Screen screen) {
        return !(Outbound.sendingClickAction() && screen != null && screen == gui.screen());
    }
}
