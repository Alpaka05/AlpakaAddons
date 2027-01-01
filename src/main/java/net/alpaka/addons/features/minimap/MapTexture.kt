package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.alpaka.addons.AlpakaAddons
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.world.level.material.MapColor

/**
 * The ring texture the map is drawn from: [TileRing.TEXELS] texels square, one per block, 4 MB on
 * the GPU and nothing on the CPU.
 *
 * Tiles go in one chunk at a time, written straight into their 16 by 16 texels whenever they
 * changed; nothing is drawn into it per frame. Made when the map first has something to show and
 * closed again once it has nothing to (see [IslandMinimap]).
 */
object MapTexture {
    private var texture: GpuTexture? = null
    private var view: GpuTextureView? = null
    private var setup: TextureSetup? = null
    /** One tile's pixels on their way to the GPU; the backends copy them out at once, so one is enough. */
    private var staging: NativeImage? = null
    private val pixels = IntArray(256)
    private val batch = ArrayList<MapTile>()

    /** Each map color id's RGB, as vanilla's maps have it. */
    private val palette: IntArray by lazy {
        IntArray(256) { id -> if (id < 64) MapColor.byId(id).col else 0 }
    }

    /** What the map's quad samples, or null while there is no texture. */
    @JvmStatic
    fun textureSetup(): TextureSetup? = setup

    /** Draws up to [max] changed tiles of [ring] into the texture, making it first if needed. */
    @JvmStatic
    fun upload(ring: TileRing, max: Int) {
        if (!ring.hasChanges()) return
        val target = texture ?: create() ?: return
        val image = staging ?: return
        batch.clear()
        ring.takeChanged(max, batch)
        if (batch.isEmpty()) return
        val encoder = RenderSystem.getDevice().createCommandEncoder()
        for (tile in batch) {
            ring.pixels(tile, palette, pixels)
            for (i in 0 until 256) image.setPixel(i and 15, i shr 4, pixels[i])
            val x = (tile.chunkX and (TileRing.CHUNKS - 1)) * 16
            val y = (tile.chunkZ and (TileRing.CHUNKS - 1)) * 16
            image.writeToGpuTexture(encoder, target, 0, 0, x, y)
        }
        batch.clear()
    }

    /** Empties the texture: every texel see-through, as after a change of island. */
    @JvmStatic
    fun clear() {
        val target = texture ?: return
        wipe(target)
    }

    /** Gives the texture back; the next [upload] makes a new one. */
    @JvmStatic
    fun release() {
        setup = null
        view?.close()
        view = null
        texture?.close()
        texture = null
        staging?.close()
        staging = null
    }

    private fun create(): GpuTexture? {
        return try {
            val device = RenderSystem.getDevice()
            val made = device.createTexture({ "Alpaka island map" },
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM,
                TileRing.TEXELS, TileRing.TEXELS, 1, 1)
            wipe(made)
            texture = made
            val madeView = device.createTextureView(made)
            view = madeView
            // Repeat, so the ring wraps; the shader fetches texels itself and never filters.
            setup = TextureSetup.singleTexture(madeView, RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST))
            staging = NativeImage(16, 16, false)
            made
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Island Minimap: could not make the map texture", e)
            release()
            null
        }
    }

    /** A new texture holds whatever the GPU had there; it is zeroed band by band. */
    private fun wipe(target: GpuTexture) {
        val band = 64
        NativeImage(TileRing.TEXELS, band, true).use { zeros ->
            val encoder = RenderSystem.getDevice().createCommandEncoder()
            for (y in 0 until TileRing.TEXELS step band) zeros.writeToGpuTexture(encoder, target, 0, 0, 0, y)
        }
    }
}
