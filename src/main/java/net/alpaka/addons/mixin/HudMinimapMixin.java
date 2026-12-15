package net.alpaka.addons.mixin;

import net.alpaka.addons.features.minimap.MinimapRenderer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Island Minimap on the HUD, after vanilla's HUD. Its priority runs it before the mod's other
 * overlays ({@link HudMixin}), so notices and the rare drop animation still land on top of it.
 */
@Mixin(value = Hud.class, priority = 900)
public class HudMinimapMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void alpaka$drawMinimap(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        MinimapRenderer.render(graphics);
    }
}
