package net.alpaka.addons.features.gallery

import net.alpaka.addons.AlpakaAddons
import net.minecraft.client.Minecraft
import net.minecraft.util.Util
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * The gallery's pictures as the game knows them: read from the folder on a background thread when
 * the gallery opens, and kept up to date as pictures are saved and deleted. Only touched on the
 * client thread; the disk is only touched on the IO threads.
 */
object GalleryStore {
    private var entries: List<GalleryEntry>? = null
    private var scanning = false

    /** Goes up with every change, so the gallery knows to lay its grid out again. */
    @JvmStatic
    var version = 0
        private set

    /** `screenshots/alpaka/gallery` in the game folder, next to the game's own screenshots. */
    @JvmStatic
    fun folder(): Path =
        Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("alpaka").resolve("gallery")

    fun image(entry: GalleryEntry): Path = folder().resolve(entry.base + ".png")
    fun json(entry: GalleryEntry): Path = folder().resolve(entry.base + ".json")
    fun thumb(entry: GalleryEntry): Path = folder().resolve(GalleryFiles.THUMBS).resolve(entry.base + ".png")

    /** The pictures, newest first, or null until the folder has been read once. */
    @JvmStatic
    fun entries(): List<GalleryEntry>? = entries

    /**
     * Reads the folder again, for pictures the player added or deleted outside the game. What was
     * read before stays shown meanwhile.
     */
    @JvmStatic
    fun rescan() {
        if (scanning) return
        scanning = true
        val dir = folder()
        Util.ioPool().execute {
            val found = GalleryFiles.scan(dir)
            Minecraft.getInstance().execute {
                scanning = false
                // A picture saved while the folder was read is in both; the one from the folder wins.
                val known = found.mapTo(HashSet()) { it.base }
                val savedMeanwhile = entries.orEmpty().filter { it.base !in known && Files.isRegularFile(image(it)) }
                entries = GalleryFiles.sortNewestFirst(found + savedMeanwhile)
                version++
            }
        }
    }

    /** A picture just saved. */
    fun added(entry: GalleryEntry) {
        val current = entries ?: return
        entries = GalleryFiles.sortNewestFirst(current.filter { it.base != entry.base } + entry)
        version++
    }

    /**
     * Deletes a picture with its JSON and grid copy. It leaves the gallery at once; the files go on
     * an IO thread, and [done] hears on the client thread whether the picture itself could go.
     */
    fun delete(entry: GalleryEntry, done: (Boolean) -> Unit) {
        entries = entries?.filter { it.base != entry.base }
        version++
        val files = listOf(image(entry), json(entry), thumb(entry))
        Util.ioPool().execute {
            var ok = true
            for ((i, file) in files.withIndex()) {
                try {
                    Files.deleteIfExists(file)
                } catch (e: IOException) {
                    AlpakaAddons.LOGGER.warn("Drop Gallery: could not delete {}", file, e)
                    if (i == 0) ok = false
                }
            }
            Minecraft.getInstance().execute {
                // A picture that could not be deleted is still there, so it is shown again.
                if (!ok) added(entry)
                done(ok)
            }
        }
    }

    /** Makes the folder, so Open Folder finds one even before the first picture. */
    fun ensureFolder(): Path {
        val dir = folder()
        try {
            Files.createDirectories(dir)
        } catch (e: IOException) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: could not create {}", dir, e)
        }
        return dir
    }
}
