package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Fetches FlameOfWar's routes from the place Secret Routes Mod itself takes them from, its
 * repository on GitHub, and keeps them as a pack.
 *
 * They are not part of the mod: that project is under the GPL and this one is not. So the player
 * gets the authors' own file, with their copyright line in it, and only when they press the button.
 * What is sent is one plain GET to GitHub with nothing about the player.
 */
object RouteDownload {
    const val NAME = "FlameOfWar Routes"
    private const val ENDPOINT = "https://raw.githubusercontent.com/yourboykyle/SecretRoutes/main/fowroutes.json"

    private val client: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    }

    /** Whether a download is under way. Client thread only, like [start]. */
    var running = false
        private set

    /** Downloads the routes, or their newest version, and hands the outcome to [done] on the client thread. */
    fun start(done: (SecretPacks.Import) -> Unit) {
        if (running) return
        if (!AlpakaConfig.instance.allowApiCalls) {
            done(SecretPacks.Import(null, "Switch on Network Features first"))
            return
        }
        running = true
        val request = HttpRequest.newBuilder(URI.create(ENDPOINT))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "AlpakaAddons")
            .GET()
            .build()
        client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, TimeUnit.SECONDS)
            .whenComplete { response, error ->
                val problem = when {
                    error != null || response == null -> error?.toString() ?: "no answer"
                    response.statusCode() != 200 -> "HTTP ${response.statusCode()}"
                    else -> null
                }
                if (problem != null) AlpakaAddons.LOGGER.warn("Could not download the dungeon routes ({})", problem)
                Minecraft.getInstance().execute {
                    running = false
                    done(if (problem != null) SecretPacks.Import(null, "GitHub could not be reached") else SecretPacks.install(NAME, response!!.body()))
                }
            }
    }
}
