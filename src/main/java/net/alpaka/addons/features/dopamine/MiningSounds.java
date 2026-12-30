package net.alpaka.addons.features.dopamine;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The sounds: short runs on Minecraft's own bells and chimes, spread over a few ticks. Everything
 * moves up in half tones, so procs close together climb a scale.
 */
final class MiningSounds {

    private record Note(long tick, SoundEvent sound, float pitch, float volume) {}

    /** A major chord and its octave, in half tones. */
    private static final int[] CHORD = {0, 4, 7, 12, 16};
    /** Note blocks play 24 half tones; the runs start low enough that the longest one fits. */
    private static final int TOP_NOTE = 24;
    /** How far a streak of procs climbs. */
    static final int MAX_CLIMB = 8;

    private static final List<Note> QUEUE = new ArrayList<>();
    private static long tick;

    private MiningSounds() {
    }

    /** @param streak how many procs came right before this one */
    static void proc(int size, int streak) {
        int climb = Math.min(streak, MAX_CLIMB);
        play(0, SoundEvents.EXPERIENCE_ORB_PICKUP, pitch(8 + climb), 0.35f);
        play(0, SoundEvents.AMETHYST_BLOCK_CHIME, pitch(12 + climb), 0.8f);
        int notes = Math.min(size, CHORD.length);
        for (int i = 0; i < notes; i++) {
            play(i * 2, SoundEvents.NOTE_BLOCK_BELL.value(), pitch(4 + climb + CHORD[i]), 0.5f);
        }
        if (size >= 4) play(notes * 2, SoundEvents.FIREWORK_ROCKET_TWINKLE, 1.2f, 0.6f);
        if (size >= 5) play(0, SoundEvents.PLAYER_LEVELUP, 1.2f, 0.5f);
    }

    static void rankUp(int rank) {
        play(0, SoundEvents.NOTE_BLOCK_CHIME.value(), pitch(8 + 2 * rank), 0.5f);
        play(2, SoundEvents.NOTE_BLOCK_CHIME.value(), pitch(12 + 2 * rank), 0.5f);
    }

    static void milestone() {
        for (int i = 0; i < 4; i++) play(i * 2, SoundEvents.NOTE_BLOCK_CHIME.value(), pitch(12 + CHORD[i]), 0.7f);
        play(6, SoundEvents.AMETHYST_BLOCK_CHIME, 1.4f, 1.0f);
    }

    static void newBest() {
        milestone();
        play(0, SoundEvents.PLAYER_LEVELUP, 1.0f, 0.6f);
        play(9, SoundEvents.FIREWORK_ROCKET_TWINKLE, 1.0f, 0.7f);
    }

    /** The pitch of a note block's note, 0 to 24. */
    static float pitch(int note) {
        return (float) Math.pow(2.0, (Math.clamp(note, 0, TOP_NOTE) - 12) / 12.0);
    }

    private static void play(int delay, SoundEvent sound, float pitch, float volume) {
        if (!AlpakaConfig.instance.dopamineSounds) return;
        QUEUE.add(new Note(tick + delay, sound, pitch, volume));
    }

    static void tick(Minecraft mc) {
        if (!QUEUE.isEmpty()) {
            float master = AlpakaConfig.instance.dopamineSoundVolume;
            for (Iterator<Note> it = QUEUE.iterator(); it.hasNext(); ) {
                Note note = it.next();
                if (note.tick > tick) continue;
                it.remove();
                if (master > 0.0f) {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(net.minecraft.core.Holder.direct(note.sound), note.pitch, note.volume * master));
                }
            }
        }
        tick++;
    }

    static void clear() {
        QUEUE.clear();
    }
}
