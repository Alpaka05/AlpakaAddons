package net.alpaka.addons.features.gallery

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.buffers.GpuBuffer
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.config.AtomicJsonFile
import net.alpaka.addons.features.cosmetics.RareDropAnimation
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.minecraft.client.Minecraft
import net.minecraft.util.Util
import org.lwjgl.system.MemoryUtil
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/**
 * One moment to keep: what the picture will be called and say. [stillWanted] is asked again just
 * before the picture is taken, when a drop's price may have come in meanwhile; [valueLater] and
 * [itemLater] fill in a value and an item id that were not known when the moment came, while the
 * item lists and prices were still loading.
 */
class Moment(
    val kind: MomentKind,
    val title: String,
    val detail: String,
    val itemId: String? = null,
    val icon: String? = null,
    val value: Double? = null,
    val timeMs: Long = System.currentTimeMillis(),
    val island: String = "",
    val line: String = "",
    val stillWanted: () -> Boolean = { true },
    val valueLater: () -> Double? = { null },
    val itemLater: () -> String? = { null },
) {
    /** The same moment, told differently and kept for another reason. */
    fun with(detail: String, stillWanted: () -> Boolean): Moment =
        Moment(kind, title, detail, itemId, icon, value, timeMs, island, line, stillWanted, valueLater, itemLater)
}

/**
 * Takes the gallery's pictures, a moment after the moment itself: once the chat line is on screen
 * and, with the Rare Drop Animation on, once its item has landed and turned to the front, so the
 * picture shows the celebration rather than a flash before it.
 *
 * The picture is read straight from the frame the game drew, not through vanilla's screenshot code:
 * Screenshot Message Enhancer replaces that code on OneClient, and a picture of the gallery must
 * neither go through it nor make it post "Saved screenshot" lines. Read between two frames, the
 * game's main picture holds the frame as the player saw it, HUD included - Gnetum's cached HUD too,
 * which is drawn into it before the frame is shown. Without the HUD the picture is read inside the
 * frame, after the world and before the HUD ([onWorldDrawn]).
 *
 * The render thread only copies the frame out of the GPU's memory into one block of memory; turning
 * it upright, writing the PNG, the grid copy and the JSON all happen on an IO thread.
 */
object GalleryCapture {
    /** The least time after a moment: the chat line is drawn and the drop animation has begun. */
    private const val MIN_DELAY_NANOS = 600_000_000L

    /**
     * How long the drop animation's item has been on screen when the picture is taken: flown in
     * (0.9 s), landed with its burst and turned to face the player.
     */
    private const val ANIMATION_SETTLED_SECONDS = 1.6f

    /** Never later than this after the moment, whatever the animation does. */
    private const val MAX_WAIT_NANOS = 5_000_000_000L

    /** Between two pictures, so moments that come together are not one blur of the same frame. */
    private const val SPACING_NANOS = 400_000_000L

    /** How many moments wait at most, against a mod replaying chat. */
    private const val QUEUE_MAX = 4

    /** How many pictures may be on their way to disk at once; each holds the whole frame in memory. */
    private const val IN_FLIGHT_MAX = 2

    /** How long a picture without the HUD waits for the frame that leaves the HUD out. */
    private const val WORLD_FRAME_WAIT_NANOS = 1_000_000_000L

    private val queue = MomentQueue(QUEUE_MAX)
    private var armed: MomentQueue.Waiting? = null
    private var armedAtNanos = 0L
    private var lastShotNanos = 0L
    private val inFlight = AtomicInteger()
    private var worldFrameMissingLogged = false

    /** Names given out but not yet on disk, so two pictures in one second never share one. */
    private val reserved = HashSet<String>()

    /** Titles saved since the last notice, for one notice when moments come together. */
    private val savedTitles = ArrayList<String>()

    /** The last "Saved" notice, sent away when the next moment comes so it is not in its picture. */
    private var noticeId = 0L

    /** Asks for a picture of [moment]; [key] names it for [amend]. */
    fun request(key: String, moment: Moment) {
        if (!queue.add(key, moment, System.nanoTime())) return
        // It slides out in a quarter of a second, long before the picture is taken.
        if (noticeId != 0L) {
            AlpakaNotifications.dismiss(noticeId)
            noticeId = 0L
        }
    }

    /** Changes the moment [key] while it waits for its picture; false when it is not waiting. */
    fun amend(key: String, change: (Moment) -> Moment): Boolean = queue.amend(key, change)

