package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Scissor rectangles clamped to the window. Vanilla only trims a scissor's right and bottom edges
 * to the window; a rectangle whose left or top edge lies off screen goes to the render pass as is,
 * and the render pass throws on it. A screen laid out wider than a small window - the config menu
 * in a windowed game - therefore crashed the game as soon as it clipped anything.
 *
 * The blur capture and the item fade at the GUI renderer only change looks and are in
 * {@link GuiRendererCosmeticMixin}.
 */
@Mixin(GuiRenderer.class)
public class GuiRendererMixin {

    @WrapOperation(
        method = "enableScissor(Lnet/minecraft/client/gui/navigation/ScreenRectangle;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPass;enableScissor(IIII)V")
    )
    private void alpaka$clampScissorToWindow(RenderPass pass, int x, int y, int width, int height, Operation<Void> original) {
        if (x < 0) {
            width += x;
            x = 0;
        }
        if (y < 0) {
            height += y;
            y = 0;
        }
        if (width <= 0 || height <= 0) {
            // Entirely off screen: the render pass refuses an empty scissor, so clip to a single
            // corner pixel instead, which is as close to drawing nothing as it allows.
            x = 0;
            y = 0;
            width = 1;
            height = 1;
        }
        original.call(pass, x, y, width, height);
    }
}
