package net.alpaka.addons.mixin;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The picture a picture-in-picture renderer has drawn, which vanilla keeps to itself: the rare drop
 * animation puts it on the screen through a shader of its own, for the outline round the item.
 */
@Mixin(PictureInPictureRenderer.class)
public interface PictureInPictureRendererAccessor {

    @Accessor("textureView")
    GpuTextureView alpaka$textureView();
}