    /** Whether a picture is waiting or on its way, for the tour and the notice. */
    fun busy(): Boolean = !queue.isEmpty() || armed != null || inFlight.get() > 0

    /** Every client tick: takes the next picture once its moment has settled. */
    fun tick(mc: Minecraft) {
        if (mc.level == null) {
            // Left the world: a picture of the loading screen would be no picture of the moment.
            queue.clear()
            armed = null
            return
        }
        val now = System.nanoTime()
        armed?.let { waiting ->
            if (now - armedAtNanos < WORLD_FRAME_WAIT_NANOS) return
            // The frame without the HUD never came: another mod took the hook, or the game draws no
            // frames right now. The picture is taken with the HUD instead of not at all.
            if (!worldFrameMissingLogged) {
                worldFrameMissingLogged = true
                AlpakaAddons.LOGGER.warn("Drop Gallery: no frame without the HUD came; taking the picture with it")
            }
            armed = null
            grab(mc.gameRenderer.mainRenderTarget(), waiting, true)
            return
        }
        val head = queue.first() ?: return
        if (now - lastShotNanos < SPACING_NANOS || inFlight.get() >= IN_FLIGHT_MAX) return
        val waited = now - head.atNanos
        if (waited < MIN_DELAY_NANOS) return
        val hideHud = AlpakaConfig.instance.dropGalleryHideHud
        if (!hideHud && waited < MAX_WAIT_NANOS && animationStillComing()) return
        queue.removeFirst()
        if (!head.moment.stillWanted()) return
        lastShotNanos = now
        if (hideHud) {
            armed = head
            armedAtNanos = now
        } else {
            grab(mc.gameRenderer.mainRenderTarget(), head, true)
        }
    }

    /** Whether the drop animation is about to show its item or has only just shown it. */
    private fun animationStillComing(): Boolean {
        if (!AlpakaConfig.instance.rareDropAnimationEnabled) return false
        val t = RareDropAnimation.playingSeconds()
        return t >= 0f && t < ANIMATION_SETTLED_SECONDS
    }

    /**
     * Called in the frame once the world is drawn and before the HUD: takes the picture that leaves
     * the HUD out, if one is waiting.
     */
    @JvmStatic
    fun onWorldDrawn(target: RenderTarget) {
        val waiting = armed ?: return
        armed = null
        grab(target, waiting, false)
    }

