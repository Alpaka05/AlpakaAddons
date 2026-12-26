package net.alpaka.addons.features.snow

import net.minecraft.resources.Identifier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import javax.imageio.ImageIO

class SnowOverlayRendererTest {

    @Test
    fun `amount 1 keeps the original 105 flakes`() {
        assertEquals(105, SnowOverlayRenderer.particleCount(1.0f))
    }

    @Test
    fun `amount scales the count`() {
        assertEquals(53, SnowOverlayRenderer.particleCount(0.5f))
        assertEquals(210, SnowOverlayRenderer.particleCount(2.0f))
        assertEquals(525, SnowOverlayRenderer.particleCount(5.0f))
    }

    @Test
    fun `out of range values from a hand-edited config are clamped`() {
        assertEquals(11, SnowOverlayRenderer.particleCount(0.0f))
        assertEquals(525, SnowOverlayRenderer.particleCount(100.0f))
        assertEquals(105, SnowOverlayRenderer.particleCount(Float.NaN))
    }

    @Test
    fun `other particle types scale from their own density`() {
        assertEquals(105, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_SNOW))
        assertEquals(32, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_FIREFLIES))
        assertEquals(84, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_ASH))
        assertEquals(63, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_CHERRY_PETALS))
        assertEquals(37, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_LEAVES))
        assertEquals(32, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_GLYPHS))
        assertEquals(315, SnowOverlayRenderer.particleCount(1.0f, SnowOverlayRenderer.TYPE_RAIN))
    }

    @Test
    fun `every type has a name and a density`() {
        assertEquals(7, SnowOverlayRenderer.TYPE_NAMES.size)
        for (type in SnowOverlayRenderer.TYPE_NAMES.indices) SnowOverlayRenderer.particleCount(1.0f, type)
    }

    @Test
    fun `an unknown type from a hand-edited config falls back to snow`() {
        assertEquals(SnowOverlayRenderer.TYPE_SNOW, SnowOverlayRenderer.clampType(-1))
        assertEquals(SnowOverlayRenderer.TYPE_SNOW, SnowOverlayRenderer.clampType(99))
        assertEquals(105, SnowOverlayRenderer.particleCount(1.0f, 99))
    }

    @Test
    fun `a flake uses the drawing closest above its size on screen`() {
        fun drawn(pixels: Float) = SnowOverlayRenderer.SNOW_DRAWN_SIZES[SnowOverlayRenderer.snowDrawnSize(pixels)]
        assertEquals(16, drawn(6.0f))
        assertEquals(16, drawn(17.0f))
        assertEquals(32, drawn(18.0f))
        assertEquals(64, drawn(51.0f))
        assertEquals(128, drawn(85.0f))
        assertEquals(128, drawn(500.0f))
    }

    /** The renderer and tools/GenSnowflakes.java each know the sheet's layout; this keeps them together. */
    @Test
    fun `the snowflake sheet holds every crystal at every size with clear edges`() {
        val sheet = javaClass.getResourceAsStream("/assets/alpaka/textures/particle/snowflakes.png").use { ImageIO.read(it) }
        assertEquals(SnowOverlayRenderer.SNOW_SHEET_WIDTH, sheet.width)
        assertEquals(SnowOverlayRenderer.SNOW_SHEET_HEIGHT, sheet.height)
        var top = 0
        for (cell in SnowOverlayRenderer.SNOW_DRAWN_SIZES) {
            val columns = sheet.width / cell
            for (crystal in 0 until SnowOverlayRenderer.SNOW_CRYSTALS) {
                val left = crystal % columns * cell
                val y0 = top + crystal / columns * cell
                fun alpha(x: Int, y: Int) = sheet.getRGB(left + x, y0 + y) ushr 24
                assertTrue(alpha(cell / 2, cell / 2) > 60, "crystal $crystal at $cell is missing")
                // Smooth filtering reads half a pixel past the cell, so nothing may touch its border.
                for (i in 0 until cell) {
                    val border = maxOf(alpha(i, 0), alpha(i, cell - 1), maxOf(alpha(0, i), alpha(cell - 1, i)))
                    assertTrue(border < 40, "crystal $crystal at $cell reaches its border: $border")
                }
            }
            top += (SnowOverlayRenderer.SNOW_CRYSTALS + columns - 1) / columns * cell
        }
        assertEquals(sheet.height, top)
    }

    /** The GUI pipeline drops quads whose corners run the other way round, which hid every flipped petal. */
    @Test
    fun `a sprite faces the viewer however it is turned or mirrored`() {
        for (scaleX in floatArrayOf(1.0f, 0.25f, -0.25f, -1.0f)) {
            for (step in 0 until 16) {
                val batch = SnowOverlayRenderer.ParticleBatch()
                batch.sprite(Identifier.withDefaultNamespace("test"), 50.0f, 50.0f, step * 0.4f, scaleX,
                    -4.0f, -4.0f, 4.0f, 4.0f, -1)
                val xy = batch.buckets[1].xy
                var area = 0.0f
                for (c in 0 until 4) {
                    val n = (c + 1) % 4
                    area += xy[2 * c] * xy[2 * n + 1] - xy[2 * n] * xy[2 * c + 1]
                }
                // Negative like a plain rectangle's: top left, bottom left, bottom right, top right.
                assertEquals(-64.0f * Math.abs(scaleX), area / 2.0f, 0.05f, "scale $scaleX, turn $step")
            }
        }
    }

    @Test
    fun `a flipping petal keeps some width on both sides`() {
        assertEquals(1.0f, SnowOverlayRenderer.petalSqueeze(1.0f), 1e-6f)
        assertEquals(-1.0f, SnowOverlayRenderer.petalSqueeze(-1.0f), 1e-6f)
        for (i in -100..100) {
            val squeeze = SnowOverlayRenderer.petalSqueeze(i / 100.0f)
            assertTrue(Math.abs(squeeze) >= SnowOverlayRenderer.PETAL_EDGE_WIDTH - 1e-6f, "flip $i is only $squeeze wide")
        }
    }
}
