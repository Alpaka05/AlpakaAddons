package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.chat.ChatBlurFeature;
import net.alpaka.addons.features.teleportwarp.TeleportWarpFeature;
import net.alpaka.addons.features.viewmodel.HandInThirdPerson;
import net.alpaka.addons.features.viewmodel.HandItemGlowRenderer;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.CameraType;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    /** What the hand is projected with. */
    @Shadow @Final private Projection hudProjection;

    /**
     * Whether the hand is drawn. Wrapped rather than redirected, so a camera mod that hooks the same
     * check still gets its say.
     */
    @WrapOperation(
        method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z",
            ordinal = 0
        )
    )
    private boolean alpaka$handInThirdPerson(CameraType cameraType, Operation<Boolean> original) {
        if (HandInThirdPerson.addsHand(cameraType)) return true;
        return original.call(cameraType);
    }

    /**
     * The hand's frame, drawn and about to be closed: while it is still open its outline phase holds
     * the hand item's silhouette, which Enchant Glow draws its mask from. Only the normal close, not
     * the one on the way out of an exception.
     */
    @WrapOperation(
        method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V",
            ordinal = 0
        )
    )
    private void alpaka$enchantGlow(FeatureRenderDispatcher.PreparedFrame frame, Operation<Void> original) {
        HandItemGlowRenderer.afterHand(frame, hudProjection);
        original.call(frame);
    }

    /**
     * The frame's own GUI pass, onto the world - as opposed to a HUD-caching mod running the GUI
     * renderer into a framebuffer of its own. Only this pass takes and samples the blurred copy;
     * see {@link ChatBlurFeature}.
     */
    @WrapOperation(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V")
    )
    private void alpaka$markFrameGuiPass(GuiRenderer guiRenderer, Operation<Void> original) {
        ChatBlurFeature.setInFramePass(true);
        try {
            original.call(guiRenderer);
        } finally {
            ChatBlurFeature.setInFramePass(false);
        }
    }

    /**
     * The finished world frame - vanilla's own post effects included - just before the HUD is drawn
     * on it: where Teleport Effects redraws it warped, so the HUD stays still.
     */
    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V")
    )
    private void alpaka$teleportWarp(CallbackInfo ci) {
        TeleportWarpFeature.renderFrame();
    }
}
