package net.alpaka.addons.features.slayer

import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player

/**
 * Watches the slayer boss's own entity, so a fight can be timed over how long the boss was actually
 * alive rather than over what the sidebar says.
 *
 * This exists because the sidebar is not a clock. It flips to "Slay the boss!" around the spawn
 * being triggered rather than around the boss arriving, and back out of it after the boss is gone,
 * so a sidebar-timed fight carries seconds that were not fight. That padding is not constant either,
 * which is what makes the two numbers impossible to compare.
 *
 * SkyHanni measures the same fight from its damage indicator instead:
 *
 *  * Start - `DamageIndicatorManager.grabData` stamps `foundTime` when `MobEvent.Spawn` first hands
 *    it the boss, and `timeToKill` is `foundTime.passedSince()`.
 *  * End - `DataWatcherApi` turns every `LivingEntity.DATA_HEALTH_ID` sync into an
 *    `EntityHealthUpdateEvent`, and the manager posts the boss's death from `health <= 1`. Not from
 *    the entity leaving the world, which is a good deal later.
 *
 * Everyone quoting a slayer time quotes that number, which is why [SlayerTimer] measures a fight
 * this way rather than off the sidebar. There is no setting for it: the sidebar is kept only as the
 * fallback for a fight where the boss could not be watched, and picking the worse of the two
 * deliberately is not something worth offering.
 *
 * ### Finding the boss
 *
 * Hypixel stacks name tags above a slayer boss as invisible armour stands, and gives them the entity
 * ids straight after the boss's own. SkyHanni's `Mob` reads the same stack: the boss is id `N`, its
 * name tag `N + 1` (`MobUtils.getArmorStand`: "the corresponding ArmorStand for a mob has always the
 * ID + 1"), and the `Spawned by: <player>` line is `hologram2`, two further along again. Two real
 * samples, color-stripped, from SkyHanni's own captured test data:
 *
 * ```
 * ☠ Revenant Horror IV 1.5M❤
 * Spawned by: Alpaka05
 * ```
 *
 * The owner line is what makes this safe in a crowded slayer area: requiring it means another
 * player's boss standing next to ours is never picked up, and neither are the mobs farmed to summon
 * it - in the Graveyard those are named "Revenant Horror" as well, only with a `[Lv5]` prefix and no
 * owner above them.
 *
 * Nothing here is scanned or probed. These are entities the server sent this client so it can draw
 * them, read only while a slayer quest the sidebar already shows is running.
 */
object SlayerBossEntityTracker {

    /**
     * How far from the player a boss name tag may sit and still be picked up, in blocks.
     *
     * Only has to reach far enough to catch the boss *arriving*, which every slayer does right on
     * top of the player who summoned it - after that the boss is followed by entity id, so a
     * Voidgloom Seraph teleporting across its arena is not this radius's problem.
     *
     * Kept deliberately tight because the search box grows with the cube of it, and because what the
     * box fills up with in a slayer area is floating damage numbers: every one is a named armour
     * stand this search has to read a name off. Halving this from the 24 it started at cuts the
     * volume, and so that reading, to an eighth.
     */
    private const val SEARCH_RADIUS = 12.0

    /**
     * How far the boss's name tag may sit from the owner line that vouches for it, squared.
     *
     * Wide enough for the whole stack: the owner line is not the tag directly above the name, it is
     * `hologram2` - two stands further up again - so the two ends of the stack are several name-tag
     * heights apart. Widening this is safe because the nearest pairing wins rather than the first.
     */
    private const val OWNER_RADIUS_SQ = 16.0

    /**
     * How far a boss name tag may sit from the player to be accepted without an owner line at all.
     *
     * The fallback for the case where the owner stack cannot be paired up. Deliberately far shorter
     * than [SEARCH_RADIUS], and only ever used while the sidebar itself says a boss fight of ours is
     * in progress, so what it accepts is a boss that exists, is ours, and is standing next to us.
     */
    private const val UNOWNED_RADIUS_SQ = 100.0

    /** The line Hypixel used to put above a mob that a player summoned: "Spawned by: <player>". */
    private const val OWNER_MARKER = "Spawned by:"

