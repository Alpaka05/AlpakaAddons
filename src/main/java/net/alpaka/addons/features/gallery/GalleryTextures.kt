package net.alpaka.addons.features.gallery

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import net.alpaka.addons.AlpakaAddons
import net.minecraft.client.Minecraft
import net.minecraft.util.Util
import java.nio.file.Files
import java.nio.file.Path

/**
 * The gallery's pictures on the graphics card. A picture is read and decoded on an IO thread and
 * only handed to the card on the client thread, between two frames; it lives on the card alone,
 * without a copy in memory. At most [THUMBS_MAX] grid pictures and [FULL_MAX] large ones are kept,
 * the ones used longest ago going first, and all of them go once the gallery has not drawn any
 * for a few seconds, which is the gallery being closed. Textures are only ever closed in the tick,
 * never between building a frame and drawing it.
 */
object GalleryTextures {
    /** A picture on the card, and its size in pixels. */
    class Picture internal constructor(val texture: GpuTexture, val view: GpuTextureView, val width: Int, val height: Int) {
        internal fun close() {
            view.close()
            texture.close()
        }
    }

    private class Slot(val key: String, val full: Boolean) {
        var picture: Picture? = null
        var loading = false
        var failed = false
        var usedNanos = 0L
    }

    /** About 25 MB at most: the grid copies are 480 by 270. */
    private const val THUMBS_MAX = 48

    /** The picture shown and the two beside it, so going to the next one shows it at once. */
    private const val FULL_MAX = 3

    /** Pictures read at once; the ones on screen are asked for again every frame, so they come first. */
    private const val LOADS_MAX = 3

    /** Unused this long, the gallery is closed and everything goes. */
    private const val IDLE_NANOS = 3_000_000_000L

    // Ordered by use, so the first entries are the ones to let go.
    private val thumbs = LinkedHashMap<String, Slot>(64, 0.75f, true)
    private val fulls = LinkedHashMap<String, Slot>(8, 0.75f, true)
    private var loads = 0
    private var lastUsedNanos = 0L

    /** The grid copy of [entry], or null while it is on its way; asking is what starts it. */
    fun thumb(entry: GalleryEntry): Picture? = get(thumbs, entry, false, 0, 0)

    /**
     * The picture of [entry], at most [maxW] by [maxH] pixels (the window: it is never shown
     * larger), or null while it is on its way.
     */
    fun full(entry: GalleryEntry, maxW: Int, maxH: Int): Picture? = get(fulls, entry, true, maxW, maxH)

    /** Whether the picture could not be read: a broken or vanished file. */
    fun failed(entry: GalleryEntry, full: Boolean): Boolean =
        (if (full) fulls else thumbs)[entry.base]?.failed == true

    /** Asks for the picture without drawing it, so it is ready when it is wanted. */
    fun prefetch(entry: GalleryEntry, maxW: Int, maxH: Int) {
        get(fulls, entry, true, maxW, maxH)
    }

    private fun get(map: LinkedHashMap<String, Slot>, entry: GalleryEntry, full: Boolean, maxW: Int, maxH: Int): Picture? {
        val now = System.nanoTime()
        lastUsedNanos = now
        val slot = map.getOrPut(entry.base) { Slot(entry.base, full) }
        slot.usedNanos = now
        slot.picture?.let { return it }
        if (!slot.loading && !slot.failed && loads < LOADS_MAX) load(slot, entry, maxW, maxH)
        return null
    }

    private fun load(slot: Slot, entry: GalleryEntry, maxW: Int, maxH: Int) {
        slot.loading = true
        loads++
        val image = GalleryStore.image(entry)
        val thumb = GalleryStore.thumb(entry)
        Util.ioPool().execute {
            val decoded = try {
                if (slot.full) readFull(image, maxW, maxH) else readThumb(image, thumb)
            } catch (e: Exception) {
                AlpakaAddons.LOGGER.warn("Drop Gallery: could not read {}", image.fileName, e)
                null
            } catch (e: OutOfMemoryError) {
                AlpakaAddons.LOGGER.warn("Drop Gallery: {} is too large to show", image.fileName)
                null
            }
            Minecraft.getInstance().execute { arrived(slot, decoded) }
        }
    }

