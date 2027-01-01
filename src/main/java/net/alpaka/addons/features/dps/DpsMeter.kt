package net.alpaka.addons.features.dps

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.damagetags.DamageTagFeature
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.slayer.SlayerTimer
import net.alpaka.addons.utils.AlpakaPrefix
import net.alpaka.addons.utils.ExpiringIds
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.event.player.AttackEntityCallback
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult

/**
 * The DPS meter: adds up Hypixel's damage numbers into fights and keeps what the HUD shows.
 *
 * A number is a young armor stand named like one, read by [DamageTagFeature], the reader the custom
 * damage tags and Only Show Crit Damage share. Whose numbers count is [DpsAttribution]'s rule: on
 * the mobs you hit or aimed at, or everything near you. A fight starts with the first number that
 * counts and ends once none has for the chosen time; then the HUD shows a summary of it.
 *
 * Only reads what the server sent: nothing is sent and nothing about the fight changes.
 */
object DpsMeter {

    /** A stand older than this when first seen is not a fresh number: the hit was before we looked. */
    private const val MAX_DETECT_AGE_TICKS = 20

    /** How long a stand's id is remembered after it was looked at, so it is never counted twice. */
    private const val SEEN_MEMORY_MS = 30_000L

    /**
     * How long a mob stays yours after your last hit on it or aim at it. Long enough for the fire,
     * poison and bleeding your hits leave on it to count, short enough that a mob you left behind
     * does not keep counting another player's hits.
     */
    private const val YOURS_FOR_MS = 8_000L

    /** How far your aim reaches when you use an item, for bows, wands and the like. */
    private const val AIM_RANGE = 40.0

    /** Another player this close during a fight marks it, as their hits on your mobs may count. */
    private const val OTHERS_RADIUS = 15.0

    /** A fight shorter than this is not written to the chat: a single mob's one or two hits. */
    const val MIN_CHAT_FIGHT_MS = 5_000L

    /** How long the summary takes to fade out at the end of its time. */
    const val SUMMARY_FADE_MS = 600L

    /** The fight going on, or null between fights. */
    @JvmStatic
    var fight: DpsFight? = null
        private set

    /** The last finished fight, which the summary shows. */
    @JvmStatic
    var lastFight: DpsFight? = null
        private set

    /** Until when the summary is shown. */
    private var summaryUntilMs = 0L

    private val seen = ExpiringIds()

    /** Your mobs: entity id to when you last hit or aimed at it. */
    private val yours = Int2LongOpenHashMap()

    /** Each of your mobs' box as last seen, for a number that comes in after the mob is gone. */
    private val yourBoxes = Int2ObjectOpenHashMap<AABB>()

