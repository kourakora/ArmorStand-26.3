package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu

import com.mojang.blaze3d.buffers.Std140Builder
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import net.minecraft.client.renderer.DynamicGpuDataStorage
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped
import org.joml.Matrix4fc
import java.nio.ByteBuffer
import java.nio.ByteOrder

// The data of one frame of the GPU path, owned by one VertexShaderTransformRenderer.
//
// render() (while the game collects the frame) copies the data of each draw into CPU buffers here.
// SkinnedFeatureRenderer.prepareGroup (after the game collected the frame, before it draws) uploads them:
// the texel buffers as whole buffers (StreamingTexelBuffers), and one BlazeRodDraw block per draw.
// endFrame() (after the frame is drawn) starts the next frame.
class SkinnedFrameData : AutoCloseable {
    // A CPU buffer that grows, in native byte order
    class Staging(initialSize: Int) {
        var buffer: ByteBuffer = ByteBuffer.allocateDirect(initialSize).order(ByteOrder.nativeOrder())
            private set

        val size: Int
            get() = buffer.position()

        // Append src (from its position to its limit, src is not changed). Returns the byte offset.
        fun append(src: ByteBuffer): Int {
            val length = src.remaining()
            if (buffer.remaining() < length) {
                var newSize = buffer.capacity() * 2
                while (newSize - buffer.position() < length) {
                    newSize *= 2
                }
                val newBuffer = ByteBuffer.allocateDirect(newSize).order(ByteOrder.nativeOrder())
                buffer.flip()
                newBuffer.put(buffer)
                buffer = newBuffer
            }
            val offset = buffer.position()
            buffer.put(src.duplicate())
            return offset
        }

        // The data so far, from 0 to size
        fun view(): ByteBuffer = buffer.duplicate().order(ByteOrder.nativeOrder()).flip()

        fun reset() {
            buffer.clear()
        }
    }

    // One BlazeRodDraw block (see include/skinning.glsl): std140, 192 bytes
    class DrawBlock(
        val modelMatrix: Matrix4fc,
        val modelNormalMatrix: Matrix4fc,
        val baseColorR: Float,
        val baseColorG: Float,
        val baseColorB: Float,
        val baseColorA: Float,
        val light: Int,
        val overlay: Int,
        val jointTexel: Int,
        // Joints in the skin: joints outside it are skipped (same as the CPU path)
        val jointCount: Int,
        val morphWeightIndex: Int,
        val morphIndicesIndex: Int,
        val vertices: Int,
        val positionTargets: Int,
        val colorTargets: Int,
        val texCoordTargets: Int,
    ) : DynamicGpuDataStorage.DynamicGpuData {
        override fun write(byteBuffer: ByteBuffer) {
            Std140Builder.intoBuffer(byteBuffer)
                .putMat4f(modelMatrix)
                .putMat4f(modelNormalMatrix)
                .putVec4(baseColorR, baseColorG, baseColorB, baseColorA)
                // Same packing as the UV2 (light) and UV1 (overlay) of a vanilla vertex
                .putIVec4(light and 0xFFFF, (light ushr 16) and 0xFFFF, overlay and 0xFFFF, (overlay ushr 16) and 0xFFFF)
                .putIVec4(jointTexel, morphWeightIndex, morphIndicesIndex, jointCount)
                .putIVec4(vertices, positionTargets, colorTargets, texCoordTargets)
        }

        companion object {
            const val SIZE = 64 + 64 + 16 + 16 + 16 + 16
        }
    }

    // Joint matrices: 8 RGBA32F texels (128 bytes) per joint
    val joints = Staging(64 * 1024)

    // Morph weights: R32F, 4 bytes each
    val morphWeights = Staging(4 * 1024)

    // Morph target indices: R32I, 4 bytes each
    val morphIndices = Staging(4 * 1024)

    private val jointsGpu = StreamingTexelBuffers("BlazeRod joints")
    private val morphWeightsGpu = StreamingTexelBuffers("BlazeRod morph weights")
    private val morphIndicesGpu = StreamingTexelBuffers("BlazeRod morph target indices")

    // Made on the render thread at the first upload (it needs the device)
    private var drawStorage: DynamicGpuDataStorageMapped<DrawBlock>? = null

    // The uploaded texel buffers, and how much of the CPU data they hold
    var jointsBuffer: GpuBuffer? = null
        private set
    var morphWeightsBuffer: GpuBuffer? = null
        private set
    var morphIndicesBuffer: GpuBuffer? = null
        private set
    private var uploadedJoints = -1
    private var uploadedMorphWeights = -1
    private var uploadedMorphIndices = -1

    private var closed = false

    // Upload the texel data added since the last upload. Normally once a frame; again only if more draws
    // were added after the first upload (each upload is a new buffer, so earlier draws keep theirs).
    fun uploadTexelData() {
        check(!closed) { "SkinnedFrameData is closed" }
        if (joints.size != uploadedJoints) {
            jointsBuffer = if (joints.size > 0) jointsGpu.upload(joints.view()) else null
            uploadedJoints = joints.size
        }
        if (morphWeights.size != uploadedMorphWeights) {
            morphWeightsBuffer = if (morphWeights.size > 0) morphWeightsGpu.upload(morphWeights.view()) else null
            uploadedMorphWeights = morphWeights.size
        }
        if (morphIndices.size != uploadedMorphIndices) {
            morphIndicesBuffer = if (morphIndices.size > 0) morphIndicesGpu.upload(morphIndices.view()) else null
            uploadedMorphIndices = morphIndices.size
        }
    }

    fun writeDrawBlock(block: DrawBlock): GpuBufferSlice {
        check(!closed) { "SkinnedFrameData is closed" }
        val storage = drawStorage ?: DynamicGpuDataStorageMapped<DrawBlock>(
            "BlazeRod draw UBO",
            DrawBlock.SIZE,
            GpuBuffer.USAGE_UNIFORM,
            64,
        ).also { drawStorage = it }
        return storage.writeData(block)
    }

    // Called once a frame, after the frame is drawn
    fun endFrame() {
        if (closed) {
            return
        }
        joints.reset()
        morphWeights.reset()
        morphIndices.reset()
        jointsBuffer = null
        morphWeightsBuffer = null
        morphIndicesBuffer = null
        uploadedJoints = -1
        uploadedMorphWeights = -1
        uploadedMorphIndices = -1
        jointsGpu.endFrame()
        morphWeightsGpu.endFrame()
        morphIndicesGpu.endFrame()
        drawStorage?.endFrame()
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        jointsGpu.close()
        morphWeightsGpu.close()
        morphIndicesGpu.close()
        drawStorage?.close()
        drawStorage = null
    }
}
