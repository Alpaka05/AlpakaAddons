package net.alpaka.addons.utils;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/**
 * A texture drawn by the mod itself, pixel by pixel: the picture stays in memory to be changed and
 * uploaded again. Vanilla had this as {@code DynamicTexture} until 26.4.
 *
 * The texture manager only borrows it: releasing or replacing its name there does not free it.
 * The ones made here are kept for as long as the game runs.
 */
public final class PixelTexture {
    private final NativeImage pixels;
    private final TextureResources resources;

    /** Uploads the image as it is and registers the texture under the id. Render thread only. */
    public PixelTexture(Identifier id, NativeImage image, GpuSampler sampler) {
        this.pixels = image;
        this.resources = TextureResources.from2dImage(() -> "Alpaka " + id, image, sampler);
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
    }

    /** The picture; a change shows after {@link #upload}. */
    public NativeImage pixels() {
        return pixels;
    }

    public void upload() {
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), resources.texture());
    }

    public GpuTextureView view() {
        return resources.textureView();
    }
}
