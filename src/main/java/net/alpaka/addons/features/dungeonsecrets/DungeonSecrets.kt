package net.alpaka.addons.features.dungeonsecrets

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.dungeon.room.RoomFrame
import net.alpaka.addons.features.dungeonmap.DungeonRooms
import net.alpaka.addons.features.dungeonmap.RoomInfo
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.AbstractSkullBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.entity.ChestBlockEntity
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * The secrets of the dungeon room the player stands in, from the packs they imported
 * ([SecretPacks]): all of them by kind, or one after the other along a route.
 *
 * What a pack says is written in the room's own coordinates; [RoomPlacement] finds out how the room
 * was turned. A secret counts as found when the world shows it (see [RoomRun]).
 *
 * Like the dungeon solvers this only reads and draws: nothing is sent to the server and no click is
 * touched, which NoSeeThroughRenderingTest checks. The marks of the player's room show through walls.
 */
object DungeonSecrets {
    @JvmField var NEXT_KEY: KeyMapping? = null
    @JvmField var PREVIOUS_KEY: KeyMapping? = null

    /** An item lies about where its mark says; it may have slid a little. */
    private const val ITEM_REACH = 2.5
    /** Bats fly around before anybody gets to them. */
    private const val BAT_REACH = 14.0
    /** An entity further away than this may be gone because it is out of range, not because it was taken. */
    private const val SEEN_WITHIN = 28.0

    /** One room of the run. It keeps how far the player got when they come back to it. */
    private class Room(val info: RoomInfo, val secrets: RoomSecrets) {
        var frame: RoomFrame? = null
        var bounds: AABB? = null
        var run: RoomRun? = null
        var routed = false
        /** When to look for its corner again, if it was not found: its chunks may still be on their way. */
        var placeAt = 0L
    }

    private val rooms = HashMap<String, Room>()
    private var current: Room? = null
    private var packs = -1
    private var ticks = 0L
    /** Bats already counted when they died; they are removed a second later. */
    private val deadBats = HashSet<Int>()
    /** Whether an item by a mark is a secret's, by entity id. Picking one up empties its stack before it is gone. */
    private val items = HashMap<Int, Boolean>()

    /** Before the mod's last key is registered; see AlpakaKeyBinds. */
    @JvmStatic
    fun registerKeys() {
        NEXT_KEY = key("key.alpaka.dungeon_secrets_next")
        PREVIOUS_KEY = key("key.alpaka.dungeon_secrets_previous")
    }

