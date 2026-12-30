package net.alpaka.addons.features.slayer

import it.unimi.dsi.fastutil.ints.IntOpenHashSet
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.ragnarock.RagnarockFeature
import net.alpaka.addons.utils.EntityCache
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.world.entity.decoration.ArmorStand
import java.util.Optional

/**
 * A slayer miniboss's name, shown small under the crosshair the moment one spawns.
 *
 * Our own miniboss is announced in chat ("MINIBOSS! A Sven Alpha spawned!", before December 2026
 * "SLAYER MINI-BOSS Sven Alpha has spawned!"), which only the player who spawned it gets. Someone else's shows up only as
 * its name tag, so with [AlpakaConfig.minibossAlertOthers] the armor stands are watched as well, the
 * way SkyHanni and Skyblocker spot minibosses. Our own miniboss has a name tag too: a tag whose
 * chat line comes within [CLAIM_TICKS] is ours and is not announced twice.
 *
 * A name tag says nothing about when its mob spawned, so a miniboss counts as new only when its tag
 * first appears close by, at full health, and not in the first moments of a world, when every mob
 * around arrives at once. One walked up to mid-fight already appeared further out, or has lost health.
 */
object MinibossAlert {

    /**
     * Every slayer's minibosses, from Skyblocker's and SkyHanni's lists. "Follower Soul" and "Primal
     * Soul" came with Wolf Slayer Tier V in SkyBlock 0.28 (Skyblocker, 2026-12-07); the wiki does not
     * list them yet.
     */
    @JvmField
    val NAMES = listOf(
        // Revenant Horror
        "Revenant Sycophant", "Revenant Champion", "Deformed Revenant", "Atoned Champion", "Atoned Revenant",
        // Tarantula Broodfather
        "Tarantula Vermin", "Tarantula Beast", "Mutant Tarantula", "Primordial Jockey", "Primordial Viscount",
        // Sven Packmaster
        "Pack Enforcer", "Sven Follower", "Sven Alpha", "Follower Soul", "Primal Soul",
        // Voidgloom Seraph
        "Voidling Devotee", "Voidling Radical", "Voidcrazed Maniac",
        // Inferno Demonlord
        "Flare Demon", "Kindleheart Demon", "Burningsoul Demon",
    )

    /**
     * Our own spawn line, the current one ("MINIBOSS! A Kindleheart Demon spawned!") or the one
     * Hypixel used until December 2026. Missing the new one left only the name tag, which waits
     * [CLAIM_TICKS] for a line before it counts, so the alert came a second late.
     */
    private val SPAWN_MESSAGE = Regex("^(?:SLAYER MINI-BOSS (.+?) has spawned!|MINIBOSS! (?:An? )?(.+?) spawned!)$")

    /** A name tag's health, "45k/500k❤": two numbers that differ mean the mob has been hit. */
    private val HEALTH = Regex("([\\d.,]+[kKmMbB]?)/([\\d.,]+[kKmMbB]?)❤")

    /** How long the name stays; it goes at once, without fading. */
    private const val SHOWN_MS = 2000L

    /** Gap below the screen's middle, the same as the Ragnarock count's. */
    private const val BELOW_CROSSHAIR = 10

    /** How far the name moves down while the Ragnarock count sits in its place. */
    private const val BELOW_RAGNAROCK = 22

    /**
     * About one and a half times the normal text size: noticeable, but well below the Ragnarock
     * count's. Rounded in [render] so each pixel of the font covers whole screen pixels.
     */
    private const val SCALE = 1.5f

    /** Used when neither the chat line nor the name tag colours the name. */
    private const val FALLBACK_COLOR = 0xFFFF5555.toInt()

    /** A name tag closer than this when it first appears belongs to a miniboss that just spawned. */
    private const val NEARBY_BLOCKS = 20.0

    /** The first ticks of a world, while the mobs already standing around arrive, alert nothing. */
    private const val SETTLE_TICKS = 60

