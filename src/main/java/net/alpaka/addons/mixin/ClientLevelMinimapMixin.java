package net.alpaka.addons.mixin;

import net.alpaka.addons.features.minimap.IslandMinimap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Island Minimap: a block that changed has its column scanned again. Every change the server
 * sends, one block or a whole section of them, ends up here, where vanilla marks the block for
 * redrawing.
 */
@Mixin(ClientLevel.class)
public class ClientLevelMinimapMixin {

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void alpaka$minimapBlockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        IslandMinimap.blockChanged((ClientLevel) (Object) this, pos);
    }
}
