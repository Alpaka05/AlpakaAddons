package net.alpaka.addons.features.gallery

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.cosmetics.RareDrops
import net.alpaka.addons.features.gallery.GalleryLines.Tier
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.ItemNames
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.features.slayer.SlayerQuestDetector
import net.alpaka.addons.features.slayer.SlayerTimer
import net.alpaka.addons.features.slayer.SlayerType
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import java.util.Locale
import java.util.Optional

/**
 * The Drop Gallery: a picture of the moments worth keeping, taken by itself, and a gallery to look
 * at them in. The moments are a rare drop, a new personal best and a level up, each read from the
 * chat line Hypixel sends for it (a slayer boss's best time from the Slayer Timer, which measures
 * it). [GalleryCapture] takes the picture, [GalleryScreen] shows them.
 *
 * Nothing here sends anything to the server: it reads chat and writes files.
 */
object DropGallery {
    @JvmField var OPEN_KEY: KeyMapping? = null

    /** The lowest drop that is kept, as the setting lists them. */
    @JvmField val LOWEST_DROP_NAMES = arrayOf("Rare", "Very Rare", "Crazy Rare", "Pray to RNGesus")
    private val LOWEST_DROP_TIERS = arrayOf(Tier.RARE, Tier.VERY_RARE, Tier.CRAZY_RARE, Tier.PRAY_TO_RNGESUS)

    /** A moment of the same kind and name again within this long is the same moment told twice. */
    private const val REPEAT_MS = 10_000L

    /** How long the summary's floor line names the floor for the record line that follows it. */
    private const val FLOOR_MEMORY_MS = 60_000L

    /** How long a drop that was not kept waits for the RNG meter to say it was the meter's item. */
    private const val METER_MEMORY_MS = 10_000L

    /** The colors Hypixel gives the rarities, Common to Mythic, in a drop's name. */
    private val RARITY_COLORS = intArrayOf(0xFFFFFF, 0x55FF55, 0x5555FF, 0xAA00AA, 0xFFAA00, 0xFF55FF)
    private val RARITY_NAMES = arrayOf("Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic")

    private val recent = HashMap<String, Long>()
    private var floor: String? = null
    private var floorAtMs = 0L

    /** A drop that came and was not kept, in case the RNG meter line after it names it. */
    private class Passed(val moment: Moment, val atMs: Long)
    private val passed = HashMap<String, Passed>()

    @JvmStatic
    fun register() {
        // Unbound until the player picks a key, like every key of the mod.
        OPEN_KEY = AlpakaKeyBinds.register(KeyMapping("key.alpaka.drop_gallery", InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // Lines another mod's chat filter hides still count: they only never reach the chat.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message) }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            for (alias in arrayOf("alpakagallery", "agallery")) {
                dispatcher.register(ClientCommands.literal(alias).executes {
                    // Once the chat that ran the command has closed.
                    Minecraft.getInstance().execute { open(null) }
                    1
                })
            }
        }
    }

    /** Opens the gallery over [parent], which it goes back to; null for none. */
    @JvmStatic
    fun open(parent: Screen?) {
        Minecraft.getInstance().gui.setScreen(GalleryScreen(parent))
    }

    private fun tick(mc: Minecraft) {
        // Drained whether or not a picture is taken: the gallery opens with the feature off too, to
        // look at the pictures already taken.
        var open = false
        while (OPEN_KEY?.consumeClick() == true) open = true
        if (open && mc.gui.screen() == null) open(null)
        GalleryCapture.tick(mc)
        GalleryTextures.tick()
    }

    // ----------------------------------------------------------------------------------------- chat

