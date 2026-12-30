package net.alpaka.addons.features.slayer

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.utils.ItemData
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.event.player.AttackEntityCallback
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.ItemStack
import java.io.BufferedWriter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Optional

/**
 * A temporary fight log for the Blaze slayer, to find out when the Firedust Dagger's Burning Vengeance
 * actually goes off before a timer for it is built.
 *
 * The wiki only says "On hit, repeat the last 6 hits of dealt damage after 6s if the Hellion Shield
 * has switched attunement", which leaves open which hit starts the six seconds. So this writes down,
 * with millisecond times, everything around our own Inferno Demonlord that could answer it: the
 * Hellion Shield lines over the boss and its demons (`ASHEN ♨8`, `IMMUNE`), the boss's name tag,
 * every damage number that appears, our own attacks and what was held for them, chat and action bar
 * lines, and the sounds the server plays. One file, `logs/alpaka-burning-vengeance.log` in the game
 * folder, appended to fight by fight.
 *
 * It only reads what the server sent this client and only while the sidebar says one of our Blaze
 * bosses is up. It writes private messages too, so it stays off for players: it only runs in the dev
 * environment or with `-Dalpaka.bvlog=true`. To be removed again once the timer exists.
 */
object BurningVengeanceLog {

    /** Read once; the sound hooks return on it before doing anything else. */
    @JvmField
    val ENABLED: Boolean = FabricLoader.getInstance().isDevelopmentEnvironment
        || System.getProperty("alpaka.bvlog") == "true"

    /** How far from the player name tags are read, in blocks. The boss and its demons stay close. */
    private const val RADIUS = 16.0

    /** How long the log keeps running after the sidebar leaves the boss fight, in milliseconds. */
    private const val TAIL_MS = 8_000L

    /** At this size the log is moved aside to `.old` when the next fight opens it. */
    private const val MAX_BYTES = 8L * 1024 * 1024

    private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    /** A damage number: digits with separators and symbols, but no letters at all. */
    private val DAMAGE = Regex("^[^A-Za-z]*\\d[^A-Za-z]*$")

    /** Words that put a name tag in the log whenever it changes. */
    private val KEYWORDS = listOf(
        "♨", "IMMUNE", "ASHEN", "SPIRIT", "CRYSTAL", "AURIC",
        "SLAYER BOSS", "Demonlord", "Quazii", "Typhoeus", "Vengeance",
    )

    private val path: Path = FabricLoader.getInstance().gameDir.resolve("logs").resolve("alpaka-burning-vengeance.log")

    private var writer: BufferedWriter? = null
    private var dirty = false
    private var fightStartMs = 0L
    private var lastActiveMs = 0L
    private var tick = 0L

    /** Last name seen per armour stand id, by identity: a name only changes when the server sends one. */
    private val names = HashMap<Int, Component>()
    private val seenThisTick = HashSet<Int>()

    private var lastHeld: ItemStack? = null
    private var lastHeldText = ""
    private var lastActionBar = ""

