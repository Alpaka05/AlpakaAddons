package net.alpaka.addons.perf

import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.cosmetics.ChromaHatFeature
import net.alpaka.addons.features.cosmetics.RareDrops
import net.alpaka.addons.features.dungeon.room.PuzzleTab
import net.alpaka.addons.features.dungeonmobs.StarredMobs
import net.alpaka.addons.features.itemvalue.ItemValue
import net.alpaka.addons.features.performance.TpsEstimator
import net.alpaka.addons.features.wheel.WheelMesh
import net.alpaka.addons.features.zoom.ZoomFeature
import org.joml.Quaternionf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Locale

/**
 * Benchmarks for the per-frame and per-tick paths the performance pass changed: the dungeon puzzle
 * tab, starred mob tags, the Chroma Hat, the wheel mesh, zoom and the TPS estimate.
 *
 * Every benchmark records a deterministic checksum of what it produced (bit-exact vertex bytes for
 * the geometry), so a run on main and one on a change can be compared for both cost and result.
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
        val prevChromaHatEnabled = cfg.chromaHatEnabled
        val prevChromaHatSize = cfg.chromaHatSize
        val prevZoomEnabled = cfg.zoomEnabled
        val prevZoomAnimation = cfg.zoomAnimation

        try {
            val results = ArrayList<Result>()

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

            // StarredMobs.isStarredTag on long §-runs (5k vs 25k chars): must scale linearly.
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

            // 11. Chroma Hat: 1 world hat per frame (3 rainbow + 3 plain across 6 frames, 6 frames/op × 20 ops/s = 120 fps)
            //     into Minecraft's real BufferBuilder (ENTITY) on a non-identity rotated+translated PoseStack.
            //     Verification hashes the packed vertex bytes across several poses (identity, translation-only
            //     with -0.0f, rotated+translated, non-uniform scale 2x).
            val poseStack = PoseStack()
            poseStack.translate(1.25f, -0.4f, -3.5f)
            poseStack.rotate(Quaternionf().rotateYXZ(0.65f, -0.25f, 0.15f))
            val pose = poseStack.last()
            val idPose = PoseStack().last()
            val transPoseStack = PoseStack().apply { translate(-0.0f, 0.0f, -0.0f) }
            val transPose = transPoseStack.last()
            val scalePoseStack = PoseStack().apply { scale(2.0f, 1.0f, 1.0f) }
            val scalePose = scalePoseStack.last()
            cfg.chromaHatEnabled = true
            cfg.chromaHatSize = 1.0f
            val hatSlab = ByteBufferBuilder(4 * 1024 * 1024)
            try {
                // 1 op = 6 frames of 1 world ChromaHat; weight 20.0 ops/sec = 120 fps.
                results += bench("11_chroma_hat_6frames", weightPerSec = 20.0, warmupOps = 120, innerOps = 20,
                    verify = {
                        var h = 0L
                        val entityStride = DefaultVertexFormat.ENTITY.vertexSize
                        val verifyPoses = arrayOf(idPose, transPose, pose, scalePose)
                        for (vPose in verifyPoses) {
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
                        hatSlab.clear()
                        val hatBuf = BufferBuilder(hatSlab, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY)
                        for (f in 0 until 3) {
                            ChromaHatFeature.emit(pose, hatBuf, true, true, false, 0xF000F0)
                            ChromaHatFeature.emit(pose, hatBuf, false, false, true, 0xF000F0)
                        }
                        val hatMesh = hatBuf.build()
                        val hatVerts = hatMesh?.drawState()?.vertexCount() ?: 0
                        hatMesh?.close()
                        hatVerts.toLong()
                    }
                )
            } finally {
                hatSlab.close()
            }


            // 12. WheelMesh (backdrop + 8 sectors + 40 chart dots), 60 fps
            val mesh = WheelMesh(2.0f)
            fun runWheel() {
                mesh.reset()
                mesh.radialGradient(200f, 200f, 164f, 0x80000000.toInt(), 0x00000000)
                val step = (Math.PI * 2.0 / 8.0).toFloat()
                for (i in 0 until 8) {
                    mesh.ringSector(200f, 200f, 44f, 128f, i * step, (i + 1) * step, i * step, (i + 1) * step, 0xCC222233.toInt(), 0xCC222233.toInt())
                }
                for (d in 0 until 40) {
                    mesh.disc(50f + d * 8f, 100f + (d % 5) * 12f, 3.5f, 0xFF55CCFF.toInt())
                }
            }
            results += bench("12_wheel_mesh", weightPerSec = 60.0, warmupOps = 80, innerOps = 20, verify = {
                runWheel()
                wheelMeshChecksum(mesh)
            }) {
                runWheel()
                1L
            }

            // 14. Idle ZoomFeature.fovDivisor (120 frames) + TpsEstimator.tps (120 frames)
            cfg.zoomEnabled = true
            cfg.zoomAnimation = ZoomFeature.ANIMATION_BOUNCY
            val tpsEst = TpsEstimator()
            for (i in 0 until 50) {
                tpsEst.onTicks(20L, 1_000_000L + i * 1000L)
            }
            results += bench("14_zoom_tps_1sec", weightPerSec = 1.0, warmupOps = 60, innerOps = 20) {
                var acc = 0L
                for (f in 0 until 120) {
                    acc = mixDouble(acc, ZoomFeature.fovDivisor())
                    acc = mixFloat(acc, tpsEst.tps(1_050_000L + f * 8L))
                }
                acc
            }


            val jvmArgs = ManagementFactory.getRuntimeMXBean().inputArguments.joinToString(" ")
            val sb = StringBuilder()
            sb.appendLine("================ ALPAKA 26.3 PERFORMANCE BENCHMARK (strict CPU time) ================")
            sb.appendLine("Git HEAD: ${gitSourceDescription()} | Harness SHA-256: ${harnessSha256()}")
            sb.appendLine("JVM: ${System.getProperty("java.vm.name")} ${System.getProperty("java.version")} | Args: $jvmArgs")
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10s | %10s | %s",
                "Benchmark", "cpu us/op", "minRnd ms", "medRnd ms", "warm ms", "alloc B/op", "ms/s (w)", "MB/s (w)", "checksum"))
            sb.appendLine("-".repeat(144))
            var totalMsPerSec = 0.0
            var totalMbPerSec = 0.0
            for (r in results + listOf(starredSection5k, starredSection25k)) {
                val msPerSec = (r.medianUs * r.weightPerSec) / 1000.0
                val mbPerSec = (r.medianAllocBytes * r.weightPerSec) / 1_000_000.0
                if (r in results) {
                    totalMsPerSec += msPerSec
                    totalMbPerSec += mbPerSec
                }
                sb.appendLine(String.format(Locale.ROOT, "%-36s | %10.2f | %9.2f | %9.2f | %8.1f | %10d | %10.3f | %10.3f | %016x",
                    r.name, r.medianUs, r.minRoundMs, r.medianRoundMs, r.warmupMs, r.medianAllocBytes, msPerSec, mbPerSec, r.checksum))
            }
            sb.appendLine("-".repeat(144))
            sb.appendLine(String.format(Locale.ROOT, "%-36s | %10s | %9s | %9s | %8s | %10s | %10.3f | %10.3f |",
                "WEIGHTED TOTAL (without 07b/07c)", "", "", "", "", "", totalMsPerSec, totalMbPerSec))
            sb.appendLine("=".repeat(144))

            val report = sb.toString()
            println(report)

            val outPath = System.getenv("ALPAKA_BENCH_OUT")
            if (!outPath.isNullOrBlank()) {
                val p = Path.of(outPath)
                Files.createDirectories(p.parent)
                Files.writeString(p, report)
            }
        } finally {
            cfg.chromaHatEnabled = prevChromaHatEnabled
            cfg.chromaHatSize = prevChromaHatSize
            cfg.zoomEnabled = prevZoomEnabled
            cfg.zoomAnimation = prevZoomAnimation
        }
    }
}
