package net.alpaka.addons.utils

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Optional

/**
 * Tells the player in chat, once per game session, when a newer release of the mod is on GitHub,
 * and offers to install it ([UpdateInstaller]).
 *
 * ### What counts as newer
 *
 * A release whose version is higher than the running one, and which carries a jar for the
 * Minecraft version the game is running. Drafts are skipped. Pre-releases (marked so on GitHub, or
 * tagged like `2.0.0-beta.1`) are offered only on the "Pre-Releases" stream
 * ([AlpakaConfig.updateStream]), or when the running build is a pre-release itself, so a player
 * on the alpha hears of the next alpha or beta. Releases are built per Minecraft version
 * (`alpaka-1.2.22-mc26.2.jar`), and a release with no jar for this game is one the player cannot
 * install, so it is not announced. A jar built for 26.2 is for every 26.2.x (see [jarSuffixes]).
 *
 * A build between releases (`1.2.22+25.d4e2c70`) counts as its release, so a test build of the
 * latest release is not told to update to it. A build ahead of the next one (`2.0.0-alpha+3.a1b2c3d`)
 * sorts below that version's betas and the release, see [ReleaseVersion].
 *
 * ### What this sends
 *
 * One GET to GitHub's public releases list for this repository, once per start, with no key and
 * nothing about the player. Only while [AlpakaConfig.allowApiCalls] and
 * [AlpakaConfig.updateNotificationsEnabled] are both on; `/alpakaupdate check` asks again on
 * request, and needs only the first. The jar itself is downloaded only once the player has
 * confirmed the install.
 */
object UpdateChecker {

    private const val ENDPOINT = "https://api.github.com/repos/Alpaka05/AlpakaAddons/releases?per_page=20"

    /** A manual check this soon after the last one is turned down, so spamming it cannot use up GitHub's limit. */
    private const val MANUAL_COOLDOWN_MS = 60_000L

    private val SHA256 = Regex("[0-9a-f]{64}")

    /**
     * A release found to be newer, with the jar for this game. [sha256] is the jar's checksum as
     * GitHub lists it, or null when it lists none.
     */
    class Release(
        val version: String,
        val url: String,
        val jarName: String,
        val jarUrl: String,
        val jarSize: Long,
        val sha256: String?,
    )

    /** The choices of "Update Stream", by [AlpakaConfig.updateStream]. */
    @JvmField
    val STREAM_NAMES = arrayOf("Releases", "Pre-Releases")

    /** [AlpakaConfig.updateStream], kept inside [STREAM_NAMES] so a hand-edited config cannot break the menu. */
    @JvmStatic
    fun stream(): Int = AlpakaConfig.instance.updateStream.coerceIn(0, STREAM_NAMES.size - 1)

    /**
     * After "Update Stream" changes: forget what the old stream found, so the next tick in a world
     * asks again for the new one instead of the player having to run `/alpakaupdate check`.
     */
    @JvmStatic
    fun streamChanged() {
        latest = null
        found = null
        requested = false
    }

