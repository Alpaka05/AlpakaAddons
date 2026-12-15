package net.alpaka.addons.mixin;

import net.alpaka.addons.features.itemprotection.ItemProtectionFeature;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Item Protection: the drop key outside a menu keeps a protected item in the hand. The drop is
 * stopped before the client takes the item out of the hotbar or sends anything; only ever sends less.
 * Returning false also skips the arm swing vanilla plays after a drop.
 */
@Mixin(LocalPlayer.class)
public class LocalPlayerItemProtectionMixin {

    @Inject(method = "drop(Z)Z", at = @At("HEAD"), cancellable = true)
    private void alpaka$keepProtectedItem(boolean fullStack, CallbackInfoReturnable<Boolean> cir) {
        if (!ItemProtectionFeature.allowDrop((LocalPlayer) (Object) this)) cir.setReturnValue(false);
    }
}
