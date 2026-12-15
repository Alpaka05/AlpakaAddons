package net.alpaka.addons.features.hudlayouts

import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.client.hud.HudGlide
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import com.google.gson.JsonPrimitive
import java.util.Locale

/**
 * HUD Layouts: named sets of HUD positions, sizes and hidden HUDs, switched by where the player is.
 *
 * The HUDs know nothing of this. Each keeps reading its own settings; a layout is shown by writing
 * its values into those settings ([HudLayoutFields]), and the one that was shown before keeps what
 * they held. The Default layout is simply what the settings held before layouts existed, and stays
 * in alpaka.json ([HudLayoutSave]); the others are in their own file ([HudLayoutStore]). A player
 * who never makes a layout sees no difference at all: nothing is switched, nothing is written.
 *
 * Twice a second, while no menu is open, the layouts are checked in the player's order and the
 * first whose rules match the island or zone is shown, the Default layout where none does. The
 * HUD editor shows whichever layout is being edited instead, and the check takes over again once
 * the menus are closed.
 */
object HudLayouts {

    /**
     * How long after a world change an unknown island keeps the current layout. Islands reads the
     * tab list a second after the change; past this, an island still unknown means the tab list's
     * Area widget is off, and zones alone decide.
     */
    private const val SETTLE_MS = 3000L
    /** Ticks between two checks of where the player is. */
    private const val CHECK_TICKS = 10
    /**
     * Ticks between two looks at the settings while another layout than Default is shown, so a
     * change made in the settings menu (Attach to Hotbar) is kept in that layout's file.
     */
    private const val CAPTURE_TICKS = 20

    private val layouts = ArrayList<HudLayoutProfile>()

    @JvmField
    val DEFAULT = HudLayoutProfile(HudLayoutProfile.DEFAULT_NAME, isDefault = true)

    /** The layout whose values the settings hold right now. */
    @JvmStatic
    var shown: HudLayoutProfile = DEFAULT
        private set

    /** The settings object [shown] was written into; another one means a reset or a reload. */
    private var live: AlpakaConfig? = null
    private var ticks = 0
    private var world = Int.MIN_VALUE
    private var worldSinceMs = 0L

    @JvmStatic
    fun register() {
        load()
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        // Whatever changed in a shown layout since the last look is kept when the game closes.
        ClientLifecycleEvents.CLIENT_STOPPING.register { captureShown() }
    }

    /** Reads the layouts file; the settings hold the Default layout, as they do at every start. */
    @JvmStatic
    fun load() {
        val data = HudLayoutStore.load()
        layouts.clear()
        layouts.addAll(data.layouts)
        DEFAULT.hidden.clear()
        DEFAULT.hidden.addAll(data.defaultHidden)
        DEFAULT.values = LinkedHashMap()
        shown = DEFAULT
        live = AlpakaConfig.instance
        HudLayoutSave.release()
        HudGlide.settle()
    }

    /** Every layout in the order their rules are checked, the Default layout last. */
    @JvmStatic
    fun all(): List<HudLayoutProfile> = layouts + DEFAULT

    /** Whether the player has made any layout besides Default. */
    @JvmStatic
    fun hasLayouts(): Boolean = layouts.isNotEmpty()

    // ------------------------------------------------------------------ switching

    private fun tick(mc: Minecraft) {
        follow()
        if (mc.player == null || mc.level == null) return
        HudLayoutStore.takeLoadNotice()?.let { SlayerDropTracker.sendModMessage(it) }
        // Without layouts there is nothing to pick from, so nothing is read either.
        if (layouts.isEmpty() && shown.isDefault) return

        val now = System.currentTimeMillis()
        val check = ticks++ % CHECK_TICKS == 0
        Islands.refresh(mc, check)
        if (Islands.world() != world) {
            world = Islands.world()
            worldSinceMs = now
        }
        // In a menu the HUDs are not drawn, and the HUD editor decides what is shown and keeps its
        // own edits; a change made in the settings menu is picked up once it is closed.
        val screen = mc.gui.screen()
        if (screen != null && screen !is ChatScreen) return
        if (!shown.isDefault && ticks % CAPTURE_TICKS == 0) captureShown()
        if (!check) return

        val place = here(false)
        if (HudLayoutRules.holds(place, now - worldSinceMs, SETTLE_MS)) return
        show(HudLayoutRules.pick(layouts, place, DEFAULT), AlpakaConfig.instance.hudLayoutsAnimate)
    }