    private var trackedLevel: ClientLevel? = null

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        // Only read: each returns PASS, so the click goes on exactly as without the meter.
        AttackEntityCallback.EVENT.register { player, _, _, entity, _ ->
            if (player === Minecraft.getInstance().player) markYours(entity, System.currentTimeMillis())
            InteractionResult.PASS
        }
        UseEntityCallback.EVENT.register { player, _, _, entity, _ ->
            if (player === Minecraft.getInstance().player) markYours(entity, System.currentTimeMillis())
            InteractionResult.PASS
        }
        UseItemCallback.EVENT.register { player, _, _ ->
            val self = Minecraft.getInstance().player
            if (player === self && self != null) markAimedAt(self, System.currentTimeMillis())
            InteractionResult.PASS
        }
    }

    /** Whether the meter is switched on and you are on SkyBlock, where Hypixel shows damage numbers. */
    private fun active(): Boolean = AlpakaConfig.instance.dpsMeterEnabled && SkyblockUtils.isOnSkyblock()

    /** Whether the summary of [lastFight] is up, and how strongly: 1 until it starts to fade, then down to 0. */
    @JvmStatic
    fun summaryOpacity(nowMs: Long): Float {
        if (lastFight == null || fight != null) return 0f
        val left = summaryUntilMs - nowMs
        if (left <= 0L) return 0f
        return if (left >= SUMMARY_FADE_MS) 1f else left.toFloat() / SUMMARY_FADE_MS
    }

    private fun markYours(entity: Entity, nowMs: Long) {
        if (!active() || !isMob(entity)) return
        yours.put(entity.id, nowMs)
        yourBoxes.put(entity.id, entity.boundingBox)
    }

    /**
     * The mob in your crosshair when you use an item, as far as a bow or a wand reaches and not
     * through blocks: a shot or a spell hits where you aim, and so do its numbers.
     */
    private fun markAimedAt(player: LocalPlayer, nowMs: Long) {
        if (!active()) return
        val hit = ProjectileUtil.getHitResultOnViewVector(player, ::isMob, AIM_RANGE)
        if (hit is EntityHitResult) markYours(hit.entity, nowMs)
    }

    /** A mob that can take damage: anything alive except armor stands, you and other real players. */
    private fun isMob(entity: Entity): Boolean {
        if (entity !is LivingEntity || entity is ArmorStand) return false
        if (entity === Minecraft.getInstance().player) return false
        return !isRealPlayer(entity)
    }

    /** Hypixel's NPCs and player-shaped mobs carry version 2 UUIDs; real players version 4. */
    private fun isRealPlayer(entity: Entity): Boolean = entity is Player && entity.uuid.version() == 4

    private fun tick(mc: Minecraft) {
        val now = System.currentTimeMillis()
        val level = mc.level
        if (level !== trackedLevel) {
            trackedLevel = level
            // Every warp is a new server: the fight ends where it was, and no mob id carries over.
            fight?.let { finish(it, now) }
            yours.clear()
            yourBoxes.clear()
            seen.clear()
        }
        if (!seen.isEmpty) seen.expire(now, SEEN_MEMORY_MS)

        val player = mc.player
        if (!active() || level == null || player == null) {
            // Switched off or left SkyBlock: nothing is kept for later.
            fight = null
            yours.clear()
            yourBoxes.clear()
            return
        }

        val cfg = AlpakaConfig.instance
        val running = fight
        if (running != null) {
            running.tick(now)
            if (running.isOver(now, cfg.dpsMeterFightEndSec.coerceIn(1, 60) * 1000L)) finish(running, now)
        }

        forgetOldMobs(level, now)
        scan(level, player, now)

        val current = fight
        if (current != null && !current.othersNear && cfg.dpsMeterCount == DpsAttribution.COUNT_YOUR_TARGETS) {
            current.othersNear = othersNear(level, player)
        }
    }

    /** Drops mobs you have not touched for a while and keeps the boxes of the rest up to date. */
    private fun forgetOldMobs(level: ClientLevel, nowMs: Long) {
        if (yours.isEmpty()) return
        val iterator = yours.int2LongEntrySet().fastIterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val id = entry.intKey
            if (nowMs - entry.longValue > YOURS_FOR_MS) {
                iterator.remove()
                yourBoxes.remove(id)
                continue
            }
            val entity = level.getEntity(id)
            if (entity != null) yourBoxes.put(id, entity.boundingBox)
        }
    }

    /** Looks at the numbers that appeared since the last tick, each once. */
    private fun scan(level: ClientLevel, player: LocalPlayer, nowMs: Long) {
        val cfg = AlpakaConfig.instance
        val aroundYou = cfg.dpsMeterCount == DpsAttribution.COUNT_AROUND_YOU
        val range = cfg.dpsMeterRange.coerceIn(1, 64).toDouble()
        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || entity.tickCount > MAX_DETECT_AGE_TICKS) continue
            if (seen.contains(entity.id)) continue
            val splash = DamageTagFeature.parseSplash(entity) ?: continue
            seen.add(entity.id, nowMs)
            val counts = if (aroundYou) {
                entity.distanceToSqr(player) <= range * range
            } else {
                !yours.isEmpty() && onYourMob(level, entity)
            }
            if (!counts) continue
            val amount = SplashDamage.amount(splash.number) ?: continue
            add(nowMs, amount, splash.crit)
        }
    }

    /** Whether the number on [stand] stands at one of your mobs rather than at another one. */
    private fun onYourMob(level: ClientLevel, stand: ArmorStand): Boolean {
        val reach = DpsAttribution.MOB_REACH + 2.0
        val area = AABB(stand.x - reach, stand.y - reach - 2.0, stand.z - reach, stand.x + reach, stand.y + reach, stand.z + reach)
        val mobs = ArrayList<DpsAttribution.Mob>()
        val present = level.getEntities(stand, area, ::isMob)
        for (entity in present) mobs.add(DpsAttribution.Mob(entity.boundingBox, yours.containsKey(entity.id)))
        // A mob that died to the hit may already be gone when its number comes in.
        val iterator = yourBoxes.int2ObjectEntrySet().fastIterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (level.getEntity(entry.intKey) == null && entry.value.intersects(area)) mobs.add(DpsAttribution.Mob(entry.value, true))
        }
        return DpsAttribution.onYourMob(stand.x, stand.y, stand.z, mobs)
    }

    private fun othersNear(level: ClientLevel, player: LocalPlayer): Boolean {
        for (other in level.players()) {
            if (other === player || other.isInvisible || other.isSpectator || !isRealPlayer(other)) continue
            if (other.distanceToSqr(player) <= OTHERS_RADIUS * OTHERS_RADIUS) return true
        }
        return false
    }

    private fun add(nowMs: Long, amount: Long, crit: Boolean) {
        val running = fight ?: DpsFight(nowMs, AlpakaConfig.instance.dpsMeterWindowSec.coerceIn(1, 10) * 1000L).also { fight = it }
        running.record(nowMs, amount, crit)
    }

    private fun finish(done: DpsFight, nowMs: Long) {
        fight = null
        if (done.hits == 0) return
        lastFight = done
        summaryUntilMs = nowMs + AlpakaConfig.instance.dpsMeterSummarySec.coerceIn(0, 60) * 1000L
        if (AlpakaConfig.instance.dpsMeterSummaryChat && done.durationMs() >= MIN_CHAT_FIGHT_MS) {
            AlpakaPrefix.send(Component.literal(chatSummary(done)))
        }
    }

    /** The fight in one chat line: "DPS 845k avg · 1.9M peak · 24.3M total in 28.7s". */
    @JvmStatic
    fun chatSummary(done: DpsFight): String {
        val around = AlpakaConfig.instance.dpsMeterCount == DpsAttribution.COUNT_AROUND_YOU
        val title = if (around) "DPS Around You" else "DPS"
        val note = if (!around && done.othersNear) " §8(others near)" else ""
        return "§6$title §f${Coins.compact(done.averageDps())} §7avg · §f${Coins.compact(done.peakDps())} §7peak · " +
            "§f${Coins.compact(done.total.toDouble())} §7total in §f${SlayerTimer.format(done.durationMs())}$note"
    }

    /** For the screenshot tour: a fight that runs or ends without hitting anything. */
    @JvmStatic
    fun devFeed(nowMs: Long, amount: Long, crit: Boolean) = add(nowMs, amount, crit)

    @JvmStatic
    fun devFinish(nowMs: Long) {
        fight?.let { finish(it, nowMs) }
    }
}
