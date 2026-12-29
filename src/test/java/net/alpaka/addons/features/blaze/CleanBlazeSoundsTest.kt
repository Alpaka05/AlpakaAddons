package net.alpaka.addons.features.blaze

import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.SharedConstants
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.Bootstrap
import net.minecraft.sounds.SoundSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CleanBlazeSoundsTest {

    private fun muted(cfg: AlpakaConfig, path: String, source: SoundSource = SoundSource.HOSTILE, namespace: String = "minecraft") =
        CleanBlazeSounds.isMuted(cfg, namespace, path, source)

    @Test
    fun `a switch mutes its own sounds and nothing else`() {
        val cfg = AlpakaConfig()
        assertFalse(muted(cfg, "entity.zombie.break_wooden_door"), "everything plays until it is switched off")
        cfg.cleanBlazeMuteFerocity = true
        assertTrue(muted(cfg, "entity.zombie.break_wooden_door"))
        assertFalse(muted(cfg, "entity.generic.explode"))
        assertFalse(muted(cfg, "entity.zombie.break_wooden_door", namespace = "other"))
    }

    @Test
    fun `other world sounds leave the listed ones and the menus alone`() {
        val cfg = AlpakaConfig()
        cfg.cleanBlazeMuteOtherSounds = true
        assertTrue(muted(cfg, "entity.cow.ambient", SoundSource.NEUTRAL))
        assertFalse(muted(cfg, "entity.blaze.hurt"), "Blazes has a switch of its own, and it is off")
        for (source in listOf(SoundSource.UI, SoundSource.MASTER, SoundSource.VOICE, SoundSource.MUSIC)) {
            assertFalse(muted(cfg, "block.note_block.pling", source), "$source always plays")
        }
    }

    @Test
    fun `muted vanquishers can still be heard spawning`() {
        val cfg = AlpakaConfig()
        cfg.cleanBlazeMuteVanquishers = true
        assertTrue(muted(cfg, "entity.wither.shoot"))
        assertFalse(muted(cfg, "entity.wither.spawn"))
    }

    @Test
    fun `an alert another mod plays as a UI sound is never muted`() {
        val cfg = AlpakaConfig()
        cfg.cleanBlazeMuteExplosions = true
        assertTrue(muted(cfg, "entity.generic.explode", SoundSource.BLOCKS))
        assertFalse(muted(cfg, "entity.generic.explode", SoundSource.UI))
    }

    @Test
    fun `every listed sound exists in the game and is in one group only`() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val all = CleanBlazeSounds.Group.entries.flatMap { it.sounds.toList() }
        assertEquals(emptyList<String>(), all.filterNot { BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.withDefaultNamespace(it)) })
        assertEquals(all.toSet().size, all.size)
    }
}
