package net.alpaka.addons.mixin;

import net.alpaka.addons.features.rpghud.RpgHud;
import net.minecraft.client.gui.contextualbar.ExperienceBar;
import net.minecraft.client.gui.contextualbar.JumpableVehicleBar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RPG HUD: vanilla's experience bar and the jump bar of a mount, which stands in the same place.
 * The HUD's own Experience bar shows both. Stopped inside the bars' own drawing rather than around
 * the call to it, for the reason given in {@link RpgHudMixin}.
 *
 * The locator bar is left alone: Hypixel sends no waypoints for it.
 */
@Mixin({ExperienceBar.class, JumpableVehicleBar.class})
public abstract class ContextualBarsRpgHudMixin {

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudOwnExperienceBar(CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }
}
