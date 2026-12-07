package net.alpaka.addons.perf

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.chat.ChatPerfBridge
import net.alpaka.addons.features.chat.ChatTab
import net.alpaka.addons.features.chat.CustomMessageFilter
import net.alpaka.addons.features.cosmetics.AuraCanvas
import net.alpaka.addons.features.cosmetics.AuraEffects
import net.alpaka.addons.features.cosmetics.AuraFrame
import net.alpaka.addons.features.cosmetics.ChromaHatFeature
import net.alpaka.addons.features.cosmetics.RareDrops
import net.alpaka.addons.features.dungeon.puzzle.BoulderBoard
import net.alpaka.addons.features.dungeon.puzzle.BoulderSearch
import net.alpaka.addons.features.dungeon.puzzle.DungeonPerfBridge
import net.alpaka.addons.features.dungeon.puzzle.WaterBoardLever
import net.alpaka.addons.features.dungeon.puzzle.WaterBoardPlan
import net.alpaka.addons.features.dungeon.puzzle.WaterBoardSolutions
import net.alpaka.addons.features.dungeon.render.SolverColors
import net.alpaka.addons.features.dungeon.room.PuzzleTab
import net.alpaka.addons.features.dungeonmobs.StarredMobs
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.itemvalue.ItemValue
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.MarketKind
import net.alpaka.addons.features.market.MarketPerfBridge
import net.alpaka.addons.features.market.SearchSuggestions
import net.alpaka.addons.features.notification.MentionNotifier
import net.alpaka.addons.features.performance.TpsEstimator
import net.alpaka.addons.features.playermodel.EquipmentText
import net.alpaka.addons.features.profile.ProfileData
import net.alpaka.addons.features.profile.ProfileHistory
import net.alpaka.addons.features.profile.ProfilePerfBridge
import net.alpaka.addons.features.prompts.ChatPromptParser
import net.alpaka.addons.features.scoreboard.ScoreboardFooterFeature
import net.alpaka.addons.features.slayer.SlayerChatFilter
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.features.tooltip.OldMasterStarsFeature
import net.alpaka.addons.features.viewmodel.ViewmodelPerfBridge
import net.alpaka.addons.features.wheel.WheelMesh
import net.alpaka.addons.features.zoom.ZoomFeature
import net.alpaka.addons.utils.SkyblockUtils
import net.alpaka.addons.utils.UtilsPerfBridge
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import org.joml.Quaternionf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.EnumSet
import java.util.Locale

/**
 * Reproducible mod-wide performance benchmark suite covering hot paths across Chat, Dungeon Solvers,
 * Slayer/RareDrops, Market/ItemValue/Profile, Cosmetics/Geometry, Scoreboard/Utils, and HUD/Viewmodel.
 *
 * Every benchmark records a full-content deterministic checksum (including bit-exact vertex positions,
 * UVs, normals, and ARGB colors for geometry benchmarks) so baseline vs. optimized equivalence is
 * verified directly alongside CPU time and heap allocations across realistic gameplay scenarios.
 *
 * Run with: ALPAKA_BENCH=1 ./gradlew test -Pdeploy_target=none --tests net.alpaka.addons.perf.ModPerformanceBenchmarkTest --rerun-tasks --info
 */
@EnabledIfEnvironmentVariable(named = "ALPAKA_BENCH", matches = "1")
class ModPerformanceBenchmarkTest {

    private val threadMx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private val tid = Thread.currentThread().threadId()

    private data class Result(
        val name: String,
        val weightPerSec: Double,
        val medianUs: Double,
        val minRoundMs: Double,
        val medianRoundMs: Double,
        val warmupMs: Double,
        val warmupOps: Int,
        val medianAllocBytes: Long,
        val checksum: Long,
    )

    private fun allocated(): Long = threadMx.getThreadAllocatedBytes(tid)

    private fun mix(h: Long, v: Long): Long {
        var x = h xor (v + -0x61c8864680b583ebL + (h shl 6) + (h ushr 2))
        x = (x xor (x ushr 30)) * -0x40a7b892e31b1a47L
        return x xor (x ushr 27)
    }

    private fun mixFloat(h: Long, f: Float): Long {
        // Normalize -0.0f to +0.0f only? No: preserve raw IEEE-754 bits for strict bit-exactness,
        // canonicalizing NaN payloads so NaN stays deterministic across JVMs.
        val bits = if (f.isNaN()) 0x7fc00000 else java.lang.Float.floatToRawIntBits(f)
        return mix(h, bits.toLong())
    }

    private fun mixDouble(h: Long, d: Double): Long {
        val bits = if (d.isNaN()) 0x7ff8000000000000L else java.lang.Double.doubleToRawLongBits(d)
        return mix(h, bits)
    }

    private fun mixString(h: Long, s: String?): Long {
        if (s == null) return mix(h, -1L)
        var acc = mix(h, s.length.toLong())
        for (i in 0 until s.length) acc = acc * 31L + s[i].code
        return mix(acc, 0x517cc1b727220a95L)
    }

    private fun wheelMeshChecksum(mesh: WheelMesh): Long {
        val countField = WheelMesh::class.java.getDeclaredField("count").apply { isAccessible = true }
        val xyField = WheelMesh::class.java.getDeclaredField("xy").apply { isAccessible = true }
        val colorsField = WheelMesh::class.java.getDeclaredField("colors").apply { isAccessible = true }
        val count = countField.getInt(mesh)
        val xy = xyField.get(mesh) as FloatArray
        val colors = colorsField.get(mesh) as IntArray
        var h = mix(0L, count.toLong())
        for (i in 0 until count) {
            h = mixFloat(h, xy[2 * i])
            h = mixFloat(h, xy[2 * i + 1])
            h = mix(h, colors[i].toLong())
        }
        return h
    }

    private fun requireCpuTimer() {
        check(threadMx.isCurrentThreadCpuTimeSupported) {
            "Current-thread CPU timing is required for apples-to-apples benchmark runs"
        }
        if (!threadMx.isThreadCpuTimeEnabled) {
            threadMx.isThreadCpuTimeEnabled = true
        }
        check(threadMx.isThreadCpuTimeEnabled) {
            "Failed to enable current-thread CPU timing"
        }
    }

    private fun cpuTimeNs(): Long = threadMx.currentThreadCpuTime

    private fun hashPackedBuffer(buf: ByteBuffer, stride: Int, skipOffset: Int = -1, skipLen: Int = 0): Long {
        val pos = buf.position()
        val lim = buf.limit()
        var h = mix(0L, (lim - pos).toLong())
        var i = pos
        while (i + stride <= lim) {
            for (b in 0 until stride) {
                if (skipOffset >= 0 && b >= skipOffset && b < skipOffset + skipLen) continue
                h = mix(h, (buf.get(i + b).toInt() and 0xFF).toLong())
            }
            i += stride
        }
        return h
    }

    private fun bench(
        name: String,
        weightPerSec: Double,
        warmupOps: Int = 80,
        innerOps: Int = 20,
        rounds: Int = 15,
        verify: (() -> Long)? = null,
        block: () -> Long,
    ): Result {
        // Warm up until both warmupOps and >= 250 ms of actual CPU time have elapsed so HotSpot C2
        // Tier-4 finishes compiling identically for baseline and candidate runs.
        var check = 0L
        var warmed = 0
        val warmStart = cpuTimeNs()
        var warmElapsed = 0L
        while (warmed < warmupOps || warmElapsed < 250_000_000L) {
            check = check xor block()
            warmed++
            warmElapsed = cpuTimeNs() - warmStart
        }
        // Probe until >= 5 ms of CPU time elapses, then size each timed round to ~18 ms CPU time
        // (up to 500,000 ops/round) so every individual round on both baseline and candidate exceeds 8 ms CPU.
        val probeStart = cpuTimeNs()
        var probeOps = 0
        var probeAcc = 0L
        var probeNs = 0L
        while (probeOps < innerOps || probeNs < 5_000_000L) {
            repeat(innerOps) {
                probeAcc = probeAcc xor block()
                probeOps++
            }
            probeNs = maxOf(1L, cpuTimeNs() - probeStart)
        }
        check = check xor probeAcc
        val scaledInner = maxOf(innerOps, minOf(500_000, ((probeOps.toLong() * 18_000_000L) / probeNs).toInt()))

        val times = DoubleArray(rounds)
        val roundMs = DoubleArray(rounds)
        val allocs = LongArray(rounds)
        for (r in 0 until rounds) {
            val a0 = allocated()
            val c0 = cpuTimeNs()
            var acc = 0L
            for (i in 0 until scaledInner) {
                acc = acc xor block()
            }
            val dt = cpuTimeNs() - c0
            val da = allocated() - a0
            check = check xor acc
            times[r] = dt / 1000.0 / scaledInner
            roundMs[r] = dt / 1_000_000.0
            allocs[r] = maxOf(0L, da / scaledInner)
        }
        // Run strict verification AFTER timing so verification code never perturbs C2 inline caches.
        val singleCheck = if (verify != null) verify() else block()
        times.sort()
        roundMs.sort()
        allocs.sort()
        if (check == Long.MIN_VALUE + 1234567L) println("unreachable $check")
        return Result(
            name = name,
            weightPerSec = weightPerSec,
            medianUs = times[rounds / 2],
            minRoundMs = roundMs[0],
            medianRoundMs = roundMs[rounds / 2],
            warmupMs = warmElapsed / 1_000_000.0,
            warmupOps = warmed,
            medianAllocBytes = allocs[rounds / 2],
            checksum = singleCheck,
        )
    }

