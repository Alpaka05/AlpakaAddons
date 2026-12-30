package net.alpaka.addons.features.blaze

import net.minecraft.SharedConstants
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.Bootstrap
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

class CleanBlazeFeatureTest {

    @Test
    fun `a Wisp pool is its clouds, its drops, their splashes and the trail to it`() {
        for (type in listOf(
            ParticleTypes.CLOUD, ParticleTypes.DRIPPING_WATER, ParticleTypes.FALLING_WATER, ParticleTypes.SPLASH,
            ParticleTypes.FISHING,
        )) assertTrue(CleanBlazeFeature.isWispPoolParticle(type), type.toString())
    }

    @Test
    fun `death smoke and the parts with a switch of their own are not a Wisp pool`() {
        for (type in listOf(
            ParticleTypes.POOF, ParticleTypes.FLAME, ParticleTypes.SMOKE, ParticleTypes.FALLING_LAVA, ParticleTypes.DUST,
        )) assertFalse(CleanBlazeFeature.isWispPoolParticle(type), type.toString())
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun bootstrap() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }
}
