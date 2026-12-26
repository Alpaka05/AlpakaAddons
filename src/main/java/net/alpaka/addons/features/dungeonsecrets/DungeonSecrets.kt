package net.alpaka.addons.features.dungeonsecrets

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.dungeon.room.RoomFrame
import net.alpaka.addons.features.dungeonmap.DungeonMapFeature
import net.alpaka.addons.features.dungeonmap.DungeonRooms
import net.alpaka.addons.features.dungeonmap.RoomInfo
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.AbstractSkullBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.entity.ChestBlockEntity
import net.minecraft.world.level.block.entity.SkullBlockEntity
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID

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

    /**
     * An item lies about where its mark says. Secret Routes Mod notes where the player stood when they
     * had picked it up, which is up to seven blocks away in the routes there are.
     */
    private const val ITEM_REACH = 8.0
    /** Bats fly around before anybody gets to them. */
    private const val BAT_REACH = 14.0
    /** The bats of a Spirit Sceptre have 6 health and a Vampire Mask's 20; a secret's has 100. */
    private const val OTHER_BATS_HEALTH = 20f
    /** The chat's answer to a click on a chest comes within this. */
    private const val CLICK_TICKS = 40L
    /** So long without a map there is nothing to wait for with "Only in Cleared Rooms". */
    private const val NO_MAP_TICKS = 100

    /** The heads Hypixel uses, by their owner's id. */
    private val ESSENCE_HEAD: UUID = UUID.fromString("2865274b-3097-394e-8149-ec629c72d850")
    private val KEY_HEAD: UUID = UUID.fromString("fed95410-aba1-39df-9b95-1d4f361eb66e")
    /** An entity further away than this may be gone because it is out of range, not because it was taken. */
    private const val SEEN_WITHIN = 28.0

    /** One room of the run. It keeps how far the player got when they come back to it. */
    private class Room(val info: RoomInfo, val secrets: RoomSecrets) {
        val memory = RoomMemory()
        var frame: RoomFrame? = null
        /** Known once all of its cells are. */
        var bounds: AABB? = null
        var run: RoomRun? = null
        var routed = false
        /** When to look for its corner again, if it was not found: its chunks may still be on their way. */
        var placeAt = 0L
        /** Whether its marks may be seen; see [reveal]. */
        var shown = false
        var withoutMap = 0
        /** The levers flipped and the blocks mined along the way. */
        var used: Set<SecretPoint> = emptySet()
    }

    private val rooms = HashMap<String, Room>()
    private var current: Room? = null
    private var packs = -1
    private var ticks = 0L
    /** Bats already counted when they died; they are removed a second later. */
    private val deadBats = HashSet<Int>()
    /** Whether an item by a mark is a secret's, by entity id. Picking one up empties its stack before it is gone. */
    private val items = HashMap<Int, Boolean>()
    /** The chest the player clicked last, and when. */
    private var chest: BlockPos? = null
    private var chestAt = 0L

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
        // Canceled ones too: another mod may hide the line.
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message.string) }
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message.string) }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            val room = current ?: return@register
            val run = room.run ?: return@register
            if (!room.shown) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                SecretRenderer.submit(context, run, room.frame ?: return@register, room.bounds, complete(room), room.used)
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
        chest = null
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
        if (room.bounds == null && ticks >= room.placeAt) place(room, level)
        val frame = room.frame ?: return
        val at = frame.toRel(player.position())
        if (room !== before) room.run?.let {
            it.entered()
            // They may have come in by another door this time, where another route starts. What is
            // known about the room's secrets stays.
            if (!it.begun) room.run = null
        }
        if (reveal(room, cfg) && room.run?.begun == false) room.run = null
        val run = room.run?.takeIf { room.routed == cfg.dungeonSecretsRoutes } ?: start(room, at)
        current = room

        if (room.shown && mc.gui.screen() == null) {
            if (next) run.skip()
            if (previous) run.back()
        }
        watchClicks(mc, player, level, run, frame)
        for (id in run.targets.indices) {
            if (!run.looksAt(id)) continue
            val pos = worldPos(run, id, frame)
            run.see(id, look(level, pos), ticks, standsBy(player, Vec3.atCenterOf(pos)))
        }
        watchBats(level, player, room, run, frame)
        watchItems(level, player, room, run, frame)
        run.counted(if (complete(room) || DungeonRooms.isFresh(info)) DungeonRooms.found(info) else null, info.secrets, at.x, at.y + 1, at.z, ticks)
        // Nobody is led anywhere yet while the marks are hidden.
        if (room.shown) run.reach(at.x, at.y + 0.5, at.z)
        room.used = used(level, room, run, frame)
    }

    /**
     * Decides whether the room's marks may be seen; with "Only in Cleared Rooms" that is once the map
     * has marked the room. Finds are followed all the while, so nothing taken during the fight is
     * missing. True in the moment they appear: the player stands somewhere else by then, and another
     * route may be nearer.
     */
    private fun reveal(room: Room, cfg: AlpakaConfig): Boolean {
        // A trap room has nothing to fight, and the way through it is what clears it.
        val show = !cfg.dungeonSecretsAfterClear || room.info.type == "TRAP" || when (DungeonMapFeature.isCleared(room.info)) {
            true -> true
            false -> {
                room.withoutMap = 0
                false
            }
            // Without a map it would never be told; better early than not at all.
            null -> ++room.withoutMap > NO_MAP_TICKS
        }
        val appears = show && !room.shown
        room.shown = show
        return appears
    }

    private fun start(room: Room, at: Vec3): RoomRun {
        val routes = AlpakaConfig.instance.dungeonSecretsRoutes
        val route = if (routes) RoomRun.nearestRoute(room.secrets.routes, at.x, at.y, at.z) else null
        return RoomRun(route, room.secrets.everything, room.memory).also {
            room.run = it
            room.routed = routes
            it.onDone = { id, why -> log(room, it, id, why) }
            AlpakaAddons.LOGGER.info("Dungeon Secrets: {} {}, {}", room.info.name, room.frame?.rotation(),
                if (route == null) "${it.targets.size} marks" else "route ${room.secrets.routes.indexOf(route) + 1} of ${room.secrets.routes.size} with ${route.size} steps, at ${it.step + 1}")
        }
    }

    /** One line per step, so that a step that closed too early or not at all can be told from the game's log. */
    private fun log(room: Room, run: RoomRun, id: Int, why: String) {
        AlpakaAddons.LOGGER.info("Dungeon Secrets: {} {} of {} ({}) done: {}; {}/{} found, now at {}", room.info.name, id + 1,
            run.targets.size, run.kind(id).name.lowercase(), why, DungeonRooms.found(room.info) ?: "?", room.info.secrets, run.step + 1)
    }

    private fun complete(room: Room) = room.info.secrets > 0 && (DungeonRooms.found(room.info) ?: 0) >= room.info.secrets

    /** Finds the room's frame: for good once all of its cells have been recognized, and if possible before. */
    private fun place(room: Room, level: ClientLevel) {
        val cells = DungeonRooms.cellsOf(room.info)
        room.placeAt = ticks + 10
        val clay = Blocks.DYED_TERRACOTTA.pick(DyeColor.BLUE)
        fun at(x: Int, y: Int, z: Int) = level.chunkSource.getChunk(x shr 4, z shr 4, ChunkStatus.FULL, false)?.getBlockState(BlockPos(x, y, z))
        val roofs = cells.map(DungeonRooms::roof)
        if (cells.size != room.info.cells) {
            if (room.frame == null) room.frame = RoomPlacement.early(cells, roofs) { x, y, z ->
                at(x, y, z)?.let { if (it.`is`(clay)) RoomPlacement.Roof.CLAY else if (it.isAir) RoomPlacement.Roof.AIR else RoomPlacement.Roof.OTHER }
            }
            return
        }
        room.frame = RoomPlacement.find(cells, roofs) { x, y, z -> at(x, y, z)?.`is`(clay) } ?: return
        room.bounds = cells.map { RoomFrame.cellBounds(it % 6, it / 6) }.reduce(AABB::minmax).inflate(1.0)
    }

    /** What stands at a secret's block. */
    private fun look(level: ClientLevel, pos: BlockPos): Seen {
        val chunk = level.chunkSource.getChunk(pos.x shr 4, pos.z shr 4, ChunkStatus.FULL, false) ?: return Seen.UNLOADED
        val state = chunk.getBlockState(pos)
        val block = state.block
        return when {
            state.isAir -> if (chunk.getBlockState(pos.below()).`is`(Blocks.REDSTONE_BLOCK)) Seen.SOCKET else Seen.AIR
            block is AbstractSkullBlock -> when ((chunk.getBlockEntity(pos) as? SkullBlockEntity)?.ownerProfile?.partialProfile()?.id) {
                ESSENCE_HEAD -> Seen.ESSENCE
                KEY_HEAD -> Seen.KEY
                else -> Seen.SKULL
            }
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
        val bats = level.getEntitiesOfClass(Bat::class.java, player.boundingBox.inflate(SEEN_WITHIN)) { isSecret(it) && inside(room, it) }
        for (bat in bats) if (bat.isDeadOrDying && deadBats.add(bat.id)) {
            // However far it got, the room's only bat is the one that was marked.
            val only = run.waiting(SecretType.BAT).singleOrNull()?.takeIf { run.targets[it].type == SecretType.BAT }
            gone(run, frame, SecretType.BAT, bat, if (only != null) Double.MAX_VALUE else BAT_REACH)
        }
        for (id in run.waiting(SecretType.BAT)) {
            if (run.targets[id].type != SecretType.BAT) continue
            val pos = Vec3.atCenterOf(worldPos(run, id, frame))
            if (bats.any { !it.isDeadOrDying && it.distanceToSqr(pos) <= BAT_REACH * BAT_REACH }) run.there(id, ticks)
            else if (standsBy(player, pos) && isLoaded(level, pos)) run.missing(id, ticks)
        }
    }

    private fun isSecret(bat: Bat) = bat.maxHealth > OTHER_BATS_HEALTH

    private fun isLoaded(level: ClientLevel, pos: Vec3) =
        level.chunkSource.getChunk(Mth.floor(pos.x) shr 4, Mth.floor(pos.z) shr 4, ChunkStatus.FULL, false) != null

    private fun worldPos(run: RoomRun, id: Int, frame: RoomFrame): BlockPos = run.targets[id].let { frame.toWorld(it.x, it.y, it.z) }

    private fun standsBy(player: LocalPlayer, pos: Vec3) = player.distanceToSqr(pos) <= RoomRun.COUNT_REACH * RoomRun.COUNT_REACH

    /** Reads the names of the items in the room while they still lie there. */
    private fun watchItems(level: ClientLevel, player: LocalPlayer, room: Room, run: RoomRun, frame: RoomFrame) {
        if (!run.waitsFor(SecretType.ITEM)) return
        val lying = HashSet<Int>()
        for (item in level.getEntitiesOfClass(ItemEntity::class.java, player.boundingBox.inflate(SEEN_WITHIN)) { inside(room, it) }) {
            if (items[item.id] != true) items[item.id] = isSecret(item) ?: continue
            if (items[item.id] != true) continue
            val at = frame.toRel(item.position())
            val id = run.nearest(SecretType.ITEM, at.x, at.y, at.z, ITEM_REACH) ?: continue
            lying += id
            run.there(id, ticks)
        }
        for (id in run.waiting(SecretType.ITEM)) {
            if (id in lying || run.targets[id].type != SecretType.ITEM) continue
            val pos = Vec3.atCenterOf(worldPos(run, id, frame))
            if (standsBy(player, pos) && isLoaded(level, pos)) run.missing(id, ticks)
        }
    }

    /**
     * Which chest the player clicks, told from where they look and what their hand does. A click alone
     * finds nothing, but what the room's count or the chat says next is about that chest.
     */
    private fun watchClicks(mc: Minecraft, player: LocalPlayer, level: ClientLevel, run: RoomRun, frame: RoomFrame) {
        if (!mc.options.keyUse.isDown && !player.isSwinging) return
        val hit = mc.hitResult as? BlockHitResult ?: return
        if (hit.type != HitResult.Type.BLOCK || level.getBlockEntity(hit.blockPos) !is ChestBlockEntity) return
        chest = hit.blockPos.immutable()
        chestAt = ticks
        targetAt(run, frame, hit.blockPos)?.let { run.clicked(it, ticks) }
    }

    /** The open target at a chest, or at its other half. */
    private fun targetAt(run: RoomRun, frame: RoomFrame, pos: BlockPos): Int? = run.targets.indices
        .filter { run.looksAt(it) && worldPos(run, it, frame).distManhattan(pos) <= 1 }
        .minByOrNull { worldPos(run, it, frame).distManhattan(pos) }

    private fun onChat(message: String) {
        val room = current ?: return
        val run = room.run ?: return
        val text = SkyblockUtils.cleanColor(message).trim()
        when {
            text == "This chest has already been searched!" -> {
                val pos = chest?.takeIf { ticks - chestAt <= CLICK_TICKS } ?: return
                targetAt(run, room.frame ?: return, pos)?.let(run::searched)
            }
            text == "That chest is locked!" -> run.locked()
            text.startsWith("A Prince falls.") -> run.princeFell()
        }
    }

    /** The helpers that have done their part: levers flipped, and blocks of the current step that are gone. */
    private fun used(level: ClientLevel, room: Room, run: RoomRun, frame: RoomFrame): Set<SecretPoint> {
        val route = run.route ?: return emptySet()
        val used = HashSet<SecretPoint>()
        route.forEachIndexed { index, step ->
            for (helper in step.helpers) {
                if (helper.type != SecretType.LEVER && (helper.type != SecretType.STONK || index != run.step)) continue
                val seen = look(level, frame.toWorld(helper.x, helper.y, helper.z))
                if (if (helper.type == SecretType.LEVER) room.memory.look(helper, seen, false) else seen.empty) used += helper
            }
        }
        return used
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
            is Bat -> if (!deadBats.remove(entity.id) && isSecret(entity)) gone(run, frame, SecretType.BAT, entity, BAT_REACH)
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