    /** The layout the rules pick for where the player is now. */
    @JvmStatic
    fun pickedHere(): HudLayoutProfile = HudLayoutRules.pick(layouts, here(true), DEFAULT)

    /**
     * Where the player is: the island from the tab list ([Islands]), or from the sidebar where that
     * is all there is (a dungeon run, the Garden), and the sidebar's zone. [refresh] reads the tab
     * list first, for a menu asking outside the tick.
     */
    @JvmStatic
    fun here(refresh: Boolean): LayoutPlace {
        val mc = Minecraft.getInstance()
        if (mc.level == null) return LayoutPlace.OFF_SKYBLOCK
        if (refresh) Islands.refresh(mc)
        val island = Islands.current().takeIf { it != Islands.EVERYWHERE && it != Islands.OUTSIDE }
            ?: (if (DungeonState.inDungeon()) "Catacombs" else null)
            ?: (if (SkyblockUtils.isOnGarden()) "Garden" else null)
        val onSkyblock = island != null || SkyblockUtils.isOnSkyblock()
        if (!onSkyblock) return LayoutPlace.OFF_SKYBLOCK
        return LayoutPlace(true, island, LayoutPlace.zoneFrom(SkyblockUtils.getSidebarLines()))
    }

    /**
     * Shows [target]: what the settings hold goes back into the layout shown so far, and [target]'s
     * values go into the settings. With [glide] the HUDs slide there from where they were drawn.
     */
    @JvmStatic
    fun show(target: HudLayoutProfile, glide: Boolean) {
        follow()
        if (target === shown) return
        val config = AlpakaConfig.instance
        val window = Minecraft.getInstance().window
        val width = window.guiScaledWidth
        val height = window.guiScaledHeight
        val before = if (glide) HudGlide.snapshot(width, height) else null

        captureShown()
        // Held before the settings change, so a save from another thread in between still writes
        // the Default layout to alpaka.json.
        if (shown.isDefault) HudLayoutSave.holdDefault(config, DEFAULT.values)
        val appearing = shown.hidden.filterTo(HashSet()) { it !in target.hidden }
        HudLayoutFields.apply(config, target.values, DEFAULT.values)
        shown = target
        if (target.isDefault) HudLayoutSave.release()

        if (before != null) HudGlide.start(before, width, height, appearing) else HudGlide.settle()
    }

    /**
     * Takes what the settings hold into the shown layout, and writes the layouts file when that
     * changed one of them. The Default layout needs no file: alpaka.json is saved as before.
     */
    @JvmStatic
    fun captureShown() {
        follow()
        val values = HudLayoutFields.capture(AlpakaConfig.instance)
        if (values == shown.values) return
        shown.values = values
        if (!shown.isDefault) HudLayoutStore.save(layouts, DEFAULT.hidden)
    }

    /**
     * A new settings object - Reset All Settings, or a reload - holds the Default layout, whatever
     * was shown before: its HUD settings are the defaults, or what alpaka.json kept.
     */
    private fun follow() {
        val config = AlpakaConfig.instance
        if (config === live) return
        live = config
        shown = DEFAULT
        DEFAULT.values = LinkedHashMap()
        HudLayoutSave.release()
        HudGlide.settle()
    }

    // ------------------------------------------------------------------ visibility

    /** Whether the shown layout hides [element]. Asked for every HUD every frame, so it is cheap. */
    @JvmStatic
    fun hides(element: HudElement): Boolean {
        val hidden = shown.hidden
        return hidden.isNotEmpty() && element.id in hidden && HudLayoutFields.canHide(element.id)
    }

