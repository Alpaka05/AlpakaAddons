package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.IndexType
import com.mojang.renderpearl.api.textures.FilterMode
import net.alpaka.addons.AlpakaAddons
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.world.level.material.MapColor
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import org.joml.Vector4f
import org.lwjgl.system.MemoryUtil
import java.nio.ByteBuffer
import java.util.Optional
import java.util.OptionalDouble

/**
 * Draws [VoxelIsland] into a picture for the full map: a render target of its own, with depth.
 *
 * It is only drawn when something changed, the camera or a mesh, so an open map that nobody touches
 * costs one textured rectangle a frame. The meshes go to the GPU while the map is open, a bounded
 * amount each frame, and everything is given back when it closes.
 */
object VoxelPicture {
    /** How many bytes of meshes go to the GPU each frame. */
    private const val UPLOAD_BYTES = 4 shl 20
    private const val VERTEX_BYTES = 16
    /** One draw's most rectangles, which the shared index buffer is made for; a fuller chunk takes several draws. */
    private const val QUADS_PER_DRAW = 16384
    /** The picture is drawn at twice the size and scaled down, for smooth edges, while that is at most this many pixels. */
    private const val SMOOTH_PIXELS = 9_000_000

    private class Uploaded(val mesh: VoxelMesh, val buffer: GpuBuffer?)

    private val uploaded = HashMap<Long, Uploaded>()
    private var target: TextureTarget? = null
    private var setup: TextureSetup? = null
    private var indices: GpuBuffer? = null
    private var camera: GpuBuffer? = null
    private var failed = false

    private val matrix = Matrix4f()
    private val drawnMatrix = Matrix4f()
    private val frustum = FrustumIntersection()
    private var drawnBackground = 0
    private var drawnVersion = -1
    private var waiting = false
    private var originX = 0.0
    private var originZ = 0.0

    private val palette: IntArray by lazy { IntArray(64) { MapColor.byId(it).col } }

    /**
     * The picture as [view] sees it, [width] by [height] screen pixels, on [background] and drawn anew if
     * it has to be. Null when the GPU does not let us.
     */
    fun draw(view: VoxelCamera, width: Int, height: Int, background: Int): TextureSetup? {
        if (failed || width <= 0 || height <= 0) return null
        return try {
            val smooth = if (width.toLong() * height * 4 <= SMOOTH_PIXELS) 2 else 1
            val resized = resize(width * smooth, height * smooth)
            val uploads = upload(view)
            view.matrix(originX, originZ, RenderSystem.getDevice().deviceInfo.isZZeroToOne, matrix)
            if (resized || uploads || matrix != drawnMatrix || background != drawnBackground) render(background)
            setup
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Island Minimap: could not draw the 3D map", e)
            release()
            failed = true
            null
        }
    }

    /** Whether the 3D map cannot be drawn here at all; the flat one takes its place. */
    fun failed(): Boolean = failed

    /** Gives everything back to the GPU. */
    fun release() {
        for (entry in uploaded.values) entry.buffer?.close()
        uploaded.clear()
        target?.destroyBuffers()
        target = null
        setup = null
        indices?.close()
        indices = null
        camera?.close()
        camera = null
        drawnVersion = -1
        waiting = false
    }

