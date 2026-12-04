package net.alpaka.addons.mixin;

import net.alpaka.addons.features.guifade.GuiFadeTracker;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells the container fade apart a close by the player from one by the server. closeContainer is
 * the player's own close (a container screen's onClose); the server's close packet goes straight
 * to clientSideCloseContainer and never passes here. At the tail, the screen is already gone.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerGuiFadeMixin {
    @Inject(method = "closeContainer", at = @At("TAIL"))
    private void alpaka$playerClosedContainer(CallbackInfo ci) {
        GuiFadeTracker.onPlayerClosedContainer();
    }
}
