package net.alpaka.addons.features.deathrecap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.world.damagesource.DamageSource

/**
 * Death Recap: when the player dies on SkyBlock, a small card says why - the health over the last
 * ten seconds, the biggest hits, what the death line blames and which mobs were in sight.
 *
 * Every client tick the player's health goes into a [HealthHistory]: SkyBlock's own numbers from the
 * action bar while Hypixel sends them, vanilla's hearts otherwise, and what the game says about the
 * environment at that tick ([HitTag]). Hypixel's death line ([DeathLine]) turns the last seconds into
 * a [DeathRecap], which the card ([DeathRecapRenderer]) shows for a while and the key brings back,
 * the last [KEPT] deaths of the session one after another.
 *
 * Nothing runs while the feature is off, and outside SkyBlock only the key is listened to. The mobs
 * in sight are looked for only around a fight: every half second while the player was hurt in the
 * last ten seconds, and once more when the death line comes.
 */
object DeathRecapFeature {

    /** How many deaths the key can go back through. */
    const val KEPT = 5

    /** 12.8 seconds at 20 ticks a second: the window plus room for a slow tick rate. */
    private const val HISTORY_TICKS = 256

    /** How long the action bar's health counts as current; Hypixel sends one several times a second. */
    private const val BAR_FRESH_MS = 3_000L

    /** How often the mobs in sight are looked for during a fight, in ticks. */
    private const val SCAN_TICKS = 10

    /** How long after the last hit the player still counts as in a fight. */
    private const val FIGHT_MS = 10_000L

    /** A jump this far in one tick (squared, blocks) is a teleport, not a step. */
    private const val TELEPORT_SQ = 8.0 * 8.0

    /** How long before the death line a teleport means the world around has changed. */
    private const val TELEPORT_TAIL_MS = 1_500L

    /** A fall at least this deep is one when the player lands; vanilla's fall damage starts past 3. */
    private const val FALL_DEPTH = 3.5

    /** How long the card takes to fade in, and again to fade out. */
    const val FADE_MS = 260L

    @JvmField
    var KEY: KeyMapping? = null

    private val history = HealthHistory(HISTORY_TICKS)

    /** The session's last deaths, newest first. */
    private val recaps = ArrayDeque<DeathRecap>(KEPT)

    // The action bar's last health reading.
    private var barHealth = 0.0f
    private var barMax = 0.0f
    private var barAtMs = 0L

    // What the last tick saw, to tell what changed in this one.
    private var lastSource: DamageSource? = null
    private var lastHurtTime = 0
    private var lastFallDistance = 0.0
    private var lastOnGround = true
    private var lastX = Double.NaN
    private var lastY = 0.0
    private var lastZ = 0.0
    private var lastHurtAtMs = 0L
    private var teleportAtMs = 0L

    // The mobs in sight: the latest look, and the last one before the latest teleport.
    private var scanIn = 0
    private var scan: NearbyMobs.Scan = NearbyMobs.NONE
    private var scanBeforeTeleport: NearbyMobs.Scan = NearbyMobs.NONE

    // The card on screen.
    private var shown: DeathRecap? = null
    private var shownFromKey = false
    private var bornAtMs = 0L
    private var retireAtMs = 0L

