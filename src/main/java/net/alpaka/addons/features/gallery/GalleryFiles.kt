package net.alpaka.addons.features.gallery

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension

/**
 * The gallery's folder on disk and the arithmetic of its pictures, without the game, so it is
 * tested on its own. The folder holds each picture as a PNG with its JSON next to it, and small
 * copies for the grid in [THUMBS].
 */
object GalleryFiles {
    /** The grid's copies of the pictures, in a hidden folder so the folder itself stays tidy. */
    const val THUMBS = ".thumbs"

    /** The size of a grid picture: 16:9, sharp on a card even at a large GUI scale. */
    const val THUMB_W = 480
    const val THUMB_H = 270

    /**
     * Every picture in [dir], newest first, each with what its JSON says or, without one, as a
     * bare picture dated by its file. Files that are not PNGs, and pictures still being written
     * (they only get their name once complete), are left out. An unreadable folder is empty.
     */
    fun scan(dir: Path): List<GalleryEntry> {
        if (!Files.isDirectory(dir)) return emptyList()
        val entries = ArrayList<GalleryEntry>()
        try {
            Files.list(dir).use { files ->
                for (file in files) {
                    if (!file.isRegularFile() || !file.extension.equals("png", ignoreCase = true)) continue
                    if (file.name.startsWith(".")) continue
                    val base = file.nameWithoutExtension
                    val modified = try {
                        Files.getLastModifiedTime(file).toMillis()
                    } catch (e: IOException) {
                        0L
                    }
                    val json = dir.resolve("$base.json")
                    val text = try {
                        if (Files.isRegularFile(json)) Files.readString(json, StandardCharsets.UTF_8) else null
                    } catch (e: IOException) {
                        null
                    }
                    entries.add(GalleryEntry.fromJson(base, text, modified))
                }
            }
        } catch (e: IOException) {
            return emptyList()
        } catch (e: java.io.UncheckedIOException) {
            return emptyList()
        }
        return sortNewestFirst(entries)
    }

    fun sortNewestFirst(entries: List<GalleryEntry>): List<GalleryEntry> =
        entries.sortedWith(compareByDescending<GalleryEntry> { it.timeMs }.thenByDescending { it.base })

    /**
     * The part of a [width] by [height] picture that fills a [toW] by [toH] frame without bars:
     * the middle, cut at the sides of a wider picture and at top and bottom of a taller one.
     * As x, y, width and height.
     */
    fun coverCrop(width: Int, height: Int, toW: Int, toH: Int): IntArray {
        if (width <= 0 || height <= 0 || toW <= 0 || toH <= 0) return intArrayOf(0, 0, width.coerceAtLeast(0), height.coerceAtLeast(0))
        // Compared as products, so no rounding decides which side is cut.
        return if (width.toLong() * toH > height.toLong() * toW) {
            val w = ((height.toLong() * toW + toH / 2) / toH).toInt().coerceIn(1, width)
            intArrayOf((width - w) / 2, 0, w, height)
        } else {
            val h = ((width.toLong() * toH + toW / 2) / toW).toInt().coerceIn(1, height)
            intArrayOf(0, (height - h) / 2, width, h)
        }
    }

    /**
     * Where a [width] by [height] picture sits in a box of [boxW] by [boxH] when it is shown whole,
     * as large as fits and centered: x, y, width and height inside the box. Never larger than the
     * box, and at least one pixel each way.
     */
    fun fitInside(width: Int, height: Int, boxW: Int, boxH: Int): IntArray {
        if (width <= 0 || height <= 0 || boxW <= 0 || boxH <= 0) return intArrayOf(0, 0, boxW.coerceAtLeast(0), boxH.coerceAtLeast(0))
        return if (width.toLong() * boxH > height.toLong() * boxW) {
            val h = ((height.toLong() * boxW + width / 2) / width).toInt().coerceIn(1, boxH)
            intArrayOf(0, (boxH - h) / 2, boxW, h)
        } else {
            val w = ((width.toLong() * boxH + height / 2) / height).toInt().coerceIn(1, boxW)
            intArrayOf((boxW - w) / 2, 0, w, boxH)
        }
    }

    /**
     * The size to keep of a [width] by [height] picture that is never shown larger than [maxW] by
     * [maxH]: the same shape, smaller only when it has to be.
     */
    fun shrinkToFit(width: Int, height: Int, maxW: Int, maxH: Int): IntArray {
        if (width <= maxW && height <= maxH) return intArrayOf(width, height)
        val fit = fitInside(width, height, maxW, maxH)
        return intArrayOf(fit[2], fit[3])
    }
}