    private fun onChat(message: Component) {
        val cfg = AlpakaConfig.instance
        if (!cfg.dropGalleryEnabled) return
        val mc = Minecraft.getInstance()
        if (mc.level == null) return
        val line = SlayerDropTracker.cleanColor(message.string)
        when (val found = GalleryLines.parse(line, mc.user.name) ?: return) {
            is GalleryLines.Drop -> if (cfg.dropGalleryDrops) onDrop(message, line, found)
            is GalleryLines.RngMeter -> if (cfg.dropGalleryDrops) onMeter(line, found)
            is GalleryLines.SkillLevel -> if (cfg.dropGallerySkills) {
                take(Moment(MomentKind.LEVEL_UP, "${found.skill} ${found.level}", "Skill Level Up",
                    icon = skillIcon(found.skill), island = islandNow(), line = line.trim(),
                    stillWanted = { wanted { it.dropGallerySkills } }))
            }
            is GalleryLines.CatacombsLevel -> if (cfg.dropGalleryCatacombs) {
                take(Moment(MomentKind.LEVEL_UP, "Catacombs ${found.level}", "Catacombs Level Up",
                    icon = "minecraft:wither_skeleton_skull", island = islandNow(), line = line.trim(),
                    stillWanted = { wanted { it.dropGalleryCatacombs } }))
            }
            is GalleryLines.DungeonFloor -> {
                floor = found.floor
                floorAtMs = System.currentTimeMillis()
            }
            is GalleryLines.DungeonRecord -> if (cfg.dropGalleryBests) {
                val known = floor?.takeIf { System.currentTimeMillis() - floorAtMs <= FLOOR_MEMORY_MS }
                take(Moment(MomentKind.PERSONAL_BEST, known ?: "Defeated ${found.boss}",
                    "New Record: ${GalleryLines.formatRun(found.timeMs)}" + (if (known != null) " · ${found.boss}" else ""),
                    icon = "minecraft:clock", island = islandNow(), line = line.trim(),
                    stillWanted = { wanted { it.dropGalleryBests } }))
            }
        }
    }

    private fun onDrop(message: Component, line: String, drop: GalleryLines.Drop) {
        val cfg = AlpakaConfig.instance
        ItemNames.refresh()
        ItemPrices.refresh()
        val color = colorAt(message, drop.nameStart)
        val rarity = drop.petRarity.takeIf { it >= 0 } ?: color?.let { RARITY_COLORS.indexOf(it) } ?: -1

        var boss = if (drop.slayer) SlayerQuestDetector.currentOrRecent() else null
        if (boss != null && SlayerDropTracker.isInRift()) boss = SlayerType.VAMPIRE
        val headline = boss?.rngDropItem?.equals(drop.name, ignoreCase = true) == true

        // The id may not be known yet while the item lists load: asked again when the picture is taken.
        var id = idFor(drop, rarity)
        val idNow = { id ?: idFor(drop, rarity).also { id = it } }
        val value = { ItemPrices.quote(idNow())?.price()?.times(drop.amount) }

        val detail = buildList {
            add(drop.tier.label)
            if (drop.tier == Tier.PET && rarity in RARITY_NAMES.indices) add(RARITY_NAMES[rarity])
            boss?.let { add(bossName(it)) }
        }.joinToString(" · ")
        val title = if (drop.amount > 1) "${drop.amount}x ${drop.name}" else drop.name
        // A slayer's headline drop and a dye of the player's own are always kept, whatever the tier
        // and price: they are what the grind is for.
        val special = headline || drop.tier == Tier.DYE
        val moment = Moment(MomentKind.DROP, title, detail, itemId = id, island = islandNow(), line = line.trim(),
            stillWanted = { wanted { it.dropGalleryDrops } && (special || worthEnough(value())) },
            valueLater = value, itemLater = idNow)
        val lowest = LOWEST_DROP_TIERS[cfg.dropGalleryLowestDrop.coerceIn(0, LOWEST_DROP_TIERS.size - 1)]
        val key = drop.name.lowercase(Locale.ROOT)
        if (special || (drop.rank(rarity) >= lowest.ordinal && worthEnough(value()))) {
            take(moment, key)
        } else {
            val now = System.currentTimeMillis()
            passed.entries.removeIf { now - it.value.atMs > METER_MEMORY_MS }
            passed[key] = Passed(moment, now)
        }
    }

