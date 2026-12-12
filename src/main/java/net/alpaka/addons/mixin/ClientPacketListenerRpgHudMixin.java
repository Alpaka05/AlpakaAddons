package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.rpghud.RpgHud;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * RPG HUD: marks the overlay messages that come from the server. Since 26.3 a client-side one
 * ({@code LocalPlayer.sendOverlayMessage}) takes the same road through {@code ChatListener} and
 * Fabric's message events, and without the mark another mod's text would be read as Hypixel's
 * action bar and wipe its lines until the next one arrives.
 *
 * Optional like the HUD's other hooks: while this one has never run, every overlay message counts
 * as the server's, which is how it was before the hook existed.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerRpgHudMixin {

    @WrapOperation(
            method = "handleSystemChat",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/chat/ChatListener;handleOverlay(Lnet/minecraft/network/chat/Component;)V")
    )
    private void alpaka$rpgHudMarksServerBar(ChatListener listener, Component message, Operation<Void> original) {
        RpgHud.serverOverlay(true);
        try {
            original.call(listener, message);
        } finally {
            RpgHud.serverOverlay(false);
        }
    }
}
