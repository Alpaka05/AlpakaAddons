package net.alpaka.addons.features.soundtrack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Multi-deck equal-power crossfade playback engine over Minecraft's OpenAL music channels.
 *
 * Uses constant-power {@code sin(t * pi/2)} / {@code cos(t * pi/2)} curves so perceived loudness
 * stays smooth across island, zone, and boss transitions without dipping in the middle.
 */
public final class SoundtrackPlayer {

    /** Minimum crossfade duration (seconds) to avoid division by zero or clicks. */
    static final float MIN_FADE_SEC = 0.05f;
    /** Avoid hammering OpenAL with identical gains when nothing is fading. */
    private static final float VOLUME_EPSILON = 0.0005f;
    /** Cap simultaneous fading-out decks so rapid warps never exhaust the 8 streaming channels. */
    private static final int MAX_FADING_DECKS = 3;
    /** Back off retries when SoundEngine returns NOT_STARTED (e.g. mid-F3+T reload or full pool). */
    private static final long RETRY_COOLDOWN_NANOS = 2_000_000_000L;

    private static final class Deck {
        SoundtrackResolver.ResolvedTrack track;
        final SoundtrackSoundInstance instance;
        float startGain;
        float targetGain;
        float currentGain;
        long fadeStartNanos;
        long fadeDurationNanos;
        boolean fadingOut;

        Deck(SoundtrackResolver.ResolvedTrack track, SoundtrackSoundInstance instance,
             float startGain, float targetGain, long nowNanos, float fadeSec, boolean fadingOut) {
            this.track = track;
            this.instance = instance;
            this.startGain = startGain;
            this.targetGain = targetGain;
            this.currentGain = startGain;
            this.fadeStartNanos = nowNanos;
            this.fadeDurationNanos = Math.max(1L, (long) (Math.max(MIN_FADE_SEC, fadeSec) * 1_000_000_000.0));
            this.fadingOut = fadingOut;
        }
    }

    private Deck activeDeck = null;
    private final List<Deck> fadingDecks = new ArrayList<>(4);
    private float lastMasterVolume = -1.0f;
    private boolean musicCategoryGainRestored = false;
    private SoundtrackResolver.ResolvedTrack failedTrack = null;
    private long failedAtNanos = 0L;

    /** Equal-power fade-in curve for {@code progress} in {@code [0, 1]}. */
    public static float equalPowerFadeIn(float progress) {
        float t = Math.clamp(progress, 0.0f, 1.0f);
        return (float) Math.sin(t * (Math.PI * 0.5));
    }

    /** Equal-power fade-out curve for {@code progress} in {@code [0, 1]}. */
    public static float equalPowerFadeOut(float progress) {
        float t = Math.clamp(progress, 0.0f, 1.0f);
        return (float) Math.cos(t * (Math.PI * 0.5));
    }

    /** Pure gain step helper, also exercised directly by unit tests. */
    public static float computeDeckGain(float startGain, float targetGain, float progress, boolean fadingOut) {
        float t = Math.clamp(progress, 0.0f, 1.0f);
        if (fadingOut) {
            return startGain * equalPowerFadeOut(t);
        }
        return startGain + (targetGain - startGain) * equalPowerFadeIn(t);
    }

    public SoundtrackResolver.ResolvedTrack currentTrack() {
        return activeDeck == null ? null : activeDeck.track;
    }

    public boolean isPlayingAny() {
        return activeDeck != null || !fadingDecks.isEmpty();
    }