    /**
     * The end of the line Hypixel puts there since its update of 2026-10-28: "<player>'s SLAYER BOSS",
     * or "<player>' SLAYER BOSS" for a name that ends in an s. It sits over the Blaze slayer's demons
     * as well, not only over the boss.
     */
    private const val OWNER_SUFFIX = " SLAYER BOSS"

    /** The heart Hypixel ends a mob name tag's health figure with. */
    private const val HEALTH_MARKER = "❤"

    /**
     * What a Voidgloom Seraph's tag shows instead of health during a shield phase: "N Hits". A fight
     * that opened in one was not picked up until the shield broke, which shortened its time.
     */
    private const val HITS_MARKER = " Hit"

    /**
     * How far below its name tag the boss itself may be, squared.
     *
     * Only a fallback distance: the mob is normally resolved by entity id, and this is used when
     * that fails. A name tag floats a block or two over its mob's head.
     */
    private const val MOB_RADIUS = 4.0
    private const val MOB_RADIUS_SQ = MOB_RADIUS * MOB_RADIUS

    /**
     * The health at or below which the boss counts as dead.
     *
     * One rather than zero, to the letter of what SkyHanni does: `DamageIndicatorManager` posts its
     * `DamageIndicatorDeathEvent` from `event.health <= 1`.
     */
    private const val DEAD_HEALTH = 1.0f

    /**
     * How long after a fight ends a name tag is ignored, in milliseconds.
     *
     * A dead boss's name tag outlives its death by about a second - the death is read off the health
     * sync, the entity is removed later - so without this the corpse of the boss just killed would
     * be picked up as the next one and stamp a spawn time onto a fight that has not started.
     */
    private const val REACQUIRE_COOLDOWN_MS = 3_000L

    /** One client tick, for turning an entity's age into a time. */
    private const val MS_PER_TICK = 50L

    /** The slayer whose boss is being watched, or null while no quest is running. */
    private var watching: SlayerType? = null

    /** Entity id of the name tag currently taken to be the boss's, or -1 when none is. */
    private var trackedId = -1

    /** Entity id of the boss itself, resolved from its name tag, or -1 when it is not known. */
    private var trackedMobId = -1

    /**
     * Whether the boss has been seen above [DEAD_HEALTH] since it was picked up.
     *
     * Needed because a freshly spawned entity's health reads 0 until the server's first sync for it
     * arrives, and taking that for a kill would end the fight on the tick it started.
     */
    private var sawAlive = false

    /** Wall clock before which a name tag is not accepted. See [REACQUIRE_COOLDOWN_MS]. */
    private var acceptFromMs = 0L

    /**
     * When the boss entity reached this client, or null while it has not been seen.
     *
     * Worked out from the entity's age rather than from the moment the search found it. The
     * difference matters after [reset]: a boss that was already up - the fight carried on after the
     * sidebar briefly dropped the quest, say - is picked up again seconds into its life, and stamping
     * that moment as its arrival made the rest of the fight look like a whole one, short enough to
     * stand as a personal best. Its age says it was there all along.
     *
     * Set once per boss and never moved afterwards. That is deliberate: Tarantula Broodfather V
     * splits into a "Conjoined Brood" partway through, which is a different entity with a different
     * name tag, and SkyHanni carries the original spawn time across that same transition rather than
     * restarting the clock on the second half of one fight.
     */
    var spawnedAtMs: Long? = null
        private set

    /**
     * When the boss died, or null while it is still up.
     *
     * Taken from its health reaching [DEAD_HEALTH], which is the moment SkyHanni stops its own
     * clock. The entity vanishing counts too, as a fallback for a boss despawned outright, and is
     * cleared again if a matching boss turns up afterwards - both for the Tarantula split above and
     * because the other way to lose a boss is to have walked out of range of it.
     */
    private var diedAtMs: Long? = null

    /**
     * Whether [diedAtMs] comes from the boss's health reaching [DEAD_HEALTH], rather than from the
     * entity merely going missing.
     *
     * Only a health death proves the boss died. A missing entity is just as often a boss that
     * teleported out of range or was never resolved properly, so it can end a fight on the clock
     * but cannot vouch for that fight as a personal best.
     */
    private var diedByHealth = false

    /** The boss's death as this tracker saw it: when, and whether its health said so. */
    class Death(val atMs: Long, val byHealth: Boolean)

    /** Whether a boss is being followed right now, for the diagnostics command. */
    val isTracking: Boolean get() = trackedId != -1

