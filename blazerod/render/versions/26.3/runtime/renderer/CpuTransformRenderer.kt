package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer

import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.IndexType
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.vertex.VertexFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.texture.OverlayTexture
import org.joml.Matrix4f
import org.joml.Matrix4fc
import org.joml.Vector2f
import org.joml.Vector3f
import org.joml.Vector4f
import top.fifthlight.blazerod.render.common.runtime.data.MorphTargetBuffer
import top.fifthlight.blazerod.render.common.runtime.data.RenderSkinBuffer
import top.fifthlight.blazerod.render.common.util.iterator.forEachInt
import top.fifthlight.blazerod.model.RgbaColor
import top.fifthlight.blazerod.model.util.getSByteNormalized
import top.fifthlight.blazerod.model.util.getUByteNormalized
import top.fifthlight.blazerod.render.version_1_21_8.api.render.Renderer
import top.fifthlight.blazerod.render.version_1_21_8.render.BlazerodVertexFormatElements
import top.fifthlight.blazerod.render.version_1_21_8.runtime.RenderSceneImpl
import top.fifthlight.blazerod.render.version_1_21_8.runtime.RenderTaskImpl
import top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.util.CpuBufferPool
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderPrimitive
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderTexture
import java.lang.Runtime
import java.nio.ByteBuffer
import java.nio.ByteOrder

