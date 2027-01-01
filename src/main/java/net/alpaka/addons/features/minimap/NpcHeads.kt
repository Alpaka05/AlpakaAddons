package net.alpaka.addons.features.minimap

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier

/**
 * The faces of the NPCs on the full map, all in one picture shipped with the mod
 * (assets/alpaka/minimap/npc-heads.png, made with the list of places by tools/BuildNpcLocations.py):
 * 8x8 pixels each, in rows of [COLUMNS]. [Npc.head] counts them from the top left.
 */
object NpcHeads {
    const val COLUMNS = 16
    const val FACE = 8
    /** The picture's height; its rows are however many the script needed. */
    const val HEIGHT = 200
    private const val WIDTH = COLUMNS * FACE

    /** How large a head is meant to be, in GUI pixels: it grows with the map between these. */
    private const val SMALLEST = 6f
    private const val LARGEST = 14f
    private const val BLOCKS = 3.5f

    private val PICTURE = Identifier.fromNamespaceAndPath("alpaka", "minimap/npc-heads.png")

    /**
     * How many screen pixels wide one pixel of a face is on a map with [scale] GUI pixels a block. Always
     * a whole number, so all of a face's pixels are the same size.
     */
    @JvmStatic
    fun pixel(scale: Float, toScreen: Float): Int =
        maxOf(1, Math.round((scale * BLOCKS).coerceIn(SMALLEST, LARGEST) * toScreen / FACE))

    /**
     * Draws face [head] with a rim of [rim] around it, its middle as close to [x], [y] as whole screen
     * pixels allow.
     */
    @JvmStatic
    fun draw(g: GuiGraphicsExtractor, head: Int, x: Float, y: Float, pixel: Int, toScreen: Float, rim: Int) {
        val side = pixel * FACE
        val left = Math.round(x * toScreen - side / 2f)
        val top = Math.round(y * toScreen - side / 2f)
        val edge = maxOf(1, Math.round(toScreen / 2f))
        g.pose().pushMatrix()
        g.pose().scale(1f / toScreen, 1f / toScreen)
        g.fill(left - edge, top - edge, left + side + edge, top + side + edge, rim)
        g.blit(RenderPipelines.GUI_TEXTURED, PICTURE, left, top, (head % COLUMNS * FACE).toFloat(), (head / COLUMNS * FACE).toFloat(),
            side, side, FACE, FACE, WIDTH, HEIGHT)
        g.pose().popMatrix()
    }
}