    /**
     * How far apart our chat line and our miniboss's name tag may arrive: the tag waits this long for
     * its line before it counts as someone else's, and a line claims a tag up to this long after it.
     */
    const val CLAIM_TICKS = 20

    private const val TAG_CACHE_LIMIT = 4096

    private class Shown(val name: String, val color: Int, val at: Long)

    private var shown: Shown? = null
    private var ticksInLevel = 0
    private val claims = Claims()

    /** The name object each tag was last read from, so an unchanged tag is not read again. */
    private val readTags = EntityCache<Component>()

    /** Tags already counted as a miniboss, announced or not; each is looked at once. */
    private val seenMinibosses = IntOpenHashSet()

    @JvmStatic
    fun register() {
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // The message filter may hide the line; it still says our miniboss is there.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message) }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
    }

    /** A new world or server: the tags of the last one mean nothing here. */
    @JvmStatic
    fun reset() {
        shown = null
        ticksInLevel = 0
        claims.clear()
        readTags.clear()
        seenMinibosses.clear()
    }

    private fun onChat(message: Component) {
        if (!AlpakaConfig.instance.minibossAlertEnabled || !SkyblockUtils.isOnSkyblock()) return
        val name = spawnedName(message.string) ?: return
        claims.own(name, ticksInLevel)
        show(name, colorOf(message, name))
    }

    /** The miniboss named in our own spawn line, or null for any other chat line. */
    @JvmStatic
    fun spawnedName(line: String): String? {
        val match = SPAWN_MESSAGE.find(SkyblockUtils.cleanColor(line).trim()) ?: return null
        val named = match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
        return NAMES.firstOrNull { named.contains(it) } ?: named
    }

    /** The miniboss a name tag names, or null. */
    @JvmStatic
    fun minibossIn(tag: String): String? = NAMES.firstOrNull { SkyblockUtils.containsIgnoringFormatting(tag, it) }

    /** Whether a name tag shows its mob unhurt; a tag without a "now/max" health reads as unhurt. */
    @JvmStatic
    fun atFullHealth(tag: String): Boolean {
        val match = HEALTH.find(SkyblockUtils.cleanColor(tag)) ?: return true
        return match.groupValues[1] == match.groupValues[2]
    }