// 26.3: draw through the game's own flow. The vertices are computed on the CPU when render() is called,
// then handed to SubmitNodeCollector.submitCustomGeometry. The game calls the lambda later in the same
// frame with a VertexConsumer, and the lambda copies the computed vertices into it.
class CpuTransformRenderer private constructor() :
    RendererImpl<CpuTransformRenderer, CpuTransformRenderer.Type>() {
    companion object Type : Renderer.Type<CpuTransformRenderer, Type>() {
        override val id: String
            get() = "cpu_transform"
        override val isAvailable: Boolean
            get() = true
        override val supportScheduling: Boolean
            get() = false

        @JvmStatic
        override fun create() = CpuTransformRenderer()

        // Layout of one computed vertex in the CPU pool (our own layout, not a GPU vertex format):
        // position (3 floats, already multiplied by the model matrix), color (packed ARGB int),
        // texture coordinate (2 floats), normal (3 floats, already multiplied by the normal matrix).
        private const val OUT_POSITION = 0
        private const val OUT_COLOR = 12
        private const val OUT_TEXTURE = 16
        private const val OUT_NORMAL = 24
        private const val OUT_STRIDE = 36

        private const val MODEL_LINE_WIDTH = 1f

        private fun Float.toColorByte() = (coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        private fun packArgb(r: Float, g: Float, b: Float, a: Float) =
            (a.toColorByte() shl 24) or (r.toColorByte() shl 16) or (g.toColorByte() shl 8) or b.toColorByte()
    }

    override val type: Type
        get() = Type

    private val cpuPool = CpuBufferPool()
    private val textureIds = RenderTextureIds()

    // 26.3: elements are (name, offset, GpuFormat). Find them by name.
    private fun VertexFormat.getOffsetOrNull(name: String): Int? = getElement(name)?.offset()

    private fun transformVertex(
        sourceVertexFormat: VertexFormat,
        sourceVertices: Int,
        sourceVertexBuffer: ByteBuffer,
        skinBuffer: RenderSkinBuffer?,
        targetBuffer: MorphTargetBuffer?,
        morphTargetData: RenderPrimitive.Targets?,
        modelMatrix: Matrix4fc,
        modelNormalMatrix: Matrix4fc,
        baseColor: RgbaColor,
    ): ByteBuffer {
        val sourcePositionOffset = sourceVertexFormat.getOffsetOrNull(DefaultVertexFormat.POSITION_SEMANTIC_NAME)
        val sourceColorOffset = sourceVertexFormat.getOffsetOrNull(DefaultVertexFormat.COLOR_SEMANTIC_NAME)
        val sourceTextureOffset = sourceVertexFormat.getOffsetOrNull(DefaultVertexFormat.UV0_SEMANTIC_NAME)
        val sourceNormalOffset = sourceVertexFormat.getOffsetOrNull(DefaultVertexFormat.NORMAL_SEMANTIC_NAME)
        val sourceJointOffset = sourceVertexFormat.getOffsetOrNull(BlazerodVertexFormatElements.JOINT_SEMANTIC_NAME)
        val sourceWeightOffset = sourceVertexFormat.getOffsetOrNull(BlazerodVertexFormatElements.WEIGHT_SEMANTIC_NAME)
        val sourceVertexSize = sourceVertexFormat.vertexSize

        val positionTarget = targetBuffer?.positionChannel
        val colorTarget = targetBuffer?.colorChannel
        val texCoordTarget = targetBuffer?.texCoordChannel

        val transformedBuffer = cpuPool
            .allocate(sourceVertices * OUT_STRIDE)
            .order(ByteOrder.nativeOrder())

        val processorCount = Runtime.getRuntime().availableProcessors()
        val taskCount = if (sourceVertices > processorCount && sourceVertices > 1000) {
            processorCount
        } else {
            1
        }
        val taskSize = sourceVertices / taskCount
        runBlocking {
            val tasks = (0 until taskCount).map { jobIndex ->
                val transformedBuffer = transformedBuffer.duplicate().order(ByteOrder.nativeOrder())
                async(Dispatchers.Default) {
                    val startVertex = jobIndex * taskSize
                    val endVertex = if (jobIndex == taskCount - 1) {
                        sourceVertices
                    } else {
                        (jobIndex + 1) * taskSize
                    }
                    val positionVector = Vector3f()
                    val normalVector = Vector3f()
                    val jointPosition = Vector3f()
                    val skinnedPosition = Vector3f()
                    val skinMatrix = Matrix4f()
                    val colorVector = Vector4f()
                    val texCoordVector = Vector2f()
                    for (vertexIndex in startVertex until endVertex) {
                        val sourceOffset = vertexIndex * sourceVertexSize
                        val targetOffset = vertexIndex * OUT_STRIDE
                        if (sourcePositionOffset != null) {
                            positionVector.set(sourceOffset + sourcePositionOffset, sourceVertexBuffer)
                            if (positionTarget != null && morphTargetData != null) {
                                positionTarget.keySet().forEachInt { index ->
                                    val weight = positionTarget[index]
                                    val data = morphTargetData.position.cpuBuffer!!
                                    val baseOffset = (sourceVertices * index + vertexIndex) * 16
                                    positionVector.add(
                                        data.getFloat(baseOffset + 0) * weight,
                                        data.getFloat(baseOffset + 4) * weight,
                                        data.getFloat(baseOffset + 8) * weight,
                                    )
                                }
                            }
                            if (sourceJointOffset != null && sourceWeightOffset != null && skinBuffer != null) {
                                skinnedPosition.set(0f)
                                for (index in (0 until 4)) {
                                    val weight =
                                        sourceVertexBuffer.getFloat(sourceOffset + sourceWeightOffset + index * 4)
                                    if (weight < 1E-6) {
                                        continue
                                    }
                                    val joint =
                                        sourceVertexBuffer.getShort(sourceOffset + sourceJointOffset + index * 2)
                                            .toUShort().toInt()
                                    if (joint in (0 until skinBuffer.jointSize)) {
                                        skinBuffer.getPositionMatrix(joint, skinMatrix)
                                    } else {
                                        continue
                                    }
                                    positionVector.mulPosition(skinMatrix, jointPosition)
                                    jointPosition.mulAdd(weight, skinnedPosition, skinnedPosition)
                                }
                                positionVector.set(skinnedPosition)
                            }
                        } else {
                            positionVector.set(0f)
                        }
                        // 1.21.8 multiplied the model matrix on the GPU (DynamicTransforms). The game's
                        // RenderType only adds the view, so multiply the model matrix here.
                        modelMatrix.transformPosition(positionVector)
                        positionVector.get(targetOffset + OUT_POSITION, transformedBuffer)

                        if (sourceColorOffset != null) {
                            colorVector.set(
                                sourceVertexBuffer.getUByteNormalized(sourceOffset + sourceColorOffset + 0),
                                sourceVertexBuffer.getUByteNormalized(sourceOffset + sourceColorOffset + 1),
                                sourceVertexBuffer.getUByteNormalized(sourceOffset + sourceColorOffset + 2),
                                sourceVertexBuffer.getUByteNormalized(sourceOffset + sourceColorOffset + 3),
                            )
                            if (colorTarget != null && morphTargetData != null) {
                                colorTarget.keySet().forEachInt { index ->
                                    val weight = colorTarget[index]
                                    val data = morphTargetData.color.cpuBuffer!!
                                    val baseOffset = (sourceVertices * index + vertexIndex) * 16
                                    colorVector.add(
                                        data.getFloat(baseOffset + 0) * weight,
                                        data.getFloat(baseOffset + 4) * weight,
                                        data.getFloat(baseOffset + 8) * weight,
                                        data.getFloat(baseOffset + 12) * weight,
                                    )
                                }
                            }
                        } else {
                            colorVector.set(1f, 1f, 1f, 1f)
                        }
                        // 1.21.8 multiplied the base color on the GPU (ColorModulator). Do it here.
                        transformedBuffer.putInt(
                            targetOffset + OUT_COLOR,
                            packArgb(
                                colorVector.x * baseColor.r,
                                colorVector.y * baseColor.g,
                                colorVector.z * baseColor.b,
                                colorVector.w * baseColor.a,
                            )
                        )

                        if (sourceTextureOffset != null) {
                            texCoordVector.set(
                                sourceVertexBuffer.getFloat(sourceOffset + sourceTextureOffset + 0),
                                sourceVertexBuffer.getFloat(sourceOffset + sourceTextureOffset + 4),
                            )
                            if (texCoordTarget != null && morphTargetData != null) {
                                texCoordTarget.keySet().forEachInt { index ->
                                    val weight = texCoordTarget[index]
                                    val data = morphTargetData.texCoord.cpuBuffer!!
                                    val baseOffset = (sourceVertices * index + vertexIndex) * 8
                                    texCoordVector.add(
                                        data.getFloat(baseOffset + 0) * weight,
                                        data.getFloat(baseOffset + 4) * weight,
                                    )
                                }
                            }
                        } else {
                            texCoordVector.set(0f, 0f)
                        }
                        transformedBuffer.putFloat(targetOffset + OUT_TEXTURE + 0, texCoordVector.x)
                        transformedBuffer.putFloat(targetOffset + OUT_TEXTURE + 4, texCoordVector.y)

                        if (sourceNormalOffset != null) {
                            normalVector.set(
                                sourceVertexBuffer.getSByteNormalized(sourceOffset + sourceNormalOffset + 0),
                                sourceVertexBuffer.getSByteNormalized(sourceOffset + sourceNormalOffset + 1),
                                sourceVertexBuffer.getSByteNormalized(sourceOffset + sourceNormalOffset + 2),
                            ).normalize()
                            modelNormalMatrix.transformDirection(normalVector).normalize()
                        } else {
                            // Same as 1.21.8: no normal in the model -> straight up, not transformed
                            normalVector.set(0f, 1f, 0f)
                        }
                        normalVector.get(targetOffset + OUT_NORMAL, transformedBuffer)
                    }
                }
            }
            tasks.joinAll()
        }

        return transformedBuffer
    }

    // Reads the model's indices from the CPU copy (VertexConsumer has no index buffer).
    private class IndexReader(
        private val buffer: ByteBuffer?,
        private val type: IndexType?,
        val count: Int,
    ) {
        fun get(i: Int): Int = when {
            buffer == null -> i
            type == IndexType.SHORT -> buffer.getShort(i * 2).toUShort().toInt()
            else -> buffer.getInt(i * 4)
        }
    }

    private fun VertexConsumer.putComputedVertex(buffer: ByteBuffer, vertex: Int, light: Int) {
        val base = vertex * OUT_STRIDE
        addVertex(
            buffer.getFloat(base + OUT_POSITION + 0),
            buffer.getFloat(base + OUT_POSITION + 4),
            buffer.getFloat(base + OUT_POSITION + 8),
            buffer.getInt(base + OUT_COLOR),
            buffer.getFloat(base + OUT_TEXTURE + 0),
            buffer.getFloat(base + OUT_TEXTURE + 4),
            OverlayTexture.NO_OVERLAY,
            light,
            buffer.getFloat(base + OUT_NORMAL + 0),
            buffer.getFloat(base + OUT_NORMAL + 4),
            buffer.getFloat(base + OUT_NORMAL + 8),
        )
    }

    // entityTranslucent draws QUADS: write each triangle as a quad whose 4th point is the 3rd point again.
    private fun VertexConsumer.putTriangle(buffer: ByteBuffer, vertices: Int, light: Int, a: Int, b: Int, c: Int) {
        if (a !in 0 until vertices || b !in 0 until vertices || c !in 0 until vertices) {
            return
        }
        putComputedVertex(buffer, a, light)
        putComputedVertex(buffer, b, light)
        putComputedVertex(buffer, c, light)
        putComputedVertex(buffer, c, light)
    }

    // RenderTypes.lines(): 2 points per line, with the line direction as the normal.
    private fun VertexConsumer.putLine(buffer: ByteBuffer, vertices: Int, a: Int, b: Int, direction: Vector3f) {
        if (a !in 0 until vertices || b !in 0 until vertices) {
            return
        }
        val baseA = a * OUT_STRIDE
        val baseB = b * OUT_STRIDE
        val ax = buffer.getFloat(baseA + OUT_POSITION + 0)
        val ay = buffer.getFloat(baseA + OUT_POSITION + 4)
        val az = buffer.getFloat(baseA + OUT_POSITION + 8)
        val bx = buffer.getFloat(baseB + OUT_POSITION + 0)
        val by = buffer.getFloat(baseB + OUT_POSITION + 4)
        val bz = buffer.getFloat(baseB + OUT_POSITION + 8)
        direction.set(bx - ax, by - ay, bz - az)
        if (direction.lengthSquared() < 1E-12f) {
            return
        }
        direction.normalize()
        addVertex(ax, ay, az).setColor(buffer.getInt(baseA + OUT_COLOR))
            .setNormal(direction.x, direction.y, direction.z).setLineWidth(MODEL_LINE_WIDTH)
        addVertex(bx, by, bz).setColor(buffer.getInt(baseB + OUT_COLOR))
            .setNormal(direction.x, direction.y, direction.z).setLineWidth(MODEL_LINE_WIDTH)
    }

    private val modelMatrix = Matrix4f()
    private val modelNormalMatrix = Matrix4f()
    override fun render(
        collector: SubmitNodeCollector,
        scene: RenderSceneImpl,
        primitive: RenderPrimitive,
        primitiveIndex: Int,
        task: RenderTaskImpl,
        skinBuffer: RenderSkinBuffer?,
        targetBuffer: MorphTargetBuffer?,
    ) {
        if (!primitive.cpuComplete) {
            return
        }
        val material = primitive.material
        val topology = primitive.vertexFormatMode
        when (topology) {
            PrimitiveTopology.TRIANGLES, PrimitiveTopology.TRIANGLE_STRIP, PrimitiveTopology.TRIANGLE_FAN,
            PrimitiveTopology.LINES, PrimitiveTopology.DEBUG_LINE_STRIP -> {}

            // POINTS and LINE_LOOP are not loaded (ModelPreprocessor), QUADS and DEBUG_LINES are not made by the loader
            else -> return
        }

        val indexBuffer = primitive.indexBuffer
        val indexReader = if (indexBuffer != null) {
            val cpuIndices = indexBuffer.cpuBuffer ?: return
            IndexReader(cpuIndices.duplicate().order(ByteOrder.nativeOrder()), indexBuffer.type, indexBuffer.length)
        } else {
            IndexReader(null, null, primitive.vertices)
        }

        // Compute the matrices now: the game calls the lambdas below later.
        task.localMatricesBuffer.content.getPositionMatrix(primitiveIndex, modelMatrix)
        modelMatrix.mulLocal(task.modelMatrix)
        modelMatrix.normal(modelNormalMatrix)

        // Lives in cpuPool until rotate(), which runs after the frame is drawn.
        val computed = transformVertex(
            sourceVertexFormat = material.vertexFormat,
            sourceVertices = primitive.vertices,
            sourceVertexBuffer = primitive.cpuVertexBuffer!!,
            skinBuffer = skinBuffer,
            targetBuffer = targetBuffer,
            morphTargetData = primitive.targets,
            modelMatrix = modelMatrix,
            modelNormalMatrix = modelNormalMatrix,
            baseColor = material.baseColor,
        )
        val vertices = primitive.vertices
        val light = task.light
        val count = indexReader.count

        when (topology) {
            PrimitiveTopology.LINES, PrimitiveTopology.DEBUG_LINE_STRIP -> {
                collector.submitCustomGeometry(PoseStack(), RenderTypes.lines()) { _, consumer ->
                    val direction = Vector3f()
                    if (topology == PrimitiveTopology.LINES) {
                        var i = 0
                        while (i + 1 < count) {
                            consumer.putLine(computed, vertices, indexReader.get(i), indexReader.get(i + 1), direction)
                            i += 2
                        }
                    } else {
                        for (i in 0 until count - 1) {
                            consumer.putLine(computed, vertices, indexReader.get(i), indexReader.get(i + 1), direction)
                        }
                    }
                }
            }

            else -> {
                val texture = material.baseColorTexture ?: RenderTexture.WHITE_RGBA_TEXTURE
                val renderType = RenderTypes.entityTranslucent(textureIds.get(texture))
                collector.submitCustomGeometry(PoseStack(), renderType) { _, consumer ->
                    when (topology) {
                        PrimitiveTopology.TRIANGLES -> {
                            var i = 0
                            while (i + 2 < count) {
                                consumer.putTriangle(
                                    computed, vertices, light,
                                    indexReader.get(i), indexReader.get(i + 1), indexReader.get(i + 2),
                                )
                                i += 3
                            }
                        }

                        PrimitiveTopology.TRIANGLE_STRIP -> {
                            for (i in 0 until count - 2) {
                                val a = indexReader.get(i)
                                val b = indexReader.get(i + 1)
                                val c = indexReader.get(i + 2)
                                if (i % 2 == 0) {
                                    consumer.putTriangle(computed, vertices, light, a, b, c)
                                } else {
                                    consumer.putTriangle(computed, vertices, light, b, a, c)
                                }
                            }
                        }

                        PrimitiveTopology.TRIANGLE_FAN -> {
                            // The loop does not run when there are less than 3 points
                            for (i in 1 until count - 1) {
                                consumer.putTriangle(
                                    computed, vertices, light,
                                    indexReader.get(0), indexReader.get(i), indexReader.get(i + 1),
                                )
                            }
                        }

                        else -> {}
                    }
                }
            }
        }
    }

    override fun rotate() {
        cpuPool.rotate()
        textureIds.releaseUnused()
    }

    override fun close() {
        textureIds.releaseAll()
        cpuPool.close()
    }
}