    private val client: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    }

    /** Whether this session's one request has been made. */
    private var requested = false

    /** A release waiting for the player to be in a world to hear about it. */
    @Volatile
    private var found: Release? = null

    /** The newest release found this session, for the install button and `/alpakaupdate`. */
    @Volatile
    private var latest: Release? = null

    @Volatile
    private var checking = false

    private var lastManualCheckMs = 0L

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        UpdateInstaller.cleanUp()
    }

    /** The newest release found this session, or null if there is none or no check has answered yet. */
    @JvmStatic
    fun latestRelease(): Release? = latest

    private fun tick(mc: Minecraft) {
        if (mc.player == null) return
        val cfg = AlpakaConfig.instance
        if (!cfg.allowApiCalls || !cfg.updateNotificationsEnabled) return

        if (!requested) {
            requested = true
            fetch { release, _ -> found = release }
            return
        }
        val release = found ?: return
        found = null
        announce(release)
    }

    /** `/alpakaupdate`: the release found this session, or that there is none. */
    @JvmStatic
    fun status() {
        val release = latest
        if (release != null) {
            announce(release)
        } else {
            SlayerDropTracker.sendModMessage("§7You have §f${ModVersion.mod()}§7 and no newer release was found this session. "
                + "§f/alpakaupdate check§7 looks again.")
        }
    }

    /** `/alpakaupdate check`: asks GitHub now and answers in chat either way. */
    @JvmStatic
    fun checkNow() {
        if (ModVersion.isPrivate()) {
            SlayerDropTracker.sendModMessage("§7This is your private build (§f${ModVersion.mod()}§7). It gets new releases through the branch, not from here.")
            return
        }
        if (!AlpakaConfig.instance.allowApiCalls) {
            SlayerDropTracker.sendModMessage("§7Network features are off in §f/aa§7, so the mod can't check for updates.")
            return
        }
        val now = System.currentTimeMillis()
        if (checking || now - lastManualCheckMs < MANUAL_COOLDOWN_MS) {
            SlayerDropTracker.sendModMessage("§7Checked just now - try again in a minute.")
            return
        }
        lastManualCheckMs = now
        requested = true // This check stands in for the automatic one if that has not run yet.
        SlayerDropTracker.sendModMessage("§7Checking for a newer release...")
        fetch { release, problem ->
            Minecraft.getInstance().execute {
                when {
                    problem != null -> SlayerDropTracker.sendModMessage("§cCouldn't check for a newer release ($problem).")
                    release == null -> SlayerDropTracker.sendModMessage("§7You have the newest release (§f${ModVersion.mod()}§7).")
                    else -> announce(release)
                }
            }
        }
    }

    /**
     * Asks GitHub for the newest release. [done] gets that release, or null when there is none newer,
     * and a short reason when the check failed; it runs on the HTTP client's thread.
     */
    private fun fetch(done: (Release?, String?) -> Unit) {
        // Installing a release over the private build would take its own features away. It follows main by itself.
        if (ModVersion.isPrivate()) {
            done(null, null)
            return
        }
        val current = ReleaseVersion.parse(ModVersion.mod())
        if (current == null) { // A build without a version has nothing to compare.
            done(null, "this build has no version to compare")
            return
        }
        val jarSuffixes = jarSuffixes(ModVersion.minecraft())
        // Someone already running a pre-release (the alpha, a beta) is told of the next one too,
        // or a tester would never hear of the fixes before the release itself.
        val preReleases = stream() == 1 || current.isPreRelease

        val request = HttpRequest.newBuilder(URI.create(ENDPOINT))
            .timeout(Duration.ofSeconds(10))
            .header("User-Agent", "AlpakaAddons")
            .header("Accept", "application/vnd.github+json")
            .GET()
            .build()

        checking = true
        client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .whenComplete { response, error ->
                checking = false
                try {
                    val status = response?.statusCode()
                    val problem = when {
                        error != null || response == null -> error?.toString() ?: "no answer"
                        // Unauthenticated requests get 60 an hour per address, shared with anything
                        // else on that address; the limit resets within the hour.
                        status == 403 || status == 429 -> "HTTP $status, most likely GitHub's hourly limit - try again later"
                        status != 200 -> "HTTP $status"
                        else -> null
                    }
                    if (problem != null) {
                        AlpakaAddons.LOGGER.warn("Could not check for a newer release ({})", problem)
                        done(null, problem)
                        return@whenComplete
                    }
                    val release = newest(response!!.body(), current, jarSuffixes, preReleases)
                    if (release != null) latest = release
                    done(release, null)
                } catch (t: Throwable) {
                    AlpakaAddons.LOGGER.warn("Could not check for a newer release", t)
                    done(null, "GitHub's answer could not be read")
                }
            }
    }

    /**
     * The endings a release jar for this game can have, the best match first: the exact Minecraft
     * version, then the hotfixes before it, down to the major.minor.
     *
     * Release jars are named after the version they were built against (`-mc26.2.jar` or
     * `-mc26.4.1.jar`, see archiveVersion in build.gradle), while fabric.mod.json accepts every
     * later hotfix of it. Looking for the exact version only, a game on a hotfix such as 26.2.1
     * found no jar in any release and never heard of an update again.
     */
    internal fun jarSuffixes(minecraft: String): List<String> {
        val parts = minecraft.substringBefore('-').split('.')
        val majorMinor = parts.take(2).joinToString(".")
        val hotfix = (parts.getOrNull(2)?.toIntOrNull() ?: 0).coerceIn(0, 99)
        val earlier = (hotfix downTo 1).map { "-mc$majorMinor.$it.jar" }
        return (listOf("-mc$minecraft.jar") + earlier + "-mc$majorMinor.jar").distinct()
    }

    /**
     * The highest release above [current] with a jar ending in one of [jarSuffixes], or null if there
     * is none. Where a release has several, the first ending in [jarSuffixes] wins. Pre-releases are
     * only considered with [preReleases].
     */
    internal fun newest(body: String, current: ReleaseVersion, jarSuffixes: List<String>, preReleases: Boolean = false): Release? {
        var best: Release? = null
        var bestVersion = current
        for (element in JsonParser.parseString(body).asJsonArray) {
            val release = element.asJsonObject
            if (release.get("draft")?.asBoolean == true) continue
            val version = release.get("tag_name")?.asString?.removePrefix("v") ?: continue
            val parsed = ReleaseVersion.parse(version) ?: continue
            val preRelease = release.get("prerelease")?.asBoolean == true || parsed.isPreRelease
            if (preRelease && !preReleases) continue
            if (parsed <= bestVersion) continue
            val assets = release.getAsJsonArray("assets")?.map { it.asJsonObject } ?: continue
            val jar = jarSuffixes.firstNotNullOfOrNull { suffix ->
                assets.firstOrNull { it.get("name")?.asString?.endsWith(suffix) == true }
            } ?: continue
            best = Release(
                version,
                release.get("html_url")?.asString ?: continue,
                jar.get("name").asString,
                jar.get("browser_download_url")?.asString ?: continue,
                jar.get("size")?.asLong ?: 0L,
                sha256(jar.get("digest")),
            )
            bestVersion = parsed
        }
        return best
    }

    /** The hex of a `sha256:<hex>` digest, as GitHub lists it for each asset; null for anything else. */
    private fun sha256(digest: JsonElement?): String? {
        if (digest == null || !digest.isJsonPrimitive) return null
        val text = digest.asString.lowercase()
        if (!text.startsWith("sha256:")) return null
        return text.removePrefix("sha256:").takeIf { SHA256.matches(it) }
    }

    private fun announce(release: Release) {
        if (UpdateInstaller.isStaged(release.version)) {
            SlayerDropTracker.sendModMessage("§7Version §f${release.version}§7 is downloaded and installs when you close the game.")
            return
        }
        val line = Component.literal("§7Version §f${release.version}§7 is out (you have §f${ModVersion.mod().substringBefore('+')}§7). ")
            .append(Component.literal("[Release Page]").withStyle { style ->
                style.withColor(ChatFormatting.AQUA)
                    .withClickEvent(ClickEvent.OpenUrl(URI.create(release.url)))
                    .withHoverEvent(HoverEvent.ShowText(Component.literal(release.url)))
            })
        // Only offered where installing can work; otherwise a hint says why, so the button's absence is not a puzzle.
        val blocker = UpdateInstaller.blocker(release)
        if (blocker == null) {
            line.append(" ").append(Component.literal("[Install]").withStyle { style ->
                style.withColor(ChatFormatting.GREEN)
                    .withClickEvent(ClickEvent.Custom(UpdateInstaller.INSTALL, Optional.empty()))
                    .withHoverEvent(HoverEvent.ShowText(Component.literal("Asks first, then installs it when you close the game")))
            })
        }
        SlayerDropTracker.sendModMessage(line)
        if (blocker != null) SlayerDropTracker.sendModMessage("§8  $blocker.")
    }
}
