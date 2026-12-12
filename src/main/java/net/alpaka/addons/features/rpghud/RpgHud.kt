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
 * the chips for everything else in it.
 *
 * Hypixel's action bar is hidden while this is on, so every part of it has to end up somewhere:
 * health and mana in their bars, the parts the player asked not to see nowhere, and all the rest -
 * including text no pattern knows - as a chip over the bars for as long as the action bar holds it.
 * An overlay message that is not Hypixel's (the dismount hint, another mod's text) is kept apart as
 * a notice, so the next action bar a second later does not wipe it as it does in vanilla.
 */
object RpgHud {

    const val WIDTH = 182
    const val CHIP_HEIGHT = 11
    const val CHIP_GAP = 2
    const val CHIP_PAD = 4
    const val ROW_GAP = 2
    /** The upper row of bars: experience on its left half, mana on its right. */
    const val TOP_HEIGHT = 10
    const val TOP_Y = CHIP_HEIGHT + ROW_GAP
    const val BAR_GAP = 1
    const val HEALTH_HEIGHT = 11
    const val HEALTH_Y = TOP_Y + TOP_HEIGHT + BAR_GAP
    const val HEIGHT = HEALTH_Y + HEALTH_HEIGHT
    /** Between the two halves of the upper row. */
    const val HALF_GAP = 2
    const val HALF_WIDTH = (WIDTH - HALF_GAP) / 2
    const val MANA_X = HALF_WIDTH + HALF_GAP

    /** From one chip row to the next. */
    const val CHIP_ROW = CHIP_HEIGHT + CHIP_GAP

    /** The held item's name: vanilla draws its top this far above the bottom. */
    private const val VANILLA_NAME_TOP = 59
    /** The action bar: vanilla writes it on a line 68 above the bottom, its text reaching 4 higher. */
    private const val VANILLA_ACTION_BAR_TOP = 72
    /** A line of text stands this far below the top of the chip row it is written in. */
    private const val TEXT_IN_ROW = 2
    /** The name's line and a little air, measured up from what it has to clear. */
    private const val NAME_CLEARANCE = 13

    /** A value the action bar has not confirmed for this long is drawn dimmed: it may be old. */
    const val STALE_MS = 2_500L
    /** Vanilla keeps an overlay message for 60 ticks; chips and notices live as long. */
    private const val MESSAGE_MS = 3_000L
    /** The mana number stays red at least this long after "NOT ENOUGH MANA". */
    const val DENY_MIN_MS = 1_200L
    const val DENY_SHAKE_MS = 250L

    private const val GOLD = 0xFFAA00
    private const val TEXT = 0xFFF2EBE4.toInt()
    private const val RED = 0xFFFF8A8A.toInt()
    private const val AIR = 0xFF8FDCFF.toInt()

    /** One pill over the bars; [x] and [row] are where [ChipLayout] put it. */
    class Chip(val text: FormattedCharSequence, val width: Int, val color: Int) {
        var x = 0
        var row = 0
    }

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

    /** How many chip rows the chips need above the first; the item name makes room for them. */
    @JvmStatic var overflowRows = 0
        private set

    val left = ArrayList<Chip>()
    val center = ArrayList<Chip>()
    /** From the right edge inward. */
    val right = ArrayList<Chip>()
    private var chipsDirty = true
    private var chipsFont = -1
    private var chipsSmooth = false
    private var chipsOptions = 0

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

    /** Docked, the Health bar ends this far above the screen's bottom: on the block's panel. */
    @JvmStatic
    fun dockBottom(): Int {
        val bars = RpgCluster.layout().bars
        return Minecraft.getInstance().window.guiScaledHeight - bars.y1
    }

    /** Vanilla's action bar line goes once its text demonstrably arrives here instead. */
    @JvmStatic
    fun hidesActionBar(): Boolean = overlayHookSeen && AlpakaConfig.instance.rpgHudHideActionBar && active()

