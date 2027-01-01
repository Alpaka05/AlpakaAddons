package net.alpaka.addons.features.waypoints

import com.mojang.blaze3d.platform.InputConstants
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.client.WaypointsScreen
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.AlpakaPrefix
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.resources.Identifier
import java.util.Optional

/**
 * Waypoints the player sets wherever they like, on any island: single marked blocks, and routes
 * whose stops are walked in order, as mining routes in the Crystal Hollows are.
 *
 * Everything is kept in groups ([WaypointStore]); a group belongs to one island and is shown only
 * there. A waypoint is a fixed block the player chose, so it is drawn through walls: it tells
 * nothing about the world that the player did not put in themselves.
 *
 * Set up in the Waypoints menu ([WaypointsScreen]) or with "/awp"; nothing here sends anything to
 * the server.
 */
object WaypointsFeature {
    @JvmField var OPEN_KEY: KeyMapping? = null
    @JvmField var ADD_KEY: KeyMapping? = null
    @JvmField var NEXT_KEY: KeyMapping? = null
    @JvmField var PREVIOUS_KEY: KeyMapping? = null

    private var ticks = 0
    private var island = Islands.OUTSIDE
    private var world = 0

    @JvmStatic
    fun register() {
        WaypointStore.load()
        OPEN_KEY = key("key.alpaka.waypoints_menu")
        ADD_KEY = key("key.alpaka.waypoints_add")
        NEXT_KEY = key("key.alpaka.waypoints_next")
        PREVIOUS_KEY = key("key.alpaka.waypoints_previous")

        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            // Every frame everywhere; nothing to time without a waypoint to draw.
            if (WaypointRenderer.isEmpty()) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                WaypointRenderer.submit(context)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t)
            }
        }
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            for (alias in arrayOf("alpakawaypoints", "awp")) dispatcher.register(commands(alias))
        }
    }

    /** Unbound until the player picks a key, like every key of the mod. */
    private fun key(name: String): KeyMapping = AlpakaKeyBinds.register(
        KeyMapping(name, InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))

    private fun pressed(key: KeyMapping?): Boolean {
        var pressed = false
        while (key != null && key.consumeClick()) pressed = true
        return pressed
    }

    private fun tick(mc: Minecraft) {
        // Drained while switched off too, so a press from then does nothing once it is on.
        val open = pressed(OPEN_KEY)
        val add = pressed(ADD_KEY)
        val next = pressed(NEXT_KEY)
        val previous = pressed(PREVIOUS_KEY)
        val player = mc.player
        val enabled = AlpakaConfig.instance.waypointsEnabled
        // The way to an NPC chosen on the full map is shown with this feature off too.
        if (player == null || mc.level == null || !enabled && Destination.waypoint == null) {
            WaypointRenderer.clear()
            return
        }
        Islands.refresh(mc, ticks++ % 10 == 0)
        // A new lobby of the same island counts too: the player stands somewhere else in it.
        if (Islands.current() != island || Islands.world() != world) {
            island = Islands.current()
            world = Islands.world()
            Routes.reset()
        }
        Destination.update(island, player.x, player.y, player.z)
        if (enabled && mc.gui.screen() == null) {
            if (open) mc.gui.setScreen(WaypointsScreen(null))
            if (add) addHere("")
            if (next) step(1)
            if (previous) step(-1)
        }
        val range = AlpakaConfig.instance.waypointsRouteRange.toDouble()
        if (enabled) for (group in WaypointStore.groups) {
            if (group.route && group.shownOn(island)) Routes.advance(group, player.x, player.y, player.z, range)
        }
        WaypointRenderer.rebuild(island, player.x, player.y, player.z, enabled)
    }

    // ------------------------------------------------------------ what keys, commands and the menu do

    /** The block the player stands on: what a waypoint set "here" marks. */
    @JvmStatic
    fun standingOn(): BlockPos? {
        val player = Minecraft.getInstance().player ?: return null
        // A little below the feet rather than one block down, so a slab or a path block counts as
        // the block stood on.
        return BlockPos.containing(player.x, player.y - 0.2, player.z)
    }

    /** The island new waypoints belong to right now. */
    @JvmStatic
    fun currentIsland(): String {
        Islands.refresh(Minecraft.getInstance())
        return Islands.current()
    }

    /** Adds a waypoint on the block the player stands on, to the target group or the island's own. */
    @JvmStatic
    fun addHere(name: String) {
        val pos = standingOn() ?: return
        addAt(pos.x, pos.y, pos.z, name)
    }

    @JvmStatic
    fun addAt(x: Int, y: Int, z: Int, name: String) {
        val here = currentIsland()
        val groupsBefore = WaypointStore.groups.size
        val group = WaypointStore.groupForNew(here)
        val waypoint = Waypoint(x, y, z, WaypointFormats.clean(name))
        group.waypoints.add(waypoint)
        group.enabled = true
        WaypointStore.changed()
        val what = if (group.route) "stop §f${group.waypoints.size}§7" else "a waypoint"
        sayWithUndo("Added $what to §f${group.name}§7 at §f$x $y $z§7.", offHint() + unknownIslandHint(),
            WaypointUndo.remember(group, waypoint, WaypointStore.groups.size > groupsBefore))
    }

    /**
     * The [Undo] behind a line that added a waypoint. True when the click event was one, whatever
     * came of it; called for every click on a chat line (ChatScreenMixin).
     */
    @JvmStatic
    fun handleClick(event: ClickEvent.Custom): Boolean {
        val id = event.id()
        if (id.namespace != AlpakaAddons.MOD_ID || !id.path.startsWith(UNDO_PATH)) return false
        when (WaypointUndo.undo(id.path.substring(UNDO_PATH.length))) {
            WaypointUndo.Result.REMOVED -> say("Removed that waypoint again.")
            WaypointUndo.Result.ALREADY_GONE -> say("That waypoint is already gone.")
            WaypointUndo.Result.UNKNOWN -> say("That waypoint can no longer be taken back here; remove it in the Waypoints menu.")
        }
        return true
    }

    private fun undoEvent(token: String) =
        ClickEvent.Custom(Identifier.fromNamespaceAndPath(AlpakaAddons.MOD_ID, UNDO_PATH + token), Optional.empty())

    /** The click event of the last [Undo] put into chat; for the screenshot tour, which clicks it. */
    @JvmStatic
    var devLastUndo: ClickEvent.Custom? = null
        private set

    /** A chat line about an added waypoint, with a button behind it that takes the waypoint back. */
    private fun sayWithUndo(message: String, hints: String, token: String) {
        if (Minecraft.getInstance().player == null) return
        val event = undoEvent(token)
        devLastUndo = event
        val line = Component.literal("§7$message ")
            .append(Component.literal("[Undo]").withStyle { style ->
                style.withColor(ChatFormatting.AQUA)
                    .withClickEvent(event)
                    .withHoverEvent(HoverEvent.ShowText(Component.literal("Removes this waypoint again")))
            })
        if (hints.isNotEmpty()) line.append(Component.literal("§7$hints"))
        AlpakaPrefix.send(line)
    }

    /** The route the route keys and commands act on: the target group if it is one shown here, else the first shown. */
    @JvmStatic
    fun activeRoute(): WaypointGroup? {
        val here = currentIsland()
        WaypointStore.target?.let { if (it.route && it.shownOn(here)) return it }
        return WaypointStore.groups.firstOrNull { it.route && it.shownOn(here) }
    }

    private fun step(by: Int) {
        val route = activeRoute() ?: return say("No route is shown on this island.")
        if (route.waypoints.isEmpty()) return say("§f${route.name}§7 has no stops yet.")
        Routes.step(route, by)
        say("§f${route.name}§7: next stop §f${Routes.target(route) + 1}§7 of ${route.waypoints.size}.")
    }

    private fun goTo(number: Int) {
        val route = activeRoute() ?: return say("No route is shown on this island.")
        if (number !in 1..route.waypoints.size) return say("§f${route.name}§7 has stops 1 to ${route.waypoints.size}.")
        Routes.setTarget(route, number - 1)
        say("§f${route.name}§7: next stop §f$number§7 of ${route.waypoints.size}.")
    }

    private fun goToNearest() {
        val route = activeRoute() ?: return say("No route is shown on this island.")
        val player = Minecraft.getInstance().player ?: return
        val nearest = Routes.nearest(route, player.x, player.y, player.z)
        if (nearest < 0) return say("§f${route.name}§7 has no stops yet.")
        Routes.setTarget(route, nearest)
        say("§f${route.name}§7: next stop §f${nearest + 1}§7 of ${route.waypoints.size}.")
    }

    /** Puts a stop on the block the player stands on at place [number] of the route; the later ones move on. */
    private fun insert(number: Int) {
        val route = activeRoute() ?: return say("No route is shown on this island.")
        val pos = standingOn() ?: return
        val at = (number - 1).coerceIn(0, route.waypoints.size)
        val waypoint = Waypoint(pos.x, pos.y, pos.z)
        route.waypoints.add(at, waypoint)
        WaypointStore.changed()
        sayWithUndo("Inserted stop §f${at + 1}§7 into §f${route.name}§7 at §f${pos.x} ${pos.y} ${pos.z}§7.", "",
            WaypointUndo.remember(route, waypoint, false))
    }

    /** Removes stop [number] of the active route, or without one the shown waypoint nearest to the player. */
    private fun remove(number: Int?) {
        val player = Minecraft.getInstance().player ?: return
        if (number != null) {
            val route = activeRoute() ?: return say("No route is shown on this island.")
            if (number !in 1..route.waypoints.size) return say("§f${route.name}§7 has stops 1 to ${route.waypoints.size}.")
            route.waypoints.removeAt(number - 1)
            WaypointStore.changed()
            return say("Removed stop §f$number§7 from §f${route.name}§7.")
        }
        val here = currentIsland()
        var bestGroup: WaypointGroup? = null
        var bestIndex = -1
        var bestDistance = REMOVE_RANGE * REMOVE_RANGE
        for (group in WaypointStore.groups) {
            if (!group.shownOn(here)) continue
            val index = Routes.nearest(group, player.x, player.y, player.z)
            if (index < 0) continue
            val distance = Routes.distanceSq(group.waypoints[index], player.x, player.y, player.z)
            if (distance <= bestDistance) {
                bestDistance = distance
                bestGroup = group
                bestIndex = index
            }
        }
        val group = bestGroup ?: return say("No waypoint within ${REMOVE_RANGE.toInt()} blocks of you.")
        val removed = group.waypoints.removeAt(bestIndex)
        WaypointStore.changed()
        say("Removed ${label(group, bestIndex, removed)}§7 from §f${group.name}§7.")
    }

    private fun label(group: WaypointGroup, index: Int, waypoint: Waypoint): String = when {
        group.route -> "stop §f${index + 1}"
        waypoint.name.isNotEmpty() -> "§f${waypoint.name}"
        else -> "the waypoint at §f${waypoint.x} ${waypoint.y} ${waypoint.z}"
    }

    /** A new, empty route on this island that the Add Waypoint key then fills. */
    @JvmStatic
    fun newRoute(name: String): WaypointGroup {
        val clean = WaypointFormats.clean(name).ifEmpty { "Route" }
        val route = WaypointGroup(WaypointStore.freeName(clean), currentIsland(), true)
        WaypointStore.groups.add(route)
        WaypointStore.target = route
        WaypointStore.changed()
        return route
    }

    /**
     * Reads the clipboard as waypoints another mod exported and adds them as new groups on this
     * island, or on the island the export names. Returns the groups, empty if it held none.
     */
    @JvmStatic
    fun importClipboard(name: String): List<WaypointGroup> {
        val groups = WaypointFormats.toGroups(
            WaypointFormats.parse(Minecraft.getInstance().keyboardHandler.clipboard), currentIsland())
        val wanted = WaypointFormats.clean(name)
        for (group in groups) {
            group.name = WaypointStore.freeName(if (wanted.isNotEmpty() && groups.size == 1) wanted else group.name)
            WaypointStore.groups.add(group)
        }
        if (groups.isNotEmpty()) WaypointStore.changed()
        return groups
    }

    private fun importCommand(name: String) {
        val groups = importClipboard(name)
        if (groups.isEmpty()) return say("The clipboard holds no waypoints. Copy a Coleweight, Skytils or SoopyV2 export, or lines of \"x y z name\".")
        for (group in groups) {
            say("Imported §f${group.name}§7: ${group.waypoints.size} ${if (group.route) "stops" else "waypoints"} on §f${islandName(group.island)}§7." + offHint())
        }
    }

    /** Copies a group for Coleweight, Skytils and SkyHanni to read. */
    @JvmStatic
    fun exportToClipboard(group: WaypointGroup) {
        Minecraft.getInstance().keyboardHandler.clipboard = WaypointFormats.export(group)
    }

    private fun exportCommand(name: String) {
        val here = currentIsland()
        val group = if (name.isBlank()) activeRoute() ?: WaypointStore.target ?: WaypointStore.groups.firstOrNull { it.shownOn(here) }
        else WaypointStore.groups.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
        if (group == null) return say(if (name.isBlank()) "No group is shown on this island; name the one to export." else "There is no group named §f${name.trim()}§7.")
        exportToClipboard(group)
        say("Copied §f${group.name}§7 (${group.waypoints.size}) to the clipboard, in Coleweight's format.")
    }

    @JvmStatic
    fun islandName(island: String) = if (island == Islands.EVERYWHERE) "every island" else island

    private fun offHint() = if (AlpakaConfig.instance.waypointsEnabled) "" else " §8Waypoints are switched off: §7/aa waypoints"

    private fun unknownIslandHint() =
        if (Islands.isKnown()) "" else " §8The tab list names no island yet (just after a warp, or with its Area widget off), so it is shown on every island."

    private fun say(message: String) {
        AlpakaPrefix.send(Component.literal("§7$message"))
    }

    // ------------------------------------------------------------------------------------- commands

    private fun run(action: () -> Unit): Int {
        Minecraft.getInstance().execute(action)
        return 1
    }

    /**
     * What deletes a waypoint or goes through the clipboard (remove, import, export) works only when
     * typed, so a chat line a server made clickable cannot do either; the same as /alpaka's commands
     * that delete data. The others only add something, which [Undo] takes back, or move the route on.
     */
    private fun commands(alias: String): LiteralArgumentBuilder<FabricClientCommandSource> {
        fun text(context: com.mojang.brigadier.context.CommandContext<FabricClientCommandSource>, name: String) =
            StringArgumentType.getString(context, name)
        fun int(context: com.mojang.brigadier.context.CommandContext<FabricClientCommandSource>, name: String) =
            IntegerArgumentType.getInteger(context, name)
        fun groupNames(builder: com.mojang.brigadier.suggestion.SuggestionsBuilder) =
            net.minecraft.commands.suggestions.SuggestionContext.suggest(WaypointStore.groups.map { it.name }, builder)

        return ClientCommands.literal(alias)
            .executes { run { Minecraft.getInstance().gui.setScreen(WaypointsScreen(null)) } }
            .then(ClientCommands.literal("add")
                .executes { run { addHere("") } }
                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                    .executes { context -> text(context, "name").let { run { addHere(it) } } }))
            .then(ClientCommands.literal("set")
                .then(ClientCommands.argument("x", IntegerArgumentType.integer())
                    .then(ClientCommands.argument("y", IntegerArgumentType.integer())
                        .then(ClientCommands.argument("z", IntegerArgumentType.integer())
                            .executes { context ->
                                val x = int(context, "x"); val y = int(context, "y"); val z = int(context, "z")
                                run { addAt(x, y, z, "") }
                            }
                            .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes { context ->
                                    val x = int(context, "x"); val y = int(context, "y"); val z = int(context, "z")
                                    val name = text(context, "name")
                                    run { addAt(x, y, z, name) }
                                })))))
            .then(ClientCommands.literal("remove")
                .requires(FabricClientCommandSource::attended)
                .executes { run { remove(null) } }
                .then(ClientCommands.argument("stop", IntegerArgumentType.integer(1))
                    .executes { context -> int(context, "stop").let { run { remove(it) } } }))
            .then(ClientCommands.literal("insert")
                .then(ClientCommands.argument("stop", IntegerArgumentType.integer(1))
                    .executes { context -> int(context, "stop").let { run { insert(it) } } }))
            .then(ClientCommands.literal("skip")
                .executes { run { step(1) } }
                .then(ClientCommands.argument("stops", IntegerArgumentType.integer(1))
                    .executes { context -> int(context, "stops").let { run { step(it) } } }))
            .then(ClientCommands.literal("back")
                .executes { run { step(-1) } }
                .then(ClientCommands.argument("stops", IntegerArgumentType.integer(1))
                    .executes { context -> int(context, "stops").let { run { step(-it) } } }))
            .then(ClientCommands.literal("goto")
                .then(ClientCommands.literal("nearest").executes { run { goToNearest() } })
                .then(ClientCommands.argument("stop", IntegerArgumentType.integer(1))
                    .executes { context -> int(context, "stop").let { run { goTo(it) } } }))
            .then(ClientCommands.literal("newroute")
                .executes { run { newRoute("").let { say("New route §f${it.name}§7 on §f${islandName(it.island)}§7. The Add Waypoint key and §f/$alias add§7 now add its stops." + offHint()) } } }
                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                    .executes { context ->
                        val name = text(context, "name")
                        run { newRoute(name).let { say("New route §f${it.name}§7 on §f${islandName(it.island)}§7. The Add Waypoint key and §f/$alias add§7 now add its stops." + offHint()) } }
                    }))
            .then(ClientCommands.literal("import")
                .requires(FabricClientCommandSource::attended)
                .executes { run { importCommand("") } }
                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                    .executes { context -> text(context, "name").let { run { importCommand(it) } } }))
            .then(ClientCommands.literal("export")
                .requires(FabricClientCommandSource::attended)
                .executes { run { exportCommand("") } }
                .then(ClientCommands.argument("group", StringArgumentType.greedyString())
                    .suggests { _, builder -> groupNames(builder) }
                    .executes { context -> text(context, "group").let { run { exportCommand(it) } } }))
            .then(ClientCommands.literal("help").executes { run { help(alias) } })
    }

    private fun help(alias: String) {
        say("§f/$alias§7 opens the Waypoints menu.")
        for (line in arrayOf(
            "add [name]§7: a waypoint on the block you stand on",
            "set <x> <y> <z> [name]§7: a waypoint at coordinates",
            "remove [stop]§7: the nearest waypoint, or a stop of the route",
            "newroute [name]§7: a new route that add then fills",
            "insert <stop>§7: a stop at that place of the route",
            "skip [n]§7, §fback [n]§7, §fgoto <stop|nearest>§7: the route's next stop",
            "import [name]§7, §fexport [group]§7: through the clipboard",
        )) say(" §f/$alias $line")
    }

    private const val REMOVE_RANGE = 8.0
    /** The path of an [Undo] button's click event, before its token. */
    private const val UNDO_PATH = "waypoint_undo/"
}
