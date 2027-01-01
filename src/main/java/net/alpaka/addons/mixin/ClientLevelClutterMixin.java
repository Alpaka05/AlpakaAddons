package net.alpaka.addons.mixin;

import net.alpaka.addons.features.clutter.HideVisualClutterFeature;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.item.component.FireworkExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Firework bursts and the flash of explode packets for Hide Visual Clutter; see {@link HideVisualClutterFeature}. Skipped before
 * vanilla builds the burst, so a hidden one costs nothing but the check.
 */
@Mixin(ClientLevel.class)
public class ClientLevelClutterMixin {

    @Inject(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V", at = @At("HEAD"), cancellable = true)
    private void alpaka$hideExplodeFlash(ParticleOptions options, double x, double y, double z,
                                         double xd, double yd, double zd, CallbackInfo ci) {
        if (HideVisualClutterFeature.takeExplodeFlash()) ci.cancel();
    }

    @Inject(method = "createFireworks", at = @At("HEAD"), cancellable = true)
    private void alpaka$hideFireworkBurst(double x, double y, double z, double xd, double yd, double zd,
                                          List<FireworkExplosion> explosions, boolean silent, CallbackInfo ci) {
        if (HideVisualClutterFeature.shouldHideFireworkBurst()) ci.cancel();
    }
}
