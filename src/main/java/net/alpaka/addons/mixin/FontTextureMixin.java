package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.alpaka.addons.client.gui.GuiFont;
import net.minecraft.client.gui.font.FontTexture;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Samples the glyph pages of the mod's TrueType menu fonts linearly.
 *
 * Every font texture is created with a nearest-neighbour sampler, which is right for the pixel
 * font: its glyphs are drawn one texel to one pixel. The TrueType fonts are rasterised four times
 * oversampled and then drawn scaled down, and nearest-neighbour picks one texel out of each block
 * instead of averaging it. That is what made the strokes come out ragged and uneven in width -
 * "pixelated in places". Linear sampling averages the block, which is the anti-aliasing the
 * oversampling was there to provide.
 *
 * Only the mod's own fonts are touched; every other font keeps vanilla's sampler.
 */
@Mixin(FontTexture.class)
public abstract class FontTextureMixin {

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/SamplerCache;getRepeat(Lcom/mojang/renderpearl/api/textures/FilterMode;)Lcom/mojang/renderpearl/api/textures/GpuSampler;"))
    private GpuSampler alpaka$sampleSmoothFontsLinearly(GpuSampler nearest, @Local(argsOnly = true) Identifier textureId) {
        return GuiFont.usesSmoothSampling(textureId.toString())
                ? RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR) : nearest;
    }
}
