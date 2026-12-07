package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.alpaka.addons.features.playermodel.PlayerModelRenderer;
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Marks the moment the GUI draws the Player Model HUD's avatar, so its name tag goes without the
 * dark band behind it ({@link SubmitNodeCollectionMixin}). Every other entity a screen draws, the
 * inventory's player included, keeps vanilla's tag.
 */
@Mixin(GuiEntityRenderer.class)
public class GuiEntityRendererMixin {

    @WrapOperation(
            method = "renderToTexture(Lnet/minecraft/client/renderer/state/gui/pip/GuiEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V")
    )
    private void alpaka$markPlayerModelAvatar(
            EntityRenderDispatcher dispatcher, EntityRenderState state, CameraRenderState camera,
            double x, double y, double z, PoseStack pose, SubmitNodeCollector collector, Operation<Void> original
    ) {
        if (!PlayerModelRenderer.isAvatarState(state)) {
            original.call(dispatcher, state, camera, x, y, z, pose, collector);
            return;
        }
        PlayerModelRenderer.beginDrawingAvatar();
        try {
            original.call(dispatcher, state, camera, x, y, z, pose, collector);
        } finally {
            PlayerModelRenderer.endDrawingAvatar();
        }
    }
}