    /** Whether the boss behind the name tag was resolved, for the diagnostics command. */
    val hasMob: Boolean get() = trackedMobId != -1

    /** The boss itself while it is being followed and alive, for [AlphaChiefSolver] and [BurningVengeanceLog]. */
    fun bossMob(level: ClientLevel): LivingEntity? {
        if (trackedMobId == -1 || diedAtMs != null) return null
        return (level.getEntity(trackedMobId) as? LivingEntity)?.takeIf { !it.isRemoved }
    }

    /** The boss's name tag while the boss is being followed and alive, for [AlphaChiefSolver]. */
    fun bossNameTag(level: ClientLevel): ArmorStand? {
        if (trackedId == -1 || diedAtMs != null) return null
        return (level.getEntity(trackedId) as? ArmorStand)?.takeIf { !it.isRemoved }
    }

    /**
     * The boss's death, or null when none was seen, and forgets the boss for the next one.
     *
     * One call for both on purpose: the death has to be read before [reset] clears it. Reading it
     * after the reset is how every fight lost its death, ended on the sidebar's kill instead and
     * could not be vouched for by the boss's health.
     */
    fun takeDeath(): Death? {
        val death = diedAtMs?.let { Death(it, diedByHealth) }
        reset()
        return death
    }

    /** For tests: a death as [tick] would record it. */
    internal fun dieForTest(atMs: Long, byHealth: Boolean) {
        diedAtMs = atMs
        diedByHealth = byHealth
    }

    /**
     * Forgets the current boss, for a kill, a cancelled quest or a world change.
     *
     * Holds the search off for [REACQUIRE_COOLDOWN_MS] so that the boss just killed cannot be picked
     * straight back up as the next one.
     */
    fun reset() {
        watching = null
        trackedId = -1
        trackedMobId = -1
        sawAlive = false
        spawnedAtMs = null
        diedAtMs = null
        diedByHealth = false
        acceptFromMs = System.currentTimeMillis() + REACQUIRE_COOLDOWN_MS
    }

    /**
     * Called once per client tick while a slayer quest is up.
     *
     * Costs two entity lookups by id for as long as the boss is where it was left, which is nearly
     * all of a fight. Only while there is no boss in hand does it fall through to the box search
     * below, and only then while the sidebar says a boss fight is on.
     *
     * @param quest the slayer whose quest is running.
     * @param inBossFight whether the sidebar says the boss itself is up. Gates the search entirely,
     *   and unlocks the ownerless fallback in [findBossNameTag].
     */
    fun tick(quest: SlayerType, inBossFight: Boolean) {
        watching = quest

        val level = Minecraft.getInstance().level ?: return

        if (trackedId != -1) {
            val tag = level.getEntity(trackedId)
            val mob = if (trackedMobId == -1) null else level.getEntity(trackedMobId) as? LivingEntity

            // Not mob.isAlive, which is also false at a health of 0: a sync straight to 0 would
            // read as the entity going missing rather than as the boss dying.
            if (mob != null && !mob.isRemoved) {
                if (mob.health > DEAD_HEALTH) {
                    // The only place a recorded death is taken back. Seeing the boss standing there
                    // above the threshold is proof it is not dead; nothing else is, and an earlier
                    // version clearing it on a merely missing entity is what swallowed every death.
                    sawAlive = true
                    diedAtMs = null
                    diedByHealth = false
                    return
                }
                // At or below the threshold. Only a kill once the boss has been seen alive; before
                // that it is the entity's health simply not having synced yet.
                if (!sawAlive) return
                if (diedAtMs == null || !diedByHealth) {
                    diedAtMs = System.currentTimeMillis()
                    diedByHealth = true
                }
                return
            }

            if (trackedMobId == -1 && tag != null && tag.isAlive) {
                // A name tag with nothing resolved behind it yet. Keep trying rather than reading
                // the missing mob as a death - it has not been seen alive, so there is no death.
                retryMobResolution(level)
                return
            }

            // The boss was there and is not any more. Its removal is the death, a little later than
            // the health sync would have been but the same event.
            if (diedAtMs == null) diedAtMs = System.currentTimeMillis()
        }

        // Searching costs a box query plus a name read per named armour stand inside it, and in a
        // slayer area nearly every one of those is a floating damage number. Confining it to the
        // window where a boss can actually exist keeps that off the grind, which is both the longer
        // phase and the one with a whole pack of mobs throwing damage tags.
        //
        // It used to run through the grind as well, to catch a boss that reached the world before
        // the scoreboard caught up. Measurement since says the scoreboard leads: an Inferno
        // Demonlord turned up 0.45s *after* "Slay the boss!" appeared. So that bought nothing and
        // was paid for continuously.
        if (!inBossFight) return

        val found = findBossNameTag(quest) ?: return
        if (found.id == trackedId) return
        if (System.currentTimeMillis() < acceptFromMs) return

        trackedId = found.id
        val mob = resolveMob(found)
        trackedMobId = mob?.id ?: -1
        sawAlive = false
        diedAtMs = null
        diedByHealth = false
        if (spawnedAtMs == null) spawnedAtMs = arrivedAtMs(found, mob)
    }

