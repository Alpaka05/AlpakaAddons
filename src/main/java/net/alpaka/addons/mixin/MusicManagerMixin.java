package net.alpaka.addons.mixin;

import net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.MusicManager;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses vanilla Minecraft background music while Island Soundtrack is active (or previewing
 * a track), restores {@code SoundSource.MUSIC} category gain if vanilla left it faded down, and
 * yields back cleanly as soon as Island Soundtrack stops.
 */
@Mixin(MusicManager.class)
public abstract class MusicManagerMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private SoundInstance currentMusic;

    @Shadow
    private float currentGain;

    @Shadow
    public abstract void stopPlaying();

    @Unique
    private boolean alpaka$wasSuppressed = false;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void alpaka$suppressVanillaMusic(CallbackInfo ci) {
        if (!IslandSoundtrackFeature.shouldSuppressVanillaMusic()) {
            alpaka$wasSuppressed = false;
            return;
        }
        if (this.currentMusic != null) {
            this.stopPlaying();
        }
        if (!alpaka$wasSuppressed) {
            alpaka$wasSuppressed = true;
            // Vanilla fadePlaying() can leave SoundEngine.gainBySource[MUSIC] dimmed after stopPlaying().
            this.currentGain = 1.0f;
            if (this.minecraft != null && this.minecraft.getSoundManager() != null) {
                this.minecraft.getSoundManager().updateCategoryVolume(SoundSource.MUSIC, 1.0f);
            }
        }
        ci.cancel();
    }
}
