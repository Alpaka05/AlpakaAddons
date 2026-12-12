package net.alpaka.addons.mixin;

import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How many times finer than the GUI grid a TrueType font is rasterised; see TrueTypeGlyphBoldMixin. */
@Mixin(TrueTypeGlyphProvider.class)
public interface TrueTypeGlyphProviderAccessor {
    @Accessor("oversample")
    float alpaka$oversample();
}
