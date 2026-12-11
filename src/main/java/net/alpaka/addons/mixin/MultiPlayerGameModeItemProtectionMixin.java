package net.alpaka.addons.mixin;

import net.alpaka.addons.features.itemprotection.ItemProtectionFeature;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item Protection: the drop key outside a menu keeps a protected item in the hand. The drop is
 * stopped before the client takes the item out of the hotbar or sends anything; only ever sends less.
 */
@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeItemProtectionMixin {

    @Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
    private void alpaka$keepProtectedItem(LocalPlayer player, boolean fullStack, CallbackInfo ci) {
        if (!ItemProtectionFeature.allowDrop(player)) ci.cancel();
    }
}