    /** On the client thread, between frames: the decoded picture goes to the card. */
    private fun arrived(slot: Slot, image: NativeImage?) {
        loads--
        slot.loading = false
        if (image == null) {
            slot.failed = true
            return
        }
        try {
            // Let go of meanwhile (the gallery closed, or the picture was deleted): not uploaded.
            val map = if (slot.full) fulls else thumbs
            if (map[slot.key] !== slot) return
            slot.picture = upload(image, slot.key)
        } catch (e: RuntimeException) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: could not show {}", slot.key, e)
            slot.failed = true
        } finally {
            image.close()
        }
    }

    private fun upload(image: NativeImage, label: String): Picture {
        val device = RenderSystem.getDevice()
        val texture = device.createTexture({ "Alpaka gallery $label" },
            GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM,
            image.width, image.height, 1, 1)
        try {
            val view = device.createTextureView(texture)
            image.writeToGpuTexture(device.createCommandEncoder(), texture)
            return Picture(texture, view, image.width, image.height)
        } catch (e: RuntimeException) {
            texture.close()
            throw e
        }
    }

    /**
     * The grid copy, from its file, or made again from the picture when it is missing or broken
     * (a picture copied into the folder by hand, or the copies deleted) and written back.
     */
    private fun readThumb(image: Path, thumb: Path): NativeImage {
        if (Files.isRegularFile(thumb)) {
            try {
                return Files.newInputStream(thumb).use { NativeImage.read(it) }
            } catch (e: Exception) {
                // Made again below.
            }
        }
        val whole = Files.newInputStream(image).use { NativeImage.read(it) }
        whole.use {
            val crop = GalleryFiles.coverCrop(it.width, it.height, GalleryFiles.THUMB_W, GalleryFiles.THUMB_H)
            val small = NativeImage(GalleryFiles.THUMB_W, GalleryFiles.THUMB_H, false)
            try {
                it.resizeSubRectTo(crop[0], crop[1], crop[2], crop[3], small)
            } catch (e: RuntimeException) {
                small.close()
                throw e
            }
            try {
                Files.createDirectories(thumb.parent)
                small.writeToFile(thumb)
            } catch (e: Exception) {
                // Shown anyway; made again next time.
            }
            return small
        }
    }

    /** The picture, shrunk to [maxW] by [maxH] when it is larger, which the window never shows it. */
    private fun readFull(image: Path, maxW: Int, maxH: Int): NativeImage {
        val whole = Files.newInputStream(image).use { NativeImage.read(it) }
        val size = GalleryFiles.shrinkToFit(whole.width, whole.height, maxW.coerceAtLeast(1), maxH.coerceAtLeast(1))
        if (size[0] == whole.width && size[1] == whole.height) return whole
        whole.use {
            val small = NativeImage(size[0], size[1], false)
            try {
                it.resizeSubRectTo(0, 0, it.width, it.height, small)
            } catch (e: RuntimeException) {
                small.close()
                throw e
            }
            return small
        }
    }

    /** Every client tick: lets go of what is over the limits, and of everything once the gallery is closed. */
    fun tick() {
        if (thumbs.isEmpty() && fulls.isEmpty()) return
        if (System.nanoTime() - lastUsedNanos > IDLE_NANOS) {
            releaseAll()
            return
        }
        trim(thumbs, THUMBS_MAX)
        trim(fulls, FULL_MAX)
    }

    private fun trim(map: LinkedHashMap<String, Slot>, max: Int) {
        if (map.size <= max) return
        val it = map.values.iterator()
        while (map.size > max && it.hasNext()) {
            val slot = it.next()
            // One still being read stays: its result would come back to nothing.
            if (slot.loading) continue
            slot.picture?.close()
            slot.picture = null
            it.remove()
        }
    }

    /** Lets go of one picture's textures, when it is deleted. */
    fun forget(entry: GalleryEntry) {
        thumbs.remove(entry.base)?.let { it.picture?.close(); it.picture = null }
        fulls.remove(entry.base)?.let { it.picture?.close(); it.picture = null }
    }

    /** Lets go of every texture: the gallery closed. Pictures still being read are dropped on arrival. */
    fun releaseAll() {
        for (slot in thumbs.values) slot.picture?.close()
        for (slot in fulls.values) slot.picture?.close()
        thumbs.clear()
        fulls.clear()
    }
}
