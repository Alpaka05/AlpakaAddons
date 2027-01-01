package net.alpaka.addons.features.clutter;

import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityTypes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HideVisualClutterFeatureTest {

    private AlpakaConfig before;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void freshConfig() {
        before = AlpakaConfig.instance;
        AlpakaConfig.instance = new AlpakaConfig();
        AlpakaConfig.instance.hideVisualClutter = true;
    }

    @AfterEach
    void restoreConfig() {
        HideVisualClutterFeature.endExplodePacket();
        AlpakaConfig.instance = before;
    }

    @Test
    void onlyExplosionParticlesOfTheServerAreDropped() {
        assertTrue(HideVisualClutterFeature.shouldHideParticlePacket(ParticleTypes.EXPLOSION));
        assertTrue(HideVisualClutterFeature.shouldHideParticlePacket(ParticleTypes.EXPLOSION_EMITTER));
        assertTrue(HideVisualClutterFeature.shouldHideParticlePacket(ParticleTypes.POOF));
        assertFalse(HideVisualClutterFeature.shouldHideParticlePacket(ParticleTypes.CRIT));
        assertFalse(HideVisualClutterFeature.shouldHideParticlePacket(ParticleTypes.FIREWORK));

        AlpakaConfig.instance.clutterExplosions = false;
        assertFalse(HideVisualClutterFeature.shouldHideParticlePacket(ParticleTypes.EXPLOSION));
    }

    @Test
    void anExplodePacketLosesItsFlashAndNothingElse() {
        assertFalse(HideVisualClutterFeature.takeExplodeFlash(), "no explosion is being handled");
        HideVisualClutterFeature.beginExplodePacket();
        assertTrue(HideVisualClutterFeature.takeExplodeFlash());
        assertFalse(HideVisualClutterFeature.takeExplodeFlash(), "only the one particle");

        HideVisualClutterFeature.beginExplodePacket();
        HideVisualClutterFeature.endExplodePacket();
        assertFalse(HideVisualClutterFeature.takeExplodeFlash(), "a packet without a flash takes no later particle with it");

        AlpakaConfig.instance.clutterExplosions = false;
        HideVisualClutterFeature.beginExplodePacket();
        assertFalse(HideVisualClutterFeature.takeExplodeFlash());
    }

    @Test
    void fallingBlocksAndExperienceOrbsEachFollowTheirOwnSwitch() {
        assertTrue(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.FALLING_BLOCK));
        assertTrue(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.EXPERIENCE_ORB));
        assertFalse(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.ITEM), "dropped items always show");
        assertFalse(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.EXPERIENCE_BOTTLE), "only the orbs, not the thrown bottle");

        AlpakaConfig.instance.clutterExperienceOrbs = false;
        assertFalse(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.EXPERIENCE_ORB));
        assertTrue(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.FALLING_BLOCK));

        AlpakaConfig.instance.clutterExperienceOrbs = true;
        AlpakaConfig.instance.hideVisualClutter = false;
        assertFalse(HideVisualClutterFeature.shouldSkipEntity(EntityTypes.EXPERIENCE_ORB), "the master switch is off");
    }

    @Test
    void flamesGoOnlyWhileSwitchedOn() {
        EntityRenderState state = new EntityRenderState();
        state.displayFireAnimation = true;
        AlpakaConfig.instance.clutterBurningEntities = false;
        HideVisualClutterFeature.hideFlames(state);
        assertTrue(state.displayFireAnimation);

        AlpakaConfig.instance.clutterBurningEntities = true;
        AlpakaConfig.instance.hideVisualClutter = false;
        HideVisualClutterFeature.hideFlames(state);
        assertTrue(state.displayFireAnimation, "the master switch is off");

        AlpakaConfig.instance.hideVisualClutter = true;
        HideVisualClutterFeature.hideFlames(state);
        assertFalse(state.displayFireAnimation);
    }

    @Test
    void theChickenRaceIsReadOffTheActionBar() {
        assertTrue(HideVisualClutterFeature.isChickenRace("CHICKEN RACING 00:26.842     2/9   JUMP"));
        assertFalse(HideVisualClutterFeature.isChickenRace("6,815/7,840❤     868/952✎ Mana"));
    }
}
