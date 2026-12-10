package top.fifthlight.blazerod.render.version_1_21_8.render

import com.mojang.renderpearl.api.commands.RenderPass
import com.mojang.renderpearl.api.pipeline.IndexType
import top.fifthlight.blazerod.render.common.util.refcount.AbstractRefCount
import java.nio.ByteBuffer

class GpuIndexBuffer(
    val type: IndexType,
    val length: Int,
    val buffer: RefCountedGpuBuffer,
    // 26.3: the CPU path writes vertices through VertexConsumer, which has no index buffer.
    // Keep a CPU copy of the indices (native byte order, same bytes as the GPU buffer).
    val cpuBuffer: ByteBuffer? = null,
) : AbstractRefCount() {
    override val typeId: String
        get() = "index_buffer"

    init {
        buffer.increaseReferenceCount()
        require(buffer.inner.size() == length.toLong() * type.bytes) { "Index buffer size mismatch: ${buffer.inner.size()} != $length * ${type.bytes}" }
    }

    override fun onClosed() {
        buffer.decreaseReferenceCount()
    }
}

fun RenderPass.setIndexBuffer(indexBuffer: GpuIndexBuffer) = setIndexBuffer(indexBuffer.buffer.inner, indexBuffer.type)