    @JvmStatic
    fun register() {
        KEY = AlpakaKeyBinds.register(
            KeyMapping("key.alpaka.death_recap", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY)
        )
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> onMessage(message, overlay) }
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> onMessage(message, overlay) }
    }

    private fun enabled(): Boolean = AlpakaConfig.instance.deathRecapEnabled

    private fun onMessage(message: Component, overlay: Boolean) {
        if (!enabled()) return
        if (overlay) {
            // Several a second everywhere: only one with a heart is read any further.
            val text = message.string
            if (text.indexOf('❤') < 0) return
            val reading = ActionBarHealth.parse(SkyblockUtils.cleanColor(text)) ?: return
            barHealth = reading.health
            barMax = reading.max
            barAtMs = System.currentTimeMillis()
            return
        }
        val text = message.string
        if (text.indexOf('☠') < 0) return
        val line = DeathLine.parse(SkyblockUtils.cleanColor(text)) ?: return
        if (!SkyblockUtils.isOnSkyblock()) return
        onDeath(line, killerColor(message, line))
    }

    private fun tick(mc: Minecraft) {
        var pressed = false
        val key = KEY
        while (key != null && key.consumeClick()) pressed = true
        if (!enabled()) {
            if (history.size() > 0 || shown != null || recaps.isNotEmpty()) reset(forgetDeaths = true)
            return
        }
        if (pressed && mc.gui.screen() == null) onKey()

        val player = mc.player
        val level = mc.level
        if (player == null || level == null || !SkyblockUtils.isOnSkyblock()) return
        sample(player, level)
    }

    private fun sample(player: LocalPlayer, level: ClientLevel) {
        val now = System.currentTimeMillis()

        // A damage event brings a new DamageSource object; the hurt timer jumps back up with any hit.
        val source = player.getLastDamageSource()
        val newSource = source != null && source !== lastSource
        lastSource = source
        val hurt = newSource || player.hurtTime > lastHurtTime
        lastHurtTime = player.hurtTime
        if (hurt) lastHurtAtMs = now

        val tag = tagFor(player, level, if (newSource) source else null, hurt)
        lastFallDistance = player.fallDistance
        lastOnGround = player.onGround()

        if (!lastX.isNaN()) {
            val dx = player.x - lastX
            val dy = player.y - lastY
            val dz = player.z - lastZ
            if (dx * dx + dy * dy + dz * dz > TELEPORT_SQ) {
                teleportAtMs = now
                scanBeforeTeleport = scan
            }
        }
        lastX = player.x
        lastY = player.y
        lastZ = player.z

        val fromBar = barAtMs != 0L && now - barAtMs <= BAR_FRESH_MS
        if (fromBar) {
            history.add(now, barHealth, barMax, HealthHistory.SKYBLOCK, tag)
        } else {
            history.add(now, player.health, player.maxHealth, 0, tag)
        }

        if (AlpakaConfig.instance.deathRecapNearby && now - lastHurtAtMs <= FIGHT_MS && --scanIn <= 0) {
            scanIn = SCAN_TICKS
            scan = NearbyMobs.scan(level, player)
        }
    }

    /**
     * The tick's [HitTag]: the damage type of a damage event that came this tick, if it names an
     * environment; otherwise what the player was in. Lava, the void and a landing count on their
     * own; burning, drowning and freezing only on a tick the player was hurt, so an attack while
     * standing on fire is not filed under it unless the fire was what hurt.
     */
    private fun tagFor(player: LocalPlayer, level: ClientLevel, source: DamageSource?, hurt: Boolean): HitTag {
        if (source != null) {
            val path = source.typeHolder().unwrapKey().map { it.identifier().path }.orElse(null)
            val tag = HitTag.ofDamageType(path)
            if (tag != HitTag.NONE) return tag
        }
        if (player.y < level.minY) return HitTag.VOID
        if (player.isInLava) return HitTag.LAVA
        if (player.onGround() && !lastOnGround && lastFallDistance >= FALL_DEPTH) return HitTag.FALL
        if (!hurt) return HitTag.NONE
        if (player.isOnFire) return HitTag.FIRE
        if (player.isUnderWater && player.airSupply <= 0) return HitTag.DROWNING
        if (player.isFullyFrozen) return HitTag.FREEZING
        return HitTag.NONE
    }

    private fun onDeath(line: DeathLine, killerColor: Int) {
        val now = System.currentTimeMillis()
        val cfg = AlpakaConfig.instance
        val mobs: NearbyMobs.Scan? = if (cfg.deathRecapNearby) mobsAtDeath(now) else null
        val recap = DeathRecapBuilder.build(
            history.window(now - DeathRecapBuilder.WINDOW_MS, now), now, line, killerColor, fatalTag(), place(),
            mobs?.mobs, mobs?.more ?: 0,
        )
        recaps.addFirst(recap)
        while (recaps.size > KEPT) recaps.removeLast()
        // The next death starts from a clean history: the respawn's refill and whatever came before
        // this death are not part of it.
        history.clear()
        lastHurtAtMs = 0L
        scan = NearbyMobs.NONE
        scanBeforeTeleport = NearbyMobs.NONE
        if (cfg.deathRecapOnDeath) show(recap, fromKey = false)
    }

    /**
     * What the fatal hit's damage event said, if it came in this tick before the death line and no
     * sample has seen it yet. It is used up here, so the next sample does not count it as a new hit.
     */
    private fun fatalTag(): HitTag {
        val source = Minecraft.getInstance().player?.getLastDamageSource() ?: return HitTag.NONE
        if (source === lastSource) return HitTag.NONE
        lastSource = source
        val path = source.typeHolder().unwrapKey().map { it.identifier().path }.orElse(null)
        return HitTag.ofDamageType(path)
    }

    /**
     * The mobs in sight when the player died. Hypixel may move the player to spawn before the line
     * arrives; then the last look before that jump is the one that saw the fight. Otherwise a fresh
     * look now.
     */
    private fun mobsAtDeath(now: Long): NearbyMobs.Scan {
        if (teleportAtMs != 0L && now - teleportAtMs <= TELEPORT_TAIL_MS) return scanBeforeTeleport
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return scan
        val player = mc.player ?: return scan
        return NearbyMobs.scan(level, player)
    }

    /** The sidebar's location line, " ⏣ Glacite Tunnels" (or " ф ..." in the Rift), without its mark. */
    private fun place(): String? {
        for (line in SkyblockUtils.getSidebarLines()) {
            val mark = line.indexOfAny(charArrayOf('⏣', 'ф'))
            if (mark < 0) continue
            val name = line.substring(mark + 1).trim()
            if (name.isNotEmpty()) return name
        }
        return null
    }

    /**
     * The color Hypixel gave the killer's name in the line, for the card's title: Murderlover comes
     * in dark red, a Star Sentry in purple. Gray, white and no color at all are left to the card's
     * own colors. 0 when the line names nobody or the color can't be told.
     */
    private fun killerColor(message: Component, line: DeathLine): Int {
        val killer = line.killer ?: return 0
        val color = KillerColor.of(message, killer)
        if (color == null || color in PLAIN_COLORS) return 0
        return color or 0xFF000000.toInt()
    }

    /** Colors that say nothing about the killer: the line's own gray, and white. */
    private val PLAIN_COLORS = listOf(TextColor.GRAY, TextColor.DARK_GRAY, TextColor.WHITE).map { it.value }

    private fun onKey() {
        if (recaps.isEmpty()) {
            AlpakaNotifications.send("Death Recap", "No deaths yet this session.", sound = false)
            return
        }
        val now = System.currentTimeMillis()
        val current = shown
        if (current != null && now < retireAtMs - FADE_MS) {
            // Up already: back to the death before it, and away after the oldest.
            val next = recaps.indexOf(current) + 1
            if (next <= 0 || next >= recaps.size) retire(now) else show(recaps[next], fromKey = true)
        } else {
            show(recaps.first(), fromKey = true)
        }
    }

    private fun show(recap: DeathRecap, fromKey: Boolean) {
        val now = System.currentTimeMillis()
        val holdMs = (AlpakaConfig.instance.deathRecapSeconds.coerceIn(3.0f, 20.0f) * 1000.0f).toLong()
        // A card already up swaps its content where its fade stands, instead of fading in afresh.
        val progress = if (shown != null && now < retireAtMs) rawVisibility(now) else 0.0f
        shown = recap
        shownFromKey = fromKey
        bornAtMs = now - (progress * FADE_MS).toLong()
        retireAtMs = bornAtMs + FADE_MS + holdMs + FADE_MS
    }

    /** Starts the fade out now, unless it is already under way. */
    private fun retire(now: Long) {
        val soonest = now + FADE_MS
        if (retireAtMs > soonest) retireAtMs = soonest
    }

    /** How far in the card is, 0 to 1, before easing. */
    private fun rawVisibility(now: Long): Float {
        val sinceBorn = now - bornAtMs
        val untilGone = retireAtMs - now
        val fadeIn = if (sinceBorn >= FADE_MS) 1.0f else sinceBorn.coerceAtLeast(0L) / FADE_MS.toFloat()
        val fadeOut = if (untilGone >= FADE_MS) 1.0f else untilGone.coerceAtLeast(0L) / FADE_MS.toFloat()
        return minOf(fadeIn, fadeOut)
    }

    /** What the card shows now, or null while it is not up. */
    class Shown(
        @JvmField val recap: DeathRecap,
        /** Its place among the kept deaths, 0 the newest. */
        @JvmField val index: Int,
        @JvmField val count: Int,
        @JvmField val fromKey: Boolean,
        /** How far in it is, eased, 0 to 1. */
        @JvmField val visibility: Float,
    )

    @JvmStatic
    fun shown(now: Long): Shown? {
        val recap = shown ?: return null
        if (now >= retireAtMs) {
            shown = null
            return null
        }
        val index = recaps.indexOf(recap)
        if (index < 0) {
            shown = null
            return null
        }
        val raw = rawVisibility(now)
        return Shown(recap, index, recaps.size, shownFromKey, raw * raw * (3.0f - 2.0f * raw))
    }

    /** The newest death of the session, for the HUD editor's preview; null with none. */
    @JvmStatic
    fun latest(): DeathRecap? = recaps.firstOrNull()

    private fun reset(forgetDeaths: Boolean) {
        history.clear()
        barAtMs = 0L
        lastSource = null
        lastHurtTime = 0
        lastHurtAtMs = 0L
        teleportAtMs = 0L
        lastX = Double.NaN
        scan = NearbyMobs.NONE
        scanBeforeTeleport = NearbyMobs.NONE
        NearbyMobs.reset()
        shown = null
        if (forgetDeaths) recaps.clear()
    }

    /** For the screenshot tour: a death as the card shows it, from a made-up fight. */
    @JvmStatic
    fun devShow() {
        val recap = DeathRecapSample.recap(System.currentTimeMillis())
        recaps.addFirst(recap)
        while (recaps.size > KEPT) recaps.removeLast()
        show(recap, fromKey = false)
    }
}
