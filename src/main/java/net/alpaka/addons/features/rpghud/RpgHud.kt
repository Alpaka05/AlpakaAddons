package net.alpaka.addons.features.rpghud

import java.lang.ref.WeakReference
import kotlin.math.ceil
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.rpghud.ActionBarParser.Kind
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.network.chat.Component
import net.minecraft.tags.FluidTags
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.entity.LivingEntity

/**
 * The RPG HUD's state: what the action bar last said, the health and mana that follow from it, and
 * the lines for everything else in it.
 *
 * Hypixel's action bar is hidden while this is on, so every part of it has to end up somewhere:
 * health and mana in their bars, the parts the player asked not to see nowhere, and all the rest -
 * including text no pattern knows - as a line on the held item's card for as long as the action
 * bar holds it.
 * An overlay message that is not Hypixel's (the dismount hint, another mod's text) is kept apart as
 * a notice, so the next action bar a second later does not wipe it as it does in vanilla.
 */
object RpgHud {

    /** The bars' part of the block: as wide as the hotbar, the bars an inset inside it. */
    const val WIDTH = ClusterLayout.HOTBAR_WIDTH
    const val BAR_X = ClusterLayout.INSET
    const val BAR_WIDTH = WIDTH - 2 * BAR_X
    const val BAR_HEIGHT = 9
    /** The upper row of bars: experience on its left half, mana on its right. */
    const val TOP_Y = ClusterLayout.INSET
    const val BAR_GAP = 2
    const val HEALTH_Y = TOP_Y + BAR_HEIGHT + BAR_GAP
    /** Down to the lower bar's edge: what the bars take of a panel they share. */
    const val HEIGHT = HEALTH_Y + BAR_HEIGHT
    /** With an inset under the lower bar: the bars on a panel of their own. */
    const val PANEL_HEIGHT = HEIGHT + ClusterLayout.INSET
    /** Between the two halves of the upper row. */
    const val HALF_GAP = 2
    const val HALF_WIDTH = (BAR_WIDTH - HALF_GAP) / 2
    const val MANA_X = BAR_X + HALF_WIDTH + HALF_GAP

    /** The held item's name: vanilla draws its top this far above the bottom. */
    private const val VANILLA_NAME_TOP = 59
    /** The action bar: vanilla writes it on a line 68 above the bottom, its text reaching 4 higher. */
    private const val VANILLA_ACTION_BAR_TOP = 72
    /** A line of text and the air under it, measured up from what the line has to clear. */
    private const val LINE_CLEARANCE = 11

    /** A value the action bar has not confirmed for this long is drawn dimmed: it may be old. */
    const val STALE_MS = 2_500L
    /** Vanilla keeps an overlay message for 60 ticks; lines and notices live as long. */
    private const val MESSAGE_MS = 3_000L
    /** The mana number stays red at least this long after "NOT ENOUGH MANA". */
    const val DENY_MIN_MS = 1_200L
    const val DENY_SHAKE_MS = 250L

    private const val GOLD = 0xFFAA00
    private const val TEXT = 0xFFF2EBE4.toInt()
    private const val RED = 0xFFFF8A8A.toInt()
    private const val AIR = 0xFF8FDCFF.toInt()

    /**
     * One line on the held item's card.
     *
     * @property entry which message the line belongs to: one too long for the card is several lines
     * @property width how wide the line is written
     */
    class Line(val text: FormattedCharSequence, val color: Int, val entry: Int, val width: Int)

    private val healthModel = HealthModel()

    @JvmStatic val health: HealthModel get() = healthModel
    @JvmStatic var healthAtMs = 0L
        private set
    /** Hypixel colors the health gold while absorption is up, also below the maximum. */
    @JvmStatic var absorbing = false
        private set
    /** The Rift has no health in the action bar; the hearts are the real health there. */
    @JvmStatic var rift = false
        private set
    @JvmStatic var mana = -1
        private set
    @JvmStatic var maxMana = -1
        private set
    @JvmStatic var manaAtMs = 0L
        private set
    @JvmStatic var overflowMana = 0
        private set
    @JvmStatic var deniedSinceMs = 0L
        private set
    private var denied = false

    /** Set when a maximum changed; the renderer takes it and moves that fill without a trail. */
    @JvmStatic var healthSnap = false
    @JvmStatic var manaSnap = false