    @JvmStatic
    fun register() {
        if (!ENABLED) return
        ClientTickEvents.END_CLIENT_TICK.register { onTick(it) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> onMessage(message, overlay) }
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> onMessage(message, overlay) }
        AttackEntityCallback.EVENT.register { player, _, hand, entity, _ ->
            if (writer != null && player === Minecraft.getInstance().player) onAttack(entity, player.getItemInHand(hand))
            InteractionResult.PASS
        }
    }

    private fun active(): Boolean =
        SkyblockUtils.isOnSkyblock()
            && SlayerQuestDetector.inBossFight
            && SlayerQuestDetector.currentOrRecent() == SlayerType.BLAZE

    private fun onTick(mc: Minecraft) {
        tick++
        val now = System.currentTimeMillis()
        if (active()) {
            lastActiveMs = now
            if (writer == null) open(now)
        } else if (writer != null && now - lastActiveMs > TAIL_MS) {
            close("FIGHT END (sidebar left the boss fight ${TAIL_MS / 1000}s ago)")
            return
        }
        if (writer == null) return
        val level = mc.level
        val player = mc.player
        if (level == null || player == null) {
            close("FIGHT END (left the world)")
            return
        }

        val held = player.mainHandItem
        if (held !== lastHeld) {
            lastHeld = held
            val text = describe(held)
            if (text != lastHeldText) {
                lastHeldText = text
                write("HELD", text)
            }
        }

        val boss = SlayerBossEntityTracker.bossMob(level)
        seenThisTick.clear()
        for (stand in level.getEntitiesOfClass(ArmorStand::class.java, player.boundingBox.inflate(RADIUS)) { it.hasCustomName() }) {
            val name = stand.customName ?: continue
            seenThisTick.add(stand.id)
            val before = names.put(stand.id, name)
            if (before === name) continue
            val plain = SkyblockUtils.cleanColor(name.string).trim()
            if (plain.isEmpty()) continue
            val where = boss?.let { " bossDist=%.1f".format(stand.distanceTo(it)) } ?: ""
            if (before == null && DAMAGE.matches(plain)) {
                write("DMG", "#${stand.id} ${legacy(name)}$where")
            } else if (KEYWORDS.any { plain.contains(it) }) {
                if (before != null && before.string == name.string) continue
                write("TAG", "#${stand.id} ${legacy(name)}$where")
            }
        }
        names.keys.retainAll(seenThisTick)
        if (dirty) {
            writer?.flush()
            dirty = false
        }
    }

    private fun onAttack(target: Entity, held: ItemStack) {
        val name = target.customName?.string ?: target.type.descriptionId
        val boss = Minecraft.getInstance().level?.let { SlayerBossEntityTracker.bossMob(it) }
        write("HIT", "#${target.id} ${target.type.descriptionId} '$name' isBoss=${boss?.id == target.id} held=${ItemData.id(held)}")
    }

    private fun onMessage(message: Component, overlay: Boolean) {
        if (writer == null) return
        if (overlay) {
            val text = legacy(message)
            if (text == lastActionBar) return
            lastActionBar = text
            write("ACTIONBAR", text)
        } else {
            write("CHAT", legacy(message))
        }
    }

    /** Called from ClientPacketListenerSoundLogMixin for every positioned sound. */
    @JvmStatic
    fun onSound(packet: ClientboundSoundPacket) {
        if (writer == null) return
        val player = Minecraft.getInstance().player ?: return
        val dist = Math.sqrt(player.distanceToSqr(packet.x, packet.y, packet.z))
        if (dist > RADIUS) return
        write("SOUND", "%s vol=%.2f pitch=%.3f dist=%.1f".format(
            packet.sound.value().location().path, packet.volume, packet.pitch, dist))
    }

    /** Called from ClientPacketListenerSoundLogMixin for every sound played on an entity. */
    @JvmStatic
    fun onEntitySound(packet: ClientboundSoundEntityPacket) {
        if (writer == null) return
        write("SOUND", "%s vol=%.2f pitch=%.3f entity=#%d".format(
            packet.sound.value().location().path, packet.volume, packet.pitch, packet.id))
    }

    private fun open(now: Long) {
        try {
            Files.createDirectories(path.parent)
            if (Files.exists(path) && Files.size(path) > MAX_BYTES) {
                Files.move(path, path.resolveSibling("alpaka-burning-vengeance.old.log"), StandardCopyOption.REPLACE_EXISTING)
            }
            writer = Files.newBufferedWriter(path, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Burning Vengeance log: cannot open {}", path, e)
            return
        }
        fightStartMs = now
        names.clear()
        lastHeld = null
        lastHeldText = ""
        lastActionBar = ""
        writer?.write("\n=== FIGHT START ${LocalDateTime.now()} ===\n")
        val boss = Minecraft.getInstance().level?.let { SlayerBossEntityTracker.bossMob(it) }
        write("START", "bossMob=${boss?.id ?: "?"}")
        AlpakaAddons.LOGGER.info("Burning Vengeance log: Blaze boss fight, writing to {}", path)
    }

    private fun close(reason: String) {
        write("END", reason)
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        writer = null
        names.clear()
    }

    private fun write(kind: String, text: String) {
        val w = writer ?: return
        val now = System.currentTimeMillis()
        try {
            w.write("%s +%7.3fs t%-6d %-9s %s\n".format(
                LocalTime.now().format(TIME), (now - fightStartMs) / 1000.0, tick, kind, text))
            dirty = true
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Burning Vengeance log: write failed", e)
            writer = null
        }
    }

    /** An item as the log needs it: SkyBlock id, vanilla item, name and any attunement lore line. */
    private fun describe(stack: ItemStack): String {
        if (stack.isEmpty) return "(empty)"
        val lore = stack.get(DataComponents.LORE)?.lines()
            ?.map { it.string }
            ?.filter { it.contains("Attun", ignoreCase = true) || it.contains("Vengeance") }
            .orEmpty()
        return "${ItemData.id(stack)} ${stack.item.descriptionId} '${legacy(stack.hoverName)}' lore=$lore"
    }

    /** The text with its colors written back as § codes, so the log shows what the player saw. */
    private fun legacy(component: Component): String {
        val out = StringBuilder()
        component.visitWithoutResult(FormattedText.StyledContentConsumer<net.minecraft.util.Unit> { style, text ->
            if (text.isNotEmpty()) {
                style.color?.let { out.append(colorCode(it.value)) }
                if (style.isBold) out.append("§l")
                out.append(text)
            }
            Optional.empty()
        }, Style.EMPTY)
        return out.toString()
    }

    private val LEGACY_COLORS = intArrayOf(
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF,
    )

    private fun colorCode(rgb: Int): String {
        val index = LEGACY_COLORS.indexOf(rgb and 0xFFFFFF)
        return if (index >= 0) "§" + "0123456789abcdef"[index] else "§#%06X".format(rgb and 0xFFFFFF)
    }
}