    /**
     * When the boss reached this client, from how many client ticks its entities have existed.
     *
     * The older of the name tag and the mob counts, so that a tag Hypixel replaced mid-fight does
     * not make the boss look newer than it is. Client ticks rather than server ticks, so a lagging
     * client counts too few and places the arrival a little late - but never later than the moment
     * the boss was found, which is what this used to stamp.
     */
    private fun arrivedAtMs(tag: ArmorStand, mob: LivingEntity?): Long {
        val ticks = maxOf(tag.tickCount, mob?.tickCount ?: 0)
        return System.currentTimeMillis() - ticks * MS_PER_TICK
    }

    /** Tries once more to put a mob behind the tracked name tag. True when one was found. */
    private fun retryMobResolution(level: ClientLevel): Boolean {
        val tag = level.getEntity(trackedId) as? ArmorStand ?: return false
        val mob = resolveMob(tag) ?: return false
        trackedMobId = mob.id
        return true
    }

    /**
     * The mob a boss name tag belongs to, or null when it cannot be pinned down.
     *
     * Hypixel gives a mob's name tag the entity id straight after the mob's own, the assumption
     * SkyHanni's `MobUtils.getArmorStand` is built on. Falling back to the nearest mob underneath
     * covers the exceptions that comment admits to.
     */
    private fun resolveMob(tag: ArmorStand): LivingEntity? {
        val level = Minecraft.getInstance().level ?: return null

        val byId = level.getEntity(tag.id - 1)
        if (byId is LivingEntity && byId !is ArmorStand) return byId

        var best: LivingEntity? = null
        var bestDistance = MOB_RADIUS_SQ
        for (candidate in level.getEntitiesOfClass(
            LivingEntity::class.java,
            tag.boundingBox.inflate(MOB_RADIUS),
        ) { it !is ArmorStand && it !is Player }) {
            val distance = candidate.distanceToSqr(tag)
            if (distance <= bestDistance) {
                bestDistance = distance
                best = candidate
            }
        }
        return best
    }