    /**
     * The RNG meter was full and gave its item: always kept. The drop line usually comes first: that
     * drop then becomes the meter's, whether it waits for its picture or was not worth one. A meter
     * item from a dungeon chest has no drop line.
     */
    private fun onMeter(line: String, meter: GalleryLines.RngMeter) {
        val now = System.currentTimeMillis()
        val key = meter.item.lowercase(Locale.ROOT)
        val detail = "RNG Meter · ${meter.source}"
        val stillWanted = { wanted { it.dropGalleryDrops } }
        // Waiting already: changed in place, so the Minimum Value can no longer turn it away.
        if (GalleryCapture.amend(momentKey(MomentKind.DROP, key)) { it.with(detail, stillWanted) }) return
        val before = passed.remove(key)?.takeIf { now - it.atMs <= METER_MEMORY_MS }?.moment
        val moment = if (before != null) {
            before.with(detail, stillWanted)
        } else {
            var id: String? = null
            val idNow = { id ?: meterId(meter.item).also { id = it } }
            Moment(MomentKind.DROP, meter.item, detail, itemId = idNow(), island = islandNow(), line = line.trim(),
                stillWanted = stillWanted,
                valueLater = { ItemPrices.quote(idNow())?.price() }, itemLater = idNow)
        }
        take(moment, key)
    }

    /** The Slayer Timer measured a boss faster than the best before: [previousMs]. */
    @JvmStatic
    fun onSlayerBest(type: SlayerType, tier: Int, ms: Long, previousMs: Long) {
        val cfg = AlpakaConfig.instance
        if (!cfg.dropGalleryEnabled || !cfg.dropGalleryBests) return
        if (Minecraft.getInstance().level == null) return
        val numeral = arrayOf("", "I", "II", "III", "IV", "V").getOrElse(tier) { "" }
        val title = if (numeral.isEmpty()) bossName(type) else "${bossName(type)} $numeral"
        take(Moment(MomentKind.PERSONAL_BEST, title,
            "New Best: ${SlayerTimer.format(ms)} (was ${SlayerTimer.format(previousMs)})",
            icon = "minecraft:clock", island = islandNow(),
            stillWanted = { wanted { it.dropGalleryBests } }))
    }

    /**
     * Hands the moment to the camera, once: Hypixel and other mods sometimes tell a moment twice,
     * and a drop can come as its line and the RNG meter's.
     */
    private fun take(moment: Moment, key: String = moment.title.lowercase(Locale.ROOT)) {
        val now = System.currentTimeMillis()
        recent.entries.removeIf { now - it.value > REPEAT_MS }
        val full = momentKey(moment.kind, key)
        if (full in recent) return
        recent[full] = now
        GalleryCapture.request(full, moment)
    }

    private fun momentKey(kind: MomentKind, key: String): String = kind.id + ":" + key

