package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.photomode.PhotoModeFeature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * F2 in Photo Mode takes the photo instead of a screenshot of the overlay. The screenshot key is
 * handled before any screen sees it, so the screen cannot catch it itself; wrapped at the call, so
 * a mod that replaces Screenshot.grab (Screenshot Message Enhancer) is not even asked.
 */
@Mixin(Minecraft.class)
public class MinecraftPhotoModeMixin {
    @WrapOperation(
        method = "handleGlobalKeyPress",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Screenshot;grab(Lnet/minecraft/client/Minecraft;Z)V")
    )
    private void alpaka$photoModeShutter(Minecraft minecraft, boolean controlDown, Operation<Void> original) {
        if (PhotoModeFeature.isActive()) {
            PhotoModeFeature.takePhoto();
            return;
        }
        original.call(minecraft, controlDown);
    }
}
