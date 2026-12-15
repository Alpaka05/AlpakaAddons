package net.alpaka.addons.features.sessionrecap

/**
 * Made-up sessions for the screenshot tour, which has no Hypixel to play on: an evening with a bit
 * of everything, and a shorter one before it to compare with. Never saved.
 */
object RecapSamples {

    @JvmStatic
    fun history(now: Long): List<SessionRecord> {
        val evening = SessionRecord().apply {
            startMs = now - (2 * 60 + 14) * 60_000L
            endMs = now
            account = "Alpaka"
            accountId = "sample"
            profile = "Kiwi"
            islands.putAll(linkedMapOf(
                "Garden" to 58 * 60_000L, "The End" to 41 * 60_000L, "Catacombs" to 19 * 60_000L,
                "Hub" to 9 * 60_000L, "Dungeon Hub" to 3 * 60_000L, "Dark Auction" to 60_000L,
                SessionRecord.OUTSIDE to 3 * 60_000L,
            ))
            coins.gained = 31_400_000.0
            coins.lost = 6_150_000.0
            coins.deposited = 20_000_000.0
            coins.withdrawn = 4_000_000.0
            coins.purseStart = 38_429_113.0
            coins.purseEnd = 47_679_113.0
            var net = 0.0
            val steps = listOf(4 to 0.4e6, 11 to 0.9e6, 19 to 0.6e6, 27 to -1.8e6, 33 to 1.1e6, 41 to 0.7e6, 48 to 1.6e6,
                56 to 0.9e6, 63 to 2.9e6, 71 to 3.4e6, 79 to -2.1e6, 86 to 2.2e6, 94 to 3.6e6, 101 to 4.1e6, 109 to 1.2e6,
                117 to -0.6e6, 124 to 1.8e6, 131 to 2.85e6)
            for ((minute, change) in steps) {
                net += change
                coinTimeline += SessionRecord.CoinPoint().also { it.minute = minute; it.net = net }
            }
            skills.putAll(linkedMapOf("Farming" to 4_820_000.0, "Combat" to 1_630_000.0, "Catacombs" to 412_000.0,
                "Enchanting" to 96_000.0, "Taming" to 51_000.0))
            levelUps["Combat"] = SessionRecord.LevelSpan().also { it.from = 49; it.to = 50 }
            drops += drop("Judgement Core", "CRAZY RARE", 0xFF5555, "JUDGEMENT_CORE", 98_000_000.0, 1, 77)
            drops += drop("Summoning Eye", "CRAZY RARE", 0xAA00AA, "SUMMONING_EYE", 1_450_000.0, 2, 64)
            drops += drop("Necron's Handle", "RARE REWARD", 0xAA00AA, "NECRON_HANDLE", 440_000_000.0, 1, 112, "DUNGEON")
            drops += drop("Fine Jade Gemstone", "RARE", 0x5555FF, "FINE_JADE_GEM", 26_000.0, 7, 5)
            drops += drop("Cropie", "RARE", 0x55FF55, "CROPIE", 22_000.0, 14, 9)
            slayer["ENDERMAN:4"] = 14
            dungeons += run("F7", 305, "S+", 312, 101)
            dungeons += run("F7", 296, "S+", 337, 109)
            dungeons += run("F7", 271, "S", null, 116)
            kuudra["5"] = 1
        }
        val before = SessionRecord().apply {
            startMs = now - 26 * 3_600_000L
            endMs = startMs + 95 * 60_000L
            account = "Alpaka"
            accountId = "sample"
            profile = "Kiwi"
            seen = true
            islands["Garden"] = 90 * 60_000L
            islands["Hub"] = 5 * 60_000L
            coins.gained = 11_800_000.0
            coins.lost = 2_100_000.0
            coinTimeline += SessionRecord.CoinPoint().also { it.minute = 90; it.net = 9_700_000.0 }
            skills["Farming"] = 3_900_000.0
            drops += drop("Cropie", "RARE", 0x55FF55, "CROPIE", 22_000.0, 9, 30)
        }
        return listOf(evening, before)
    }

    private fun drop(name: String, tier: String, color: Int, id: String, price: Double, count: Int, minute: Int,
                     kind: String = "DROP") = SessionRecord.Drop().also {
        it.name = name
        it.tier = tier
        it.color = color
        it.id = id
        it.price = price
        it.count = count
        it.minute = minute
        it.kind = kind
    }

    private fun run(floor: String, score: Int, grade: String, seconds: Int?, minute: Int) = SessionRecord.DungeonRun().also {
        it.floor = floor
        it.score = score
        it.grade = grade
        it.seconds = seconds
        it.minute = minute
    }
}
