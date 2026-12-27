package net.alpaka.addons.mixin;

import net.alpaka.addons.utils.QuitGuard;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets a resource reload's workers finish before the game frees what they use; see QuitGuard. */
@Mixin(Minecraft.class)
public class MinecraftCloseMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void alpaka$waitForWorkers(CallbackInfo ci) {
        QuitGuard.awaitWorkers();
    }
}