    private fun gitSourceDescription(): String = try {
        val shaProc = ProcessBuilder("git", "rev-parse", "--short=12", "HEAD").redirectErrorStream(true).start()
        val sha = shaProc.inputStream.bufferedReader().readText().trim()
        shaProc.waitFor()
        val statusProc = ProcessBuilder("git", "status", "--porcelain", "--", "src/main").redirectErrorStream(true).start()
        val modifiedMain = statusProc.inputStream.bufferedReader().readLines().count { it.isNotBlank() }
        statusProc.waitFor()
        val diffProc = ProcessBuilder("git", "diff", "HEAD", "--", "src/main").redirectErrorStream(true).start()
        val diffBytes = diffProc.inputStream.readAllBytes()
        diffProc.waitFor()
        val diffHash = sha256Hex(diffBytes).substring(0, 16)
        val state = if (modifiedMain == 0) "clean baseline" else "modified working tree ($modifiedMain src/main files)"
        if (shaProc.exitValue() == 0 && sha.isNotEmpty()) "$sha ($state, src/main diff=$diffHash)" else "unknown ($state)"
    } catch (_: Exception) {
        "unknown"
    }

    private fun harnessSha256(): String {
        val md = MessageDigest.getInstance("SHA-256")
        val files = listOf(
            "src/test/java/net/alpaka/addons/perf/ModPerformanceBenchmarkTest.kt",
            "src/test/java/net/alpaka/addons/features/viewmodel/ViewmodelPerfBridge.java",
            "src/test/java/net/alpaka/addons/features/chat/ChatPerfBridge.java",
            "src/test/java/net/alpaka/addons/features/dungeon/puzzle/DungeonPerfBridge.java",
            "src/test/java/net/alpaka/addons/features/profile/ProfilePerfBridge.java",
            "src/test/java/net/alpaka/addons/features/market/MarketPerfBridge.java",
            "src/test/java/net/alpaka/addons/utils/UtilsPerfBridge.java",
        )
        for (rel in files) {
            val p = Path.of(rel)
            md.update(rel.toByteArray())
            md.update(0)
            if (Files.exists(p)) md.update(Files.readAllBytes(p))
            md.update(0)
        }
        return md.digest().joinToString("") { "%02x".format(it) }.substring(0, 24)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun runFullBenchmarkSuite() {
        requireCpuTimer()
        val cfg = AlpakaConfig.instance
        val prevMessageFilterEnabled = cfg.messageFilterEnabled
        val prevSlayerRadio = cfg.messageFilterSlayerRadio
        val prevSlayerLevelUp = cfg.messageFilterSlayerLevelUp
        val prevSlayerHealing = cfg.messageFilterSlayerHealing
        val prevSlayerSunshade = cfg.messageFilterSlayerSunshade
        val prevBlazeWrongDagger = cfg.messageFilterBlazeWrongDagger
        val prevBlazeDamage = cfg.messageFilterBlazeDamage
        val prevOldMasterStars = cfg.oldMasterStarsEnabled
        val prevChromaHatEnabled = cfg.chromaHatEnabled
        val prevChromaHatSize = cfg.chromaHatSize
        val prevScoreboardFooter = cfg.scoreboardAlpakaFooter
        val prevZoomEnabled = cfg.zoomEnabled
        val prevZoomAnimation = cfg.zoomAnimation

        try {
            val results = ArrayList<Result>()

            // 1. Chat Message Filter (100 realistic Hypixel SkyBlock messages per batch)
            val chatPlain = Array(100) { i ->
                when (i % 10) {
                    0 -> "[MVP++] Player$i: Selling Hyperion 2.1b visit me /p join"
                    1 -> "Guild > [MVP+] GuildMate$i [Admin]: anyone running m7 right now?"
                    2 -> "Party > [VIP+] Teammate$i: br done moving to blood"
                    3 -> "Your Implosion hit 12 enemies for 45,231,890.4 damage."
                    4 -> "You don't have enough mana! This ability costs 300 Mana."
                    5 -> "RARE DROP! Judgement Core (+245% ✯ Magic Find)"
                    6 -> "From [MVP+] Friend$i: yo can you warp me to hub 1?"
                    7 -> "[BOSS] Necron: Finally, I heard so much about you."
                    8 -> "Milestone ❸: You have dealt 1,200,000 Total Damage so far! 02m 14s"
                    else -> "You have 1,452 items stashed away!"
                }
            }
            val customFilters = listOf(
                CustomMessageFilter().apply { text = "selling hyperion"; mode = CustomMessageFilter.Mode.CONTAINS; ignoreCase = true; enabled = true },
                CustomMessageFilter().apply { text = "visit me"; mode = CustomMessageFilter.Mode.CONTAINS; ignoreCase = true; enabled = true },
                CustomMessageFilter().apply { text = "lowballing"; mode = CustomMessageFilter.Mode.CONTAINS; ignoreCase = true; enabled = true },
                CustomMessageFilter().apply { text = "free carry"; mode = CustomMessageFilter.Mode.CONTAINS; ignoreCase = true; enabled = true },
                CustomMessageFilter().apply { text = "coopadd"; mode = CustomMessageFilter.Mode.CONTAINS; ignoreCase = true; enabled = true },
            )
            results += bench("01_chat_message_filter_100msgs", weightPerSec = 0.25, warmupOps = 60, innerOps = 25) {
                var acc = 0L
                for (msg in chatPlain) {
                    val k = ChatPerfBridge.classifyMessage(msg)
                    val dk = ChatPerfBridge.classifyDungeon(msg)
                    val cm = ChatPerfBridge.matchesCustom(msg, customFilters)
                    acc = mix(acc, ((k?.ordinal ?: -1).toLong() shl 16) or (((dk?.ordinal ?: -1) and 0xFF).toLong() shl 8) or (if (cm) 1L else 0L))
                }
                acc
            }

            // 2. Chat Prompt Parser (100 Hypixel player chat components with /socialoptions ClickEvent)
            val chatComponents = Array(100) { i ->
                if (i == 95) {
                    Component.literal("Click ")
                        .append(Component.literal("[ACCEPT]").withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand("/f accept SomePlayer"))))
                        .append(Component.literal(" to accept SomePlayer's friend request!"))
                } else {
                    val cmd = if (i % 2 == 0) "/socialoptions Player$i" else "/viewprofile Player$i"
                    Component.literal("[MVP+] Player$i")
                        .withStyle(Style.EMPTY.withClickEvent(ClickEvent.RunCommand(cmd)))
                        .append(Component.literal(": anyone want to do blaze slayer t4?"))
                }
            }
            results += bench("02_chat_prompt_parser_100msgs", weightPerSec = 0.25, warmupOps = 60, innerOps = 25) {
                var acc = 0L
                for (c in chatComponents) {
                    val p = ChatPromptParser.parse(c, "", "", "")
                    acc = mix(acc, (p?.kind()?.ordinal ?: -1).toLong())
                    if (p != null) {
                        acc = mixString(acc, p.title())
                        acc = mixString(acc, p.detail())
                        for (ch in p.choices()) {
                            acc = mixString(acc, ch.label())
                            acc = mixString(acc, ch.click()?.toString())
                        }
                    }
                }
                acc
            }

            // 3. Chat Tabs + Mentions (100 colored Hypixel chat messages, exercising BOTH production
            //    stripping paths: ChatTab.strip for ChatTab, SlayerDropTracker.cleanColor (-> SkyblockUtils.stripColor)
            //    for MentionNotifier, including urgent party invite notices).
            val coloredChats = Array(100) { i ->
                when (i % 7) {
                    0 -> "§2Guild > §b[MVP+] GuildMate$i §e[Mod]§f: anyone doing kuudra infernal?"
                    1 -> "§9Party > §a[VIP+] Buddy$i§f: ready for f7 s+ run"
                    2 -> "§dFrom §b[MVP+] Friend$i§7: hey AlpakaTester check ah"
                    3 -> "§e[NPC] Maddox the Slayer§f: Come back when you are ready!"
                    4 -> "§9-----------------------------------------------------\n§b[MVP+] Friend$i §ehas invited you to join their party!"
                    5 -> "§6[MVP++] Random$i§f: Buying hyperion scrolls 250m each"
                    else -> "§7[284] §b[MVP+] Lobby$i§f: lf perm party cata 45+"
                }
            }
            results += bench("03_chat_tabs_mentions_100msgs", weightPerSec = 0.25, warmupOps = 60, innerOps = 25, verify = {
                var acc = 0L
                var guildCount = 0; var partyCount = 0; var pmCount = 0; var urgentCount = 0; var mentionCount = 0
                for (raw in coloredChats) {
                    val tabClean = ChatPerfBridge.stripChatTab(raw)
                    val tab = ChatTab.classify(tabClean)
                    val urgent = ChatTab.isUrgent(tabClean)
                    val mentionClean = SlayerDropTracker.cleanColor(raw)
                    val mention = MentionNotifier.mentions(mentionClean, "AlpakaTester")
                    if (tab == ChatTab.GUILD) guildCount++
                    if (tab == ChatTab.PARTY) partyCount++
                    if (tab == ChatTab.PRIVATE) pmCount++
                    if (urgent) urgentCount++
                    if (mention) mentionCount++
                    acc = mix(acc, tab.ordinal.toLong() * 131 + (if (urgent) 17 else 0) + (if (mention) 31 else 0))
                }
                check(guildCount == 15 && partyCount == 29 && pmCount == 14 && urgentCount == 14 && mentionCount == 14) {
                    "Unexpected tab/mention counts: guild=$guildCount party=$partyCount pm=$pmCount urgent=$urgentCount mention=$mentionCount"
                }
                acc
            }) {
                var acc = 0L
                for (raw in coloredChats) {
                    val tabClean = ChatPerfBridge.stripChatTab(raw)
                    val tab = ChatTab.classify(tabClean)
                    val urgent = ChatTab.isUrgent(tabClean)
                    val mentionClean = SlayerDropTracker.cleanColor(raw)
                    val mention = MentionNotifier.mentions(mentionClean, "AlpakaTester")
                    acc = mix(acc, tab.ordinal.toLong() * 131 + (if (urgent) 17 else 0) + (if (mention) 31 else 0))
                }
                acc
            }

            // 4. Slayer Chat Filter + SlayerDropTracker.cleanColor + RareDrops.parse (100 messages)
            cfg.messageFilterEnabled = true
            cfg.messageFilterSlayerRadio = true
            cfg.messageFilterSlayerLevelUp = true
            cfg.messageFilterSlayerHealing = true
            cfg.messageFilterSlayerSunshade = true
            cfg.messageFilterBlazeWrongDagger = true
            cfg.messageFilterBlazeDamage = true
            val slayerRaw = Array(100) { i ->
                when (i % 8) {
                    0 -> "§6§lRARE DROP! §dJudgement Core §b(+245% ✯ Magic Find)"
                    1 -> "§7[290] §b[MVP+] SomeUser$i§f: anyone seen a golden goblin?"
                    2 -> "§aYour Implosion hit 9 enemies for 18,442,101.2 damage."
                    3 -> "§7Your Slayer Kill gave you 160 HP healing for 10 seconds!"
                    4 -> "§b§lNICE! SLAYER BOSS SLAIN!"
                    5 -> "§e[NPC] Maddox the Slayer§f: Speak to me again to start a quest."
                    6 -> "§6§lCRAZY RARE DROP! §9High Class Archfiend Dice §b(+180% ✯ Magic Find)"
                    else -> "§7You earned §a+1,250 Combat XP§7 from killing a §cBlaze§7."
                }
            }
            results += bench("04_slayer_raredrops_chat_100msgs", weightPerSec = 0.25, warmupOps = 60, innerOps = 25) {
                var acc = 0L
                for (raw in slayerRaw) {
                    val clean = SlayerDropTracker.cleanColor(raw)
                    val cancel = SlayerChatFilter.shouldCancelChatMessage(raw)
                    val drop = RareDrops.parse(clean, "AlpakaTester")
                    acc = mixString(acc, clean)
                    acc = mix(acc, (if (cancel) 7L else 0L) + ((drop?.kind?.ordinal ?: -1).toLong() shl 4))
                    if (drop != null) {
                        acc = mixString(acc, drop.heading)
                        acc = mixString(acc, drop.name)
                    }
                }
                acc
            }

            // 5. Dungeon PuzzleTab.parse (80-line Hypixel tab list, runs at 20 Hz in dungeons)
            val tabLines = ArrayList<String>(80).apply {
                add("Party (5)")
                for (i in 1..5) add("[340] Player$i (Mage XLII)")
                add("Dungeon Stats")
                add("Opened Rooms: 24")
                add("Completed Rooms: 22")
                add("Secrets Found: 85.4%")
                add("Time Elapsed: 03m 41s")
                add("Puzzles: (4)")
                add(" Water Board: [✔]")
                add(" Higher Or Lower: [✦]")
                add(" Three Weirdos: [✦]")
                add(" Boulder: [✖]")
                while (size < 80) add("Server Info Line #$size: Active Effect +${size * 3}%")
            }
            results += bench("05_dungeon_puzzle_tab_80lines", weightPerSec = 20.0, warmupOps = 80, innerOps = 40) {
                val parsed = PuzzleTab.parse(tabLines)
                var acc = mix(0L, parsed.count().toLong() * 31 + parsed.undiscovered())
                for (entry in parsed.entries().values) {
                    acc = mix(acc, (entry.puzzle().ordinal.toLong() shl 8) or entry.status().ordinal.toLong())
                    acc = mixString(acc, entry.player())
                }
                acc
            }

            // 6. WaterBoardPlan.marks (BOTH Phase.READY: 10 ticks × 6 frames + active countdown Phase.RUNNING:
            //    10 ticks × 6 frames) + BoulderSearch production mix (20 ticks of unchanged boards skipped before
            //    afterFirst + real stepped board transitions via afterFirst + 1 fresh solve with a concrete
            //    handle-presence fixture) + SolverColors. Weighted at 0.25 ops/sec in Dungeon Clear (~1 solve / 4s).
            val wbSolutions = DungeonPerfBridge.shippedWaterBoardSolutions()
            val wbSol = wbSolutions.get(WaterBoardSolutions.Table.STANDARD, 1, "012")
            val wbPlanReady = WaterBoardPlan.of(wbSol, EnumSet.noneOf(WaterBoardLever::class.java))
            val wbPlanRunning = WaterBoardPlan.of(wbSol, EnumSet.noneOf(WaterBoardLever::class.java)).apply {
                observedFlip(WaterBoardLever.WATER, 100L, 2)
            }
            val boulderL2 = BoulderBoard.parse("100000111101111011101110001110111010000000")
            val initialPlan = BoulderSearch.solve(boulderL2, BoulderSearch.FirstPush.ANY).steps()
            // Concrete button/handle fixture: permit pushes on cells that have handles on this board (exclude BACK).
            val allowedCells = initialPlan.map { it.cell() }.toSet()
            val handleFilter = BoulderSearch.FirstPush { cell, push ->
                push != BoulderBoard.Push.BACK && (cell in allowedCells || (cell and 1) == 0)
            }
            val handlePlan = BoulderSearch.solve(boulderL2, handleFilter).steps()
            // Build realistic multi-tick board sequence: mostly unchanged ticks (skipped before afterFirst as in
            // Boulder.java:122) interleaved with actual stepped board advances along the solved plan.
            val steppedBoards = LongArray(20)
            var curBoard = boulderL2
            var stepCursor = 0
            for (tIdx in 0 until 20) {
                if ((tIdx == 5 || tIdx == 12 || tIdx == 18) && stepCursor < handlePlan.size) {
                    val st = handlePlan[stepCursor++]
                    val nextB = BoulderBoard.push(curBoard, BoulderBoard.reachable(curBoard), st.cell(), st.push())
                    if (nextB >= 0L) curBoard = nextB
                }
                steppedBoards[tIdx] = curBoard
            }
            results += bench("06_dungeon_waterboard_boulder", weightPerSec = 0.25, warmupOps = 20, innerOps = 5, verify = {
                var acc = 0L
                for (tick in 0L until 10L) {
                    for (f in 0 until 6) {
                        val readyMarks = wbPlanReady.marks(100L + tick)
                        val runMarks = wbPlanRunning.marks(105L + tick)
                        acc = mix(acc, (readyMarks.size.toLong() shl 8) or runMarks.size.toLong())
                        if (f == 0) {
                            for (m in readyMarks) {
                                acc = mix(acc, (m.lever().ordinal.toLong() shl 8) or m.tone().ordinal.toLong())
                                for (line in m.lines()) {
                                    acc = mixString(acc, line.text())
                                    acc = mix(acc, line.tone().ordinal.toLong())
                                }
                            }
                            for (m in runMarks) {
                                acc = mix(acc, (m.lever().ordinal.toLong() shl 8) or m.tone().ordinal.toLong())
                                for (line in m.lines()) {
                                    acc = mixString(acc, line.text())
                                    acc = mix(acc, line.tone().ordinal.toLong())
                                }
                            }
                        }
                    }
                }
                var planBoard = boulderL2
                var activePlan = handlePlan
                for (b in steppedBoards) {
                    if (b == planBoard) continue
                    val rest = requireNotNull(BoulderSearch.afterFirst(activePlan, planBoard, b)) {
                        "Planned boulder transition must advance activePlan"
                    }
                    planBoard = b
                    activePlan = rest
                    acc = mix(acc, rest.size.toLong())
                    for (s in rest) acc = mix(acc, (s.cell().toLong() shl 4) or s.push().ordinal.toLong())
                }
                val bRes = BoulderSearch.solve(boulderL2, handleFilter)
                acc = mix(acc, (bRes.outcome().ordinal.toLong() shl 24) or bRes.boards().toLong())
                for (s in bRes.steps()) acc = mix(acc, (s.cell().toLong() shl 4) or s.push().ordinal.toLong())
                for (p in 0 until 8) {
                    acc = mix(acc, SolverColors.pairColor(p, 0xFF33FF55.toInt(), 0xFFFFDD33.toInt(), 0xFFFF3333.toInt()).toLong())
                }
                acc
            }) {
                var acc = 0L
                for (tick in 0L until 10L) {
                    for (f in 0 until 6) {
                        acc = acc * 31 + wbPlanReady.marks(100L + tick).size + wbPlanRunning.marks(105L + tick).size
                    }
                }
                var planBoard = boulderL2
                var activePlan = handlePlan
                for (b in steppedBoards) {
                    if (b == planBoard) continue
                    val rest = requireNotNull(BoulderSearch.afterFirst(activePlan, planBoard, b))
                    planBoard = b
                    activePlan = rest
                    acc = acc * 31 + rest.size
                }
                val bRes = BoulderSearch.solve(boulderL2, handleFilter)
                acc = acc * 31 + bRes.steps().size + bRes.boards()
                for (p in 0 until 8) {
                    acc = acc * 31 + SolverColors.pairColor(p, 0xFF33FF55.toInt(), 0xFFFFDD33.toInt(), 0xFFFF3333.toInt())
                }
                acc
            }

            // 7. StarredMobs tag classification (100 damaged dungeon mob name tags)
            val mobTags = Array(100) { i ->
                when (i % 5) {
                    0 -> "§6✯ §cSkeletor Prime §a1.2M§c/§a2.4M§c❤"
                    1 -> "§8[§7Lv120§8] §cShadow Assassin §e850k§f/§a1.5M§c❤"
                    2 -> "§8[§7Lv90§8] §cFels §a420,500§c❤"
                    3 -> "§6✯ §cSuper Archer §a320k§c❤"
                    else -> "§e§lCLICK TO OPEN CHEST"
                }
            }
            results += bench("07_starred_mobs_tags_100mobs", weightPerSec = 20.0, warmupOps = 80, innerOps = 30) {
                var acc = 0L
                for (tag in mobTags) {
                    val starred = StarredMobs.isStarredTag(tag)
                    val plain = StarredMobs.isPlainMobTag(tag)
                    acc = mix(acc, (if (starred) 1L else 0L) or (if (plain) 2L else 0L))
                }
                acc
            }

            // 8. ItemValue + OldMasterStarsFeature (20 complex SkyBlock items + 60 fresh distinct tooltip Components)
            val priceMap = HashMap<String, Double>().apply {
                put("HYPERION", 1_650_000_000.0)
                put("NECRON_CHESTPLATE", 48_000_000.0)
                put("RECOMBOBULATOR_3000", 8_200_000.0)
                put("HOT_POTATO_BOOK", 75_000.0)
                put("FUMING_POTATO_BOOK", 1_550_000.0)
                put("IMPLOSION_SCROLL", 240_000_000.0)
                put("SHADOW_WARP_SCROLL", 220_000_000.0)
                put("WITHER_SHIELD_SCROLL", 230_000_000.0)
                put("FIRST_MASTER_STAR", 14_000_000.0)
                put("SECOND_MASTER_STAR", 22_000_000.0)
                put("THIRD_MASTER_STAR", 41_000_000.0)
                put("FOURTH_MASTER_STAR", 78_000_000.0)
                put("FIFTH_MASTER_STAR", 130_000_000.0)
                put("WITHER_BLOOD", 4_500_000.0)
                put("PERFECT_JASPER_GEM", 18_500_000.0)
                put("PERFECT_SAPPHIRE_GEM", 14_200_000.0)
                put("ESSENCE_WITHER", 1_200.0)
                put("ENCHANTMENT_ULTIMATE_WISE_5", 4_800_000.0)
                put("ENCHANTMENT_SMITE_7", 18_000_000.0)
                put("ENCHANTMENT_SHARPNESS_7", 65_000_000.0)
                put("ENCHANTMENT_CRITICAL_7", 52_000_000.0)
                put("ENCHANTMENT_GIANT_KILLER_7", 95_000_000.0)
                put("ENCHANTMENT_PROSECUTE_6", 12_000_000.0)
                put("ENCHANTMENT_EXECUTE_6", 9_000_000.0)
                put("ENCHANTMENT_THUNDERLORD_7", 24_000_000.0)
                put("ENCHANTMENT_CHAMPION_10", 3_500_000.0)
                put("ENCHANTMENT_GROWTH_7", 62_000_000.0)
                put("ENCHANTMENT_PROTECTION_7", 48_000_000.0)
                put("ENCHANTMENT_LEGION_5", 26_000_000.0)
                put("ENCHANTMENT_REJUVENATE_5", 1_200_000.0)
                put("MUSIC_RUNE_3", 38_000_000.0)
                put("HYPERION_CYBERPUNK_SKIN", 120_000_000.0)
            }
            val benchPrices = ItemValue.Prices { id ->
                val p = priceMap[id]
                if (p != null) ItemPrices.Quote(p, MarketKind.AUCTION_HOUSE) else null
            }
            val gemSlots = listOf(
                ItemIcons.GemSlot("SAPPHIRE", listOf(ItemIcons.Cost("FINE_SAPPHIRE_GEM", 20L), ItemIcons.Cost("FLAWLESS_SAPPHIRE_GEM", 1L))),
                ItemIcons.GemSlot("COMBAT", listOf(ItemIcons.Cost("FINE_JASPER_GEM", 20L), ItemIcons.Cost("FLAWLESS_JASPER_GEM", 1L))),
            )
            val starCosts = listOf(
                listOf(ItemIcons.Cost("ESSENCE_WITHER", 100L)),
                listOf(ItemIcons.Cost("ESSENCE_WITHER", 200L)),
                listOf(ItemIcons.Cost("ESSENCE_WITHER", 300L)),
                listOf(ItemIcons.Cost("ESSENCE_WITHER", 400L)),
                listOf(ItemIcons.Cost("ESSENCE_WITHER", 500L)),
            )
            val benchUpgrades = ItemIcons.Upgrades(
                starCosts, listOf(ItemIcons.Cost("ESSENCE_WITHER", 250L)), gemSlots, emptyMap()
            )
            val benchCatalog = object : ItemValue.Catalog {
                override fun name(id: String): String? = if (id == "HYPERION") "Hyperion" else null
                override fun upgrades(id: String): ItemIcons.Upgrades? = benchUpgrades
            }
            val hyperionJson = JsonObject().apply {
                addProperty("id", "HYPERION")
                addProperty("modifier", "withered")
                addProperty("rarity_upgrades", 1)
                addProperty("hot_potato_count", 15)
                addProperty("upgrade_level", 10)
                addProperty("skin", "HYPERION_CYBERPUNK")
                add("ability_scroll", JsonArray().apply {
                    add("IMPLOSION_SCROLL"); add("SHADOW_WARP_SCROLL"); add("WITHER_SHIELD_SCROLL")
                })
                add("enchantments", JsonObject().apply {
                    addProperty("ultimate_wise", 5)
                    addProperty("smite", 7)
                    addProperty("sharpness", 7)
                    addProperty("critical", 7)
                    addProperty("giant_killer", 7)
                    addProperty("prosecute", 6)
                    addProperty("execute", 6)
                    addProperty("thunderlord", 7)
                    addProperty("champion", 10)
                })
                add("gems", JsonObject().apply {
                    addProperty("SAPPHIRE_0", "PERFECT")
                    addProperty("COMBAT_0", "PERFECT")
                    addProperty("COMBAT_0_gem", "JASPER")
                    add("unlocked_slots", JsonArray().apply { add("SAPPHIRE_0"); add("COMBAT_0") })
                })
                add("runes", JsonObject().apply { addProperty("MUSIC", 3) })
            }
            // 60 distinct Component instances (30 master-starred, 30 plain) — never reuses object identity!
            val tooltipTitles = Array(60) { i ->
                if (i % 2 == 0) Component.literal("§dHeroic Hyperion §6✪✪✪✪✪§c➎")
                else Component.literal("§6Hasty Terminator §6✪✪✪✪✪")
            }
            cfg.oldMasterStarsEnabled = true
            results += bench("08_item_value_20_and_masterstars", weightPerSec = 2.0, warmupOps = 40, innerOps = 10, verify = {
                var acc = 0L
                val b = ItemValue.of(hyperionJson, benchPrices, benchCatalog)
                acc = mixDouble(acc, b.total())
                for (part in b.parts()) {
                    acc = mixString(acc, part.id())
                    acc = mixDouble(acc, part.unit())
                    acc = mixDouble(acc, part.count())
                }
                acc = mixString(acc, ItemValue.nameOf("ENCHANTMENT_ULTIMATE_WISE_5", benchCatalog))
                for (title in tooltipTitles) {
                    val applied = OldMasterStarsFeature.apply(title)
                    acc = mixString(acc, applied.string)
                    acc = mix(acc, applied.siblings.size.toLong())
                }
                acc
            }) {
                var acc = 0L
                for (i in 0 until 20) {
                    val b = ItemValue.of(hyperionJson, benchPrices, benchCatalog)
                    acc = acc * 31 + b.total().toLong() + ItemValue.nameOf("ENCHANTMENT_ULTIMATE_WISE_5", benchCatalog).length
                }
                for (title in tooltipTitles) {
                    val applied = OldMasterStarsFeature.apply(title)
                    acc = acc * 31 + applied.siblings.size
                }
                acc
            }

            // 9. Market SearchSuggestions (5,000 items × 3 keystrokes) + Coins.parseInput (100×)
            val itemNames = ArrayList<String>(5000).apply {
                val prefixes = arrayOf("Hyperion", "Valkyrie", "Scylla", "Astraea", "Terminator", "Juju Shortbow",
                    "Necron's", "Storm's", "Goldor's", "Maxor's", "Crimson", "Aurora", "Terror", "Hollow",
                    "Fervor", "Warden", "Reaper", "Divan's", "Sorrow", "Glacite", "Aspect of the Void",
                    "Aspect of the End", "Aspect of the Dragons", "Giant's Sword", "Dark Claymore", "Atomsplit Katana",
                    "Pyrochaos Dagger", "Deathripper Dagger", "Golden Dragon", "Ender Dragon", "Black Cat",
                    "Blaze", "Golem", "Wither Skeleton", "Enchanted", "Perfect", "Flawless", "Fine")
                val suffixes = arrayOf("Helmet", "Chestplate", "Leggings", "Boots", "Blade", "Gemstone",
                    "Book IV", "Book V", "Book VI", "Book VII", "Ring", "Artifact", "Relic", "Scroll", "Skin",
                    "Fragment", "Essence", "Shard", "Crystal", "Core", "Handle", "Catalyst", "Rune III")
                var n = 0
                while (size < 5000) {
                    val p = prefixes[n % prefixes.size]
                    val s = suffixes[(n / prefixes.size) % suffixes.size]
                    add("$p $s ${n / (prefixes.size * suffixes.size) + 1}")
                    n++
                }
            }
            val coinInputs = arrayOf("1.5b", "250m", "12.75m", "450k", "999999", "0.5b", "3.25k", "18.4m", "invalid", "1200.50")
            results += bench("09_market_search_5000_and_coins", weightPerSec = 2.0, warmupOps = 30, innerOps = 10, verify = {
                var acc = 0L
                for (q in arrayOf("aotv", "necron 5", "hyp")) {
                    val ranked = SearchSuggestions.rank(q, itemNames, 8)
                    acc = mix(acc, ranked.size.toLong())
                    for (hit in ranked) {
                        acc = mixString(acc, hit.name())
                        acc = mix(acc, hit.ranges().contentHashCode().toLong())
                    }
                }
                for (ci in coinInputs) {
                    val v = Coins.parseInput(ci)
                    acc = if (v == null) mix(acc, -1L) else mixDouble(acc, v)
                }
                acc
            }) {
                var acc = 0L
                for (q in arrayOf("aotv", "necron 5", "hyp")) {
                    val ranked = SearchSuggestions.rank(q, itemNames, 8)
                    acc = acc * 31 + ranked.size
                    if (ranked.isNotEmpty()) acc += ranked[0].name().length
                }
                for (r in 0 until 10) {
                    for (ci in coinInputs) {
                        val v = Coins.parseInput(ci)
                        acc = acc * 31 + (v?.toLong() ?: -1L)
                    }
                }
                acc
            }

            // 10. ProfileData.title (500×) + PriceHistory.parseAuction (500 pts without zone) + ProfileSession.stitch (3×400 pts)
            val profileIds = Array(500) { i -> "CRIMSON_ISLE_BLAZE_SLAYER_COLLECTION_TIER_${i % 15}_REWARD" }
            val auctionJson = buildString {
                append('[')
                for (i in 0 until 500) {
                    if (i > 0) append(',')
                    val day = 1 + (i / 24)
                    val hr = i % 24
                    append("{\"time\":\"2026-10-%02dT%02d:30:00\",\"avg\":%d,\"min\":%d,\"max\":%d,\"volume\":%d}".format(
                        Locale.ROOT, day, hr, 10_000_000 + i * 1000, 9_500_000 + i * 1000, 11_000_000 + i * 1000, 5 + (i % 20)))
                }
                append(']')
            }
            val baseT = 1_700_000_000_000L
            val series1 = List(300) { i -> ProfileHistory.Point(baseT + i * 3_600_000L, 1e9 + i * 1e6) }
            val series2 = List(400) { i -> ProfileHistory.Point(baseT - 100 * 3_600_000L + i * 3_600_000L, 0.9e9 + i * 1e6) }
            val series3 = List(400) { i -> ProfileHistory.Point(baseT - 250 * 3_600_000L + i * 3_600_000L, 0.8e9 + i * 1e6) }
            val allSeries = listOf(series1, series2, series3)
            results += bench("10_profile_title_history_stitch", weightPerSec = 1.0, warmupOps = 25, innerOps = 6, verify = {
                var acc = 0L
                for (id in profileIds) acc = mixString(acc, ProfileData.title(id))
                val pts = MarketPerfBridge.parseAuction(auctionJson)
                acc = mix(acc, pts.size.toLong())
                for (pt in pts) {
                    acc = mix(acc, pt.timeMs())
                    acc = mixDouble(acc, pt.first())
                    acc = mixDouble(acc, pt.second())
                    acc = mixDouble(acc, pt.high())
                    acc = mixDouble(acc, pt.volume())
                }
                val stitched = ProfilePerfBridge.stitch(allSeries, 30L * 86_400_000L)
                acc = mix(acc, stitched.size.toLong())
                for (pt in stitched) {
                    acc = mix(acc, pt.timeMs())
                    acc = mixDouble(acc, pt.value())
                }
                acc
            }) {
                var acc = 0L
                for (id in profileIds) acc = acc * 31 + ProfileData.title(id).length
                val pts = MarketPerfBridge.parseAuction(auctionJson)
                acc = acc * 31 + pts.size
                val stitched = ProfilePerfBridge.stitch(allSeries, 30L * 86_400_000L)
                acc = acc * 31 + stitched.size
                acc
            }

            // 11. Cosmetics: 1 active aura per frame (averaged evenly across all 6 auras: 6 frames/op × 20 ops/s = 120 fps)
            //     + 1 world ChromaHat per frame (3 rainbow + 3 plain across the 6 frames) into Minecraft's real BufferBuilder
            //     (POSITION_TEX_COLOR + ENTITY) on a non-identity rotated+translated PoseStack.
            //     Verification hashes the ACTUAL packed BufferBuilder vertex bytes across multiple poses
            //     (identity, translation-only with -0.0f, rotated+translated, non-uniform scale 2x) and multiple aura times.
            val poseStack = PoseStack()
            poseStack.translate(1.25f, -0.4f, -3.5f)
            poseStack.rotate(Quaternionf().rotateYXZ(0.65f, -0.25f, 0.15f))
            val pose = poseStack.last()
            val idPose = PoseStack().last()
            val transPoseStack = PoseStack().apply { translate(-0.0f, 0.0f, -0.0f) }
            val transPose = transPoseStack.last()
            val scalePoseStack = PoseStack().apply { scale(2.0f, 1.0f, 1.0f) }
            val scalePose = scalePoseStack.last()
            val auraColor: (Float) -> Int = { k -> 0xFF0000 or ((k * 255f).toInt() shl 8) or 0xAA }
            val auraFrame = AuraFrame(time = 12.345f, height = 1.8f, size = 1.0f, color = auraColor)
            cfg.chromaHatEnabled = true
            cfg.chromaHatSize = 1.0f
            val auraSlab = ByteBufferBuilder(2 * 1024 * 1024)
            val hatSlab = ByteBufferBuilder(4 * 1024 * 1024)
            try {
                // 1 op = 6 frames of (1 active aura + 1 world ChromaHat); weight 20.0 ops/sec = exact 120 fps!
                results += bench("11_aura_and_chromahat_6frames", weightPerSec = 20.0, warmupOps = 120, innerOps = 20,
                    verify = {
                        // Hash every packed byte directly from Minecraft's real BufferBuilder outputs across
                        // multiple poses (identity, translation-only -0.0f, rotated+translated, scale 2x) & aura times.
                        var h = 0L
                        val auraStride = DefaultVertexFormat.POSITION_TEX_COLOR.vertexSize
                        val entityStride = DefaultVertexFormat.ENTITY.vertexSize
                        val verifyPoses = arrayOf(idPose, transPose, pose, scalePose)
                        val verifyTimes = floatArrayOf(0.0137f, 12.345f, 47.891f)
                        for ((pIdx, vPose) in verifyPoses.withIndex()) {
                            auraSlab.clear()
                            val auraBuf = BufferBuilder(auraSlab, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
                            val auraCanvas = AuraCanvas(vPose, auraBuf, 0f, 0f, -3f, 1f, 0f, 0f, 0f, 1f, 0f, 1f)
                            val vFrame = AuraFrame(verifyTimes[pIdx % verifyTimes.size], 1.8f, 1.0f, auraColor)
                            AuraEffects.fireflies(auraCanvas, vFrame)
                            AuraEffects.inferno(auraCanvas, vFrame)
                            AuraEffects.galaxy(auraCanvas, vFrame)
                            AuraEffects.storm(auraCanvas, vFrame)
                            AuraEffects.arcaneSigil(auraCanvas, vFrame)
                            AuraEffects.spiritOrbs(auraCanvas, vFrame)
                            val auraMesh = auraBuf.build()!!
                            h = mix(h, hashPackedBuffer(auraMesh.vertexBuffer(), auraStride))
                            h = mix(h, auraMesh.drawState().vertexCount().toLong())
                            auraMesh.close()

                            // Plain ChromaHat: hash ALL 36 packed bytes/vertex (XYZ, RGBA, UV0, Overlay, Light, Normal).
                            hatSlab.clear()
                            val plainHatBuf = BufferBuilder(hatSlab, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY)
                            ChromaHatFeature.emit(vPose, plainHatBuf, false, false, true, 0xF000F0)
                            val plainHatMesh = plainHatBuf.build()!!
                            h = mix(h, hashPackedBuffer(plainHatMesh.vertexBuffer(), entityStride))
                            h = mix(h, plainHatMesh.drawState().vertexCount().toLong())
                            plainHatMesh.close()
                        }

                        // Rainbow ChromaHat: baseline emit() reads System.currentTimeMillis() for RGB hue, so hash
                        // all 33 non-RGB bytes/vertex here; RGB hue channel parity is verified in PerformanceEquivalenceTest.
                        hatSlab.clear()
                        val rainbowHatBuf = BufferBuilder(hatSlab, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY)
                        ChromaHatFeature.emit(pose, rainbowHatBuf, true, true, false, 0xF000F0)
                        val rainbowHatMesh = rainbowHatBuf.build()!!
                        h = mix(h, hashPackedBuffer(rainbowHatMesh.vertexBuffer(), entityStride, skipOffset = 12, skipLen = 3))
                        h = mix(h, rainbowHatMesh.drawState().vertexCount().toLong())
                        rainbowHatMesh.close()
                        h
                    },
                    block = {
                        auraSlab.clear()
                        hatSlab.clear()
                        val auraBuf = BufferBuilder(auraSlab, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
                        val auraCanvas = AuraCanvas(pose, auraBuf, 0f, 0f, -3f, 1f, 0f, 0f, 0f, 1f, 0f, 1f)
                        AuraEffects.fireflies(auraCanvas, auraFrame)
                        AuraEffects.inferno(auraCanvas, auraFrame)
                        AuraEffects.galaxy(auraCanvas, auraFrame)
                        AuraEffects.storm(auraCanvas, auraFrame)
                        AuraEffects.arcaneSigil(auraCanvas, auraFrame)
                        AuraEffects.spiritOrbs(auraCanvas, auraFrame)
                        val auraMesh = auraBuf.build()
                        val auraVerts = auraMesh?.drawState()?.vertexCount() ?: 0
                        auraMesh?.close()

                        val hatBuf = BufferBuilder(hatSlab, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY)
                        for (f in 0 until 3) {
                            ChromaHatFeature.emit(pose, hatBuf, true, true, false, 0xF000F0)
                            ChromaHatFeature.emit(pose, hatBuf, false, false, true, 0xF000F0)
                        }
                        val hatMesh = hatBuf.build()
                        val hatVerts = hatMesh?.drawState()?.vertexCount() ?: 0
                        hatMesh?.close()
                        (auraVerts.toLong() shl 32) or hatVerts.toLong()
                    }
                )
            } finally {
                auraSlab.close()
                hatSlab.close()
            }

            // 12. WheelMesh (backdrop + 8 sectors + 40 chart dots) + SwingTrailRibbon (active + 2 released strokes)
            val mesh = WheelMesh(2.0f)
            val ribbon = ViewmodelPerfBridge()
            val ms = 1_000_000L
            val life = 250 * ms
            var tRibbon = 1_000_000_000L
            for (strokeIdx in 0 until 3) {
                for (step in 0 until 8) {
                    tRibbon += 8 * ms
                    val p = step / 8f
                    ribbon.update(tRibbon, p, floatArrayOf(p * 1.2f, -p * 0.3f, -4f, p * 1.2f, -1f - p * 0.3f, -4f), 0.05f, life)
                }
                if (strokeIdx < 2) {
                    tRibbon += 5 * ms
                    ribbon.update(tRibbon, 0f, floatArrayOf(0f, 0f, -4f, 0f, -1f, -4f), 0.05f, life)
                }
            }
            val closeGlyphSink = arrayOfNulls<WheelMesh>(1)
            fun buildCloseGlyph(): WheelMesh =
                // Exact production MarketIcons.Glyph.CLOSE geometry path (Pen + cross into fresh WheelMesh).
                MarketPerfBridge.buildProductionCloseGlyph(2.0f, 0xFFE6E6EA.toInt())
            fun runWheelAndRibbon(): Int {
                mesh.reset()
                mesh.radialGradient(200f, 200f, 164f, 0x80000000.toInt(), 0x00000000)
                val step = (Math.PI * 2.0 / 8.0).toFloat()
                for (i in 0 until 8) {
                    mesh.ringSector(200f, 200f, 44f, 128f, i * step, (i + 1) * step, i * step, (i + 1) * step, 0xCC222233.toInt(), 0xCC222233.toInt())
                }
                for (d in 0 until 40) {
                    mesh.disc(50f + d * 8f, 100f + (d % 5) * 12f, 3.5f, 0xFF55CCFF.toInt())
                }
                return ribbon.build(tRibbon, 0.05f, life, 1.0f)
            }
            results += bench("12_wheel_mesh_and_swing_trail", weightPerSec = 60.0, warmupOps = 80, innerOps = 20, verify = {
                val fCount = runWheelAndRibbon()
                val glyph = buildCloseGlyph()
                var acc = wheelMeshChecksum(mesh)
                acc = mix(acc, wheelMeshChecksum(glyph))
                acc = mix(acc, fCount.toLong())
                val quads = ribbon.quads()
                for (i in 0 until fCount) acc = mixFloat(acc, quads[i])
                acc
            }) {
                val fCount = runWheelAndRibbon()
                val glyph = buildCloseGlyph()
                closeGlyphSink[0] = glyph
                fCount.toLong()
            }
            // Isolated sub-measurements (printed separately below the 14-row weighted table):
            // 1. Production MarketIcons.Glyph.CLOSE path (short-lived WheelMesh, zero rings)
            // 2. Production MarketIcons.Glyph.PERSON path at 8 px (short-lived WheelMesh with semicircle sector)
            // 3. StarredMobs.isStarredTag multi-length §-run scaling (5k vs 25k chars, strict ThreadMXBean CPU time)
            val closeGlyphIsolated = bench("12b_market_close_glyph_isolated", weightPerSec = 60.0, warmupOps = 200, innerOps = 100, verify = {
                wheelMeshChecksum(buildCloseGlyph())
            }) {
                val g = buildCloseGlyph()
                closeGlyphSink[0] = g
                1L
            }
            val personGlyph8px = bench("12c_market_person_glyph_8px", weightPerSec = 60.0, warmupOps = 200, innerOps = 100, verify = {
                wheelMeshChecksum(MarketPerfBridge.buildProductionPersonGlyph(2.0f, 8.0f, 0xFFE6E6EA.toInt()))
            }) {
                val g = MarketPerfBridge.buildProductionPersonGlyph(2.0f, 8.0f, 0xFFE6E6EA.toInt())
                closeGlyphSink[0] = g
                1L
            }
            val sectionRun5k = "✯ Zombie 1❤" + "§".repeat(5_000)
            val sectionRun25k = "✯ Zombie 1❤" + "§".repeat(25_000)
            val starredSection5k = bench("07b_starred_mobs_section_5k", weightPerSec = 1.0, warmupOps = 200, innerOps = 50, verify = {
                if (StarredMobs.isStarredTag(sectionRun5k)) 1L else 0L
            }) {
                if (StarredMobs.isStarredTag(sectionRun5k)) 1L else 0L
            }
            val starredSection25k = bench("07c_starred_mobs_section_25k", weightPerSec = 1.0, warmupOps = 100, innerOps = 20, verify = {
                if (StarredMobs.isStarredTag(sectionRun25k)) 1L else 0L
            }) {
                if (StarredMobs.isStarredTag(sectionRun25k)) 1L else 0L
            }

            // 13. ScoreboardFooterFeature.replace (16 lines/frame: flat + multi-sibling Hypixel team-split lines)
            //     + realistic per-frame SkyblockUtils.containsIgnoringFormatting (4 strings × 2 checks) + isEndIslandZoneLine
            cfg.scoreboardAlpakaFooter = true
            val sbLines = arrayOf(
                Component.literal("§712/06/26 ").append(Component.literal("§8m123A")),
                Component.literal(" "),
                Component.literal("§fEarly Winter 14th"),
                Component.literal("§7 4:20pm ").append(Component.literal("§e☀")),
                Component.literal("§7 ⏣ ").append(Component.literal("§cCrimson Isle")),
                Component.literal("  "),
                Component.literal("§fPurse: ").append(Component.literal("§61,234,567.8")),
                Component.literal("§fBits: §b12,450.5"),
                Component.literal("   "),
                Component.literal("§fSlayer Quest"),
                Component.literal("§4Inferno Demonlord IV"),
                Component.literal(" §e1.5M§7/").append(Component.literal("§e1.5M §aCombat XP")),
                Component.literal("    "),
                Component.literal("§fMithril: §245.2k"),
                Component.literal("§fGemstone: §d12.8M"),
                Component.literal("§ewww.hypixel.").append(Component.literal("net")),
            )
            val searchStrings = arrayOf(
                "§8[§7Lv120§8] §cInferno Demonl§jord IV §a150M§c❤",
                "§6✯ §cShadow Assassin §e850k§f/§a1.5M§c❤",
                "§eClick to open storage menu",
                "Plain text without any formatting codes at all in hub lobby"
            )
            results += bench("13_scoreboard_and_skyblock_utils", weightPerSec = 120.0, warmupOps = 80, innerOps = 40) {
                var acc = 0L
                for (c in sbLines) {
                    val r = ScoreboardFooterFeature.replace(c)
                    acc = mix(acc, if (r === ScoreboardFooterFeature.FOOTER) 1L else 0L)
                }
                for (s in searchStrings) {
                    acc = mix(acc, (if (SkyblockUtils.containsIgnoringFormatting(s, "Demonlord")) 1L else 0L)
                            or (if (SkyblockUtils.containsIgnoringFormatting(s, "Blaze")) 2L else 0L))
                }
                acc = mix(acc, if (UtilsPerfBridge.isEndIslandZoneLine(" ⏣ Dragon's Nest")) 1L else 0L)
                acc
            }

            // 14. Idle ZoomFeature.fovDivisor (120 frames) + TpsEstimator (120 frames) + EquipmentText.kind (20 ticks)
            cfg.zoomEnabled = true
            cfg.zoomAnimation = ZoomFeature.ANIMATION_BOUNCY
            val tpsEst = TpsEstimator()
            for (i in 0 until 50) {
                tpsEst.onTicks(20L, 1_000_000L + i * 1000L)
            }
            val weaponLore = listOf(
                "§7Gear Score: §d1245 §8(3120)",
                "§7Damage: §c+310 §e(+30) §9(+100)",
                "§7Strength: §c+180 §e(+30) §9(+45)",
                "§7Intelligence: §a+450 §9(+120)",
                "§7Ferocity: §a+30",
                "",
                "§d§lUltimate Wise V§9, §9Bane of Arthropods VII§9, §9Champion X",
                "§9Cleave VI§9, §9Critical VII§9, §9Cubism VI",
                "§9Ender Slayer VII§9, §9Execute VI§9, §9Experience V",
                "§9Fire Aspect III§9, §9Giant Killer VII§9, §9Impaling III",
                "§9Lethality VI§9, §9Looting V§9, §9Luck VII",
                "§9Prosecute VI§9, §9Scavenger V§9, §9Smite VII",
                "§9Syphon V§9, §9Thunderlord VII§9, §9Vampirism VI",
                "§9Venomous VI§9, §9Vicious V",
                "",
                "§6Ability: Wither Impact  §e§lRIGHT CLICK",
                "§7Teleport §a10 blocks§7 ahead of you.",
                "§7Then implode dealing §c10,000 §7damage to nearby enemies.",
                "§7Also applies the wither shield scroll ability reducing damage taken",
                "§7and granting an absorption shield for §e5 §7seconds.",
                "§8Mana Cost: §3150",
                "§8Cooldown: §a0.1s",
                "",
                "§d§l§ka§r §d§lMYTHIC DUNGEON SWORD §d§l§ka"
            )
            results += bench("14_zoom_tps_equipment_1sec", weightPerSec = 1.0, warmupOps = 60, innerOps = 20) {
                var acc = 0L
                for (f in 0 until 120) {
                    acc = mixDouble(acc, ZoomFeature.fovDivisor())
                    acc = mixFloat(acc, tpsEst.tps(1_050_000L + f * 8L))
                }
                for (tick in 0 until 20) {
                    val kind = EquipmentText.kind(weaponLore)
                    acc = mix(acc, (kind?.ordinal ?: -1).toLong())
                }
                acc
            }

            // Format and print detailed report with realistic scenario breakdowns
            val byName = results.associateBy { it.name }
            fun scenarioTotal(entries: List<Pair<String, Double>>): Pair<Double, Double> {
                var ms = 0.0
                var mb = 0.0
                for ((name, w) in entries) {
                    val r = byName.getValue(name)
                    ms += (r.medianUs * w) / 1000.0
                    mb += (r.medianAllocBytes * w) / 1_000_000.0
                }
                return ms to mb
            }

            // Realistic active-player scenarios (note: most Alpaka features are opt-in in AlpakaConfig;
            // these scenarios reflect active SkyBlock, Dungeon, Market/Menu, and Cosmetics configurations
            // at production tick/frame cadences) plus a composite session average (35/30/20/15%).
            val skyblockPlay = scenarioTotal(listOf(
                "01_chat_message_filter_100msgs" to 0.25,
                "02_chat_prompt_parser_100msgs" to 0.25,
                "03_chat_tabs_mentions_100msgs" to 0.25,
                "04_slayer_raredrops_chat_100msgs" to 0.25,
                "08_item_value_20_and_masterstars" to 0.5,  // periodic inventory/tooltip inspection
                "13_scoreboard_and_skyblock_utils" to 120.0,
                "14_zoom_tps_equipment_1sec" to 1.0,
            ))
            val dungeonRun = scenarioTotal(listOf(
                "01_chat_message_filter_100msgs" to 0.25,
                "02_chat_prompt_parser_100msgs" to 0.25,
                "03_chat_tabs_mentions_100msgs" to 0.25,
                "05_dungeon_puzzle_tab_80lines" to 20.0,
                "06_dungeon_waterboard_boulder" to 0.25,    // 30 WB frames/s + 5 plan checks/s + 0.25 fresh solves/s
                "07_starred_mobs_tags_100mobs" to 20.0,
                "13_scoreboard_and_skyblock_utils" to 120.0,
                "14_zoom_tps_equipment_1sec" to 1.0,
            ))
            val marketMenu = scenarioTotal(listOf(
                "08_item_value_20_and_masterstars" to 2.0,
                "09_market_search_5000_and_coins" to 2.0,
                "10_profile_title_history_stitch" to 1.0,
                "12_wheel_mesh_and_swing_trail" to 60.0,   // 60 fps wheel/chart mesh
                "13_scoreboard_and_skyblock_utils" to 120.0,
            ))
            val cosmeticsHeavy = scenarioTotal(listOf(
                "01_chat_message_filter_100msgs" to 0.25,
                "02_chat_prompt_parser_100msgs" to 0.25,
                "03_chat_tabs_mentions_100msgs" to 0.25,
                "04_slayer_raredrops_chat_100msgs" to 0.25,
                "08_item_value_20_and_masterstars" to 0.5,
                "11_aura_and_chromahat_6frames" to 20.0,   // 120 fps × 1 active aura + 1 world hat
                "12_wheel_mesh_and_swing_trail" to 60.0,   // active swing trail + wheel
                "13_scoreboard_and_skyblock_utils" to 120.0,
                "14_zoom_tps_equipment_1sec" to 1.0,
            ))
            val compositeMs = 0.35 * skyblockPlay.first + 0.30 * dungeonRun.first + 0.20 * marketMenu.first + 0.15 * cosmeticsHeavy.first
            val compositeMb = 0.35 * skyblockPlay.second + 0.30 * dungeonRun.second + 0.20 * marketMenu.second + 0.15 * cosmeticsHeavy.second
            val nonCosmeticCore = scenarioTotal(
                results.filterNot { it.name.startsWith("11_") || it.name.startsWith("12_") }.map { it.name to it.weightPerSec }
            )

            val jvmArgs = ManagementFactory.getRuntimeMXBean().inputArguments.joinToString(" ")
            val sb = StringBuilder()
            sb.appendLine("================ ALPAKA 26.3 PERFORMANCE BENCHMARK (v14, strict CPU time) ================")
            sb.appendLine("Git HEAD: ${gitSourceDescription()} | Harness SHA-256: ${harnessSha256()}")
            sb.appendLine("JVM: ${System.getProperty("java.vm.name")} ${System.getProperty("java.version")} | Args: $jvmArgs")
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10s | %10s | %s",
                "Benchmark", "cpu us/op", "minRnd ms", "medRnd ms", "warm ms", "alloc B/op", "ms/s (w)", "MB/s (w)", "checksum"))
            sb.appendLine("-".repeat(144))

            var totalMsPerSec = 0.0
            var totalMbPerSec = 0.0
            for (r in results) {
                val msPerSec = (r.medianUs * r.weightPerSec) / 1000.0
                val mbPerSec = (r.medianAllocBytes * r.weightPerSec) / 1_000_000.0
                totalMsPerSec += msPerSec
                totalMbPerSec += mbPerSec
                sb.appendLine(String.format(Locale.ROOT, "%-36s | %10.2f | %9.2f | %9.2f | %8.1f | %10d | %10.3f | %10.3f | %016x",
                    r.name, r.medianUs, r.minRoundMs, r.medianRoundMs, r.warmupMs, r.medianAllocBytes, msPerSec, mbPerSec, r.checksum))
            }
            sb.appendLine("-".repeat(144))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "SCENARIO A: SkyBlock Play (active)", "", "", "", "", "", skyblockPlay.first, skyblockPlay.second))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "SCENARIO B: Dungeon Clear (active)", "", "", "", "", "", dungeonRun.first, dungeonRun.second))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "SCENARIO C: Market / Menu (60fps)", "", "", "", "", "", marketMenu.first, marketMenu.second))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "SCENARIO D: Cosmetics Heavy (120fps)", "", "", "", "", "", cosmeticsHeavy.first, cosmeticsHeavy.second))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "COMPOSITE ACTIVE SESSION (35/30/20/15)", "", "", "", "", "", compositeMs, compositeMb))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "NON-COSMETIC CORE (excl. #11 & #12)", "", "", "", "", "", nonCosmeticCore.first, nonCosmeticCore.second))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "OVERALL WEIGHTED TOTAL (all 14)", "", "", "", "", "", totalMsPerSec, totalMbPerSec))
            sb.appendLine("-".repeat(144))
            for (sub in listOf(closeGlyphIsolated, personGlyph8px, starredSection5k, starredSection25k)) {
                sb.appendLine(String.format(Locale.ROOT, "%-36s | %10.2f | %9.2f | %9.2f | %8.1f | %10d | %10.3f | %10.3f | %016x",
                    sub.name, sub.medianUs, sub.minRoundMs, sub.medianRoundMs,
                    sub.warmupMs, sub.medianAllocBytes,
                    (sub.medianUs * sub.weightPerSec) / 1000.0,
                    (sub.medianAllocBytes * sub.weightPerSec) / 1_000_000.0,
                    sub.checksum))
            }
            sb.appendLine("================================================================================================================")

            val report = sb.toString()
            println(report)

            val outPath = System.getenv("ALPAKA_BENCH_OUT")
            if (!outPath.isNullOrBlank()) {
                val p = Path.of(outPath)
                Files.createDirectories(p.parent)
                Files.writeString(p, report)
            }
        } finally {
            cfg.messageFilterEnabled = prevMessageFilterEnabled
            cfg.messageFilterSlayerRadio = prevSlayerRadio
            cfg.messageFilterSlayerLevelUp = prevSlayerLevelUp
            cfg.messageFilterSlayerHealing = prevSlayerHealing
            cfg.messageFilterSlayerSunshade = prevSlayerSunshade
            cfg.messageFilterBlazeWrongDagger = prevBlazeWrongDagger
            cfg.messageFilterBlazeDamage = prevBlazeDamage
            cfg.oldMasterStarsEnabled = prevOldMasterStars
            cfg.chromaHatEnabled = prevChromaHatEnabled
            cfg.chromaHatSize = prevChromaHatSize
            cfg.scoreboardAlpakaFooter = prevScoreboardFooter
            cfg.zoomEnabled = prevZoomEnabled
            cfg.zoomAnimation = prevZoomAnimation
        }
    }
}
