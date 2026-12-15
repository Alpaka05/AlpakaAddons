package net.alpaka.addons.features.soundtrack;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;

/**
 * Looping streaming music instance controlled by {@link SoundtrackPlayer}.
 *
 * Extends {@link AbstractSoundInstance} rather than {@code AbstractTickableSoundInstance}: in
 * Minecraft 26.3, {@code SoundEngine.tickMusicWhenPaused()} removes stopped MUSIC instances from
 * {@code instanceToChannel} but not from {@code tickingSounds}, so a ticking music instance would
 * leak whenever stopped while paused. {@link SoundtrackPlayer} drives gains directly and pushes
 * them via {@code SoundManager.refreshCategoryVolume(SoundSource.MUSIC)}.
 */
final class SoundtrackSoundInstance extends AbstractSoundInstance {

    private final Sound syntheticSound;
    private final WeighedSoundEvents syntheticEvents;
    private final Identifier localStreamPath;
    private volatile boolean stopped;

    private SoundtrackSoundInstance(SoundEvent event, float initialVolume) {
        super(event, SoundSource.MUSIC, SoundInstance.createUnseededRandom());
        this.syntheticSound = null;
        this.syntheticEvents = null;
        this.localStreamPath = null;
        initCommon(initialVolume);
    }

    private SoundtrackSoundInstance(Identifier localSoundLocation, Identifier localStreamPath, float initialVolume) {
        super(SoundEvent.createVariableRangeEvent(localSoundLocation), SoundSource.MUSIC, SoundInstance.createUnseededRandom());
        this.syntheticSound = new Sound(
                localSoundLocation,
                ConstantFloat.of(1.0f),
                ConstantFloat.of(1.0f),
                1,
                Sound.Type.FILE,
                true,
                false,
                16
        );
        this.syntheticEvents = new WeighedSoundEvents(localSoundLocation, null);
        this.syntheticEvents.addSound(this.syntheticSound);
        this.sound = this.syntheticSound;
        this.soundEvent = this.syntheticEvents;
        this.localStreamPath = localStreamPath;
        initCommon(initialVolume);
    }

    private void initCommon(float initialVolume) {
        this.looping = true;
        this.delay = 0;
        this.relative = true;
        this.attenuation = Attenuation.NONE;
        this.x = 0.0;
        this.y = 0.0;
        this.z = 0.0;
        this.pitch = 1.0f;
        this.volume = Math.clamp(initialVolume, 0.0f, 1.0f);
    }

    static SoundtrackSoundInstance forBuiltin(SoundEvent event, float initialVolume) {
        return new SoundtrackSoundInstance(event, initialVolume);
    }

    static SoundtrackSoundInstance forLocalFile(SoundtrackLibrary.LocalHandle handle, float initialVolume) {
        return new SoundtrackSoundInstance(handle.soundLocation(), handle.streamPath(), initialVolume);
    }

    @Override
    public WeighedSoundEvents getOrResolve(SoundManager soundManager) {
        if (syntheticEvents != null) {
            this.sound = syntheticSound;
            this.soundEvent = syntheticEvents;
            return syntheticEvents;
        }
        return super.getOrResolve(soundManager);
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public boolean canPlaySound() {
        return !stopped;
    }

    boolean isStopped() {
        return stopped;
    }

    /** True if the async local OGG stream failed to open after {@code play()} returned. */
    boolean hasStreamFailed() {
        return localStreamPath != null && SoundtrackLibrary.hasLocalHandleFailed(localStreamPath);
    }

    /** Updated directly by {@link SoundtrackPlayer} using real-time crossfade curves. */
    void setGain(float gain) {
        this.volume = Math.clamp(gain, 0.0f, 1.0f);
    }

    void stopNow() {
        this.stopped = true;
        if (localStreamPath != null) {
            SoundtrackLibrary.cancelLocalHandle(localStreamPath);
        }
    }
}