    @JvmStatic
    fun canHide(element: HudElement): Boolean = HudLayoutFields.canHide(element.id)

    @JvmStatic
    fun setHidden(layout: HudLayoutProfile, elementId: String, hide: Boolean) {
        if (!HudLayoutFields.canHide(elementId)) return
        val changed = if (hide) layout.hidden.add(elementId) else layout.hidden.remove(elementId)
        if (changed) saveFile()
    }

    // ------------------------------------------------------------------ managing

    /** A new layout: a copy of the Default layout, without rules, checked last of all. */
    @JvmStatic
    fun create(): HudLayoutProfile {
        val layout = HudLayoutProfile(freeName("New Layout"))
        layout.values = filled(DEFAULT)
        layout.hidden.addAll(DEFAULT.hidden)
        layouts.add(layout)
        saveFile()
        return layout
    }

    /**
     * A copy of [source] right after it, with its positions, sizes and hidden HUDs but no rules:
     * the same rules would match the same places, and the first of the two would always win.
     */
    @JvmStatic
    fun duplicate(source: HudLayoutProfile): HudLayoutProfile {
        val copy = HudLayoutProfile(freeName(if (source.isDefault) "New Layout" else source.name))
        copy.values = filled(source)
        copy.hidden.addAll(source.hidden)
        val at = layouts.indexOf(source)
        if (at >= 0) layouts.add(at + 1, copy) else layouts.add(copy)
        saveFile()
        return copy
    }

    /**
     * [layout]'s values, with the Default layout's for whatever it leaves out. After [captureShown]
     * the Default layout's are complete: taken from the settings just now while it is shown, and
     * when it was last left otherwise.
     */
    private fun filled(layout: HudLayoutProfile): MutableMap<String, JsonPrimitive> {
        captureShown()
        val values = LinkedHashMap(DEFAULT.values)
        values.putAll(layout.values)
        return values
    }

    /**
     * Renames [layout] to [raw], cleaned up; a name another layout has gets a number. False when
     * nothing usable is left of [raw], or for the Default layout, whose name is fixed.
     */
    @JvmStatic
    fun rename(layout: HudLayoutProfile, raw: String): Boolean {
        if (layout.isDefault) return false
        val clean = HudLayoutNames.clean(raw)
        if (clean.isEmpty()) return false
        if (clean == layout.name) return true
        layout.name = HudLayoutNames.unique(clean, takenNames(except = layout))
        saveFile()
        return true
    }

    @JvmStatic
    fun delete(layout: HudLayoutProfile) {
        if (layout.isDefault || layout !in layouts) return
        if (layout === shown) show(DEFAULT, false)
        layouts.remove(layout)
        saveFile()
    }

    /** Moves [layout] [delta] places in the order (negative is earlier, checked first). */
    @JvmStatic
    fun move(layout: HudLayoutProfile, delta: Int) {
        val from = layouts.indexOf(layout)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, layouts.size - 1)
        if (to == from) return
        layouts.removeAt(from)
        layouts.add(to, layout)
        saveFile()
    }

    /** After a rule of a layout was added, changed or removed. */
    @JvmStatic
    fun rulesChanged() = saveFile()

    private fun freeName(base: String): String = HudLayoutNames.unique(base, takenNames(except = null))

    private fun takenNames(except: HudLayoutProfile?): Set<String> {
        val taken = HashSet<String>()
        taken.add(HudLayoutProfile.DEFAULT_NAME.lowercase(Locale.ROOT))
        for (other in layouts) if (other !== except) taken.add(other.name.lowercase(Locale.ROOT))
        return taken
    }

    private fun saveFile() {
        follow()
        if (!shown.isDefault) shown.values = HudLayoutFields.capture(AlpakaConfig.instance)
        HudLayoutStore.save(layouts, DEFAULT.hidden)
    }
}
