package net.alpaka.addons.mixin;

import net.alpaka.addons.features.soundtrack.SoundtrackLibrary;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * Lets Island Soundtrack stream local {@code .ogg} files from {@code config/alpaka-soundtracks/}
 * directly through Minecraft's OpenAL music pipeline without requiring a resource pack reload.
 */
@Mixin(SoundBufferLibrary.class)
public class SoundBufferLibraryMixin {

    @Inject(method = "getStream", at = @At("HEAD"), cancellable = true)
    private void alpaka$localSoundtrackStream(Identifier location, boolean looping,
                                              CallbackInfoReturnable<CompletableFuture<AudioStream>> cir) {
        CompletableFuture<AudioStream> local = SoundtrackLibrary.resolveLocalStream(location, looping);
        if (local != null) {
            cir.setReturnValue(local);
        }
    }
}
