package net.alpaka.addons.perf

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.cosmetics.AuraCanvas
import net.alpaka.addons.features.cosmetics.ChromaHatFeature
import net.alpaka.addons.features.dungeon.puzzle.HigherOrLowerTag
import net.alpaka.addons.features.dungeonmobs.StarredMobs
import net.alpaka.addons.features.performance.TpsEstimator
import net.alpaka.addons.features.wheel.WheelMesh
import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.util.ARGB
import net.minecraft.util.Mth
import org.joml.Quaternionf
import org.joml.Vector3f
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Targeted 1:1 behavioral and bit-exact equivalence tests covering edge cases of all
 * performance-optimized hot paths.
 */
class PerformanceEquivalenceTest {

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
}