    /**
     * How far the held item's name moves up, or 0 where it stays. Over docked bars its line is the
     * chip row above the first one, and it stands in that row where a chip's text would. With the
     * bars placed freely it only has to clear the block's panel.
     */
    @JvmStatic
    fun itemNameLift(): Int {
        if (!active()) return 0
        if (docked()) return rowsTop(1) - TEXT_IN_ROW - VANILLA_NAME_TOP
        val panel = RpgCluster.layout().panel ?: return 0
        val top = Minecraft.getInstance().window.guiScaledHeight - panel.y0
        return maxOf(0, top + NAME_CLEARANCE - VANILLA_NAME_TOP)
    }

    /**
     * How far an action bar left on screen moves up. It stays the one line above the name that it
     * is in vanilla, until the chips need that line too: then it stands above their topmost row.
     */
    @JvmStatic
    fun actionBarLift(): Int {
        val lift = itemNameLift()
        return if (active() && docked()) lift + maxOf(0, overflowRows - 1) * CHIP_ROW else lift
    }

    /** While a second chip row is up it uses the name's line, and the name stays away for that time. */
    @JvmStatic
    fun itemNameHidden(): Boolean = active() && docked() && overflowRows > 0

    /**
     * How far up from the screen's bottom everything under an Inventory HUD that peeks in reaches.
     * The row above the first chip row - the item name's line - is always counted, in use or not,
     * so the panel does not move when an item is switched or a chip moves up; only a third row
     * pushes it. Without docked bars it is the name's line alone.
     */
    @JvmStatic
    fun stackTop(): Int {
        val top = if (docked()) rowsTop(maxOf(1, overflowRows)) else VANILLA_NAME_TOP + itemNameLift() + TEXT_IN_ROW
        return if (hidesActionBar()) top else maxOf(top, VANILLA_ACTION_BAR_TOP + actionBarLift() + TEXT_IN_ROW)
    }

    private fun rowsTop(rowsAbove: Int): Int = dockBottom() + HEIGHT + rowsAbove * CHIP_ROW

    /** Every overlay message vanilla is about to show, Hypixel's and client-side ones alike. */
    @JvmStatic
    fun onOverlayMessage(message: Component) {
        overlayHookSeen = true
        // With the action bar left on screen the message is already there to read.
        if (!hidesActionBar()) return
        if (routing.isActionBar(message, message.string)) return
        notice = message
        noticeAtMs = System.currentTimeMillis()
        chipsDirty = true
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
        chipsDirty = true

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
            chipsDirty = true
        }
        if (notice != null && now - noticeAtMs > MESSAGE_MS) {
            notice = null
            chipsDirty = true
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
            chipsDirty = true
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
        chipsDirty = true
    }

    /** Whether the mana number is red now: while the action bar says so, and a moment at least. */
    @JvmStatic
    fun manaDenied(now: Long): Boolean = denied || now - deniedSinceMs < DENY_MIN_MS

    /**
     * Brings [left], [center] and [right] up to date. They only change with a new message, a tick's
     * air or mount, the font or a setting, so a frame without any of those reuses them.
     */
    fun chips(font: Font) {
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.rpgHudSmoothFont)
        val options = (if (cfg.rpgHudShowAbility) 1 else 0) or (if (cfg.rpgHudShowSkillXp) 2 else 0) or
            (if (cfg.rpgHudShowDefense) 4 else 0) or (if (cfg.ragnarockEnabled) 8 else 0)
        val generation = AlpakaStyle.fontGeneration
        if (!chipsDirty && generation == chipsFont && smooth == chipsSmooth && options == chipsOptions) return
        chipsDirty = false
        chipsFont = generation
        chipsSmooth = smooth
        chipsOptions = options
        left.clear()
        center.clear()
        right.clear()

