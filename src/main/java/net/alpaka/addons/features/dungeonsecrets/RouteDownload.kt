package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Optional
import java.util.concurrent.TimeUnit

private const val SECRET_ROUTES = "https://raw.githubusercontent.com/yourboykyle/SecretRoutes/main/"
private const val DUNGEON_ROOMS = "https://raw.githubusercontent.com/Quantizr/DungeonRoomsMod/3.x/src/main/resources/assets/dungeonrooms/"

/**
 * What the Secret Packs menu can download: the pack it becomes, and where its authors keep the file.
 * [rooms] is how many rooms with secrets it covered in 2026-12, shown before the download, when
 * nothing has been asked yet; the pack itself is counted once it is there. The last one holds no
 * routes ([list]) but every room's secrets, for what the routes leave out.
 */
enum class RouteSource(val pack: String, val url: String, val rooms: Int, val list: Boolean = false) {
    FLAME_OF_WAR("FlameOfWar Routes", SECRET_ROUTES + "fowroutes.json", 109),
    POPKA("3ppopka Routes", SECRET_ROUTES + "3ppopkaroutes.json", 100),
    ALL_SECRETS("Dungeon Rooms Mod Secrets", DUNGEON_ROOMS + "secretlocations.json", 122, true);

    companion object {
        /** The source the pack called [name] came from, or null for one the player brought. */
        fun of(name: String): RouteSource? = entries.firstOrNull { it.pack == name }
    }
}

/**
 * Fetches a [RouteSource] from its authors' repository on GitHub, and keeps it as a pack.
 *
 * They are not part of the mod: those projects are under the GPL and this one is not. So the player
 * gets the authors' own file, with their copyright line in it, and only when they press the button.
 * What is sent is one plain GET to GitHub with nothing about the player.
 */
object RouteDownload {
    private val client: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()
    }

    /** What is being downloaded, one at a time; null if nothing is. Client thread only, like [start]. */
    var running: RouteSource? = null
        private set

    /** Downloads the routes of [source], or their newest version, and hands the outcome to [done] on the client thread. */
    fun start(source: RouteSource, done: (SecretPacks.Import) -> Unit) {
        if (running != null) return
        if (!AlpakaConfig.instance.allowApiCalls) {
            done(SecretPacks.Import(null, "Switch on Network Features first"))
            return
        }
        running = source
        val request = HttpRequest.newBuilder(URI.create(source.url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "AlpakaAddons")
            .GET()
            .build()
        val update = SecretPacks.named(source.pack) != null
        // More than a route file can hold breaks the download off.
        val body = HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofString(), SecretFormats.MAX_CHARS.toLong())
        client.sendAsync(request, body).orTimeout(60, TimeUnit.SECONDS)
            // Read off the client thread, which has the last word: the packs may have changed by then.
            .thenApplyAsync { response ->
                if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()}")
                Optional.ofNullable(SecretPacks.read(response.body()))
            }
            .whenComplete { read, error ->
                if (error != null) AlpakaAddons.LOGGER.warn("Could not download {} ({})", source.pack, error.toString())
                Minecraft.getInstance().execute {
                    running = null
                    done(when {
                        read == null -> SecretPacks.Import(null, "GitHub could not be reached")
                        update && SecretPacks.named(source.pack) == null -> SecretPacks.Import(null, "The pack was deleted meanwhile")
                        else -> SecretPacks.install(source.pack, read.orElse(null))
                    })
                }
            }
    }
}
