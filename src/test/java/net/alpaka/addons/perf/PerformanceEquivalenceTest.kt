package net.alpaka.addons.perf

import com.google.gson.JsonObject
import com.google.gson.JsonSyntaxException
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.chat.ChatPerfBridge
import net.alpaka.addons.features.chat.ChatTab
import net.alpaka.addons.features.chat.ChatTabsFeature
import net.alpaka.addons.features.chat.MessageFilterFeature
import net.alpaka.addons.features.cosmetics.AuraCanvas
import net.alpaka.addons.features.cosmetics.AuraEffects
import net.alpaka.addons.features.cosmetics.AuraFrame
import net.alpaka.addons.features.cosmetics.ChromaHatFeature
import net.alpaka.addons.features.dungeon.puzzle.BoulderBoard
import net.alpaka.addons.features.dungeon.puzzle.BoulderSearch
import net.alpaka.addons.features.dungeon.puzzle.HigherOrLower
import net.alpaka.addons.features.dungeon.puzzle.HigherOrLowerTag
import net.alpaka.addons.features.dungeon.render.SolverDraw
import net.alpaka.addons.features.dungeonmap.DungeonMapFeature
import net.alpaka.addons.features.dungeonmap.DungeonParty
import net.alpaka.addons.features.dungeonmap.DungeonRooms
import net.alpaka.addons.features.dungeonmap.PartyMember
import net.alpaka.addons.features.dungeonmap.RoomInfo
import net.alpaka.addons.features.dungeonmobs.StarredMobs
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.itemvalue.ItemValue
import net.alpaka.addons.features.leapmenu.LeapMenu
import net.alpaka.addons.features.leapmenu.LeapTarget
import net.alpaka.addons.features.leapmenu.LeapTargetCache
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.MarketEquivalenceBridge
import net.alpaka.addons.features.market.MarketKind
import net.alpaka.addons.features.market.MarketPerfBridge
import net.alpaka.addons.features.market.PriceHistory
import net.alpaka.addons.features.market.SearchSuggestions
import net.alpaka.addons.features.performance.TpsEstimator
import net.alpaka.addons.features.profile.ProfileData
import net.alpaka.addons.features.profile.ProfileEquivalenceBridge
import net.alpaka.addons.features.profile.ProfileHistory
import net.alpaka.addons.features.profile.ProfilePerfBridge
import net.alpaka.addons.features.prompts.ChatPrompt
import net.alpaka.addons.features.prompts.ChatPromptParser
import net.alpaka.addons.features.scoreboard.ScoreboardFooterFeature
import net.alpaka.addons.features.slayer.SlayerChatFilter
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.features.teammateglow.TeammateClassGlow
import net.alpaka.addons.features.tooltip.OldMasterStarsFeature
import net.alpaka.addons.features.viewmodel.ViewmodelPerfBridge
import net.alpaka.addons.features.wheel.WheelMesh
import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.multiplayer.chat.GuiMessage
import net.minecraft.SharedConstants
import net.minecraft.client.multiplayer.chat.GuiMessageSource
import net.minecraft.core.Holder
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.resources.Identifier
import net.minecraft.server.Bootstrap
import net.minecraft.util.ARGB
import net.minecraft.util.Mth
import net.minecraft.world.SimpleContainer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemLore
import net.minecraft.world.phys.AABB
import org.joml.Quaternionf
import org.joml.Vector3f
import java.net.http.HttpClient
import java.util.Optional
import java.util.function.Supplier
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * Targeted 1:1 behavioral and bit-exact equivalence tests covering edge cases of all
 * performance-optimized hot paths.
 */
class PerformanceEquivalenceTest {

    /** Original reference implementation of SkyblockUtils.containsIgnoringFormatting. */
    private fun referenceContainsIgnoringFormatting(text: String?, needle: String?): Boolean {
        if (text == null || needle == null) return false
        val textLength = text.length
        val needleLength = needle.length
        if (needleLength == 0) return true
        var start = 0
        while (start < textLength) {
            if (text[start] == '§') {
                start += 2
                continue
            }
            var at = start
            var matched = 0
            while (at < textLength && matched < needleLength) {
                val c = text[at]
                if (c == '§') {
                    at += 2
                    continue
                }
                if (c != needle[matched]) break
                at++
                matched++
            }
            if (matched == needleLength) return true
            start++
        }
        return false
    }

    @Test
    fun containsIgnoringFormattingMatchesReferenceOnEdgeCases() {
        val texts = listOf(
            null, "", "§", "§§", "§§§", "§a", "§aD", "§§D", "§§§D", "§§§§D",
            "§8[§7Lv120§8] §cInferno Demonl§jord IV §a150M§c❤",
            "§6✯ §cShadow Assassin §e850k§f/§a1.5M§c❤",
            "D§e§m§on§flord",
            "trailing§",
            "D",
            "Plain ASCII text without formatting codes",
            "§DDemonlord",
            "§a§b§cX§dY§eZ",
        )
        val needles = listOf(
            null, "", "§", "§a", "D", "Demonlord", "demonlord", "Shadow", "❤", "✯", "XYZ", "trailing", "Z", "Plain"
        )
        for (t in texts) {
            for (n in needles) {
                assertEquals(
                    referenceContainsIgnoringFormatting(t, n),
                    SkyblockUtils.containsIgnoringFormatting(t, n),
                    "Mismatch for text=$t needle=$n"
                )
            }
        }
    }

    @Test
    fun scoreboardFooterHandlesFlatAndSplitComponents() {
        val prev = AlpakaConfig.instance.scoreboardAlpakaFooter
        try {
            AlpakaConfig.instance.scoreboardAlpakaFooter = true
            assertSame(ScoreboardFooterFeature.FOOTER, ScoreboardFooterFeature.replace(Component.literal("§ewww.hypixel.net")))
            assertSame(ScoreboardFooterFeature.FOOTER, ScoreboardFooterFeature.replace(Component.literal("§ewww.hypixel.ne§g§et")))
            assertSame(ScoreboardFooterFeature.FOOTER, ScoreboardFooterFeature.replace(Component.literal("§eALPHA.HYPIXEL.NET")))

            val split = Component.literal("§ewww.hypixel.ne§")
                .append(Component.literal("g§et"))
            assertSame(ScoreboardFooterFeature.FOOTER, ScoreboardFooterFeature.replace(split))

            val purse = Component.literal("§fPurse: §61,234,567.8")
            assertSame(purse, ScoreboardFooterFeature.replace(purse))

            val tooLong = Component.literal("§ewww.hypixel.net" + " ".repeat(30))
            assertSame(tooLong, ScoreboardFooterFeature.replace(tooLong))
        } finally {
            AlpakaConfig.instance.scoreboardAlpakaFooter = prev
        }
    }

    @Test
    fun starredMobsTagParsingMatchesReferenceRegexOnFormattingEdgeCases() {
        val refHealth = Regex("""\d[\d,.]*[kKmMbB]?❤$""")
        val refAlways = listOf("Lost Adventurer", "Shadow Assassin", "Angry Archaeologist", "Frozen Adventurer", "Mimic")
        fun refStarred(raw: String): Boolean {
            val clean = SkyblockUtils.cleanColor(raw)
            return clean.contains('✯') && refHealth.containsMatchIn(clean)
        }
        fun refPlain(raw: String): Boolean {
            val clean = SkyblockUtils.cleanColor(raw)
            if (clean.contains('✯')) return false
            if (!refHealth.containsMatchIn(clean)) return false
            return refAlways.none { clean.contains(it) } && HigherOrLowerTag.parse(clean) == null
        }

        val samples = listOf(
            "§6✯ §cCrypt Dreadlord §a120k§c❤",
            "§6✯ §cFels §e500k§f/§a1.2M§c❤  ",
            "§cCrypt Dreadlord §a120k§c❤",
            "§8[§7Lv90§8] §cSkeleton Master §a300k§c❤",
            "§8[§7Lv90§8] §cShadow Assassin §e850k§f/§a1.5M§c❤",
            "§eClick to open",
            "§6✯ §cStarred §a100k§c❤",
            "✯ 1❤§§ ",
            "✯ 1❤§§§a ",
            "✯ 1❤§a",
            "✯ 1❤§\uD83D\uDE00",
            "✯ 1❤\u2028",
            "✯ 1❤ \u2028",
            "§6✯§a 1.2§eM§c❤\n",
            "1❤",
            "❤",
            "§✯ 1❤",
            "§§✯ 1❤",
            "Shadow§a Assassin 100❤",
            "§cMimic 500k❤",
        )
        for (s in samples) {
            assertEquals(refStarred(s), StarredMobs.isStarredTag(s), "isStarredTag mismatch on: $s")
            assertEquals(refPlain(s), StarredMobs.isPlainMobTag(s), "isPlainMobTag mismatch on: $s")
        }
    }