        val read = reading
        val flat = text
        // Things that stay while they apply go first, nearest their anchor; what comes and goes is
        // added after them, so it never pushes a lasting chip aside.
        val leftLate = ArrayList<Chip>()
        val centerLate = ArrayList<Chip>()
        val rightLate = ArrayList<Chip>()
        if (read != null && flat != null) {
            for (part in read.parts) {
                val whole by lazy(LazyThreadSafetyMode.NONE) { flat.slice(part.start, part.end) }
                when (part.kind) {
                    Kind.HEALTH -> {
                        val plus = part.text.indexOf('+')
                        if (read.healAmount != null && plus > 0) {
                            add(leftLate, font, flat.slice(part.start + plus, part.end), TEXT, smooth)
                        }
                    }
                    Kind.MANA -> {
                        val space = part.text.lastIndexOf(' ')
                        if (read.overflowMana != null && space > 0) {
                            add(rightLate, font, flat.slice(part.start + space + 1, part.end), TEXT, smooth)
                        }
                    }
                    Kind.ARMOR_STACK, Kind.VITALITY, Kind.TETHER, Kind.ALIGN -> add(left, font, whole, TEXT, smooth)
                    Kind.DEFENSE -> if (cfg.rpgHudShowDefense) add(left, font, whole, TEXT, smooth)
                    Kind.TRUE_DEFENSE, Kind.LOCATION -> Unit
                    // The Ragnarock countdown shows the cast itself and takes it out of the action
                    // bar; read before that happens, it would stand here a second time.
                    Kind.CASTING -> if (!cfg.ragnarockEnabled) add(center, font, whole, TEXT, smooth)
                    Kind.NOT_ENOUGH_MANA -> add(rightLate, font, Component.literal("Not Enough Mana"), RED, smooth)
                    Kind.TICKERS -> add(right, font, whole, TEXT, smooth)
                    Kind.MANA_USE -> if (cfg.rpgHudShowAbility) add(centerLate, font, whole, TEXT, smooth)
                    Kind.SKILL_XP -> if (cfg.rpgHudShowSkillXp) add(centerLate, font, whole, TEXT, smooth)
                    Kind.RACE, Kind.RIFT_TIME, Kind.PRESSURE, Kind.TREASURE, Kind.SECRETS, Kind.DRILL_FUEL,
                    Kind.DPS, Kind.ARMADILLO, Kind.GECKO -> add(center, font, whole, TEXT, smooth)
                    Kind.SKYBLOCK_XP, Kind.ESSENCE, Kind.UNKNOWN -> add(centerLate, font, whole, TEXT, smooth)
                }
            }
        }
        mountText?.let { add(left, font, Component.literal(it), TEXT, smooth) }
        airText?.let { add(right, font, Component.literal(it), if (airLow) RED else AIR, smooth) }
        notice?.let { add(centerLate, font, it, TEXT, smooth) }
        left += leftLate
        center += centerLate
        right += rightLate
        layOut()
    }

    private fun layOut() {
        val placed = ChipLayout.lay(
            IntArray(left.size) { left[it].width }, IntArray(center.size) { center[it].width },
            IntArray(right.size) { right[it].width }, WIDTH, CHIP_GAP,
        )
        for (i in left.indices) {
            left[i].x = placed.leftX[i]
            left[i].row = placed.leftRow[i]
        }
        for (i in center.indices) {
            center[i].x = placed.centerX[i]
            center[i].row = placed.centerRow[i]
        }
        for (i in right.indices) {
            right[i].x = placed.rightX[i]
            right[i].row = placed.rightRow[i]
        }
        overflowRows = placed.rowsAbove
    }

    /** Adds [text] as a chip; one too long for the row is broken into several, so no text is cut off. */
    private fun add(to: MutableList<Chip>, font: Font, text: Component, color: Int, smooth: Boolean) {
        val styled = HudPanel.text(text, smooth)
        val room = WIDTH - 2 * CHIP_PAD
        if (font.width(styled) <= room) {
            val line = styled.visualOrderText
            to += Chip(line, font.width(line) + 2 * CHIP_PAD, color)
            return
        }
        for (line in font.split(styled, room)) to += Chip(line, font.width(line) + 2 * CHIP_PAD, color)
    }

    /** Sample chips for the HUD editor, where no action bar is running. */
    fun sampleChips(font: Font, smooth: Boolean) {
        left.clear()
        center.clear()
        right.clear()
        add(left, font, Component.literal("10ᝐ").withColor(0xFFAA00), TEXT, smooth)
        add(center, font, Component.literal("5/7 Secrets").withColor(0xAAAAAA), TEXT, smooth)
        add(right, font, Component.literal("ⓩⓩⓩ").withColor(0x55FF55)
            .append(Component.literal("ⓄⓄ").withColor(0x00AA00)), TEXT, smooth)
        layOut()
        // The real chips are built again as soon as the game draws them.
        chipsDirty = true
    }
}
