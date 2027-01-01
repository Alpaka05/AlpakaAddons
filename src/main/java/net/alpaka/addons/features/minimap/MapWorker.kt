package net.alpaka.addons.features.minimap

import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The map's one thread, at the lowest priority: it makes the 3D meshes and reads, packs and writes the
 * maps of islands. One thread, so what [Voxel] and [VoxelMesher] keep for their work is never shared,
 * and a map is written before it is read again. It ends by itself after a while without work.
 */
object MapWorker {
    private val pool by lazy {
        ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
            Thread(task, "Alpaka Island Map").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }.apply { allowCoreThreadTimeOut(true) }
    }

    fun execute(task: () -> Unit) = pool.execute(task)

    fun submit(task: () -> Unit): Future<*> = pool.submit(task)
}
