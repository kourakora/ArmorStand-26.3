package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.commands.GpuFence
import java.nio.ByteBuffer

// GPU buffers for the texel buffers that change every frame (joint matrices, morph weights and indices).
// 26.3 binds a texel buffer only as a whole buffer, so every upload gets a buffer of its own. A buffer is
// written by mapping it (like the game's cloud texel buffer, usage MAP_WRITE | UNIFORM_TEXEL_BUFFER), and is
// only written again after the GPU finished the frames that read it (a fence per frame).
class StreamingTexelBuffers(private val label: String) : AutoCloseable {
    private companion object {
        const val USAGE = GpuBuffer.USAGE_MAP_WRITE or GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
        const val MIN_SIZE = 4096L

        // Frames that may still be on the GPU. More than this, and we wait for the oldest one.
        const val MAX_FRAMES_IN_FLIGHT = 4

        // Free buffers kept for later frames. The rest are closed.
        const val MAX_FREE_BUFFERS = 8
    }

    private val free = ArrayList<GpuBuffer>()
    private val usedThisFrame = ArrayList<GpuBuffer>()
    private val inFlight = ArrayDeque<Pair<GpuFence, List<GpuBuffer>>>()
    private var closed = false

    private fun roundSize(size: Long): Long {
        var result = MIN_SIZE
        while (result < size) {
            result *= 2
        }
        return result
    }

    // Take back the buffers of the frames the GPU already finished
    private fun reclaim() {
        while (inFlight.isNotEmpty() && inFlight.first().first.awaitCompletion(0L)) {
            val (fence, buffers) = inFlight.removeFirst()
            fence.close()
            free.addAll(buffers)
        }
    }

    // Copy data (from its position to its limit) to the start of a buffer that the GPU is not using.
    fun upload(data: ByteBuffer): GpuBuffer {
        check(!closed) { "StreamingTexelBuffers is closed" }
        reclaim()
        val size = data.remaining().toLong()
        val index = free.indexOfFirst { it.size() >= size }
        val buffer = if (index >= 0) {
            free.removeAt(index)
        } else {
            RenderSystem.getDevice().createBuffer({ label }, USAGE, roundSize(size))
        }
        if (size > 0) {
            buffer.slice(0, size).map(false, true).use { view ->
                view.data().put(data.duplicate())
            }
        }
        usedThisFrame.add(buffer)
        return buffer
    }

    // Called once a frame, after the frame is drawn
    fun endFrame() {
        if (closed) {
            return
        }
        if (usedThisFrame.isNotEmpty()) {
            val fence = RenderSystem.getDevice().createCommandEncoder().createFence()
            inFlight.addLast(Pair(fence, usedThisFrame.toList()))
            usedThisFrame.clear()
        }
        while (inFlight.size > MAX_FRAMES_IN_FLIGHT) {
            val (fence, buffers) = inFlight.removeFirst()
            fence.awaitCompletion(GpuFence.NO_TIMEOUT)
            fence.close()
            free.addAll(buffers)
        }
        reclaim()
        while (free.size > MAX_FREE_BUFFERS) {
            // Close the smallest ones first: big uploads keep their big buffers
            val smallest = free.indices.minBy { free[it].size() }
            free.removeAt(smallest).close()
        }
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        for ((fence, buffers) in inFlight) {
            fence.close()
            buffers.forEach { it.close() }
        }
        inFlight.clear()
        usedThisFrame.forEach { it.close() }
        usedThisFrame.clear()
        free.forEach { it.close() }
        free.clear()
    }
}