    /**
     * Copies the frame out of [target] and hands it to an IO thread. The GPU copies it into a
     * buffer; once that is done, the render thread copies the buffer into memory of its own in one
     * go, which is all it spends on the picture.
     */
    private fun grab(target: RenderTarget, pending: MomentQueue.Waiting, hud: Boolean) {
        // The getter: the field of the same name is protected.
        val texture = target.getColorTexture() ?: return
        val width = target.width
        val height = target.height
        if (width <= 0 || height <= 0) return
        val pixelBytes = texture.format.blockSize()
        if (pixelBytes != 4) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: the frame is in {}, which the gallery cannot read", texture.format)
            return
        }
        val moment = pending.moment
        val value = moment.value ?: moment.valueLater()
        val itemId = moment.itemId ?: moment.itemLater()
        val size = width.toLong() * height * pixelBytes
        val device = RenderSystem.getDevice()
        val buffer = try {
            device.createBuffer({ "Alpaka gallery picture" }, GpuBuffer.USAGE_MAP_READ or GpuBuffer.USAGE_COPY_DST, size)
        } catch (e: RuntimeException) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: could not take the picture", e)
            return
        }
        inFlight.incrementAndGet()
        try {
            device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, 0)
            // Once the GPU is done with the copy, a frame or so later.
            RenderSystem.queueFencedTask {
                var raw: NativeImage? = null
                try {
                    buffer.map(true, false).use { view ->
                        val copy = NativeImage(width, height, false)
                        raw = copy
                        MemoryUtil.memCopy(MemoryUtil.memAddress(view.data()), copy.pointer, size)
                    }
                } catch (e: RuntimeException) {
                    AlpakaAddons.LOGGER.warn("Drop Gallery: could not read the frame", e)
                    raw?.close()
                    raw = null
                } finally {
                    buffer.close()
                }
                val picture = raw
                if (picture == null) {
                    finished(null)
                } else {
                    Util.ioPool().execute { save(picture, moment, value, itemId, hud) }
                }
            }
        } catch (e: RuntimeException) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: could not take the picture", e)
            buffer.close()
            finished(null)
        }
    }

    /** On an IO thread: the frame upright and opaque, as PNG, with its grid copy and JSON. */
    private fun save(raw: NativeImage, moment: Moment, value: Double?, itemId: String?, hud: Boolean) {
        var entry: GalleryEntry? = null
        var base: String? = null
        try {
            val width = raw.width
            val height = raw.height
            val image = upright(raw)
            try {
                val dir = GalleryStore.folder()
                Files.createDirectories(dir.resolve(GalleryFiles.THUMBS))
                base = synchronized(reserved) {
                    GalleryEntry.baseName(moment.timeMs, moment.title, ZoneId.systemDefault()) { name ->
                        name in reserved || Files.exists(dir.resolve("$name.png")) || Files.exists(dir.resolve("$name.json"))
                    }.also { reserved.add(it) }
                }
                val made = GalleryEntry(base, moment.kind, moment.title, moment.detail, itemId, moment.icon,
                    value, moment.timeMs, moment.island, moment.line, hud, width, height)

                val crop = GalleryFiles.coverCrop(width, height, GalleryFiles.THUMB_W, GalleryFiles.THUMB_H)
                NativeImage(GalleryFiles.THUMB_W, GalleryFiles.THUMB_H, false).use { thumb ->
                    image.resizeSubRectTo(crop[0], crop[1], crop[2], crop[3], thumb)
                    thumb.writeToFile(dir.resolve(GalleryFiles.THUMBS).resolve("$base.png"))
                }
                // The JSON first and the picture last, under its own name only once complete: a
                // gallery reading the folder meanwhile sees the picture whole or not at all.
                AtomicJsonFile.write(dir.resolve("$base.json").toFile(), made.toJson())
                val part = dir.resolve(".$base.png.part")
                image.writeToFile(part)
                try {
                    Files.move(part, dir.resolve("$base.png"), StandardCopyOption.ATOMIC_MOVE)
                } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(part, dir.resolve("$base.png"))
                }
                entry = made
            } finally {
                image.close()
            }
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: could not save the picture of {}", moment.title, e)
            // Nothing half-saved stays behind: a JSON or grid copy without its picture.
            base?.let { name ->
                val dir = GalleryStore.folder()
                for (leftover in listOf(dir.resolve("$name.json"), dir.resolve(GalleryFiles.THUMBS).resolve("$name.png"), dir.resolve(".$name.png.part"))) {
                    try {
                        Files.deleteIfExists(leftover)
                    } catch (ignored: java.io.IOException) {
                    }
                }
            }
        } finally {
            base?.let { synchronized(reserved) { reserved.remove(it) } }
        }
        val saved = entry
        Minecraft.getInstance().execute { finished(saved) }
    }

    /**
     * The frame as read is upside down and its alpha is whatever the last thing drawn left there:
     * a copy turned upright, every pixel opaque. [raw] is closed.
     */
    private fun upright(raw: NativeImage): NativeImage {
        val width = raw.width
        val height = raw.height
        val image = NativeImage(width, height, false)
        try {
            val row = width.toLong() * 4
            val from = raw.pointer
            val to = image.pointer
            for (y in 0 until height) {
                MemoryUtil.memCopy(from + y * row, to + (height - 1 - y) * row, row)
            }
            var alpha = to + 3
            val end = to + row * height
            while (alpha < end) {
                MemoryUtil.memPutByte(alpha, 0xFF.toByte())
                alpha += 4
            }
        } catch (e: RuntimeException) {
            image.close()
            throw e
        } finally {
            raw.close()
        }
        return image
    }

    /** On the client thread, once a picture is saved ([entry]) or lost (null). */
    private fun finished(entry: GalleryEntry?) {
        inFlight.decrementAndGet()
        if (entry != null) {
            GalleryStore.added(entry)
            savedTitles.add(entry.title)
        }
        // One notice for moments that came together, once the last of them is on disk.
        if (busy() || savedTitles.isEmpty()) return
        val titles = ArrayList(savedTitles)
        savedTitles.clear()
        if (!AlpakaConfig.instance.dropGalleryNotify) return
        val body = when (titles.size) {
            1 -> titles[0]
            2 -> "${titles[0]} and ${titles[1]}"
            else -> "${titles[0]} and ${titles.size - 1} more"
        }
        noticeId = AlpakaNotifications.send(if (titles.size == 1) "Saved to Drop Gallery" else "${titles.size} Pictures Saved",
            body, sound = false)
    }
}
