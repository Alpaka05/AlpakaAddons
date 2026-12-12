package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import net.alpaka.addons.client.gui.TrueTypeBold;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Text in a TrueType font, the Smooth Font among them, gets a bold and a shadow offset of its own
 * instead of the pixel font's; see {@link TrueTypeBold}.
 */
@Mixin(targets = "com.mojang.blaze3d.font.TrueTypeGlyphProvider$Glyph")
public abstract class TrueTypeGlyphBoldMixin {
    @Shadow @Final TrueTypeGlyphProvider this$0;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/font/GlyphInfo;simple(F)Lcom/mojang/blaze3d/font/GlyphInfo;"))
    private GlyphInfo alpaka$tightBold(float advance, Operation<GlyphInfo> original) {
        float oversample = ((TrueTypeGlyphProviderAccessor) this.this$0).alpaka$oversample();
        float offset = TrueTypeBold.offset(oversample);
        return offset < 1.0f ? new TrueTypeBold.Info(advance, offset, offset) : original.call(advance);
    }
}
