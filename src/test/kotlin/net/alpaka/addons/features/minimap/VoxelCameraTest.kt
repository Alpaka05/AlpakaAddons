package net.alpaka.addons.features.minimap

import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoxelCameraTest {
    private val point = FloatArray(2)
    private val hit = DoubleArray(2)
    private val block = IntArray(3)

    private fun camera(yaw: Double = 0.0, pitch: Double = 45.0) = VoxelCamera().apply {
        x = 1000.5
        y = 70.0
        z = -2000.5
        this.yaw = Math.toRadians(yaw).toFloat()
        this.pitch = Math.toRadians(pitch).toFloat()
        distance = 150.0
        aspect = 1.6f
    }

    private val looks = listOf(0.0 to 45.0, 30.0 to 25.0, -120.0 to 60.0, 180.0 to 89.0, 90.0 to 40.0)

    @Test
    fun `north is up and east is right`() {
        val camera = camera()
        assertTrue(camera.project(camera.x, camera.y, camera.z, point))
        assertEquals(0f, point[0], 1e-4f)
        assertEquals(0f, point[1], 1e-4f)
        camera.project(camera.x + 10, camera.y, camera.z, point)
        assertTrue(point[0] > 0.05f)
        camera.project(camera.x, camera.y, camera.z - 10, point)
        assertTrue(point[1] < -0.05f)
        camera.project(camera.x, camera.y + 10, camera.z, point)
        assertTrue(point[1] < -0.05f)
    }

    @Test
    fun `turned to the right, the way looked is east`() {
        val camera = camera(yaw = 90.0)
        camera.project(camera.x + 10, camera.y, camera.z, point)
        assertEquals(0f, point[0], 1e-4f)
        assertTrue(point[1] < -0.05f)
    }

    @Test
    fun `the marks are where the picture has the place`() {
        for ((yaw, pitch) in looks) {
            val camera = camera(yaw, pitch)
            val matrix = camera.matrix(1008.0, -2016.0, true, Matrix4f())
            for ((dx, dy, dz) in listOf(Triple(0.0, 0.0, 0.0), Triple(20.0, 5.0, -12.0), Triple(-31.0, -9.0, 17.0))) {
                val x = camera.x + dx
                val y = camera.y + dy
                val z = camera.z + dz
                val clip = matrix.transform(Vector4f((x - 1008).toFloat(), y.toFloat(), (z + 2016).toFloat(), 1f))
                assertTrue(camera.project(x, y, z, point))
                assertEquals(clip.x / clip.w, point[0], 1e-3f)
                assertEquals(-clip.y / clip.w, point[1], 1e-3f)
                assertTrue(clip.z / clip.w in 0f..1f)
            }
        }
    }

    @Test
    fun `nearer is the greater depth`() {
        val camera = camera(pitch = 89.0)
        val matrix = camera.matrix(1000.0, -2000.0, true, Matrix4f())
        fun depth(y: Float) = matrix.transform(Vector4f(0.5f, y, -0.5f, 1f)).let { it.z / it.w }
        assertTrue(depth(90f) > depth(70f))
    }

    @Test
    fun `a place on the ground is found under its mark again`() {
        for ((yaw, pitch) in looks) {
            val camera = camera(yaw, pitch)
            camera.project(camera.x + 13.25, 64.0, camera.z - 8.5, point)
            camera.onPlane(point[0], point[1], 64.0, hit)
            assertEquals(camera.x + 13.25, hit[0], 1e-2)
            assertEquals(camera.z - 8.5, hit[1], 1e-2)
        }
    }

    @Test
    fun `picking finds the top and the wall of a tower`() {
        val camera = camera(pitch = 40.0)
        val towerX = 1000
        val towerZ = -2001
        val heights = { x: Int, z: Int -> if (x == towerX && z == towerZ) 90 else 64 }
        camera.project(towerX + 0.5, 90.0, towerZ + 0.5, point)
        assertTrue(camera.pick(point[0], point[1], 320, -64, 4096, block, heights))
        assertEquals(listOf(towerX, 90, towerZ), block.toList())
        // Half way up its south wall.
        camera.project(towerX + 0.5, 77.0, towerZ + 1.0, point)
        assertTrue(camera.pick(point[0], point[1], 320, -64, 4096, block, heights))
        assertEquals(listOf(towerX, 90, towerZ), block.toList())
        // The ground in front of it.
        camera.project(towerX + 0.5, 64.0, towerZ + 4.5, point)
        assertTrue(camera.pick(point[0], point[1], 320, -64, 4096, block, heights))
        assertEquals(listOf(towerX, 64, towerZ + 4), block.toList())
        assertFalse(camera.pick(0f, 0f, 320, -64, 4096, block) { _, _ -> Int.MIN_VALUE })
    }

    @Test
    fun `zooming keeps the place under the mouse`() {
        for ((yaw, pitch) in looks) {
            val camera = camera(yaw, pitch)
            val ax = camera.x + 20
            val az = camera.z + 6
            camera.project(ax, 66.0, az, point)
            val x = point[0]
            val y = point[1]
            camera.zoom(0.6, ax, 66.0, az)
            assertEquals(90.0, camera.distance, 1e-6)
            camera.project(ax, 66.0, az, point)
            assertEquals(x, point[0], 1e-3f)
            assertEquals(y, point[1], 1e-3f)
        }
        val near = camera()
        near.zoom(1e-6, near.x, near.y, near.z)
        assertEquals(VoxelCamera.MIN_DISTANCE, near.distance, 1e-9)
    }

    @Test
    fun `a new pivot does not change the picture`() {
        val camera = camera(yaw = 35.0, pitch = 50.0)
        camera.project(1010.0, 80.0, -1990.0, point)
        val before = point.copyOf()
        camera.pivot(55.0)
        assertEquals(55.0, camera.y, 1e-6)
        camera.project(1010.0, 80.0, -1990.0, point)
        assertEquals(before[0], point[0], 1e-3f)
        assertEquals(before[1], point[1], 1e-3f)
    }

    @Test
    fun `it never looks up, however far it is tipped`() {
        val camera = camera()
        val ray = DoubleArray(3)
        for (tip in listOf(-10f, 10f)) {
            camera.turn(7f, tip)
            for (sx in listOf(-1f, 0f, 1f)) for (sy in listOf(-1f, 1f)) {
                camera.ray(sx, sy, ray)
                assertTrue(ray[1] < 0)
            }
        }
        assertTrue(camera.yaw in -3.15f..3.15f)
    }

    @Test
    fun `every face is wound counter-clockwise from outside, whichever way it is split`() {
        val normals = listOf(Vector3f(0f, 1f, 0f), Vector3f(0f, 0f, -1f), Vector3f(0f, 0f, 1f), Vector3f(-1f, 0f, 0f), Vector3f(1f, 0f, 0f))
        val palette = IntArray(64) { 0x808080 }
        // The two dark corners across from each other: first (0,0) and (1,1), then the other two.
        for (ao in listOf(0b11_00_11_00, 0b00_11_00_11)) for (face in 0..4) {
            val bytes = ByteBuffer.allocate(64).order(ByteOrder.nativeOrder())
            VoxelVertices.write(VoxelQuad.pack(3, 10, 4, face, 2, 5, 7, VoxelQuad.PLAIN, ao), 0f, 0f, palette, bytes)
            assertEquals(64, bytes.position())
            bytes.flip()
            val corners = Array(4) { Vector3f(bytes.getFloat(), bytes.getFloat(), bytes.getFloat()).also { _ -> } to bytes.getInt() }
            val (a, b, c) = corners.map { it.first }
            val normal = Vector3f(b).sub(a).cross(Vector3f(c).sub(a)).normalize()
            assertEquals(1f, normal.dot(normals[face]), 1e-4f, "face $face")
            // Split between the bright corners: the first and the third are lighter than the others.
            val light = corners.map { it.second and 0xFF }
            assertTrue(light[0] > light[1] && light[2] > light[3], "face $face $light")
        }
    }
}
