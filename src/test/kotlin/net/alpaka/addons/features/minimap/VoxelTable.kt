package net.alpaka.addons.features.minimap

import net.minecraft.SharedConstants
import net.minecraft.commands.arguments.blocks.BlockStateParser
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Block
import java.io.File

/**
 * Writes the table tools/BuildIslandMaps.py needs: each block state as text, its [Voxel], and a 1 for a
 * block's default state. Not a test, but a program for the developer: run it from the IDE (or with the
 * test classpath) with the file to write as its argument.
 */
fun main(arguments: Array<String>) {
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()
    File(arguments[0]).printWriter().use { out ->
        for (state in Block.BLOCK_STATE_REGISTRY) {
            val default = if (state === state.block.defaultBlockState()) 1 else 0
            out.print("${BlockStateParser.serialize(state)}\t${Voxel.of(state)}\t$default\n")
        }
    }
}