    /**
     * The name tag of this player's own boss of the given slayer, or null if it is not in the world.
     *
     * Both kinds of tag have to be in hand before either can be judged, and they come back in no
     * particular order, so the list is walked once to sort them and the pairing is done afterwards.
     */
    private fun findBossNameTag(type: SlayerType): ArmorStand? {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return null
        val player = mc.player ?: return null
        val playerName = player.gameProfile?.name ?: return null

        val stands = level.getEntitiesOfClass(
            ArmorStand::class.java,
            player.boundingBox.inflate(SEARCH_RADIUS),
        ) { it.hasCustomName() }
        if (stands.isEmpty()) return null

        val owned = ArrayList<ArmorStand>(2)
        val foreign = ArrayList<ArmorStand>(2)
        val candidates = ArrayList<ArmorStand>(2)

        for (stand in stands) {
            val raw = stand.customName?.string ?: continue

            // Sorted on the raw name, before anything is stripped. Nearly every named armour stand
            // in a slayer area is a floating damage number, and stripping each of those per tick
            // just to find out it is a damage number would be the whole cost of this search. Both
            // markers survive Hypixel's habit of dropping formatting codes mid-word this way.
            val owner = ownerLine(raw, playerName)
            if (owner != null) {
                if (owner) owned.add(stand) else foreign.add(stand)
            } else if (SkyblockUtils.containsIgnoringFormatting(raw, HEALTH_MARKER)
                || (type == SlayerType.ENDERMAN && SkyblockUtils.containsIgnoringFormatting(raw, HITS_MARKER))
            ) {
                if (isBossNameTag(SkyblockUtils.cleanColor(raw), type)) candidates.add(stand)
            }
        }
        if (candidates.isEmpty()) return null

        if (owned.isNotEmpty()) {
            // The nearest pairing, not the first that is close enough. A trash mob pressed against
            // the boss can have its own tag inside the radius; the boss's tag is always the closer.
            var best: ArmorStand? = null
            var bestDistance = OWNER_RADIUS_SQ
            for (candidate in candidates) {
                for (owner in owned) {
                    val distance = owner.distanceToSqr(candidate)
                    if (distance <= bestDistance) {
                        bestDistance = distance
                        best = candidate
                    }
                }
            }
            if (best != null) return best
        }

        // No owner line could be paired up. The caller only searches while the sidebar says a boss
        // fight of ours is under way, so a boss of ours certainly exists - and then the nearest one
        // standing next to us is it. Without this the whole feature would go quiet on any layout
        // change to Hypixel's name tag stack, which is exactly what it must not do silently.
        var nearest: ArmorStand? = null
        var nearestDistance = UNOWNED_RADIUS_SQ
        for (candidate in candidates) {
            // A boss with somebody else's "Spawned by" line over it is theirs, however close.
            if (foreign.any { it.distanceToSqr(candidate) <= OWNER_RADIUS_SQ }) continue
            val distance = player.distanceToSqr(candidate)
            if (distance <= nearestDistance) {
                nearestDistance = distance
                nearest = candidate
            }
        }
        return nearest
    }

    /**
     * Whether a raw name tag is an owner line, and whose: true when it names [playerName], false when
     * it names somebody else, null when it is no owner line at all. Reads the current
     * "<player>'s SLAYER BOSS" ("<player>' SLAYER BOSS" after an s), and with [legacy] the old "Spawned by: <player>" as well.
     *
     * Without [legacy] only a slayer boss's line counts: Hypixel still writes "Spawned by:" over
     * other mobs a player summons, such as the Great Spook's Primal Fear.
     *
     * Checked on the raw name first, before anything is stripped; see [findBossNameTag].
     */
    @JvmStatic
    @JvmOverloads
    fun ownerLine(raw: String, playerName: String, legacy: Boolean = true): Boolean? {
        if (SkyblockUtils.containsIgnoringFormatting(raw, OWNER_SUFFIX)) {
            val name = SkyblockUtils.cleanColor(raw)
            val owner = name.substring(0, name.indexOf(OWNER_SUFFIX).coerceAtLeast(0))
            // No Minecraft name holds an apostrophe, so what is in front of the last one is the name.
            if (owner.endsWith("'s")) return namesPlayer(owner.dropLast(2), playerName)
            if (owner.endsWith("'")) return namesPlayer(owner.dropLast(1), playerName)
        }
        if (legacy && SkyblockUtils.containsIgnoringFormatting(raw, OWNER_MARKER)) {
            val name = SkyblockUtils.cleanColor(raw)
            val at = name.indexOf(OWNER_MARKER)
            return at >= 0 && namesPlayer(name.substring(at + OWNER_MARKER.length), playerName)
        }
        return null
    }

    /**
     * Whether the text next to the owner marker names this player.
     *
     * Compared token by token rather than by [String.contains] so that a rank prefix in front of the
     * name is tolerated while another player whose name merely contains ours is not.
     */
    private fun namesPlayer(remainder: String, playerName: String): Boolean {
        for (token in remainder.trim().split(' ')) {
            if (token == playerName) return true
        }
        return false
    }

    /**
     * Whether a color-stripped mob name tag is this slayer's boss.
     *
     * Only reached for names the caller has already found a health figure in, which is what
     * separates a mob's name tag from the holograms Hypixel scatters around an area. What is left to
     * rule out is the mobs farmed to summon the boss, which in the Graveyard are named "Revenant
     * Horror" as well. Bosses carry a level too since Hypixel's name tag change, so that is now
     * left to [SlayerBossNameTag]: the skull and the roman tier.
     */
    private fun isBossNameTag(name: String, type: SlayerType): Boolean =
        SlayerBossNameTag.isBoss(name, type.bossNames)
}