    /** Whether the gallery and the moment's own switch are still on when the picture is due. */
    private inline fun wanted(switch: (AlpakaConfig) -> Boolean): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.dropGalleryEnabled && switch(cfg)
    }

    /** A drop's worth against the Minimum Value: one without a known price is kept. */
    private fun worthEnough(value: Double?): Boolean {
        val min = AlpakaConfig.instance.dropGalleryMinValue
        if (min <= 0f || value == null) return true
        return value >= min * 1_000_000.0
    }

    private fun bossName(type: SlayerType): String = type.bossNames.firstOrNull() ?: type.display

    /** Where the player is: the island the tab list names, or nothing off SkyBlock. */
    private fun islandNow(): String {
        devIsland?.let { return it }
        if (!SkyblockUtils.isOnSkyblock()) return ""
        Islands.fromTabLines(SkyblockUtils.getTabListLines())?.let { return it }
        val known = Islands.current()
        return if (Islands.isKnown() && known != Islands.EVERYWHERE && known != Islands.OUTSIDE) known else ""
    }

    // ---------------------------------------------------------------------------- screenshot tour

    private var devIsland: String? = null

    /**
     * For the screenshot tour, which has no Hypixel: a chat line as if Hypixel had sent it, shown
     * in the chat and read as any other, on [island].
     */
    @JvmStatic
    fun devChat(line: String, island: String) = devAt(island) {
        val message = Component.literal(line)
        Minecraft.getInstance().gui.hud.chat.addServerSystemMessage(message)
        onChat(message)
    }

    /** For the screenshot tour: whatever [action] makes a moment of, on [island]. */
    @JvmStatic
    fun devAt(island: String, action: Runnable) {
        devIsland = island
        try {
            action.run()
        } finally {
            devIsland = null
        }
    }

    // ----------------------------------------------------------------------------------- item looks

    /** The market id of a drop, for its price and look; null while the item lists load or for one they lack. */
    private fun idFor(drop: GalleryLines.Drop, rarity: Int): String? {
        if (drop.tier == Tier.PET) return if (rarity < 0) null else RareDrops.petId(drop.name, rarity, nameIndex())
        // The name's color is its rarity, which tells apart items of one name (the pet items).
        val itemRarity = if (drop.tier == Tier.DYE) -1 else rarity
        return RareDrops.bookId(drop.name) { ItemPrices.quote(it) != null } ?: nameIndex()?.id(drop.name, itemRarity)
            ?: RareDrops.runeId(drop.name) ?: RareDrops.dyeId(drop.name)
    }

    /** The RNG meter names its item as the menus do: "Enchanted Book (Rejuvenate I)" for a book. */
    private fun meterId(name: String): String? =
        RareDrops.bookId(name) { ItemPrices.quote(it) != null } ?: nameIndex()?.id(name)
            ?: RareDrops.runeId(name) ?: RareDrops.dyeId(name)

    private var index: RareDrops.NameIndex? = null
    private var indexSources = 0

    /** Item ids by name, built again as each of the two item lists comes in; null before either. */
    private fun nameIndex(): RareDrops.NameIndex? {
        val hypixel = ItemIcons.skyblockItems()
        val others = ItemNames.all()
        val sources = (if (hypixel != null) 1 else 0) or (if (others != null) 2 else 0)
        if (sources == 0) return null
        if (sources != indexSources) {
            index = RareDrops.NameIndex(hypixel ?: emptyMap(), others)
            indexSources = sources
        }
        return index
    }

    /** The item that stands for a skill's level up in the gallery. */
    private fun skillIcon(skill: String): String = "minecraft:" + when (skill.lowercase(Locale.ROOT)) {
        "combat" -> "stone_sword"
        "mining" -> "stone_pickaxe"
        "farming" -> "golden_hoe"
        "foraging" -> "jungle_sapling"
        "fishing" -> "fishing_rod"
        "enchanting" -> "enchanting_table"
        "alchemy" -> "brewing_stand"
        "taming" -> "bone"
        "carpentry" -> "crafting_table"
        "runecrafting" -> "magma_cream"
        "social" -> "emerald"
        "hunting" -> "lead"
        else -> "experience_bottle"
    }

    /**
     * The color of the character at [index] of the line's plain text: the color Hypixel gave the
     * item's name, which is its rarity's. From the line's styles and any color codes inside its text.
     * The same reading as the Rare Drop Animation's.
     */
    private fun colorAt(message: Component, index: Int): Int? {
        var seen = 0
        val found = message.visit(FormattedText.StyledContentConsumer<Int> { style, text ->
            var color = style.color?.value ?: -1
            var i = 0
            while (i < text.length) {
                if (text[i] == '§' && i + 1 < text.length) {
                    val format = ChatFormatting.getByCode(text[i + 1])
                    if (format == ChatFormatting.RESET) color = style.color?.value ?: -1
                    else if (format != null) TextColor.fromLegacyFormat(format)?.let { color = it.value }
                    i += 2
                    continue
                }
                if (seen == index) return@StyledContentConsumer Optional.of(color)
                seen++
                i++
            }
            Optional.empty()
        }, -1, Style.EMPTY)
        return found.orElse(-1).takeIf { it >= 0 }
    }
}