    private fun tick(mc: Minecraft) {
        val level = mc.level
        val player = mc.player
        if (level == null || player == null) return
        ticksInLevel++
        val cfg = AlpakaConfig.instance
        if (!cfg.minibossAlertEnabled || !cfg.minibossAlertOthers || !SkyblockUtils.isOnSkyblock()) {
            claims.clear()
            return
        }
        if (readTags.size() >= TAG_CACHE_LIMIT) readTags.clear()
        if (seenMinibosses.size >= TAG_CACHE_LIMIT) seenMinibosses.clear()
        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand) continue
            val tag = entity.customName ?: continue
            val id = entity.id
            if (readTags.get(id) === tag) continue
            readTags.put(id, tag)
            if (seenMinibosses.contains(id)) continue
            val raw = tag.string
            val name = minibossIn(raw) ?: continue
            seenMinibosses.add(id)
            val fresh = ticksInLevel > SETTLE_TICKS
                    && entity.distanceToSqr(player) <= NEARBY_BLOCKS * NEARBY_BLOCKS
                    && atFullHealth(raw)
            if (fresh) claims.tag(name, colorOf(tag, name), ticksInLevel)
        }
        for (other in claims.othersDue(ticksInLevel)) show(other.name, other.color)
    }

    /** Shows [name] as if its miniboss had just spawned, for the screenshot tour. */
    @JvmStatic
    fun devShow(name: String, color: Int) = show(name, color)

    private fun show(name: String, color: Int) {
        shown = Shown(name, color, System.currentTimeMillis())
    }

    /**
     * The colour the name is written in inside [text], from the component styles or from colour
     * codes inside the text itself, as Hypixel uses both; [FALLBACK_COLOR] when it has none.
     */
    private fun colorOf(text: Component, name: String): Int {
        val plain = StringBuilder()
        val colors = ArrayList<Int>()
        text.visitWithoutResult({ style: Style, piece: String ->
            var color = style.color?.value
            var i = 0
            while (i < piece.length) {
                val c = piece[i]
                if (c == '§' && i + 1 < piece.length) {
                    val code = ChatFormatting.getByCode(piece[i + 1])
                    if (code == ChatFormatting.RESET) color = style.color?.value
                    else if (code != null) TextColor.fromLegacyFormat(code)?.let { color = it.value }
                    i += 2
                    continue
                }
                plain.append(c)
                colors.add(color ?: -1)
                i++
            }
            Optional.empty<net.minecraft.util.Unit>()
        }, Style.EMPTY)
        val at = plain.indexOf(name)
        val color = if (at >= 0) colors[at] else -1
        return if (color == -1) FALLBACK_COLOR else 0xFF000000.toInt() or color
    }

    @JvmStatic
    fun isShowing(): Boolean {
        val current = shown ?: return false
        return AlpakaConfig.instance.minibossAlertEnabled && System.currentTimeMillis() - current.at <= SHOWN_MS
    }

    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor) {
        val current = shown ?: return
        if (!AlpakaConfig.instance.minibossAlertEnabled) return
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden || mc.level == null || mc.player == null) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return
        val age = System.currentTimeMillis() - current.at
        if (age > SHOWN_MS) {
            shown = null
            return
        }
        val below = BELOW_CROSSHAIR + if (RagnarockFeature.isShowing()) BELOW_RAGNAROCK else 0
        // Minecraft's pixel font at 1.5 times its size is 4.5 screen pixels a font pixel at GUI
        // scale 3, so some came out 4 and some 5 wide. Rounded to whole screen pixels, from a
        // whole-pixel origin, every font pixel is the same size at any GUI scale.
        val guiScale = maxOf(1, mc.window.guiScale)
        val scale = maxOf(1, Math.round(SCALE * guiScale)) / guiScale.toFloat()
        graphics.pose().pushMatrix()
        graphics.pose().translate((graphics.guiWidth() / 2).toFloat(), (graphics.guiHeight() / 2 + below).toFloat())
        graphics.pose().scale(scale, scale)
        graphics.centeredText(mc.font, current.name, 0, 0, current.color)
        graphics.pose().popMatrix()
    }

    /**
     * Sorts the name tags that came up close by into our own minibosses and everyone else's. A tag
     * is ours when our chat line names the same miniboss up to [CLAIM_TICKS] before or after it.
     */
    class Claims {
        class Tag(val name: String, val color: Int, val tick: Int)

        private val waiting = ArrayList<Tag>()
        private val ownLines = ArrayList<Tag>()

        /** Our own spawn line arrived at [tick]: it takes a waiting tag of that name, or the next one. */
        fun own(name: String, tick: Int) {
            val waitingTag = waiting.firstOrNull { it.name == name }
            if (waitingTag != null) waiting.remove(waitingTag) else ownLines.add(Tag(name, 0, tick))
        }

        /** A fresh miniboss tag came up at [tick]. */
        fun tag(name: String, color: Int, tick: Int) {
            ownLines.removeIf { tick - it.tick > CLAIM_TICKS }
            val line = ownLines.firstOrNull { it.name == name }
            if (line != null) ownLines.remove(line) else waiting.add(Tag(name, color, tick))
        }

        /** The tags no line of ours claimed in time: someone else's minibosses. */
        fun othersDue(tick: Int): List<Tag> {
            ownLines.removeIf { tick - it.tick > CLAIM_TICKS }
            if (waiting.isEmpty()) return emptyList()
            val due = waiting.filter { tick - it.tick >= CLAIM_TICKS }
            waiting.removeAll(due.toSet())
            return due
        }

        fun clear() {
            waiting.clear()
            ownLines.clear()
        }
    }
}
