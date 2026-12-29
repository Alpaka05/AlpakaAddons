package net.alpaka.addons.features.blaze

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.slayer.SlayerQuestDetector
import net.alpaka.addons.features.slayer.SlayerType
import net.minecraft.sounds.SoundSource

/**
 * The sounds Clean Blaze mutes while a Blaze quest runs, in groups with a switch each.
 *
 * May run on the sound engine's thread (Raise Sound Limit Simplified plays sounds there), so nothing
 * in here may touch the level.
 */
object CleanBlazeSounds {

    /** One line of the Muted Sounds dropdown: its switch and the vanilla sounds it covers. */
    enum class Group(val isMuted: (AlpakaConfig) -> Boolean, vararg val sounds: String) {
        BLAZES(
            { it.cleanBlazeMuteBlazes },
            "entity.blaze.ambient", "entity.blaze.burn", "entity.blaze.hurt", "entity.blaze.shoot", "entity.blaze.death",
        ),

        /**
         * Hypixel plays the ghast's shot for the slayer's fireballs too, so the two can't be told apart.
         * It carries 160 blocks, the blaze's own only 32.
         */
        FIREBALLS(
            { it.cleanBlazeMuteFireballs },
            "entity.ghast.shoot", "entity.ghast.warn", "item.firecharge.use",
            "entity.ghast.ambient", "entity.ghast.hurt", "entity.ghast.scream", "entity.ghast.death",
        ),

        /**
         * Vanquishers are withers. Their spawn sound stays, since it tells the player that one is there;
         * their skulls land with the sound under Explosions.
         */
        VANQUISHERS(
            { it.cleanBlazeMuteVanquishers },
            "entity.wither.shoot", "entity.wither.ambient", "entity.wither.hurt", "entity.wither.death",
            "entity.wither.break_block",
        ),

        /** The boss's pillar when it blows up, and abilities such as Wither Impact. */
        EXPLOSIONS(
            { it.cleanBlazeMuteExplosions },
            "entity.generic.explode", "entity.dragon_fireball.explode",
        ),

        /** Ferocity's extra hits sound like a zombie breaking a door, with a flint and steel on top. */
        FEROCITY(
            { it.cleanBlazeMuteFerocity },
            "entity.zombie.break_wooden_door", "item.flintandsteel.use",
        ),

        /** Quazii is a wither skeleton and Typhoeus a zombified piglin. */
        DEMONS(
            { it.cleanBlazeMuteDemons },
            "entity.wither_skeleton.ambient", "entity.wither_skeleton.hurt", "entity.wither_skeleton.death",
            "entity.wither_skeleton.step",
            "entity.zombified_piglin.ambient", "entity.zombified_piglin.angry", "entity.zombified_piglin.hurt",
            "entity.zombified_piglin.death",
        ),

        /** The plops and flaps while the fire pillar builds up (1.8's mob.chicken.plop and mob.bat.takeoff). */
        FIRE_PILLAR(
            { it.cleanBlazeMuteFirePillar },
            "entity.chicken.egg", "entity.bat.takeoff",
        ),
        FIRE_AND_LAVA(
            { it.cleanBlazeMuteFireLava },
            "block.fire.ambient", "block.lava.pop", "block.lava.ambient", "entity.generic.burn",
        ),
        LIGHTNING(
            { it.cleanBlazeMuteLightning },
            "entity.lightning_bolt.thunder", "entity.lightning_bolt.impact",
        ),

        /** Warning, Alert and SOS Flares are firework rockets. */
        FLARES(
            { it.cleanBlazeMuteFlares },
            "entity.firework_rocket.launch", "entity.firework_rocket.shoot",
            "entity.firework_rocket.blast", "entity.firework_rocket.blast_far",
            "entity.firework_rocket.large_blast", "entity.firework_rocket.large_blast_far",
            "entity.firework_rocket.twinkle", "entity.firework_rocket.twinkle_far",
        ),
        ATTACKS(
            { it.cleanBlazeMuteAttacks },
            "entity.player.attack.crit", "entity.player.attack.knockback", "entity.player.attack.nodamage",
            "entity.player.attack.strong", "entity.player.attack.sweep", "entity.player.attack.weak",
        ),

        /** The boss's Immolate hurts everyone near it once a second. */
        PLAYERS_HURT(
            { it.cleanBlazeMutePlayersHurt },
            "entity.player.hurt", "entity.player.hurt_on_fire",
        ),
    }

    private val GROUP_BY_SOUND: Map<String, Group> =
        Group.entries.flatMap { group -> group.sounds.map { it to group } }.toMap()

    /** Sources All Other World Sounds mutes. UI, master, voice and music are never touched. */
    private val WORLD_SOURCES = setOf(
        SoundSource.BLOCKS, SoundSource.HOSTILE, SoundSource.NEUTRAL, SoundSource.PLAYERS,
        SoundSource.AMBIENT, SoundSource.WEATHER,
    )

    @JvmStatic
    fun shouldMute(namespace: String, path: String, source: SoundSource): Boolean {
        val cfg = AlpakaConfig.instance
        if (!cfg.cleanBlazeEnabled || SlayerQuestDetector.activeType != SlayerType.BLAZE) return false
        return isMuted(cfg, namespace, path, source)
    }

    /**
     * A sound with a switch of its own follows that switch alone; every other one is "other". Another
     * mod's alert may be an explosion or a firework too, so nothing played as a UI sound is muted.
     */
    fun isMuted(cfg: AlpakaConfig, namespace: String, path: String, source: SoundSource): Boolean {
        if (source == SoundSource.UI) return false
        val group = if (namespace == "minecraft") GROUP_BY_SOUND[path] else null
        if (group != null) return group.isMuted(cfg)
        return cfg.cleanBlazeMuteOtherSounds && source in WORLD_SOURCES
    }
}