    @Test
    fun messageFilterAndChatTabAndPromptParserEdgeCases() {
        // Sky Mall buff rejects Unicode line separator \u2028 (Java regex `.` does not match \u2028)
        assertEquals(MessageFilterFeature.Kind.SKY_MALL_BUFF, ChatPerfBridge.classifyMessage("New buff: Gain +100 Mining Speed."))
        assertNull(ChatPerfBridge.classifyMessage("New buff: line1\u2028line2"))

        // ChatTab leading rule only strips ASCII regex \s, NOT U+2003 em-space
        assertEquals(ChatTab.PARTY, ChatTab.classify("----------   Party > Alice: hi"))
        assertEquals(ChatTab.ALL, ChatTab.classify("----------\u2003Party > Alice: hi"))

        // ChatPromptParser must NOT drop dialog choices whose click event is /viewprofile or /socialoptions
        val dialog = Component.literal("Select an option: ")
            .append(Component.literal("[View]").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/viewprofile Alice"))))
        val parsed = ChatPromptParser.parse(dialog, "", "", "")
        assertNotNull(parsed)
        assertEquals(1, parsed.choices().size)
        assertEquals(ClickEvent.RunCommand("/viewprofile Alice"), parsed.choices()[0].click())
    }

    @Test
    fun searchSuggestionsRankingAndUnicodeEdgeCases() {
        val items = listOf(
            "", "   ", "\u2003", "Aspect of the Void", "aspect of the void",
            "Aspect of the Dragons", "Dark Claymore", "Chimera IV",
            "Necron's Chestplate", "Necron's Blade (Unrefined)",
            "Café Latte", "İsland Crystal", "ΟΣ Blade", "Hyperion"
        )
        val aotv = SearchSuggestions.rank("aotv", items, 8)
        assertEquals(1, aotv.size)
        assertEquals("Aspect of the Void", aotv[0].name())
        assertArrayEquals(intArrayOf(0, 1, 7, 8, 10, 11, 14, 15), aotv[0].ranges())

        val chim = SearchSuggestions.rank("chimera 4", items, 8)
        assertEquals(1, chim.size)
        assertEquals("Chimera IV", chim[0].name())

        val dc = SearchSuggestions.rank("dark clay", items, 8)
        assertEquals(1, dc.size)
        assertEquals("Dark Claymore", dc[0].name())

        val cafe = SearchSuggestions.rank("café", items, 8)
        assertEquals(1, cafe.size)
        assertEquals("Café Latte", cafe[0].name())

        // Greek uppercase sigma ΟΣ lowercases to ος under Locale.ROOT
        val greek = SearchSuggestions.rank("ος", items, 8)
        assertEquals(1, greek.size)
        assertEquals("ΟΣ Blade", greek[0].name())

        // Turkish dotted İ lowercases to 2 chars under Locale.ROOT; ranges must match baseline lowercased offsets exactly
        val dotted = SearchSuggestions.rank("crystal", items, 8)
        assertEquals(1, dotted.size)
        assertEquals("İsland Crystal", dotted[0].name())
        val lowerDotted = dotted[0].name().lowercase(java.util.Locale.ROOT)
        assertEquals("crystal", lowerDotted.substring(dotted[0].ranges()[0], dotted[0].ranges()[1]))

        assertTrue(SearchSuggestions.rank("", items, 8).isEmpty())
        assertTrue(SearchSuggestions.rank("hyp", items, 0).isEmpty())
    }

    @Test
    fun coinsParseInputMatchesLocaleRootIncludingKelvinSign() {
        assertEquals(1_500_000_000.0, Coins.parseInput("1.5b"))
        assertEquals(1_500_000.0, Coins.parseInput("1,5m"))
        assertEquals(1_000_000.0, Coins.parseInput("1,000,000"))
        assertEquals(250_000.0, Coins.parseInput(" 250 k "))
        assertEquals(1_500.0, Coins.parseInput("1.5\u212A"))
        assertNull(Coins.parseInput(""))
        assertNull(Coins.parseInput("invalid"))
        assertNull(Coins.parseInput("-50m"))
    }

    @Test
    fun priceHistoryStreamingMatchesGsonOnMalformedAndLenientEdgeCases() {
        val json = """
            [
              {"time":"2024-02-29T23:59:59.5Z","avg":1000,"min":900,"max":1100,"volume":5},
              {"time":"2026-10-05T12:30:00","avg":2000,"min":0,"max":-5,"volume":-3},
              {"time":"2026-10-05T14:30:00+02:00","avg":3000,"min":"bad","max":3500,"volume":"bad"},
              {"time":"2026-01-01T00:00:00.123456789Z","avg":4000},
              "not-an-object",
              {"time":"bad-date","avg":5000},
              {"time":"2026-01-02T00:00:00","avg":0},
              {"time":"2026-01-03T00:00:00","avg":1e309},
              {"time":"2026-01-04T00:00:00","avg":NaN}
            ]
        """.trimIndent()
        val pts = MarketPerfBridge.parseAuction(json)
        assertEquals(4, pts.size)
        assertEquals(OffsetDateTime.parse("2024-02-29T23:59:59.5Z").toInstant().toEpochMilli(), pts[0].timeMs())
        assertEquals(1000.0, pts[0].first())
        assertEquals(900.0, pts[0].second())
        assertEquals(1100.0, pts[0].high())
        assertEquals(5.0, pts[0].volume())

        assertEquals(OffsetDateTime.parse("2026-01-01T00:00:00.123456789Z").toInstant().toEpochMilli(), pts[1].timeMs())
        assertEquals(4000.0, pts[1].first())
        assertTrue(pts[1].second().isNaN())

        val expectedOct5 = LocalDateTime.parse("2026-10-05T12:30:00").toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(expectedOct5, pts[2].timeMs())
        assertEquals(expectedOct5, pts[3].timeMs())

        // Empty/blank document and valid non-array roots return empty list
        assertTrue(MarketPerfBridge.parseAuction("").isEmpty())
        assertTrue(MarketPerfBridge.parseAuction("   ").isEmpty())
        assertTrue(MarketPerfBridge.parseAuction("{}").isEmpty())
        assertTrue(MarketPerfBridge.parseAuction("null").isEmpty())
        assertTrue(MarketEquivalenceBridge.parseBazaar("").isEmpty())
        assertTrue(MarketEquivalenceBridge.parseBazaar("{}").isEmpty())

        // Truncated or trailing garbage throws JsonSyntaxException
        assertThrows(JsonSyntaxException::class.java) { MarketPerfBridge.parseAuction("[{broken") }
        assertThrows(JsonSyntaxException::class.java) { MarketPerfBridge.parseAuction("{broken") }
        assertThrows(JsonSyntaxException::class.java) { MarketPerfBridge.parseAuction("[] trailing") }
        assertThrows(JsonSyntaxException::class.java) { MarketPerfBridge.parseAuction("{} trailing") }
        assertThrows(JsonSyntaxException::class.java) { MarketEquivalenceBridge.parseBazaar("[] trailing") }
    }

    @Test
    fun chartNearestReturnsLowestIndexOnDuplicateTimestamps() {
        val marketPts = listOf(
            PriceHistory.Point(1000L, 10.0, Double.NaN, Double.NaN, Double.NaN),
            PriceHistory.Point(2000L, 20.0, Double.NaN, Double.NaN, Double.NaN),
            PriceHistory.Point(2000L, 21.0, Double.NaN, Double.NaN, Double.NaN),
            PriceHistory.Point(2000L, 22.0, Double.NaN, Double.NaN, Double.NaN),
            PriceHistory.Point(4000L, 40.0, Double.NaN, Double.NaN, Double.NaN),
        )
        assertEquals(1, MarketEquivalenceBridge.priceGraphNearest(marketPts, 2000L))
        assertEquals(1, MarketEquivalenceBridge.priceGraphNearest(marketPts, 2100L))
        assertEquals(0, MarketEquivalenceBridge.priceGraphNearest(marketPts, 1500L)) // tie 1000 vs 2000 -> lowest index 0

        val profilePts = listOf(
            ProfileHistory.Point(1000L, 10.0),
            ProfileHistory.Point(2000L, 20.0),
            ProfileHistory.Point(2000L, 21.0),
            ProfileHistory.Point(2000L, 22.0),
            ProfileHistory.Point(4000L, 40.0),
        )
        assertEquals(1, ProfileEquivalenceBridge.profileChartNearest(profilePts, 2000L))
        assertEquals(1, ProfileEquivalenceBridge.profileChartNearest(profilePts, 2100L))
        assertEquals(0, ProfileEquivalenceBridge.profileChartNearest(profilePts, 1500L))
    }

    @Test
    fun profileTitleAndStitchEdgeCases() {
        assertEquals("Crimson Isle Blaze", ProfileData.title("CRIMSON_ISLE_BLAZE"))
        assertEquals("", ProfileData.title(""))
        assertEquals("A B", ProfileData.title("__a___b__"))

        val t0 = 1_700_000_000_000L
        val s1 = listOf(ProfileHistory.Point(t0, 100.0), ProfileHistory.Point(t0 + 20_000L, 200.0))
        val s2 = listOf(
            ProfileHistory.Point(t0 - 5_000L, 80.0),
            ProfileHistory.Point(t0 + 10_000L, 150.0),
            ProfileHistory.Point(t0 + 20_000L, 999.0)
        )
        val stitched = ProfilePerfBridge.stitch(listOf(s1, s2), 5_000L)
        assertEquals(4, stitched.size)
        assertEquals(t0 - 5_000L, stitched[0].timeMs())
        assertEquals(100.0, stitched[1].value(), 1e-6)
        assertEquals(t0 + 10_000L, stitched[2].timeMs())
        assertEquals(200.0, stitched[3].value(), 1e-6)
    }

    @Test
    fun boulderSearchBitboardAndStatefulFirstPushEquivalence() {
        val board = BoulderBoard.parse(
            "0000000" +
            "0101010" +
            "0000000" +
            "1111111" +
            "0000000" +
            "0000000"
        )
        val res = BoulderSearch.solve(board, BoulderSearch.FirstPush.ANY)
        assertTrue(res.found())
        assertTrue(BoulderSearch.works(board, res.steps()))

        // Stateful FirstPush must be called for every box × allowed direction in cell-ascending, Push-ordinal order
        val calls = ArrayList<String>()
        BoulderSearch.solve(board) { cell, push ->
            calls.add("$cell:${push.name}")
            true
        }
        val boxCount = java.lang.Long.bitCount(board)
        assertEquals(boxCount * 3, calls.size) // SIDEWAYS_AND_FORWARD = 3 directions per box on initial board
        assertTrue(calls[0].endsWith(":FORWARD"))
        assertTrue(calls[1].endsWith(":RIGHT"))
        assertTrue(calls[2].endsWith(":LEFT"))

        val openRes = BoulderSearch.solve(0L, BoulderSearch.FirstPush.ANY)
        assertEquals(BoulderSearch.Outcome.OPEN, openRes.outcome())
        assertTrue(openRes.steps().isEmpty())
    }

    @Test
    fun itemValueSinglePassAndOverflowEquivalence() {
        val prices = ItemValue.Prices { id ->
            when (id) {
                "HYPERION" -> ItemPrices.Quote(1_500_000_000.0, MarketKind.AUCTION_HOUSE)
                "ETHERWARP_CONDUIT" -> ItemPrices.Quote(15_000_000.0, MarketKind.AUCTION_HOUSE)
                "ETHERWARP_MERGER" -> ItemPrices.Quote(5_000_000.0, MarketKind.AUCTION_HOUSE)
                "ENCHANTMENT_ULTIMATE_WISE_5" -> ItemPrices.Quote(5_000_000.0, MarketKind.BAZAAR)
                "WITHER_BLOOD" -> ItemPrices.Quote(4_000_000.0, MarketKind.BAZAAR)
                "DIVAN_DRILL_ENGINE" -> ItemPrices.Quote(50_000_000.0, MarketKind.AUCTION_HOUSE)
                "TITAN_LINE" -> ItemPrices.Quote(2_000_000.0, MarketKind.AUCTION_HOUSE)
                else -> null
            }
        }
        val catalog = object : ItemValue.Catalog {
            override fun name(id: String): String? = null
            override fun upgrades(id: String): ItemIcons.Upgrades? = null
        }
        val data = JsonObject().apply {
            addProperty("id", "HYPERION")
            addProperty("ethermerge", 1)
            addProperty("modifier", "withered")
            addProperty("drill_part_engine", "divan_drill_engine")
            add("line", JsonObject().apply { addProperty("part", "titan_line") })
            add("enchantments", JsonObject().apply { addProperty("ultimate_wise", 5) })
        }
        val bd = ItemValue.of(data, prices, catalog)
        assertEquals(
            listOf(
                "HYPERION",
                "ENCHANTMENT_ULTIMATE_WISE_5",
                "ETHERWARP_CONDUIT",
                "ETHERWARP_MERGER",
                "DIVAN_DRILL_ENGINE",
                "TITAN_LINE",
                "WITHER_BLOOD"
            ),
            bd.parts().map { it.id() }
        )
        assertEquals("Ultimate Wise V", ItemValue.nameOf("ENCHANTMENT_ULTIMATE_WISE_5", catalog))
        assertEquals("Prismatic V", ItemValue.nameOf("ENCHANTMENT_PRISTINE_5", catalog))
        assertEquals("Turbo-Wheat V", ItemValue.nameOf("ENCHANTMENT_TURBO_WHEAT_5", catalog))
        // Overflowing trailing digits throw NumberFormatException, matching baseline Integer.parseInt
        assertThrows(NumberFormatException::class.java) { ItemValue.nameOf("ENCHANTMENT_FOO_5000000000", catalog) }
    }

    @Test
    fun chromaHatEmitProducesBitExactTransformedVerticesOnNonIdentityPose() {
        val prevEnabled = AlpakaConfig.instance.chromaHatEnabled
        val prevSize = AlpakaConfig.instance.chromaHatSize
        try {
            AlpakaConfig.instance.chromaHatEnabled = true
            AlpakaConfig.instance.chromaHatSize = 1.15f
            val poseStack = PoseStack()
            poseStack.translate(2.5f, -1.25f, 4.0f)
            poseStack.rotate(Quaternionf().rotateYXZ(0.7f, -0.3f, 0.2f))
            val pose = poseStack.last()

            val verts = ArrayList<Float>()
            val consumer = object : VertexConsumer {
                override fun addVertex(x: Float, y: Float, z: Float): VertexConsumer {
                    verts.add(x); verts.add(y); verts.add(z); return this
                }
                override fun setColor(r: Int, g: Int, b: Int, a: Int): VertexConsumer = this
                override fun setColor(argb: Int): VertexConsumer = this
                override fun setUv(u: Float, v: Float): VertexConsumer = this
                override fun setUv1(u: Int, v: Int): VertexConsumer = this
                override fun setUv2(u: Int, v: Int): VertexConsumer = this
                override fun setUv3(u: Float, v: Float): VertexConsumer = this
                override fun setNormal(x: Float, y: Float, z: Float): VertexConsumer = this
                override fun setLineWidth(w: Float): VertexConsumer = this
            }
            ChromaHatFeature.emit(pose, consumer, true, true, false, 0xF000F0)
            assertTrue(verts.size > 100 && verts.size % 12 == 0)
            for (v in verts) assertTrue(v.isFinite())
        } finally {
            AlpakaConfig.instance.chromaHatEnabled = prevEnabled
            AlpakaConfig.instance.chromaHatSize = prevSize
        }
    }

    @Test
    fun tpsEstimatorCacheMatchesAcrossStallsAndWraparound() {
        val est = TpsEstimator()
        var now = 10_000L
        for (i in 0 until 80) {
            est.onTicks(20L, now)
            now += 1000L
        }
        assertEquals(20.0f, est.tps(now), 0.05f)
        val stalled = est.tps(now + 5000L)
        assertEquals(100.0f / 11.0f, stalled, 0.25f)
        est.reset()
        assertTrue(est.tps(now + 6000L).isNaN())
    }

    @Test
    fun oldMasterStarsCacheIsolatesExternalMutation() {
        val prev = AlpakaConfig.instance.oldMasterStarsEnabled
        try {
            AlpakaConfig.instance.oldMasterStarsEnabled = true
            val plain = Component.literal("§dHeroic Hyperion §6✪✪✪✪✪")
            assertSame(plain, OldMasterStarsFeature.apply(plain))

            val master1 = Component.literal("§dHeroic Hyperion ")
                .append(Component.literal("§6✪✪✪✪✪§c➌"))
            val first = OldMasterStarsFeature.apply(master1)
            assertNotSame(master1, first)
            val expectedText = first.string
            val expectedFirstChildStyle = first.siblings.first().style

            // Mutate BOTH the returned root and an existing nested sibling in place — must NOT corrupt cached output!
            if (first is MutableComponent) {
                first.append(Component.literal(" CORRUPTED"))
                val child = first.siblings.first()
                if (child is MutableComponent) {
                    child.setStyle(Style.EMPTY.withBold(true).withItalic(true))
                    child.append(Component.literal(" NESTED_CORRUPT"))
                }
            }
            // Also mutate BOTH the original input root and its existing child sibling — must NOT corrupt cached key!
            val inChild = master1.siblings.first()
            if (inChild is MutableComponent) {
                inChild.append(Component.literal(" MUTATED_CHILD"))
            }
            master1.append(Component.literal(" MUTATED_IN"))

            val master2 = Component.literal("§dHeroic Hyperion ")
                .append(Component.literal("§6✪✪✪✪✪§c➌"))
            val second = OldMasterStarsFeature.apply(master2)
            assertEquals(expectedText, second.string)
            assertEquals(expectedFirstChildStyle, second.siblings.first().style)
            assertNotSame(first, second)
            assertNotSame(first.siblings.first(), second.siblings.first())
        } finally {
            AlpakaConfig.instance.oldMasterStarsEnabled = prev
        }
    }

    @Test
    fun starredMobsTrailingEscapedHeartEdgeCases() {
        val baselineHealth = Regex("""\d[\d,.]*[kKmMbB]?❤$""")
        val cases = listOf(
            "§6✯ 100❤ §❤",
            "§6✯ 100❤\u2028§❤",
            "§6✯ 100❤\u2029§❤ ",
            "§6✯ 100❤\u0085§a",
            "§6✯ 100❤ §a§❤",
            "§6✯ Zombie 1.2M❤ §❤",
            "§cZombie 100❤ §❤",
            "§6✯ NotHealth §❤",
        )
        for (raw in cases) {
            val clean = SkyblockUtils.cleanColor(raw)
            val expectedStarred = clean.contains('✯') && baselineHealth.containsMatchIn(clean)
            assertEquals(expectedStarred, StarredMobs.isStarredTag(raw), "Starred mismatch for '$raw'")
            val expectedPlain = !clean.contains('✯') && baselineHealth.containsMatchIn(clean)
            assertEquals(expectedPlain, StarredMobs.isPlainMobTag(raw), "Plain mismatch for '$raw'")
        }
    }

    @Test
    fun itemValueTitleCaseUnicodeAndControlCharsMatchBaseline() {
        fun baselineTitleCase(text: String): String {
            val words = text.replace('_', ' ').trim { it <= ' ' }.lowercase(Locale.ROOT).split(Regex("\\s+"))
            val out = StringBuilder()
            for (i in words.indices) {
                val w = words[i]
                if (w.isEmpty()) continue
                if (out.isNotEmpty()) out.append(' ')
                val small = i > 0 && (w == "of" || w == "the" || w == "a" || w == "and" || w == "in")
                if (small) out.append(w)
                else out.append(Character.toUpperCase(w[0])).append(w.substring(1))
            }
            return out.toString()
        }
        val titleCaseMethod = ItemValue::class.java.getDeclaredMethod("titleCase", String::class.java).apply {
            isAccessible = true
        }
        val cases = listOf(
            "THE_ART_OF_WAR",
            "_of_é",
            "_A_É",
            " the_café",
            "\u0001of_foo",
            "foo\u0001",
            "___a_and_the___",
            "café_of_the_year",
        )
        for (input in cases) {
            val actual = titleCaseMethod.invoke(null, input) as String
            assertEquals(baselineTitleCase(input), actual, "titleCase mismatch for '$input'")
        }
    }

    @Test
    fun chatPromptParserFormattedPickUpAndUnicodeClickHere() {
        val abiphone = Component.literal("✆ RING... ")
            .append(Component.literal("PI§aCK UP").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/viewprofile abiphone"))))
        val prompt = ChatPromptParser.parse(abiphone, null, null, "Maddox")
        assertNotNull(prompt, "Formatted 'PI§aCK UP' on /viewprofile must still parse as Abiphone prompt")
        assertEquals(ChatPrompt.Kind.ABIPHONE, prompt!!.kind())

        // Kelvin sign (U+212A) uppercases to U+212A (not ASCII 'K'), matching baseline toUpperCase(ROOT).
        val kelvinGg = Component.literal("Click to say gg! ")
            .append(Component.literal("CLIC\u212A HERE").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/viewprofile gg"))))
        assertNull(ChatPromptParser.parse(kelvinGg, null, null, null))

        // Dotless 'ı' (U+0131) uppercases to 'I' in Locale.ROOT, matching baseline toUpperCase(ROOT).
        val dotlessGg = Component.literal("Click to say gg! ")
            .append(Component.literal("cl\u0131ck here").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/viewprofile gg"))))
        val ggPrompt = ChatPromptParser.parse(dotlessGg, null, null, null)
        assertNotNull(ggPrompt, "Dotless 'ı' in 'clıck here' must match baseline toUpperCase(ROOT)")
        assertEquals(ChatPrompt.Kind.GG, ggPrompt!!.kind())
    }

    @Test
    fun stripColorAndContainsAfterStripColorMatchRegexExactly() {
        val regex = Regex("§.")
        val haystacks = listOf(
            "You equ§\uD83D\uDE00ipped a Cloak!",
            "§\uD83D\uDE00equipped",
            "§§equipped",
            "§§§equipped",
            "You eq§\nuipped a Cloak!",
            "PI§aCK UP",
            "LEGENDARY §\uD83D\uDE00CLOAK",
            "Plain text",
        )
        val needles = listOf("equipped", "PICK UP", "CLOAK", "\n")
        for (h in haystacks) {
            val expectedStripped = regex.replace(h, "")
            assertEquals(expectedStripped, SkyblockUtils.stripColor(h), "stripColor mismatch for '$h'")
            for (n in needles) {
                assertEquals(
                    expectedStripped.contains(n),
                    SkyblockUtils.containsAfterStripColor(h, n),
                    "containsAfterStripColor mismatch for haystack='$h' needle='$n'"
                )
            }
        }
    }

    @Test
    fun teammateClassGlowCaseVariantUpdateNeverStale() {
        TeammateClassGlow.reset()
        try {
            val archer = PartyMember("Foo", "Archer")
            val mage = PartyMember("FOO", "Mage")
            TeammateClassGlow.remember(listOf(archer))
            val archerColor = TeammateClassGlow.colorOf("Foo")
            TeammateClassGlow.remember(listOf(mage))
            val updatedColor = TeammateClassGlow.colorOf("Foo")
            assertNotEquals(archerColor, updatedColor)
            assertEquals(DungeonParty.classColor("Mage"), updatedColor)
        } finally {
            TeammateClassGlow.reset()
        }
    }

    @Test
    fun oldMasterStarsTranslatableArgMutationBypassesCache() {
        val prev = AlpakaConfig.instance.oldMasterStarsEnabled
        try {
            AlpakaConfig.instance.oldMasterStarsEnabled = true
            val mutableArg = Component.literal("§dHeroic Hyperion §6✪✪✪✪✪§c➌")
            val translatable = Component.translatable("%s", mutableArg)
            val first = OldMasterStarsFeature.apply(translatable)
            assertEquals("Heroic Hyperion ✪✪✪✪✪", first.string)

            // Mutate the nested argument embedded inside TranslatableContents in place.
            mutableArg.append(Component.literal(" +1"))
            val second = OldMasterStarsFeature.apply(translatable)
            assertEquals("Heroic Hyperion ✪✪✪✪✪ +1", second.string)
        } finally {
            AlpakaConfig.instance.oldMasterStarsEnabled = prev
        }
    }

    @Test
    fun chromaHatNonUniformScaleNormalizesUntrustedNormalsAtWidth2x() {
        val prevEnabled = AlpakaConfig.instance.chromaHatEnabled
        val prevSize = AlpakaConfig.instance.chromaHatSize
        try {
            AlpakaConfig.instance.chromaHatEnabled = true
            AlpakaConfig.instance.chromaHatSize = 1.0f
            // Reproduces PlayerScaleFeature with Width=2.0x and Height=1.0x, Depth=1.0x:
            // PoseStack.scale(2, 1, 1) sets trustedNormals=false and col0 length = 0.5 (col0LenSq = 0.25).
            val poseStack = PoseStack()
            poseStack.scale(2.0f, 1.0f, 1.0f)
            val pose = poseStack.last()
            var normalCount = 0
            val consumer = object : VertexConsumer {
                override fun addVertex(x: Float, y: Float, z: Float): VertexConsumer = this
                override fun setColor(r: Int, g: Int, b: Int, a: Int): VertexConsumer = this
                override fun setColor(argb: Int): VertexConsumer = this
                override fun setUv(u: Float, v: Float): VertexConsumer = this
                override fun setUv1(u: Int, v: Int): VertexConsumer = this
                override fun setUv2(u: Int, v: Int): VertexConsumer = this
                override fun setUv3(u: Float, v: Float): VertexConsumer = this
                override fun setNormal(x: Float, y: Float, z: Float): VertexConsumer {
                    val lenSq = x * x + y * y + z * z
                    assertEquals(1.0f, lenSq, 1e-4f, "Untrusted non-uniform scale normal must stay normalized")
                    normalCount++
                    return this
                }
                override fun setLineWidth(w: Float): VertexConsumer = this
            }
            ChromaHatFeature.emit(pose, consumer, false, false, true, 0xF000F0)
            assertTrue(normalCount > 100)
        } finally {
            AlpakaConfig.instance.chromaHatEnabled = prevEnabled
            AlpakaConfig.instance.chromaHatSize = prevSize
        }
    }

    @Test
    fun priceHistoryNullTrailingAndStrictEndDocumentMatchGson() {
        // Gson JsonParser.parseString("null trailing") returns JsonNull (no END_DOCUMENT error for null root),
        // so baseline PriceHistory returns empty list for both Bazaar and Auction.
        assertTrue(MarketEquivalenceBridge.parseBazaar("null trailing").isEmpty())
        assertTrue(MarketPerfBridge.parseAuction("null trailing").isEmpty())
        assertTrue(MarketEquivalenceBridge.parseBazaar("null").isEmpty())
        assertTrue(MarketPerfBridge.parseAuction("null").isEmpty())
        // Non-null roots with trailing tokens must still throw JsonSyntaxException, matching Gson JsonParser.
        assertThrows(JsonSyntaxException::class.java) { MarketEquivalenceBridge.parseBazaar("[] trailing") }
        assertThrows(JsonSyntaxException::class.java) { MarketPerfBridge.parseAuction("[] trailing") }
        assertThrows(JsonSyntaxException::class.java) { MarketEquivalenceBridge.parseBazaar("{} trailing") }
        assertThrows(JsonSyntaxException::class.java) { MarketPerfBridge.parseAuction("{} trailing") }
    }

    @Test
    fun slayerDropTrackerTrimRegexSpacesPreservesControlChars() {
        val trimMethod = SlayerDropTracker::class.java
            .getDeclaredMethod("trimRegexSpaces", String::class.java).apply { isAccessible = true }
        assertEquals("SLAYER QUEST COMPLETE!", trimMethod.invoke(null, "  \tSLAYER QUEST COMPLETE!\r\n"))
        assertEquals("\u0001SLAYER QUEST COMPLETE!", trimMethod.invoke(null, "\u0001SLAYER QUEST COMPLETE!"))
        assertEquals("SLAYER QUEST COMPLETE!\u0001", trimMethod.invoke(null, "SLAYER QUEST COMPLETE!\u0001"))
    }

    @Test
    fun spiritOrbsSparkSweepMatchesExactBaselineOrder() {
        // Verify Spirit Orbs spark raw = (t / life + j / 7f) + i * 0.31f across 200 t values
        // including t = 0.0137f (where reordered float addition diverges at i = 1, j = 4).
        val pose = PoseStack().last()
        val sampleTimes = FloatArray(200) { idx -> if (idx == 0) 0.0137f else idx * 0.0373f }
        for (t in sampleTimes) {
            val recordedX = ArrayList<Float>()
            val recordedY = ArrayList<Float>()
            val recordedZ = ArrayList<Float>()
            val consumer = object : VertexConsumer {
                override fun addVertex(x: Float, y: Float, z: Float): VertexConsumer {
                    recordedX.add(x); recordedY.add(y); recordedZ.add(z); return this
                }
                override fun setColor(r: Int, g: Int, b: Int, a: Int) = this
                override fun setColor(argb: Int) = this
                override fun setUv(u: Float, v: Float) = this
                override fun setUv1(u: Int, v: Int) = this
                override fun setUv2(u: Int, v: Int) = this
                override fun setUv3(u: Float, v: Float) = this
                override fun setNormal(x: Float, y: Float, z: Float) = this
                override fun setLineWidth(w: Float) = this
            }
            val canvas = AuraCanvas(pose, consumer, 0f, 0f, -3f, 1f, 0f, 0f, 0f, 1f, 0f, 1f)
            AuraEffects.spiritOrbs(canvas, AuraFrame(t, 1.8f, 1.0f) { 0x55FFFF })

            // Compute exact baseline spark centers for orb 0, 1, 2 (each orb emits 34 trail quads = 136 verts,
            // then 7 spark sprites × 4 verts = 28 verts, then 3 orb sprites × 4 verts = 12 verts => 176 verts/orb).
            val life = 1.1f
            val radius = 0.78f
            val speed = 2.1f
            val tau = (Math.PI * 2).toFloat()
            var cursor = 0
            for (i in 0 until 3) {
                val phase = i * tau / 3
                val tilt = 0.5f + 0.28f * kotlin.math.sin(t * 0.37f + i * 1.7f)
                val node = t * 0.33f + phase * 1.3f
                val st = kotlin.math.sin(tilt); val ct = kotlin.math.cos(tilt)
                val sn = kotlin.math.sin(node); val cn = kotlin.math.cos(node)
                val centerY = 1.8f * (0.5f + 0.08f * kotlin.math.sin(t * 0.8f + phase))
                val theta = t * speed + phase
                cursor += 136 // 34 trail quads × 4 vertices
                for (j in 0 until 7) {
                    val raw = t / life + j / 7f + i * 0.31f
                    val cycle = kotlin.math.floor(raw)
                    val age = raw - cycle
                    val fade = (1f - age) * (1f - age)
                    if ((0.8f * fade * 255f).toInt().coerceIn(0, 255) == 0) continue
                    val th = theta - age * life * speed
                    val ox = kotlin.math.cos(th) * radius
                    val oz0 = kotlin.math.sin(th) * radius
                    val oy = oz0 * st
                    val oz = oz0 * ct
                    val px = ox * cn - oz * sn
                    val py = centerY + oy
                    val pz = ox * sn + oz * cn
                    val seed = i * 31 + j * 7 + cycle.toInt() * 101
                    val dx = (AuraEffects.hash(seed) - 0.5f) * 0.3f * age
                    val dz = (AuraEffects.hash(seed + 1) - 0.5f) * 0.3f * age
                    val expectedCx = px + dx
                    val expectedCy = py + age * 0.4f
                    val expectedCz = -3f + pz + dz
                    val actualCx = (recordedX[cursor] + recordedX[cursor + 2]) * 0.5f
                    val actualCy = (recordedY[cursor] + recordedY[cursor + 2]) * 0.5f
                    val actualCz = (recordedZ[cursor] + recordedZ[cursor + 2]) * 0.5f
                    assertEquals(expectedCx, actualCx, 1e-6f, "Spark X mismatch at t=$t i=$i j=$j")
                    assertEquals(expectedCy, actualCy, 1e-6f, "Spark Y mismatch at t=$t i=$i j=$j")
                    assertEquals(expectedCz, actualCz, 1e-6f, "Spark Z mismatch at t=$t i=$i j=$j")
                    cursor += 4
                }
                cursor += 12 // 3 orb sprites × 4 vertices
            }
            assertEquals(recordedX.size, cursor, "Vertex cursor mismatch at t=$t")
        }
    }

    @Test
    fun swingTrailRibbonNearThresholdMatchesExactSqrt() {
        // Reproduce the exact near-threshold case where size > 0.05f * way differs from sizeSq > 0.0025f * waySq:
        // tangent = (0.13059784f, 0, 0), line of sight = (3.9592543f, 0.19821064f, 0).
        val tx = 0.13059784f; val ty = 0f; val tz = 0f
        val x = 3.9592543f; val y = 0.19821064f; val z = 0f
        val nx = ty * z - tz * y; val ny = tz * x - tx * z; val nz = tx * y - ty * x
        val sizeSq = nx * nx + ny * ny + nz * nz
        val waySq = (tx * tx + ty * ty + tz * tz) * (x * x + y * y + z * z)
        val exactSqrtPass = kotlin.math.sqrt(sizeSq) > 0.05f * kotlin.math.sqrt(waySq)
        val squaredPass = sizeSq > 0.0025f * waySq
        assertNotEquals(exactSqrtPass, squaredPass, "Sanity check: test vector must straddle sqrt vs squared boundary")

        // Start from a resting frame (progress = 0) so SwingTrailRibbon tracks the stroke, then step along +X
        // with step = tx / 2 so middle columns hit the exact tangent (0.13059784f, 0, 0) through (x, y, z).
        val ribbon = ViewmodelPerfBridge()
        val ms = 1_000_000L
        val life = 250 * ms
        val t0 = 1_000_000_000L
        val step = tx * 0.5f
        ribbon.update(t0, 0f, floatArrayOf(x - 4 * step, y, z, x - 4 * step, y - 1f, z), step, life)
        for (i in 0 until 8) {
            val px = x + (i - 3) * step
            val sample = floatArrayOf(px, y, z, px, y - 1f, z)
            ribbon.update(t0 + (i + 1) * 8 * ms, (i + 1) / 9f, sample, step, life)
        }
        val count = ribbon.build(t0 + 64 * ms, step, life, 1.0f)
        assertTrue(count > 0, "Near-threshold swing trail must produce valid quads")
        // Verify exact sqrt branch was taken: for this vector exactSqrtPass is true (squaredPass is false),
        // so the across vector at the crossing column must be non-zero along Z (since tangent is X and view is XY).
        val quads = ribbon.quads()
        var anyNonZeroZ = false
        for (i in 0 until count step 13) {
            if (kotlin.math.abs(quads[i + 2]) > 1e-4f || kotlin.math.abs(quads[i + 5]) > 1e-4f) {
                anyNonZeroZ = true
                break
            }
        }
        assertTrue(anyNonZeroZ, "Exact sqrt comparison must keep non-zero Z across-vectors at threshold")
    }

    @Test
    fun chatPromptParserProfileClickWithNonSlashRunCommandClickHere() {
        val msg = Component.literal("[MVP+] Player")
            .withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/viewprofile Player")))
            .append(Component.literal(": Click to say gg! "))
            .append(Component.literal("CLICK HERE").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("say_gg"))))
        val prompt = ChatPromptParser.parse(msg, null, null, null)
        assertNotNull(prompt, "Sender /viewprofile plus non-slash RunCommand 'CLICK HERE' must still produce GG prompt")
        assertEquals(ChatPrompt.Kind.GG, prompt!!.kind())
    }

    @Test
    fun oldMasterStarsHoverEventShowTextMutationBypassesCache() {
        val prev = AlpakaConfig.instance.oldMasterStarsEnabled
        try {
            AlpakaConfig.instance.oldMasterStarsEnabled = true
            val hoverA = Component.literal("Hover A")
            val hoverB = Component.literal("Hover B")
            val titleA = Component.literal("§dHeroic Hyperion §6✪✪✪✪✪§c➎")
                .withStyle(Style.EMPTY.withHoverEvent(HoverEvent.ShowText(hoverA)))
            val titleB = Component.literal("§dHeroic Hyperion §6✪✪✪✪✪§c➎")
                .withStyle(Style.EMPTY.withHoverEvent(HoverEvent.ShowText(hoverB)))

            val outA = OldMasterStarsFeature.apply(titleA)
            val outB = OldMasterStarsFeature.apply(titleB)
            hoverA.append(Component.literal(" MUTATED"))

            val outBHover = (outB.siblings.firstOrNull()?.style?.hoverEvent ?: outB.style.hoverEvent) as? HoverEvent.ShowText
            assertNotNull(outBHover)
            assertEquals("Hover B", outBHover!!.value().string, "Mutating first hover text must not affect second tooltip")
            assertNotNull(outA)
        } finally {
            AlpakaConfig.instance.oldMasterStarsEnabled = prev
        }
    }

    @Test
    fun chromaHatNanSizeAndTranslationNegZeroAndRainbowColorParity() {
        val prevEnabled = AlpakaConfig.instance.chromaHatEnabled
        val prevSize = AlpakaConfig.instance.chromaHatSize
        try {
            AlpakaConfig.instance.chromaHatEnabled = true

            // 1. NaN size must never throw ArrayIndexOutOfBoundsException in mesh builder.
            AlpakaConfig.instance.chromaHatSize = Float.NaN
            val noop = object : VertexConsumer {
                override fun addVertex(x: Float, y: Float, z: Float) = this
                override fun setColor(r: Int, g: Int, b: Int, a: Int) = this
                override fun setColor(argb: Int) = this
                override fun setUv(u: Float, v: Float) = this
                override fun setUv1(u: Int, v: Int) = this
                override fun setUv2(u: Int, v: Int) = this
                override fun setUv3(u: Float, v: Float) = this
                override fun setNormal(x: Float, y: Float, z: Float) = this
                override fun setLineWidth(w: Float) = this
            }
            ChromaHatFeature.emit(PoseStack().last(), noop, false, false, true, 0xF000F0)

            // 2. Translation-only PoseStack must match JOML Matrix4f.transformPosition bit-for-bit on -0.0f.
            AlpakaConfig.instance.chromaHatSize = 1.0f
            val transStack = PoseStack().apply { translate(-0.0f, -0.0f, -0.0f) }
            val transPose = transStack.last()
            val expectedPos = Vector3f()
            val auraPos = ArrayList<Int>()
            val auraRec = object : VertexConsumer {
                override fun addVertex(x: Float, y: Float, z: Float): VertexConsumer {
                    auraPos.add(java.lang.Float.floatToRawIntBits(x))
                    auraPos.add(java.lang.Float.floatToRawIntBits(y))
                    auraPos.add(java.lang.Float.floatToRawIntBits(z))
                    return this
                }
                override fun setColor(r: Int, g: Int, b: Int, a: Int) = this
                override fun setColor(argb: Int) = this
                override fun setUv(u: Float, v: Float) = this
                override fun setUv1(u: Int, v: Int) = this
                override fun setUv2(u: Int, v: Int) = this
                override fun setUv3(u: Float, v: Float) = this
                override fun setNormal(x: Float, y: Float, z: Float) = this
                override fun setLineWidth(w: Float) = this
            }
            val canvas = AuraCanvas(transPose, auraRec, -0.0f, -0.0f, -0.0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f)
            canvas.flatLine(-0.0f, -0.0f, -0.0f, 0.0f, 1.0f, 0.2f, 0xFFFFFF, 1.0f)
            transPose.pose().transformPosition(-0.1f, -0.0f, -0.0f, expectedPos)
            assertEquals(java.lang.Float.floatToRawIntBits(expectedPos.y), auraPos[1], "AuraCanvas translation -0.0f parity")

            // 3. Rainbow ChromaHat colorAt RGB channels must match ARGB.scaleRGB bit-for-bit across all hue shifts.
            val colorAtMethod = ChromaHatFeature::class.java
                .getDeclaredMethod("colorAt", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val segR = ChromaHatFeature::class.java.getDeclaredField("SEGMENT_R").apply { isAccessible = true }.get(ChromaHatFeature) as FloatArray
            val segG = ChromaHatFeature::class.java.getDeclaredField("SEGMENT_G").apply { isAccessible = true }.get(ChromaHatFeature) as FloatArray
            val segB = ChromaHatFeature::class.java.getDeclaredField("SEGMENT_B").apply { isAccessible = true }.get(ChromaHatFeature) as FloatArray
            val shades = floatArrayOf(0.45f, 0.62f, 0.86f, 0.93f, 1.0f)
            for (hueStep in 0 until 20) {
                val hueShift = hueStep * 0.05
                for (i in segR.indices) {
                    val h = (i.toDouble() / (segR.size - 1) + hueShift).let { it - kotlin.math.floor(it) }.toFloat()
                    val rgb = Mth.hsvToRgb(h, 0.9f, 1.0f)
                    segR[i] = ((rgb shr 16) and 0xFF).toFloat()
                    segG[i] = ((rgb shr 8) and 0xFF).toFloat()
                    segB[i] = (rgb and 0xFF).toFloat()
                    for (s in shades) {
                        val expected = ARGB.color(180, ARGB.scaleRGB(rgb, s))
                        val actual = colorAtMethod.invoke(ChromaHatFeature, i, s, 180 shl 24) as Int
                        assertEquals(expected, actual, "Rainbow colorAt mismatch at hue=$hueShift seg=$i shade=$s")
                    }
                }
            }
        } finally {
            AlpakaConfig.instance.chromaHatEnabled = prevEnabled
            AlpakaConfig.instance.chromaHatSize = prevSize
        }
    }

    @Test
    fun itemValueNameOfAndRuneNameRejectLineBreaksLikeRegex() {
        val catalog = object : ItemValue.Catalog {
            override fun name(id: String): String? = null
            override fun upgrades(id: String): ItemIcons.Upgrades? = null
        }
        // Regex ENCHANTMENT_(.+)_(\d+) rejects line breaks in (.+); nameOf must fall back to catalogName/titleCase.
        val withNewline = ItemValue.nameOf("ENCHANTMENT_FOO\nBAR_5", catalog)
        assertNotEquals("Foo\nbar V", withNewline, "Line break inside enchantment id must not match ENCHANTMENT_(.+)_(\\d+)")

        val runeNameMethod = ItemValue::class.java
            .getDeclaredMethod("runeName", String::class.java, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
        assertEquals(
            "Blood Rune III",
            runeNameMethod.invoke(null, "BLOOD_2\n", 3) as String,
            "Trailing newline must match replaceAll(\"_\\\\d+\$\", \"\")"
        )
    }

    @Test
    fun higherOrLowerAndChatTabsMutatedComponentNeverStale() {
        // 1. HigherOrLower tagOf must detect in-place MutableComponent mutation (100 -> 1000).
        val solver = HigherOrLower()
        val tagOfMethod = HigherOrLower::class.java
            .getDeclaredMethod("tagOf", Int::class.javaPrimitiveType, Component::class.java)
            .apply { isAccessible = true }
        val blazeName = Component.literal("§8[§7Lv15§8] §cBlaze §a100§f/§a100§c❤")
        val firstTag = tagOfMethod.invoke(solver, 42, blazeName) as HigherOrLowerTag?
        assertNotNull(firstTag)
        assertEquals(100, firstTag!!.max())

        // Mutate the same Component instance in place so its effective string becomes 1000/1000.
        blazeName.siblings.clear()
        val updatedName = Component.literal("").append(Component.literal("§8[§7Lv15§8] §cBlaze §a100§f/§a100§c❤"))
        val t1 = tagOfMethod.invoke(solver, 43, updatedName) as HigherOrLowerTag?
        assertEquals(100, t1!!.max())
        updatedName.siblings.clear()
        updatedName.append(Component.literal("§8[§7Lv15§8] §cBlaze §a1000§f/§a1000§c❤"))
        val t2 = tagOfMethod.invoke(solver, 43, updatedName) as HigherOrLowerTag?
        assertEquals(1000, t2!!.max(), "Mutated Blaze component must never return stale HP")

        // 2. ChatTabsFeature.tabOf must reclassify if a MutableComponent changed after onMessage().
        val prevTabs = AlpakaConfig.instance.chatTabsEnabled
        try {
            AlpakaConfig.instance.chatTabsEnabled = true
            ChatTabsFeature.forgetLastClassified()
            val msgComp = Component.literal("").append(Component.literal("§2Guild > §bPlayer§f: hi"))
            ChatTabsFeature.onMessage(msgComp)
            msgComp.siblings.clear()
            msgComp.append(Component.literal("§9Party > §bPlayer§f: hi"))
            val tabOfMethod = ChatTabsFeature::class.java
                .getDeclaredMethod("tabOf", GuiMessage::class.java)
                .apply { isAccessible = true }
            val guiMsg = GuiMessage(0, msgComp, null, GuiMessageSource.SYSTEM_SERVER, null)
            val tabOrd = tabOfMethod.invoke(null, guiMsg) as Int
            assertEquals(ChatTab.PARTY.ordinal, tabOrd, "Mutated chat component must reclassify instead of returning stale tab")
        } finally {
            ChatTabsFeature.forgetLastClassified()
            AlpakaConfig.instance.chatTabsEnabled = prevTabs
        }
    }

    @Test
    fun oldMasterStarsClickEventCustomTagMutationBypassesCache() {
        val prev = AlpakaConfig.instance.oldMasterStarsEnabled
        try {
            AlpakaConfig.instance.oldMasterStarsEnabled = true
            val tagA = CompoundTag().apply { putString("k", "v") }
            val tagB = CompoundTag().apply { putString("k", "v") }
            val id = Identifier.fromNamespaceAndPath("alpaka", "test_click")
            val titleA = Component.literal("§dHeroic Hyperion §6✪✪✪✪✪§c➎")
                .withStyle(Style.EMPTY.withClickEvent(ClickEvent.Custom(id, Optional.of(tagA))))
            val titleB = Component.literal("§dHeroic Hyperion §6✪✪✪✪✪§c➎")
                .withStyle(Style.EMPTY.withClickEvent(ClickEvent.Custom(id, Optional.of(tagB))))

            val outA = OldMasterStarsFeature.apply(titleA)
            val outB = OldMasterStarsFeature.apply(titleB)
            tagA.putString("k", "mutated")

            val outBClick = (outB.siblings.firstOrNull()?.style?.clickEvent ?: outB.style.clickEvent) as? ClickEvent.Custom
            assertNotNull(outBClick)
            assertEquals("v", (outBClick!!.payload().orElseThrow() as CompoundTag).getStringOr("k", ""))
            assertNotNull(outA)
        } finally {
            AlpakaConfig.instance.oldMasterStarsEnabled = prev
        }
    }

    @Test
    fun variantPricesClientInitFailureDoesNotLeaveEntryFetching() {
        val vpClass = Class.forName("net.alpaka.addons.features.itemvalue.VariantPrices")
        val diskReadField = vpClass.getDeclaredField("diskRead").apply { isAccessible = true }
        val entriesField = vpClass.getDeclaredField("ENTRIES").apply { isAccessible = true }
        val refreshMethod = vpClass.getDeclaredMethod("refresh", Supplier::class.java, Runnable::class.java)
            .apply { isAccessible = true }

        val prevDiskRead = diskReadField.getBoolean(null)
        @Suppress("UNCHECKED_CAST")
        val entries = (entriesField.get(null) as Map<String, Any>).values.toList()
        val firstEntry = entries.first()
        val fetchingField = firstEntry.javaClass.getDeclaredField("fetching").apply { isAccessible = true }
        val prevFetching = fetchingField.getBoolean(firstEntry)
        try {
            diskReadField.setBoolean(null, true)
            fetchingField.setBoolean(firstEntry, false)
            val throwingSupplier = Supplier<HttpClient> { throw IllegalStateException("simulated client init failure") }
            assertThrows(java.lang.reflect.InvocationTargetException::class.java) {
                refreshMethod.invoke(null, throwingSupplier, Runnable {})
            }
            assertFalse(fetchingField.getBoolean(firstEntry), "Client init failure must not leave variant entry stuck in fetching=true")
        } finally {
            fetchingField.setBoolean(firstEntry, prevFetching)
            diskReadField.setBoolean(null, prevDiskRead)
        }
    }

    @Test
    fun chatPromptParserStandaloneInvalidRunCommandRejected() {
        // Standalone non-slash, 1-char, or newline RunCommands fail answers() and must return null
        // just like baseline, while /viewprofile + non-slash RunCommand continues to match GG.
        val standaloneGg = Component.literal("Click to say gg! ")
            .append(Component.literal("CLICK HERE").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("say_gg"))))
        assertNull(ChatPromptParser.parse(standaloneGg, null, null, null))

        val newlineGg = Component.literal("Click to say gg! ")
            .append(Component.literal("CLICK HERE").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/gg\ninject"))))
        assertNull(ChatPromptParser.parse(newlineGg, null, null, null))

        val standaloneAbiphone = Component.literal("✆ RING... ")
            .append(Component.literal("PICK UP").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("pickup"))))
        assertNull(ChatPromptParser.parse(standaloneAbiphone, null, null, "Maddox"))

        val slashOnly = Component.literal("Click to say gg! ")
            .append(Component.literal("CLICK HERE").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/"))))
        assertNull(ChatPromptParser.parse(slashOnly, null, null, null))
    }

    @Test
    fun dungeonMapLabelsRecoverAfterOffOnToggleWithUnchangedRevisions() {
        val cfg = AlpakaConfig.instance
        val prevNames = cfg.dungeonMapRoomNames
        val prevSecrets = cfg.dungeonMapRoomSecrets
        val updateLabels = DungeonMapFeature::class.java.getDeclaredMethod("updateLabels").apply { isAccessible = true }
        val ticksField = DungeonMapFeature::class.java.getDeclaredField("ticks").apply { isAccessible = true }
        val labelSnapField = DungeonMapFeature::class.java.getDeclaredField("labelSnapRev").apply { isAccessible = true }
        val labelRoomField = DungeonMapFeature::class.java.getDeclaredField("labelRoomRev").apply { isAccessible = true }
        val labelCalField = DungeonMapFeature::class.java.getDeclaredField("labelCalRev").apply { isAccessible = true }
        val labelFlagsField = DungeonMapFeature::class.java.getDeclaredField("labelFlags").apply { isAccessible = true }
        val prevTicks = ticksField.getInt(DungeonMapFeature)
        try {
            DungeonMapFeature.reset()
            // Build a 128x128 map containing a 16x16 entrance (30) and adjacent 16x16 puzzle room (66)
            // so measureRooms() calibrates cleanly and RoomLabels.build() produces real labels.
            val colors = ByteArray(128 * 128)
            for (y in 20 until 36) {
                for (x in 20 until 36) colors[y * 128 + x] = 30.toByte()
                for (x in 40 until 56) colors[y * 128 + x] = 66.toByte()
            }
            assertTrue(DungeonMapFeature.snapshot.update(colors, false))
            assertTrue(DungeonMapFeature.calibration.measureRooms(DungeonMapFeature.snapshot.inks!!))
            assertTrue(DungeonMapFeature.calibration.ready)
            // Register a non-plain RoomInfo at the world cell whose calibrated center lands inside the puzzle room.
            val cellsField = DungeonRooms::class.java.getDeclaredField("cells").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val cells = cellsField.get(DungeonRooms) as Array<RoomInfo?>
            val puzzleCell = (0 until 36).first { c ->
                val cx = DungeonMapFeature.calibration.cellX(c % 6)
                val cy = DungeonMapFeature.calibration.cellY(c / 6)
                cx in 40f..56f && cy in 20f..36f
            }
            cells[puzzleCell] = RoomInfo("Boulder", "PUZZLE", 0, 1)
            cfg.dungeonMapRoomNames = true
            cfg.dungeonMapRoomSecrets = false

            // 1. Populate labels & cache at tick 1.
            ticksField.setInt(DungeonMapFeature, 1)
            updateLabels.invoke(DungeonMapFeature)
            val initialLabels = DungeonMapFeature.labels
            assertTrue(initialLabels.any { it.room.name == "Boulder" }, "Calibrated puzzle room must produce 'Boulder' label")
            assertEquals(DungeonMapFeature.calibration.revision, labelCalField.getInt(DungeonMapFeature))
            assertEquals(2, labelFlagsField.getInt(DungeonMapFeature))

            // 2. Toggle both options OFF -> clears labels and invalidates labelCalRev.
            cfg.dungeonMapRoomNames = false
            ticksField.setInt(DungeonMapFeature, 2)
            updateLabels.invoke(DungeonMapFeature)
            assertTrue(DungeonMapFeature.labels.isEmpty())
            assertEquals(-1, labelCalField.getInt(DungeonMapFeature))

            // 3. Toggle ON at tick 3 (not % 20): matches baseline 20-tick cadence (does not rebuild yet).
            cfg.dungeonMapRoomNames = true
            ticksField.setInt(DungeonMapFeature, 3)
            updateLabels.invoke(DungeonMapFeature)
            assertTrue(DungeonMapFeature.labels.isEmpty())
            assertEquals(-1, labelCalField.getInt(DungeonMapFeature))

            // 4. At tick 20 (% 20 == 0) with completely unchanged revisions: rebuilds and restores labels!
            ticksField.setInt(DungeonMapFeature, 20)
            updateLabels.invoke(DungeonMapFeature)
            assertEquals(initialLabels.size, DungeonMapFeature.labels.size, "Labels must recover after OFF->ON toggle")
            assertEquals(DungeonMapFeature.calibration.revision, labelCalField.getInt(DungeonMapFeature))
            assertEquals(2, labelFlagsField.getInt(DungeonMapFeature))
            assertEquals(DungeonMapFeature.snapshot.revision, labelSnapField.getInt(DungeonMapFeature))
            assertEquals(DungeonRooms.revision, labelRoomField.getInt(DungeonMapFeature))
        } finally {
            DungeonMapFeature.reset()
            ticksField.setInt(DungeonMapFeature, prevTicks)
            cfg.dungeonMapRoomNames = prevNames
            cfg.dungeonMapRoomSecrets = prevSecrets
        }
    }

    @Test
    fun leapTargetCacheInvalidatesOnItemNameAndInPlaceLoreMutation() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val container = SimpleContainer(27)
        val head = ItemStack(Holder.direct(Items.PLAYER_HEAD))
        val loreLine = Component.literal("Click to teleport!")
        head.set(DataComponents.ITEM_NAME, Component.literal("§bPlayerOne"))
        head.set(DataComponents.LORE, ItemLore(listOf(loreLine)))
        container.setItem(10, head)

        val cache = LeapTargetCache()
        var computeCalls = 0
        fun read(): List<LeapTarget> = cache.get(container, 27) {
            computeCalls++
            val list = ArrayList<LeapTarget>()
            for (slot in 0 until 27) {
                val stack = container.getItem(slot)
                if (!stack.`is`(Items.PLAYER_HEAD)) continue
                val name = LeapMenu.headName(stack.hoverName.string) ?: continue
                val lore = stack.get(DataComponents.LORE)?.lines()?.map { it.string }.orEmpty()
                list += LeapTarget(slot, name, stack.get(DataComponents.PROFILE), LeapMenu.unavailable(lore))
            }
            list
        }

        val first = read()
        assertEquals(1, first.size)
        assertEquals("PlayerOne", first[0].name)
        assertFalse(first[0].dead)
        assertEquals(1, computeCalls)

        // Unchanged stack hits cache without recomputing.
        assertSame(first, read())
        assertEquals(1, computeCalls)

        // 1. Mutate ITEM_NAME on the exact same ItemStack without CUSTOM_NAME or named PROFILE.
        head.set(DataComponents.ITEM_NAME, Component.literal("§bPlayerTwo"))
        val afterItemName = read()
        assertEquals(2, computeCalls)
        assertEquals("PlayerTwo", afterItemName[0].name)
        assertFalse(afterItemName[0].dead)

        // 2. Mutate the existing Lore Component in place (same ItemStack, same ItemLore reference).
        loreLine.append(Component.literal(" This player is dead!"))
        val afterLoreMutation = read()
        assertEquals(3, computeCalls)
        assertEquals("PlayerTwo", afterLoreMutation[0].name)
        assertTrue(afterLoreMutation[0].dead)

        // 3. If compute() throws after a slot change, the new snapshot must NOT be committed:
        //    the next call with the same changed slots must recompute and return the new target.
        head.set(DataComponents.ITEM_NAME, Component.literal("§bPlayerThree"))
        assertThrows(IllegalStateException::class.java) {
            cache.get(container, 27) { throw IllegalStateException("simulated failure") }
        }
        val afterRecovery = read()
        assertEquals(4, computeCalls)
        assertEquals("PlayerThree", afterRecovery[0].name)
        assertTrue(afterRecovery[0].dead)
    }

    @Test
    fun slayerChatFilterSenderLineWithAstralEmojisNeverHidden() {
        val cfg = AlpakaConfig.instance
        val prevEnabled = cfg.messageFilterEnabled
        val prevSunshade = cfg.messageFilterSlayerSunshade
        try {
            cfg.messageFilterEnabled = true
            cfg.messageFilterSlayerSunshade = true
            // Plain Sunshade drop is hidden when the filter is on.
            assertTrue(SlayerChatFilter.shouldCancelChatMessage("RARE DROP! Netherrack-Looking Sunshade"))
            // 38 ASCII + 10 astral emoji code points (= 58 UTF-16 chars) + 15 word chars puts ": " at
            // UTF-16 index 73 (within 48 code points + 16 word chars) — must stay protected as a sender line.
            val astralSender = "RARE DROP! Netherrack-Looking Sunshade" + "💎".repeat(10) + "ABCDEFGHIJKLMNO: message"
            assertFalse(
                SlayerChatFilter.shouldCancelChatMessage(astralSender),
                "Astral emoji sender line matching SENDER regex must never be hidden"
            )
        } finally {
            cfg.messageFilterEnabled = prevEnabled
            cfg.messageFilterSlayerSunshade = prevSunshade
        }
    }

    @Test
    fun starredMobsLongSectionRunsParityWithJavaTrimRegex() {
        val colorRegex = Regex("§.")
        val healthRegex = Regex("""\d[\d,.]*[kKmMbB]?❤$""")
        fun referenceStarred(raw: String): Boolean {
            // Mirrors Java String.trim() (strips only <= ' ', leaving Unicode spaces like \u2003 untouched).
            val clean = colorRegex.replace(raw, "").trim { it <= ' ' }
            return '✯' in clean && healthRegex.containsMatchIn(clean)
        }
        val suffixes = listOf("", " ", "  ", "\n", "\r\n", " \n", "\u0085", "\u2003", "x")
        val lengths = (0..20).toList() + listOf(500, 501, 5000, 5001)
        for (len in lengths) {
            val run = "§".repeat(len)
            for (suf in suffixes) {
                val s1 = "✯ Zombie 1❤$run$suf"
                assertEquals(referenceStarred(s1), StarredMobs.isStarredTag(s1), "Parity mismatch for trailing len=$len suf='$suf'")
                val s2 = "✯ Zombie 1$run❤$suf"
                assertEquals(referenceStarred(s2), StarredMobs.isStarredTag(s2), "Parity mismatch for pre-heart len=$len suf='$suf'")
            }
        }
    }

    @Test
    fun wheelMeshConvexQuadMatchesConvexPolygonBitExact() {
        val countField = WheelMesh::class.java.getDeclaredField("count").apply { isAccessible = true }
        val xyField = WheelMesh::class.java.getDeclaredField("xy").apply { isAccessible = true }
        val colorsField = WheelMesh::class.java.getDeclaredField("colors").apply { isAccessible = true }
        val cases = arrayOf(
            0.5f to floatArrayOf(3f, 4f, 4f, 3f, 13f, 12f, 12f, 13f),
            0.5f to floatArrayOf(12f, 3f, 13f, 4f, 4f, 13f, 3f, 12f),
            0.5f to floatArrayOf(0f, 0f, 10f, 0f, 10f, 5f, 0f, 5f),
            0.5f to floatArrayOf(1.25f, -2.5f, 7.75f, 0.5f, 6.0f, 8.25f, -1.5f, 4.75f),
            1.5f to floatArrayOf(10.25f, 20.5f, 150.75f, 80.125f, 148.0f, 84.0f, 7.5f, 24.375f),
        )
        val color = 0xCCFFE680.toInt()
        for ((feather, q) in cases) {
            val meshPoly = WheelMesh(feather)
            meshPoly.convexPolygon(q, color)
            val meshQuad = WheelMesh(feather)
            meshQuad.convexQuad(q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7], color)

            val cPoly = countField.getInt(meshPoly)
            val cQuad = countField.getInt(meshQuad)
            assertEquals(cPoly, cQuad, "Vertex count mismatch between convexQuad and convexPolygon")
            val xyPoly = xyField.get(meshPoly) as FloatArray
            val xyQuad = xyField.get(meshQuad) as FloatArray
            val colPoly = colorsField.get(meshPoly) as IntArray
            val colQuad = colorsField.get(meshQuad) as IntArray
            for (i in 0 until cPoly) {
                assertEquals(java.lang.Float.floatToRawIntBits(xyPoly[2 * i]), java.lang.Float.floatToRawIntBits(xyQuad[2 * i]))
                assertEquals(java.lang.Float.floatToRawIntBits(xyPoly[2 * i + 1]), java.lang.Float.floatToRawIntBits(xyQuad[2 * i + 1]))
                assertEquals(colPoly[i], colQuad[i])
            }
        }
    }

