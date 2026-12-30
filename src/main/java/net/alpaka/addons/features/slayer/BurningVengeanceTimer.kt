package net.alpaka.addons.features.slayer

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.utils.ItemData
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.event.player.AttackEntityCallback
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Inventory

/**
 * When the Blaze daggers' Burning Vengeance goes off next, for the Blaze slayer HUD's "Vengeance" line.
 *
 * Measured on Hypixel with a fight log: a hit with a Firedust, Kindlebane or Pyrochaos Dagger starts
 * a six second clock, and hits during it do not restart it. When it runs out, the damage repeats
 * (Hypixel shows it as a damage number ending in ﬗ) if the boss's Hellion Shield switched attunement
 * in the meantime, and nothing happens if it did not. The next hit after that starts a new clock.
 * In three fights where the player stopped hitting right at the switch, the number came 6.05 to 6.25 s
 * after the first hit; the extra 0.1 s in [DURATION_MS] is that delay, so the line reaches zero as the
 * number appears.
 *
 * Only what the server already shows is read: our own attacks, the shield's name tag over our boss and
 * the damage numbers. Nothing is sent.
 */
object BurningVengeanceTimer {

    const val DURATION_MS = 6_100L

    /** The daggers with Burning Vengeance; starred ones carry a `STARRED_` prefix. */
    private val DAGGERS = setOf("FIREDUST_DAGGER", "BURSTFIRE_DAGGER", "HEARTFIRE_DAGGER")

    /** The Hellion Shield over a Blaze boss or demon: `ASHEN ♨8`. Its count is not needed. */
    private val SHIELD = Regex("^(ASHEN|SPIRIT|AURIC|CRYSTAL) ♨")

    /** How far from the boss its shield tag floats, in blocks; demons' tags are farther away. */
    private const val SHIELD_RADIUS = 4.5

    /** How far from the player a Burning Vengeance number is looked for, in blocks. */
    private const val PROC_RADIUS = 16.0

    /** How often the hotbar is checked for a dagger. */
    private const val HOTBAR_INTERVAL_TICKS = 10

    @JvmStatic
    fun isVengeanceDagger(id: String?): Boolean = id != null && id.removePrefix("STARRED_") in DAGGERS

    /** The clock itself, apart from the game so it can be tested. */
    class Clock {
        /** When the running clock started, or null while none runs. */
        var startedAtMs: Long? = null
            private set

        /** Whether the shield switched since the clock started, so the damage will repeat. */
        var switched = false
            private set

        private var shieldStand = -1
        private var shieldAttunement: String? = null

        fun onHit(nowMs: Long) {
            expire(nowMs)
            if (startedAtMs != null) return
            startedAtMs = nowMs
            switched = false
        }

        /** The shield tag over our boss: a new attunement on the same tag is a switch. */
        fun onShield(standId: Int, attunement: String) {
            if (standId == shieldStand && attunement != shieldAttunement && startedAtMs != null) switched = true
            shieldStand = standId
            shieldAttunement = attunement
        }

        /** A Burning Vengeance number appeared: the clock has run out, whatever it still said. */
        fun onProc() {
            startedAtMs = null
            switched = false
        }

        /** Milliseconds until the clock runs out, or null while none runs. */
        fun remainingMs(nowMs: Long): Long? {
            expire(nowMs)
            return startedAtMs?.let { DURATION_MS - (nowMs - it) }
        }

        private fun expire(nowMs: Long) {
            val started = startedAtMs ?: return
            if (nowMs - started >= DURATION_MS) onProc()
        }
    }

    private val clock = Clock()

    /** Whether a dagger with Burning Vengeance is in the hotbar; the line only shows then. */
    @JvmStatic
    var daggerInHotbar = false
        private set

    /** Damage number stands already seen, so a number is only counted once. */
    private val seenProcs = HashSet<Int>()
    private var ticks = 0

    @JvmStatic
    fun remainingMs(): Long? = clock.remainingMs(System.currentTimeMillis())

    @JvmStatic
    fun willRepeat(): Boolean = clock.switched

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        AttackEntityCallback.EVENT.register { player, _, hand, _, _ ->
            if (active() && player === Minecraft.getInstance().player
                    && isVengeanceDagger(ItemData.id(player.getItemInHand(hand)))) {
                clock.onHit(System.currentTimeMillis())
            }
            InteractionResult.PASS
        }
    }

    /** Only while the line can show: the Blaze slayer on the HUD, with the line switched on. */
    private fun active(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.slayerHudEnabled && cfg.slayerHudShowVengeance
            && SlayerQuestDetector.currentOrRecent() == SlayerType.BLAZE && SkyblockUtils.isOnSkyblock()
    }

    private fun tick(mc: Minecraft) {
        val player = mc.player
        val level = mc.level
        if (player == null || level == null || !active()) {
            daggerInHotbar = false
            clock.onProc()
            seenProcs.clear()
            return
        }
        if (++ticks % HOTBAR_INTERVAL_TICKS == 0) {
            daggerInHotbar = (0 until Inventory.getSelectionSize()).any { slot ->
                isVengeanceDagger(ItemData.id(player.inventory.getItem(slot)))
            }
        }
        if (!daggerInHotbar) {
            clock.onProc()
            return
        }
        // The shield is followed even while no clock runs, so a switch from before the hit that
        // starts one is already known and not taken for a switch during it.
        SlayerBossEntityTracker.bossMob(level)?.let { boss ->
            val shield = level.getEntitiesOfClass(ArmorStand::class.java, boss.boundingBox.inflate(SHIELD_RADIUS)) {
                it.hasCustomName()
            }.mapNotNull { stand ->
                val match = SHIELD.find(SkyblockUtils.cleanColor(stand.customName!!.string).trim()) ?: return@mapNotNull null
                stand to match.groupValues[1]
            }.minByOrNull { (stand, _) -> stand.distanceToSqr(boss) }
            shield?.let { (stand, attunement) -> clock.onShield(stand.id, attunement) }
        }
        if (clock.startedAtMs == null) return

        val stands = level.getEntitiesOfClass(ArmorStand::class.java, player.boundingBox.inflate(PROC_RADIUS)) {
            it.hasCustomName()
        }
        var proc = false
        for (stand in stands) {
            if (stand.id in seenProcs) continue
            if (stand.customName!!.string.contains('ﬗ')) {
                seenProcs.add(stand.id)
                proc = true
            }
        }
        seenProcs.retainAll(stands.mapTo(HashSet()) { it.id })
        if (proc) clock.onProc()
    }
}