    private fun key(name: String): KeyMapping = AlpakaKeyBinds.register(
        KeyMapping(name, InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        ClientEntityEvents.ENTITY_UNLOAD.register(::onUnload)
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            val room = current ?: return@register
            val run = room.run ?: return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                SecretRenderer.submit(context, run, room.frame ?: return@register, room.bounds, complete(room))
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t)
            }
        }
    }

    /** World change or disconnect: the next run has other rooms. */
    @JvmStatic
    fun reset() {
        rooms.clear()
        deadBats.clear()
        items.clear()
        current = null
    }

    private fun pressed(key: KeyMapping?): Boolean {
        var pressed = false
        while (key != null && key.consumeClick()) pressed = true
        return pressed
    }

    private fun tick(mc: Minecraft) {
        // Drained while switched off too, so a press from then does nothing once it is on.
        val next = pressed(NEXT_KEY)
        val previous = pressed(PREVIOUS_KEY)
        val before = current
        current = null
        val level = mc.level ?: return
        val player = mc.player ?: return
        val cfg = AlpakaConfig.instance
        if (!cfg.dungeonSecretsEnabled || !DungeonState.inDungeon() || DungeonState.inBossRoom) return
        ticks++
        if (packs != SecretPacks.revision) {
            packs = SecretPacks.revision
            // A room the change does not touch keeps how far the player got.
            rooms.values.removeIf { room -> SecretPacks.forRoom(room.info.name)?.sameAs(room.secrets) != true }
        }
        val info = DungeonRooms.here ?: return
        // Only until they have been inside: the top floor of a room may be close under its roof.
        if (rooms[info.name]?.run == null && DungeonRooms.onRoof(player)) return
        val room = rooms[info.name]
            ?: Room(info, SecretPacks.forRoom(info.name) ?: return).also { rooms[info.name] = it }
        if (room.frame == null && ticks >= room.placeAt) place(room, level)
        val frame = room.frame ?: return
        val at = frame.toRel(player.position())
        if (room !== before) room.run?.let {
            it.entered()
            // They may have come in by another door this time, where another route starts.
            if (!it.begun) room.run = null
        }
        val run = room.run?.takeIf { room.routed == cfg.dungeonSecretsRoutes } ?: start(room, at)
        current = room

        if (next && mc.gui.screen() == null) run.skip()
        if (previous && mc.gui.screen() == null) run.back()
        for (id in run.targets.indices) {
            if (!run.looksAt(id)) continue
            val target = run.targets[id]
            run.see(id, look(level, frame.toWorld(target.x, target.y, target.z)), ticks)
        }
        watchBats(level, player, room, run, frame)
        watchItems(level, player, run, frame)
        run.counted(if (complete(room) || DungeonRooms.isFresh(info)) DungeonRooms.found(info) else null, info.secrets, at.x, at.y + 1, at.z, ticks)
        run.reach(at.x, at.y + 0.5, at.z)
    }

    private fun start(room: Room, at: Vec3): RoomRun {
        val routes = AlpakaConfig.instance.dungeonSecretsRoutes
        val route = if (routes) RoomRun.nearestRoute(room.secrets.routes, at.x, at.y, at.z) else null
        return RoomRun(route, room.secrets.everything).also {
            room.run = it
            room.routed = routes
        }
    }

    private fun complete(room: Room) = room.info.secrets > 0 && (DungeonRooms.found(room.info) ?: 0) >= room.info.secrets

    /** Finds the room's frame once all of its cells have been recognized. */
    private fun place(room: Room, level: ClientLevel) {
        val cells = DungeonRooms.cellsOf(room.info)
        if (cells.size != room.info.cells) return
        room.placeAt = ticks + 10
        val clay = Blocks.DYED_TERRACOTTA.pick(DyeColor.BLUE)
        room.frame = RoomPlacement.find(cells, cells.map(DungeonRooms::roof)) { x, y, z ->
            level.chunkSource.getChunk(x shr 4, z shr 4, ChunkStatus.FULL, false)?.getBlockState(BlockPos(x, y, z))?.`is`(clay)
        }
        room.bounds = cells.map { RoomFrame.cellBounds(it % 6, it / 6) }.reduce(AABB::minmax).inflate(1.0)
    }

    /** What stands at a secret's block. */
    private fun look(level: ClientLevel, pos: BlockPos): Seen {
        val chunk = level.chunkSource.getChunk(pos.x shr 4, pos.z shr 4, ChunkStatus.FULL, false) ?: return Seen.UNLOADED
        val state = chunk.getBlockState(pos)
        val block = state.block
        return when {
            state.isAir -> Seen.AIR
            block is AbstractSkullBlock -> Seen.SKULL
            block is LeverBlock -> if (state.getValue(LeverBlock.POWERED)) Seen.LEVER_ON else Seen.LEVER_OFF
            else -> {
                val chest = chunk.getBlockEntity(pos) as? ChestBlockEntity ?: return Seen.OTHER
                if (chest.getOpenNess(1.0f) > 0f) Seen.CHEST_OPEN else Seen.CHEST
            }
        }
    }

    /** Only what is in the room itself: the next one starts right behind the wall. */
    private fun inside(room: Room, entity: Entity) = DungeonRooms.roomAt(entity.blockX, entity.blockZ) === room.info

    private fun watchBats(level: ClientLevel, player: LocalPlayer, room: Room, run: RoomRun, frame: RoomFrame) {
        if (!run.waitsFor(SecretType.BAT)) return
        val bats = level.getEntitiesOfClass(Bat::class.java, player.boundingBox.inflate(SEEN_WITHIN)) { inside(room, it) }
        for (bat in bats) if (bat.isDeadOrDying && deadBats.add(bat.id)) gone(run, frame, SecretType.BAT, bat, BAT_REACH)
        for (id in run.waiting(SecretType.BAT)) {
            if (run.targets[id].type != SecretType.BAT) continue
            val pos = Vec3.atCenterOf(worldPos(run, id, frame))
            if (bats.any { !it.isDeadOrDying && it.distanceToSqr(pos) <= BAT_REACH * BAT_REACH }) run.there(id, ticks)
            else if (standsBy(player, pos)) run.missing(id, ticks)
        }
    }

    private fun worldPos(run: RoomRun, id: Int, frame: RoomFrame): BlockPos = run.targets[id].let { frame.toWorld(it.x, it.y, it.z) }

    private fun standsBy(player: LocalPlayer, pos: Vec3) = player.distanceToSqr(pos) <= RoomRun.COUNT_REACH * RoomRun.COUNT_REACH

    /** Reads the names of the items by the marks while they still lie there. */
    private fun watchItems(level: ClientLevel, player: LocalPlayer, run: RoomRun, frame: RoomFrame) {
        for (id in run.waiting(SecretType.ITEM)) {
            val pos = worldPos(run, id, frame)
            val center = Vec3.atCenterOf(pos)
            if (player.distanceToSqr(center) > SEEN_WITHIN * SEEN_WITHIN) continue
            val near = level.getEntitiesOfClass(ItemEntity::class.java, AABB(pos).inflate(ITEM_REACH))
            for (item in near) if (items[item.id] != true) items[item.id] = isSecret(item) ?: continue
            if (run.targets[id].type != SecretType.ITEM) continue
            if (near.any { items[it.id] == true }) run.there(id, ticks)
            else if (near.isEmpty() && standsBy(player, center)) run.missing(id, ticks)
        }
    }

    /** Null while (or once) there is nothing in its stack to tell it by. */
    private fun isSecret(item: ItemEntity): Boolean? =
        if (item.item.isEmpty) null else SecretItems.isSecret(SkyblockUtils.cleanColor(item.item.hoverName.string))

    /** An item picked up is gone from the world at once, by whoever. */
    private fun onUnload(entity: Entity, level: ClientLevel) {
        val secretItem = entity is ItemEntity && (items.remove(entity.id) ?: isSecret(entity)) == true
        val room = current ?: return
        val run = room.run ?: return
        val frame = room.frame ?: return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (level !== mc.level || entity.distanceToSqr(player) > SEEN_WITHIN * SEEN_WITHIN || !inside(room, entity)) return
        when (entity) {
            is ItemEntity -> if (secretItem) gone(run, frame, SecretType.ITEM, entity, ITEM_REACH)
            is Bat -> if (!deadBats.remove(entity.id)) gone(run, frame, SecretType.BAT, entity, BAT_REACH)
        }
    }

    private fun gone(run: RoomRun, frame: RoomFrame, type: SecretType, entity: Entity, reach: Double) {
        val at = frame.toRel(entity.position())
        run.gone(type, at.x, at.y, at.z, reach, ticks)
    }

    /** For the screenshot tour, whose world holds none of Hypixel's rooms: a room over these cells. */
    @JvmStatic
    fun devPlace(name: String, cells: List<Int>, roof: Int) {
        val room = DungeonRooms.known().first { it.name == name }
        for (cell in cells) DungeonRooms.recognize(cell, room, roof)
    }

    /** Where the run stands, for the screenshot tour's log. */
    @JvmStatic
    fun devState(): String {
        val room = current ?: return "no room"
        val run = room.run ?: return "${room.info.name}: not placed"
        return "${room.info.name} ${room.frame?.rotation()}: " +
            if (run.route != null) "step ${run.step + 1} of ${run.route.size}" else "open ${run.open().map { run.kind(it) }}"
    }
}
