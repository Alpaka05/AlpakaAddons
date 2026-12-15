package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.playernotes.PlayerNotesTab;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Player Notes' tag symbol after a noted player's name in the tab list. Only where the tab list
 * measures and draws its names, so whoever else asks for a name gets it as it was. Looks only.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayPlayerNotesMixin {

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;getNameForDisplay(Lnet/minecraft/client/multiplayer/PlayerInfo;)Lnet/minecraft/network/chat/Component;"))
    private Component alpaka$noteSymbol(PlayerTabOverlay overlay, PlayerInfo info, Operation<Component> original) {
        return PlayerNotesTab.decorate(info, original.call(overlay, info));
    }
}
