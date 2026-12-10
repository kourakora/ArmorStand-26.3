package top.fifthlight.blazerod.render.version_1_21_8.runtime.resource

import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import top.fifthlight.blazerod.common.resource.MorphTargetGroup
import top.fifthlight.blazerod.render.common.util.refcount.AbstractRefCount
import top.fifthlight.blazerod.render.version_1_21_8.render.GpuIndexBuffer
import top.fifthlight.blazerod.render.version_1_21_8.render.RefCountedGpuBuffer
import java.nio.ByteBuffer

class RenderPrimitive(
    val vertices: Int,
    // 26.3: VertexFormat.Mode -> PrimitiveTopology (name kept to keep the callers unchanged)
    val vertexFormatMode: PrimitiveTopology,
    val gpuVertexBuffer: RefCountedGpuBuffer?,
    val cpuVertexBuffer: ByteBuffer?,
    val indexBuffer: GpuIndexBuffer?,
    val material: RenderMaterial<*>,
    val targets: Targets?,
    val targetGroups: List<MorphTargetGroup>,
) : AbstractRefCount() {
    override val typeId: String
        get() = "primitive"

    init {
        gpuVertexBuffer?.increaseReferenceCount()
        indexBuffer?.increaseReferenceCount()
        material.increaseReferenceCount()
        if (targetGroups.isEmpty()) {
            require(targets == null) { "Empty target groups with non-empty targets" }
        } else {
            require(targets != null) { "Non-empty target groups with empty targets" }
        }
    }

    val gpuComplete = gpuVertexBuffer != null && targets?.gpuComplete != false
    val cpuComplete = cpuVertexBuffer != null && targets?.cpuComplete != false

    class Target(
        val gpuBuffer: GpuBuffer?,
        val cpuBuffer: ByteBuffer?,
        val targetsCount: Int,
    ) : AutoCloseable {
        val slice = gpuBuffer?.slice()

        init {
            // 26.3 has no SSBO in the public API, so only the texel buffer is allowed.
            gpuBuffer?.let {
                require(it.usage() and GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER != 0) {
                    "RenderPrimitive's target should have buffer with usage USAGE_UNIFORM_TEXEL_BUFFER"
                }
            }
        }

        override fun close() {
            gpuBuffer?.close()
        }
    }

    class Targets(
        val position: Target,
        val color: Target,
        val texCoord: Target,
    ) {
        val gpuComplete = position.gpuBuffer != null && color.gpuBuffer != null && texCoord.gpuBuffer != null
        val cpuComplete = position.cpuBuffer != null && color.cpuBuffer != null && texCoord.cpuBuffer != null
    }

    override fun onClosed() {
        gpuVertexBuffer?.decreaseReferenceCount()
        indexBuffer?.decreaseReferenceCount()
        material.decreaseReferenceCount()
        targets?.apply {
            position.close()
            color.close()
            texCoord.close()
        }
    }
}