    private fun resize(width: Int, height: Int): Boolean {
        val old = target
        if (old != null && old.width == width && old.height == height) return false
        old?.destroyBuffers()
        val made = TextureTarget("Alpaka island voxels", width, height, ColorTargetState.DEFAULT.format(), GpuFormat.D32_FLOAT)
        target = made
        setup = TextureSetup.singleTexture(made.colorTextureView!!,
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
        return true
    }

    /** Brings the GPU's meshes up to date, as far as this frame's share goes; whether any changed. */
    private fun upload(view: VoxelCamera): Boolean {
        val version = VoxelIsland.version
        if (version == drawnVersion && !waiting) return false
        if (uploaded.isEmpty()) {
            // Positions are counted from near the first place looked at, so floats hold them exactly.
            originX = (Math.floorDiv(view.x.toInt(), 16) * 16).toDouble()
            originZ = (Math.floorDiv(view.z.toInt(), 16) * 16).toDouble()
        }
        var changed = false
        var budget = UPLOAD_BYTES
        waiting = false
        val current = HashSet<Long>()
        VoxelIsland.forEach { mesh ->
            val key = ScanQueue.key(mesh.chunkX, mesh.chunkZ)
            current.add(key)
            val old = uploaded[key]
            if (old?.mesh === mesh) return@forEach
            if (budget <= 0) {
                waiting = true
                return@forEach
            }
            old?.buffer?.close()
            uploaded[key] = Uploaded(mesh, buffer(mesh))
            budget -= mesh.quads.size * 4 * VERTEX_BYTES
            changed = true
        }
        val entries = uploaded.entries.iterator()
        while (entries.hasNext()) {
            val (key, entry) = entries.next()
            if (key in current) continue
            entry.buffer?.close()
            entries.remove()
            changed = true
        }
        drawnVersion = version
        return changed
    }

    private fun buffer(mesh: VoxelMesh): GpuBuffer? {
        if (mesh.quads.isEmpty()) return null
        val bytes = MemoryUtil.memAlloc(mesh.quads.size * 4 * VERTEX_BYTES)
        try {
            val x = (mesh.chunkX * 16 - originX).toFloat()
            val z = (mesh.chunkZ * 16 - originZ).toFloat()
            for (quad in mesh.quads) VoxelVertices.write(quad, x, z, palette, bytes)
            bytes.flip()
            return RenderSystem.getDevice().createBuffer({ "Alpaka island voxels" }, GpuBuffer.USAGE_VERTEX, bytes)
        } finally {
            MemoryUtil.memFree(bytes)
        }
    }

    private fun render(background: Int) {
        val into = target ?: return
        val device = RenderSystem.getDevice()
        val encoder = device.createCommandEncoder()
        val uniform = camera ?: device.createBuffer({ "Alpaka island camera" },
            GpuBuffer.USAGE_UNIFORM or GpuBuffer.USAGE_COPY_DST, 64L).also { camera = it }
        val bytes = MemoryUtil.memAlloc(64)
        try {
            matrix.get(bytes)
            encoder.writeToBuffer(uniform.slice(), bytes)
        } finally {
            MemoryUtil.memFree(bytes)
        }
        val index = indices ?: indexBuffer().also { indices = it }
        frustum.set(matrix, false)
        val clear = Vector4f((background shr 16 and 0xFF) / 255f, (background shr 8 and 0xFF) / 255f, (background and 0xFF) / 255f, 1f)
        encoder.createRenderPass({ "Alpaka island voxels" }, into.colorTextureView!!, Optional.of(clear),
            into.depthTextureView!!, OptionalDouble.of(RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE)).use { pass ->
            pass.setPipeline(RenderSystem.getCompiledPipeline(IslandMapPipelines.voxels()))
            pass.setUniform("IslandCamera", uniform)
            pass.setIndexBuffer(index, IndexType.INT)
            for (entry in uploaded.values) {
                val buffer = entry.buffer ?: continue
                val mesh = entry.mesh
                val x = (mesh.chunkX * 16 - originX).toFloat()
                val z = (mesh.chunkZ * 16 - originZ).toFloat()
                if (!frustum.testAab(x, mesh.minY.toFloat(), z, x + 16, mesh.maxY.toFloat(), z + 16)) continue
                pass.setVertexBuffer(0, buffer.slice())
                var first = 0
                while (first < mesh.quads.size) {
                    val count = minOf(QUADS_PER_DRAW, mesh.quads.size - first)
                    pass.drawIndexed(count * 6, 1, 0, first * 4, 0)
                    first += count
                }
            }
        }
        drawnMatrix.set(matrix)
        drawnBackground = background
    }

    /** Two triangles for every four vertices, 0 1 2 and 2 3 0. */
    private fun indexBuffer(): GpuBuffer {
        val bytes = MemoryUtil.memAlloc(QUADS_PER_DRAW * 6 * 4)
        try {
            for (quad in 0 until QUADS_PER_DRAW) for (corner in CORNERS) bytes.putInt(quad * 4 + corner)
            bytes.flip()
            return RenderSystem.getDevice().createBuffer({ "Alpaka island voxel indices" }, GpuBuffer.USAGE_INDEX, bytes)
        } finally {
            MemoryUtil.memFree(bytes)
        }
    }

    private val CORNERS = intArrayOf(0, 1, 2, 2, 3, 0)
}

/** A [VoxelQuad] as the four vertices the GPU gets: a position (three floats) and a color (four bytes). */
object VoxelVertices {
    // The light on each side, from the north-west like the flat map's: the top brightest, then north and south.
    private val SIDE_LIGHT = floatArrayOf(0.96f, 0.76f, 0.80f, 0.70f, 0.62f)
    /** What is left of the light in a corner, by how open it is. */
    private val CORNER_LIGHT = floatArrayOf(0.62f, 0.76f, 0.89f, 1f)
    private val SHADE_LIGHT = floatArrayOf(1f, 0.42f, 1.06f, 0.96f, 0.86f, 0.76f)

