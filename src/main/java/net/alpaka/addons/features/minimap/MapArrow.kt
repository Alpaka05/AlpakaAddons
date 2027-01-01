package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.Identifier
import kotlin.math.hypot

/**
 * The player's arrow on the map, drawn once into two textures, the arrow and its dark edge, both
 * white so a color tints them. They are sampled linearly, so the arrow keeps smooth edges at any
 * angle and size.
 */
object MapArrow {
    private const val SIZE = 32
    private val FILL = Identifier.fromNamespaceAndPath("alpaka", "island_map_arrow")
    private val EDGE = Identifier.fromNamespaceAndPath("alpaka", "island_map_arrow_edge")
    // Tip, right corner, notch, left corner, in texture pixels.
    private val XS = floatArrayOf(16f, 28f, 16f, 4f)
    private val YS = floatArrayOf(3.5f, 28.5f, 21.5f, 28.5f)

    /** The edge, then the arrow. */
    private val ids: Pair<Identifier, Identifier> by lazy {
        val manager = Minecraft.getInstance().textureManager
        manager.register(EDGE, SmoothTexture("Alpaka island map arrow edge", image(2.5f)))
        manager.register(FILL, SmoothTexture("Alpaka island map arrow", image(0f)))
        EDGE to FILL
    }

    /** An arrow [size] wide centred on [x], [y], turned [degrees] clockwise from pointing up. */
    @JvmStatic
    fun draw(g: GuiGraphicsExtractor, x: Float, y: Float, size: Float, degrees: Float, color: Int) {
        val (edge, fill) = ids
        g.pose().pushMatrix()
        g.pose().translate(x, y)
        g.pose().rotate(Math.toRadians(degrees.toDouble()).toFloat())
        g.pose().translate(-size / 2f, -size / 2f)
        g.pose().scale(size / SIZE, size / SIZE)
        g.blit(RenderPipelines.GUI_TEXTURED, edge, 0, 0, 0f, 0f, SIZE, SIZE, SIZE, SIZE, 0xC0000000.toInt())
        g.blit(RenderPipelines.GUI_TEXTURED, fill, 0, 0, 0f, 0f, SIZE, SIZE, SIZE, SIZE, color)
        g.pose().popMatrix()
    }

    /** The arrow grown by [grow] pixels, each pixel's alpha its coverage from 4x4 samples. */
    private fun image(grow: Float): NativeImage {
        val image = NativeImage(SIZE, SIZE, false)
        for (py in 0 until SIZE) for (px in 0 until SIZE) {
            var hits = 0
            for (sy in 0 until 4) for (sx in 0 until 4) {
                val x = px + (sx + 0.5f) / 4f
                val y = py + (sy + 0.5f) / 4f
                if (inside(x, y) || grow > 0f && distance(x, y) <= grow) hits++
            }
            image.setPixel(px, py, (hits * 255 / 16 shl 24) or 0xFFFFFF)
        }
        return image
    }

    private fun inside(x: Float, y: Float): Boolean {
        var inside = false
        var j = XS.size - 1
        for (i in XS.indices) {
            if ((YS[i] > y) != (YS[j] > y) && x < (XS[j] - XS[i]) * (y - YS[i]) / (YS[j] - YS[i]) + XS[i]) inside = !inside
            j = i
        }
        return inside
    }

    private fun distance(x: Float, y: Float): Float {
        var best = Float.MAX_VALUE
        var j = XS.size - 1
        for (i in XS.indices) {
            val dx = XS[i] - XS[j]
            val dy = YS[i] - YS[j]
            val t = (((x - XS[j]) * dx + (y - YS[j]) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
            best = minOf(best, hypot(x - XS[j] - t * dx, y - YS[j] - t * dy))
            j = i
        }
        return best
    }

    private class SmoothTexture(label: String, image: NativeImage) : DynamicTexture({ label }, image) {
        init {
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
        }
    }
}