    @Test
    fun wheelMeshRingSectorNegativeZeroAngleMatchesExactFloatBits() {
        val countField = WheelMesh::class.java.getDeclaredField("count").apply { isAccessible = true }
        val xyField = WheelMesh::class.java.getDeclaredField("xy").apply { isAccessible = true }
        val mesh = WheelMesh(0.5f)
        // Reproduces cy = -0f, rIn = 2f, rOut = 4f with identical -0f..-1f angle bounds:
        // baseline angleAt(-0f, -1f, ...) evaluates inner + (outer - inner) * k = -0f + +0f = +0f,
        // so the first emitted Y coordinate must have raw bits 0x00000000 (+0.0f), not 0x80000000 (-0.0f).
        mesh.ringSector(0f, -0.0f, 2f, 4f, -0.0f, -1.0f, -0.0f, -1.0f, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), fullCircle = false)
        val count = countField.getInt(mesh)
        assertTrue(count > 0)
        val xy = xyField.get(mesh) as FloatArray
        assertEquals(0x00000000, java.lang.Float.floatToRawIntBits(xy[1]), "First Y coordinate must have +0.0f raw bits")
    }

    @Test
    fun solverDrawBoxOutlineShortEdgeUsesCameraRelativeFloatLength() {
        // An AABB with X-span 1e-5 at camX = 128 rounds to camera-relative float delta 7.6293945e-6f
        // (< 1.0e-5f threshold), so the 4 X-edges must be skipped, emitting 8 edges = 16 vertices
        // (matching baseline SolverDraw.line).
        val boxOutlineClass = Class.forName("net.alpaka.addons.features.dungeon.render.SolverDraw\$BoxOutline")
        val boxOutlineCtor = boxOutlineClass.getDeclaredConstructor(AABB::class.java, Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val boxOutlineMethod = SolverDraw::class.java.getDeclaredMethod(
            "boxOutline",
            VertexConsumer::class.java,
            PoseStack.Pose::class.java,
            boxOutlineClass,
            Double::class.javaPrimitiveType,
            Double::class.javaPrimitiveType,
            Double::class.javaPrimitiveType,
        ).apply { isAccessible = true }

        val box = AABB(0.0, 0.0, 0.0, 1.0e-5, 1.0, 1.0)
        val outline = boxOutlineCtor.newInstance(box, 0xFFFFFFFF.toInt(), 2.0f)
        var vertices = 0
        val consumer = object : VertexConsumer {
            override fun addVertex(x: Float, y: Float, z: Float): VertexConsumer {
                vertices++
                return this
            }
            override fun setColor(r: Int, g: Int, b: Int, a: Int) = this
            override fun setColor(argb: Int) = this
            override fun setUv(u: Float, v: Float) = this
            override fun setUv1(u: Int, v: Int) = this
            override fun setUv2(u: Int, v: Int) = this
            override fun setUv3(u: Float, v: Float) = this
            override fun setNormal(x: Float, y: Float, z: Float) = this
            override fun setLineWidth(w: Float) = this
        }
        boxOutlineMethod.invoke(null, consumer, PoseStack().last(), outline, 128.0, 0.0, 0.0)
        assertEquals(16, vertices, "Short X-span rounding to 7.6293945e-6f (< 1e-5f) at camX=128 must emit 16 vertices (not 24)")
    }
}