    /** The way each face looks, for the shader's block edges: y, z or x (see island_voxels.vsh). */
    private const val ALPHA_Y = 255
    private const val ALPHA_Z = 254
    private const val ALPHA_X = 253

    /** The color of the corner [corner], red in the lowest byte as the GPU reads it, with the face's direction as alpha. */
    fun color(quad: Long, corner: Int, palette: IntArray): Int {
        val face = VoxelQuad.face(quad)
        val rgb = palette[VoxelQuad.color(quad)]
        val light = SIDE_LIGHT[face] * CORNER_LIGHT[VoxelQuad.ao(quad, corner)] * SHADE_LIGHT[VoxelQuad.shade(quad)]
        val r = ((rgb shr 16 and 0xFF) * light).toInt().coerceAtMost(255)
        val g = ((rgb shr 8 and 0xFF) * light).toInt().coerceAtMost(255)
        val b = ((rgb and 0xFF) * light).toInt().coerceAtMost(255)
        val a = when (face) { VoxelQuad.TOP -> ALPHA_Y; VoxelQuad.NORTH, VoxelQuad.SOUTH -> ALPHA_Z; else -> ALPHA_X }
        return (a shl 24) or (b shl 16) or (g shl 8) or r
    }

    /** Writes the quad's corners into [out], counter-clockwise as seen from outside; the chunk starts at [x], [z]. */
    fun write(quad: Long, x: Float, z: Float, palette: IntArray, out: ByteBuffer) {
        // Going round (0,0) (1,0) (1,1) (0,1) is counter-clockwise for a south and a west face, the
        // others go the other way.
        val face = VoxelQuad.face(quad)
        val forward = face == VoxelQuad.SOUTH || face == VoxelQuad.WEST
        // The GPU splits a quad between its first and third corner. That has to be the diagonal between
        // the brighter corners, or a soft shadow gets a crease.
        val turned = VoxelQuad.ao(quad, 0) + VoxelQuad.ao(quad, 2) < VoxelQuad.ao(quad, 1) + VoxelQuad.ao(quad, 3)
        for (i in 0 until 4) {
            val step = if (turned == forward) i + 1 and 3 else i
            corner(quad, if (forward) step else 3 - step, x, z, palette, out)
        }
    }

    private fun corner(quad: Long, corner: Int, x: Float, z: Float, palette: IntArray, out: ByteBuffer) {
        val u = if (corner == 1 || corner == 2) VoxelQuad.width(quad) else 0
        val v = if (corner >= 2) VoxelQuad.height(quad) else 0
        val bx = x + VoxelQuad.x(quad)
        val by = VoxelQuad.y(quad).toFloat()
        val bz = z + VoxelQuad.z(quad)
        when (VoxelQuad.face(quad)) {
            VoxelQuad.TOP -> out.putFloat(bx + u).putFloat(by + 1).putFloat(bz + v)
            VoxelQuad.NORTH -> out.putFloat(bx + u).putFloat(by + v).putFloat(bz)
            VoxelQuad.SOUTH -> out.putFloat(bx + u).putFloat(by + v).putFloat(bz + 1)
            VoxelQuad.WEST -> out.putFloat(bx).putFloat(by + v).putFloat(bz + u)
            else -> out.putFloat(bx + 1).putFloat(by + v).putFloat(bz + u)
        }
        out.putInt(color(quad, corner, palette))
    }
}
