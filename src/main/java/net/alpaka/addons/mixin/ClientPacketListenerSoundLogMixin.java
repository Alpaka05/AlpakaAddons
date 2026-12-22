package net.alpaka.addons.mixin;

import net.alpaka.addons.features.slayer.BurningVengeanceLog;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands the sounds the server plays to {@link BurningVengeanceLog}, which only writes them down
 * during a Blaze boss fight. After the thread check, like ClientPacketListenerMixin, so each sound
 * is seen once and on the client thread. Optional: without it the log just has no sounds. Off
 * (and free) unless the log is switched on, see {@link BurningVengeanceLog#ENABLED}.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerSoundLogMixin {

    @Inject(
            method = "handleSoundEvent",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER)
    )
    private void alpaka$logSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        if (!BurningVengeanceLog.ENABLED) return;
        BurningVengeanceLog.onSound(packet);
    }

    @Inject(
            method = "handleSoundEntityEvent",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER)
    )
    private void alpaka$logEntitySound(ClientboundSoundEntityPacket packet, CallbackInfo ci) {
        if (!BurningVengeanceLog.ENABLED) return;
        BurningVengeanceLog.onEntitySound(packet);
    }
}
