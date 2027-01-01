package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.alpaka.addons.features.clutter.HideVisualClutterFeature;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Falling blocks and experience orbs that Hide Visual Clutter skips are never added; see
 * {@link HideVisualClutterFeature#shouldSkipEntity}. After the thread check, like the other packet
 * hooks, so the packet is only looked at once, on the client thread. Later packets for the skipped
 * entity id find no entity, which vanilla already ignores.
 *
 * Also where explosion particles and the effects of explode packets are dropped. The sound of an
 * explosion and the knockback it deals are left as they are.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerClutterMixin {

    @Inject(
            method = "handleAddEntity",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER),
            cancellable = true
    )
    private void alpaka$skipClutterEntity(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        if (HideVisualClutterFeature.shouldSkipEntity(packet.getType())) {
            ci.cancel();
        }
    }

    // Dropping the packet here skips vanilla's whole spawn loop, not just the particles at its end.
    @Inject(
            method = "handleParticleEvent",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER),
            cancellable = true
    )
    private void alpaka$hideExplosionParticles(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        if (HideVisualClutterFeature.shouldHideParticlePacket(packet.particle())) {
            ci.cancel();
        }
    }

    @Inject(
            method = "handleExplosion",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER)
    )
    private void alpaka$beginExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        HideVisualClutterFeature.beginExplodePacket();
    }

    @Inject(method = "handleExplosion", at = @At("RETURN"))
    private void alpaka$endExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        HideVisualClutterFeature.endExplodePacket();
    }

    @WrapWithCondition(
            method = "handleExplosion",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/ClientLevel;trackExplosionEffects(Lnet/minecraft/world/phys/Vec3;FILnet/minecraft/util/random/WeightedList;)V")
    )
    private boolean alpaka$hideExplosionDebris(ClientLevel level, Vec3 center, float radius, int blockCount, WeightedList<ExplosionParticleInfo> blockParticles) {
        return !HideVisualClutterFeature.shouldHideExplodePacket();
    }
}
