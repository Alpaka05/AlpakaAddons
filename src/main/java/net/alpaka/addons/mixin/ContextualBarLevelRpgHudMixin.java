package net.alpaka.addons.mixin;

import net.alpaka.addons.features.rpghud.RpgHud;
import net.minecraft.client.gui.contextualbar.ContextualBar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RPG HUD: vanilla's level number over the experience bar. The HUD writes the level into its own
 * Experience bar. Stopped inside the method that draws the number rather than around the call to
 * it, for the reason given in {@link RpgHudMixin}.
 */
@Mixin(ContextualBar.class)
public interface ContextualBarLevelRpgHudMixin {

    @Inject(method = "extractExperienceLevel", at = @At("HEAD"), cancellable = true)
    private static void alpaka$rpgHudOwnLevelNumber(CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }
}