    private var reading: ActionBarParser.Reading? = null
    private var text: ActionBarText? = null
    private var readingAtMs = 0L
    private val routing = BarRouting()
    private var notice: Component? = null
    private var noticeAtMs = 0L

    private var airText: String? = null
    private var airLow = false
    private var mountText: String? = null

    private var level = WeakReference<Any?>(null)

    /** Whether vanilla's overlay hook has run: the action bar is only hidden once its text reaches us. */
    private var overlayHookSeen = false

    private val lines = ArrayList<Line>()
    private var linesDirty = true
    private var linesFont = -1
    private var linesSmooth = false
    private var linesOptions = 0
    private var linesWidth = -1
    private var entries = 0

    @JvmStatic
    fun register() {
        // Three events for one message; [BarRouting] says at which of them it is read and why.
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, overlay ->
            if (overlay && routing.allow(message)) onServerBar(message)
            true
        }
        ClientReceiveMessageEvents.GAME.register { message, overlay ->
            if (overlay && routing.game(message, if (active()) message.string else null)) onServerBar(message)
        }
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay ->
            if (overlay && routing.canceled(message)) onServerBar(message)
        }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
    }

    /** From the packet handler, around an overlay message the server sent. */
    @JvmStatic
    fun serverOverlay(inside: Boolean) = routing.serverPacket(inside)

    /** The dev screenshot tour only: its world stands in for SkyBlock, with action bars fed by hand. */
    @JvmStatic var demo = false

    @JvmStatic
    fun demoBar(message: Component) = onServerBar(message)

    /** On, on SkyBlock, in a game mode that has health at all. */
    @JvmStatic
    fun active(): Boolean {
        if (!AlpakaConfig.instance.rpgHudEnabled) return false
        val mc = Minecraft.getInstance()
        if (mc.player == null || mc.gameMode?.canHurtPlayer() != true) return false
        return demo || SkyblockUtils.isOnSkyblock()
    }

    @JvmStatic
    fun docked(): Boolean = AlpakaConfig.instance.rpgHudDocked

    /**
     * The bars' scale. Docked they are a part of the block around the hotbar, whose grid is the
     * hotbar's own and cannot be scaled; only bars placed freely take the HUD's scale.
     */
    @JvmStatic
    fun scale(): Float = if (docked()) 1f else AlpakaConfig.instance.rpgHudScale

    /** Vanilla's action bar line goes once its text demonstrably arrives here instead. */
    @JvmStatic
    fun hidesActionBar(): Boolean = overlayHookSeen && AlpakaConfig.instance.rpgHudHideActionBar && active()

    /** The held item's name stands on its card, so vanilla's line over the hotbar is not written. */
    @JvmStatic
    fun itemNameHidden(): Boolean = RpgCluster.showsHeldItem()

    /**
     * How far vanilla's line with the held item's name moves up, where it is still written: far
     * enough to clear the block, or 0 where it already does.
     */
    @JvmStatic
    fun itemNameLift(): Int {
        if (!active()) return 0
        return maxOf(0, RpgCluster.reach() + LINE_CLEARANCE - VANILLA_NAME_TOP)
    }

    /**
     * How far an action bar left on screen moves up. Next to vanilla's item name it stays the one
     * line above it that it is in vanilla; without that line it only has to clear the block.
     */
    @JvmStatic
    fun actionBarLift(): Int {
        if (!active()) return 0
        if (!itemNameHidden()) return itemNameLift()
        return maxOf(0, RpgCluster.reach() + LINE_CLEARANCE - VANILLA_ACTION_BAR_TOP)
    }

    /**
     * How far up from the screen's bottom everything under an Inventory HUD that peeks in reaches:
     * the block, and the lines vanilla still writes above it.
     */
    @JvmStatic
    fun stackTop(): Int {
        var top = RpgCluster.reach()
        if (!itemNameHidden()) top = maxOf(top, VANILLA_NAME_TOP + itemNameLift() + 2)
        if (!hidesActionBar()) top = maxOf(top, VANILLA_ACTION_BAR_TOP + actionBarLift() + 2)
        return top
    }

    /** Every overlay message vanilla is about to show, Hypixel's and client-side ones alike. */
    @JvmStatic
    fun onOverlayMessage(message: Component) {
        overlayHookSeen = true
        // With the action bar left on screen the message is already there to read.
        if (!hidesActionBar()) return
        val plain = message.string
        if (routing.isActionBar(message, plain)) return
        if (plain.isBlank()) {
            // An empty message clears the line, and so the notice it replaces.
            if (notice != null) {
                notice = null
                linesDirty = true
            }
            return
        }
        notice = message
        noticeAtMs = System.currentTimeMillis()
        linesDirty = true
    }

    private fun onServerBar(message: Component) {
        if (!active()) return
        // A warp's first action bar can come before the tick that notices the new world.
        checkWorld(Minecraft.getInstance())
        val now = System.currentTimeMillis()
        val flat = ActionBarText.of(message)
        val read = ActionBarParser.parse(flat.plain)
        text = flat
        reading = read
        readingAtMs = now
        linesDirty = true

        val newHealth = read.health
        val newMax = read.maxHealth
        if (newHealth != null && newMax != null && newMax > 0) {
            // The first value in a world is no gain or loss against whatever the bar stood at.
            if (!healthModel.known) healthSnap = true
            if (healthModel.onBar(newHealth, newMax)) healthSnap = true
            healthAtMs = now
            rift = false
            val part = read.first(Kind.HEALTH)
            absorbing = newHealth > newMax || (part != null && flat.colorAt(part.start) == GOLD)
        } else if (read.first(Kind.RIFT_TIME) != null) {
            rift = true
            absorbing = false
        }

        val newMana = read.mana
        val newMaxMana = read.maxMana
        if (newMana != null && newMaxMana != null && newMaxMana > 0) {
            if (maxMana != newMaxMana) manaSnap = true
            mana = newMana
            maxMana = newMaxMana
            manaAtMs = now
        }
        // Overflow is only known while the mana section says it; a held value would outlive it.
        overflowMana = (read.overflowMana ?: 0).coerceAtLeast(0)

        if (read.notEnoughMana && !denied) deniedSinceMs = now
        denied = read.notEnoughMana
    }

    private fun tick(mc: Minecraft) {
        val player = mc.player
        checkWorld(mc)
        if (player == null || !AlpakaConfig.instance.rpgHudEnabled) return

        val maxHealth = player.maxHealth
        if (maxHealth > 0f) healthModel.onShare((player.health / maxHealth).coerceIn(0f, 1f), absorbing)

        val now = System.currentTimeMillis()
        if (reading != null && now - readingAtMs > MESSAGE_MS) {
            reading = null
            text = null
            denied = false
            overflowMana = 0
            linesDirty = true
        }
        if (notice != null && now - noticeAtMs > MESSAGE_MS) {
            notice = null
            linesDirty = true
        }

        var air: String? = null
        var low = false
        if (player.isEyeInFluid(FluidTags.WATER) || player.airSupply < player.maxAirSupply) {
            val percent = (player.airSupply.coerceAtLeast(0) * 100) / player.maxAirSupply.coerceAtLeast(1)
            air = "Air $percent%"
            low = percent < 30
        }
        // Only what vanilla would draw hearts for: a seat built on an armor stand is no mount.
        val vehicle = (player.vehicle as? LivingEntity)?.takeIf { it.showVehicleHealth() }
        val mount = vehicle?.let { "Mount ${ceil(it.health).toInt()}/${ceil(it.maxHealth).toInt()}" }
        if (air != airText || low != airLow || mount != mountText) {
            airText = air
            airLow = low
            mountText = mount
            linesDirty = true
        }
    }

    private fun checkWorld(mc: Minecraft) {
        val world: Any? = mc.level
        if (world !== level.get()) {
            level = WeakReference(world)
            reset()
        }
    }

    /** A new world is a new server or island: nothing read before says anything about it. */
    private fun reset() {
        healthModel.reset()
        healthAtMs = 0L
        absorbing = false
        rift = false
        mana = -1
        maxMana = -1
        manaAtMs = 0L
        overflowMana = 0
        denied = false
        deniedSinceMs = 0L
        reading = null
        text = null
        notice = null
        routing.reset()
        linesDirty = true
    }

    /** Whether the mana number is red now: while the action bar says so, and a moment at least. */
    @JvmStatic
    fun manaDenied(now: Long): Boolean = denied || now - deniedSinceMs < DENY_MIN_MS

    /**
     * The lines for the held item's card, none wider than [width], brought up to date. They only
     * change with a new message, a tick's air or mount, the font or a setting, so a frame without
     * any of those reuses them.
     *
     * What stays while it applies comes first and what comes and goes after it, so a passing line
     * never moves a lasting one. An action bar left on screen says all of it itself; only the air
     * and the mount, which the bars' hidden vanilla parts would show, are lines then.
     */
    fun lines(font: Font, width: Int): List<Line> {
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.rpgHudSmoothFont)
        val replaced = hidesActionBar()
        val options = (if (cfg.rpgHudShowAbility) 1 else 0) or (if (cfg.rpgHudShowSkillXp) 2 else 0) or
            (if (cfg.rpgHudShowDefense) 4 else 0) or (if (cfg.ragnarockEnabled) 8 else 0) or (if (replaced) 16 else 0)
        val generation = AlpakaStyle.fontGeneration
        if (!linesDirty && generation == linesFont && smooth == linesSmooth && options == linesOptions && width == linesWidth) return lines
        linesDirty = false
        linesFont = generation
        linesSmooth = smooth
        linesOptions = options
        linesWidth = width
        lines.clear()
        entries = 0
        val passing = ArrayList<Line>()

        val read = reading
        val flat = text
        if (replaced && read != null && flat != null) {
            for (part in read.parts) {
                val whole by lazy(LazyThreadSafetyMode.NONE) { flat.slice(part.start, part.end) }
                when (part.kind) {
                    Kind.HEALTH -> {
                        val plus = part.text.indexOf('+')
                        if (read.healAmount != null && plus > 0) {
                            add(passing, font, flat.slice(part.start + plus, part.end), TEXT, smooth)
                        }
                    }
                    Kind.MANA -> {
                        val space = part.text.lastIndexOf(' ')
                        if (read.overflowMana != null && space > 0) {
                            add(passing, font, flat.slice(part.start + space + 1, part.end), TEXT, smooth)
                        }
                    }
                    Kind.DEFENSE -> if (cfg.rpgHudShowDefense) add(lines, font, whole, TEXT, smooth)
                    Kind.TRUE_DEFENSE, Kind.LOCATION -> Unit
                    // The Ragnarock countdown shows the cast itself and takes it out of the action
                    // bar; read before that happens, it would stand here a second time.
                    Kind.CASTING -> if (!cfg.ragnarockEnabled) add(lines, font, whole, TEXT, smooth)
                    Kind.NOT_ENOUGH_MANA -> add(passing, font, Component.literal("Not Enough Mana"), RED, smooth)
                    Kind.MANA_USE -> if (cfg.rpgHudShowAbility) add(passing, font, whole, TEXT, smooth)
                    Kind.SKILL_XP -> if (cfg.rpgHudShowSkillXp) add(passing, font, whole, TEXT, smooth)
                    Kind.ARMOR_STACK, Kind.VITALITY, Kind.TETHER, Kind.ALIGN, Kind.TICKERS,
                    Kind.RACE, Kind.RIFT_TIME, Kind.PRESSURE, Kind.TREASURE, Kind.SECRETS, Kind.DRILL_FUEL,
                    Kind.DPS, Kind.ARMADILLO, Kind.GECKO -> add(lines, font, whole, TEXT, smooth)
                    Kind.SKYBLOCK_XP, Kind.ESSENCE, Kind.UNKNOWN -> add(passing, font, whole, TEXT, smooth)
                }
            }
        }
        mountText?.let { add(lines, font, Component.literal(it), TEXT, smooth) }
        airText?.let { add(lines, font, Component.literal(it), if (airLow) RED else AIR, smooth) }
        notice?.let { add(passing, font, it, TEXT, smooth) }
        lines += passing
        return lines
    }

    /** Adds [text] as a line; one too long for the card is broken into several, so no text is cut off. */
    private fun add(to: MutableList<Line>, font: Font, text: Component, color: Int, smooth: Boolean) {
        val entry = entries++
        for (line in font.split(HudPanel.text(text, smooth), linesWidth)) to += Line(line, color, entry, font.width(line))
    }
}