    /**
     * Advances crossfades and switches decks if {@code desired} changed.
     * Returns {@code true} if a new track was just started.
     */
    public boolean update(SoundtrackResolver.ResolvedTrack desired, float masterVolume, float crossfadeSec) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getSoundManager() == null) return false;
        SoundManager sm = mc.getSoundManager();
        long now = System.nanoTime();
        float clampedMaster = Math.clamp(masterVolume, 0.0f, 1.0f);
        float fadeSec = Math.max(MIN_FADE_SEC, crossfadeSec);

        boolean startedNew = false;
        boolean volumeChanged = Math.abs(clampedMaster - lastMasterVolume) > VOLUME_EPSILON;
        lastMasterVolume = clampedMaster;

        // If the active deck died unexpectedly (e.g. F3+T reload, audio device switch, or async local stream failure),
        // release it cleanly and back off if the local stream itself failed to open.
        if (activeDeck != null) {
            boolean streamFailed = activeDeck.instance.hasStreamFailed();
            if (streamFailed || !sm.isActive(activeDeck.instance) || activeDeck.instance.isStopped()) {
                if (streamFailed) {
                    failedTrack = activeDeck.track;
                    failedAtNanos = now;
                }
                activeDeck.instance.stopNow();
                sm.stop(activeDeck.instance);
                activeDeck = null;
                musicCategoryGainRestored = false;
            }
        }

        // Handle target change
        if (desired == null) {
            failedTrack = null;
            if (activeDeck != null) {
                demoteActiveToFadeOut(now, fadeSec);
            }
        } else if (activeDeck == null || !desired.sameAudio(activeDeck.track)) {
            // Re-promote an already fading-out deck on rapid A -> B -> A switches instead of restarting A from 0.
            Deck reused = takeFadingDeckMatching(desired, sm);
            if (reused != null) {
                if (activeDeck != null) {
                    demoteActiveToFadeOut(now, fadeSec);
                }
                reused.track = desired;
                reused.startGain = reused.currentGain;
                reused.targetGain = 1.0f;
                reused.fadeStartNanos = now;
                reused.fadeDurationNanos = Math.max(1L, (long) (fadeSec * 1_000_000_000.0));
                reused.fadingOut = false;
                activeDeck = reused;
                failedTrack = null;
                startedNew = true;
                volumeChanged = true;
            } else if (failedTrack == null || !desired.sameAudio(failedTrack) || (now - failedAtNanos) >= RETRY_COOLDOWN_NANOS) {
                // Ensure vanilla MusicManager's last fadePlaying() attenuation is cleared before playing.
                if (!musicCategoryGainRestored) {
                    sm.updateCategoryVolume(SoundSource.MUSIC, 1.0f);
                    musicCategoryGainRestored = true;
                }
                SoundtrackSoundInstance next = createInstance(desired, 0.0f);
                if (next != null) {
                    SoundEngine.PlayResult result = sm.play(next);
                    if (result != SoundEngine.PlayResult.NOT_STARTED) {
                        if (activeDeck != null) {
                            demoteActiveToFadeOut(now, fadeSec);
                        }
                        activeDeck = new Deck(desired, next, 0.0f, 1.0f, now, fadeSec, false);
                        failedTrack = null;
                        startedNew = true;
                        volumeChanged = true;
                    } else {
                        next.stopNow();
                        failedTrack = desired;
                        failedAtNanos = now;
                    }
                }
            }
        }

        // Advance active deck envelope
        if (activeDeck != null) {
            float prev = activeDeck.currentGain;
            float progress = progressOf(activeDeck, now);
            activeDeck.currentGain = computeDeckGain(activeDeck.startGain, activeDeck.targetGain, progress, false);
            activeDeck.instance.setGain(activeDeck.currentGain * clampedMaster);
            if (Math.abs(activeDeck.currentGain - prev) > VOLUME_EPSILON) {
                volumeChanged = true;
            }
        }

        // Advance fading-out decks
        Iterator<Deck> it = fadingDecks.iterator();
        while (it.hasNext()) {
            Deck deck = it.next();
            float prev = deck.currentGain;
            float progress = progressOf(deck, now);
            deck.currentGain = computeDeckGain(deck.startGain, 0.0f, progress, true);
            if (progress >= 1.0f || deck.currentGain <= 0.001f || !sm.isActive(deck.instance)) {
                deck.instance.stopNow();
                sm.stop(deck.instance);
                it.remove();
                volumeChanged = true;
            } else {
                deck.instance.setGain(deck.currentGain * clampedMaster);
                if (Math.abs(deck.currentGain - prev) > VOLUME_EPSILON) {
                    volumeChanged = true;
                }
            }
        }

        // Push updated gains to OpenAL channels immediately (works even while paused in singleplayer!).
        if (volumeChanged && isPlayingAny()) {
            sm.refreshCategoryVolume(SoundSource.MUSIC);
        }
        if (!isPlayingAny()) {
            musicCategoryGainRestored = false;
        }
        return startedNew;
    }

    /** Immediately stops all playing and fading decks. */
    public void stopAllImmediately() {
        Minecraft mc = Minecraft.getInstance();
        SoundManager sm = mc == null ? null : mc.getSoundManager();
        if (activeDeck != null) {
            activeDeck.instance.stopNow();
            if (sm != null) sm.stop(activeDeck.instance);
            activeDeck = null;
        }
        for (Deck deck : fadingDecks) {
            deck.instance.stopNow();
            if (sm != null) sm.stop(deck.instance);
        }
        fadingDecks.clear();
        failedTrack = null;
        musicCategoryGainRestored = false;
    }

    private Deck takeFadingDeckMatching(SoundtrackResolver.ResolvedTrack desired, SoundManager sm) {
        Iterator<Deck> it = fadingDecks.iterator();
        while (it.hasNext()) {
            Deck deck = it.next();
            if (desired.sameAudio(deck.track) && !deck.instance.isStopped() && !deck.instance.hasStreamFailed() && sm.isActive(deck.instance)) {
                it.remove();
                return deck;
            }
        }
        return null;
    }

    private void demoteActiveToFadeOut(long now, float fadeSec) {
        Deck old = activeDeck;
        activeDeck = null;
        if (old == null) return;
        old.startGain = old.currentGain;
        old.targetGain = 0.0f;
        old.fadeStartNanos = now;
        old.fadeDurationNanos = Math.max(1L, (long) (fadeSec * 1_000_000_000.0));
        old.fadingOut = true;
        fadingDecks.add(old);
        Minecraft mc = Minecraft.getInstance();
        SoundManager sm = mc == null ? null : mc.getSoundManager();
        while (fadingDecks.size() > MAX_FADING_DECKS) {
            Deck oldest = fadingDecks.remove(0);
            oldest.instance.stopNow();
            if (sm != null) sm.stop(oldest.instance);
        }
    }

    private static float progressOf(Deck deck, long nowNanos) {
        long elapsed = Math.max(0L, nowNanos - deck.fadeStartNanos);
        return Math.min(1.0f, (float) ((double) elapsed / (double) deck.fadeDurationNanos));
    }

    private static SoundtrackSoundInstance createInstance(SoundtrackResolver.ResolvedTrack track, float initialGain) {
        if (track.kind() == SoundtrackResolver.SourceKind.BUILTIN) {
            SoundEvent event = SoundtrackCatalog.soundEvent(track.builtinSlug());
            return event == null ? null : SoundtrackSoundInstance.forBuiltin(event, initialGain);
        }
        if (track.localPath() == null) return null;
        SoundtrackLibrary.LocalHandle handle = SoundtrackLibrary.registerLocalSoundLocation(track.localPath());
        return SoundtrackSoundInstance.forLocalFile(handle, initialGain);
    }
}
