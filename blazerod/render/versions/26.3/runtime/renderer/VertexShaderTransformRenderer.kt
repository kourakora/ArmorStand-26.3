package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.SubmitNodeStorage
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit
import org.joml.Matrix4f
import top.fifthlight.blazerod.render.common.BlazeRod
import top.fifthlight.blazerod.render.common.runtime.data.MorphTargetBuffer
import top.fifthlight.blazerod.render.common.runtime.data.RenderSkinBuffer
import top.fifthlight.blazerod.render.version_1_21_8.api.render.Renderer
import top.fifthlight.blazerod.render.version_1_21_8.render.BlazerodVertexFormats
import top.fifthlight.blazerod.render.version_1_21_8.runtime.RenderSceneImpl
import top.fifthlight.blazerod.render.version_1_21_8.runtime.RenderTaskImpl
import top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu.SkinnedDrawSubmit
import top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu.SkinnedFeatureRenderer
import top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu.SkinnedFrameData
import top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu.SkinnedPipelines
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderMaterial
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderPrimitive
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderTexture
import java.util.IdentityHashMap

// 26.3: the GPU path, like 1.21.8's VertexShaderTransformRenderer: the vertex shader moves the vertices with
// the joint matrices and morph targets, so the CPU only copies the matrices and weights (not every vertex).
//
// render() is called while the game collects the frame: it copies the data of each primitive into the frame
// data and hands a SkinnedDrawSubmit to the game. The game draws it later in the same frame with our
// SkinnedFeatureRenderer, in its own render pass (with "improved transparency" too).
//
// What the GPU path can't draw goes to the CPU path (CpuTransformRenderer): lines, triangle strips and fans,
// primitives without a GPU vertex buffer, PBR materials, draws not collected by the game's SubmitNodeStorage,
// primitives with more enabled morph targets than the shader reads (BlazeRod.MAX_ENABLED_MORPH_TARGETS per
// kind; the CPU path uses all of them), and materials whose pipelines can't be compiled.
class VertexShaderTransformRenderer private constructor() :
    RendererImpl<VertexShaderTransformRenderer, VertexShaderTransformRenderer.Type>() {
    companion object Type : Renderer.Type<VertexShaderTransformRenderer, Type>() {
        override val id: String
            get() = "vertex_shader_transform"
        override val isAvailable: Boolean
            get() = SkinnedFeatureRenderer.registered
        override val supportScheduling: Boolean
            get() = false

        @JvmStatic
        override fun create() = VertexShaderTransformRenderer()
    }

    override val type: Type
        get() = Type

    private val frame = SkinnedFrameData()

    // Primitives used by this frame's submits. Released after the frame is drawn (rotate).
    private val retainedPrimitives = ArrayList<RenderPrimitive>()

    private var cpuFallback: CpuTransformRenderer? = null
    private fun cpuFallback() = cpuFallback ?: CpuTransformRenderer.create().also { cpuFallback = it }

    private val modelMatrix = Matrix4f()
    private val modelNormalMatrix = Matrix4f()

    // The primitives of one model share their skins: copy each skin once per task
    private var lastTask: RenderTaskImpl? = null
    private val jointTexelsOfTask = IdentityHashMap<RenderSkinBuffer, Int>()

    override fun render(
        collector: SubmitNodeCollector,
        scene: RenderSceneImpl,
        primitive: RenderPrimitive,
        primitiveIndex: Int,
        task: RenderTaskImpl,
        skinBuffer: RenderSkinBuffer?,
        targetBuffer: MorphTargetBuffer?,
    ) {
        val material = primitive.material
        val storage = collector as? SubmitNodeStorage
        val skinnedReady = !material.skinned || skinBuffer != null
        if (storage == null ||
            !primitive.gpuComplete ||
            primitive.vertexFormatMode != PrimitiveTopology.TRIANGLES ||
            material is RenderMaterial.Pbr ||
            !skinnedReady
        ) {
            cpuFallback().render(collector, scene, primitive, primitiveIndex, task, skinBuffer, targetBuffer)
            return
        }

        val targets = primitive.targets
        val morphed = targets != null && targetBuffer != null
        if (morphed && targetBuffer != null && tooManyMorphTargets(targetBuffer)) {
            cpuFallback().render(collector, scene, primitive, primitiveIndex, task, skinBuffer, targetBuffer)
            return
        }
        val vertexFormat = BlazerodVertexFormats.gpuView(material.vertexFormat)
        val key = SkinnedPipelines.Key(
            vertexFormat = vertexFormat,
            lit = material !is RenderMaterial.Unlit,
            hasNormal = material is RenderMaterial.Vanilla,
            skinned = material.skinned,
            morphed = morphed,
            cull = !material.doubleSided,
        )
        if (!SkinnedPipelines.isUsable(key)) {
            cpuFallback().render(collector, scene, primitive, primitiveIndex, task, skinBuffer, targetBuffer)
            return
        }

        // Same matrices as the CPU path
        task.localMatricesBuffer.content.getPositionMatrix(primitiveIndex, modelMatrix)
        modelMatrix.mulLocal(task.modelMatrix)
        modelMatrix.normal(modelNormalMatrix)

        // Joint matrices: the whole skin buffer (2 matrices per joint), 16-byte aligned (RGBA32F texels)
        if (lastTask !== task) {
            lastTask = task
            jointTexelsOfTask.clear()
        }
        val jointTexel = if (material.skinned && skinBuffer != null) {
            jointTexelsOfTask.getOrPut(skinBuffer) {
                frame.joints.append(skinBuffer.buffer.duplicate().clear()) / 16
            }
        } else {
            0
        }

        // Morph weights and enabled targets of this draw
        var morphWeightIndex = 0
        var morphIndicesIndex = 0
        if (morphed && targetBuffer != null) {
            morphWeightIndex = frame.morphWeights.append(targetBuffer.weightsBuffer.duplicate().clear()) / 4
            morphIndicesIndex = frame.morphIndices.append(targetBuffer.indicesBuffer.duplicate().clear()) / 4
        }

        val baseColor = material.baseColor
        val drawBlock = SkinnedFrameData.DrawBlock(
            modelMatrix = Matrix4f(modelMatrix),
            modelNormalMatrix = Matrix4f(modelNormalMatrix),
            baseColorR = baseColor.r,
            baseColorG = baseColor.g,
            baseColorB = baseColor.b,
            baseColorA = baseColor.a,
            light = task.light,
            // 1.21.8 used the overlay of the task (red when hurt); the CPU path of 26.3 uses none
            overlay = task.overlay,
            jointTexel = jointTexel,
            jointCount = if (material.skinned && skinBuffer != null) skinBuffer.jointSize else 0,
            morphWeightIndex = morphWeightIndex,
            morphIndicesIndex = morphIndicesIndex,
            vertices = primitive.vertices,
            positionTargets = targets?.position?.targetsCount ?: 0,
            colorTargets = targets?.color?.targetsCount ?: 0,
            texCoordTargets = targets?.texCoord?.targetsCount ?: 0,
        )

        primitive.increaseReferenceCount()
        retainedPrimitives.add(primitive)

        val submit = SkinnedDrawSubmit(
            frame = frame,
            primitive = primitive,
            texture = material.baseColorTexture ?: RenderTexture.WHITE_RGBA_TEXTURE,
            pipelineKey = key,
            drawBlock = drawBlock,
            // All primitives of a model have the distance of the model, so the game keeps their order
            distanceToCameraSq = TranslucentSubmit.computeDistanceToCameraSq(task.modelMatrix),
        )
        // The same place as SubmitNodeStorage's own submits (order 0)
        storage.order(0).translucentModels.submit(submit)
    }

    private fun tooManyMorphTargets(targetBuffer: MorphTargetBuffer): Boolean {
        val max = BlazeRod.MAX_ENABLED_MORPH_TARGETS
        return targetBuffer.positionChannel.keySet().size > max ||
            targetBuffer.colorChannel.keySet().size > max ||
            targetBuffer.texCoordChannel.keySet().size > max
    }

    override fun rotate() {
        lastTask = null
        jointTexelsOfTask.clear()
        frame.endFrame()
        for (primitive in retainedPrimitives) {
            primitive.decreaseReferenceCount()
        }
        retainedPrimitives.clear()
        cpuFallback?.rotate()
    }

    override fun close() {
        frame.close()
        for (primitive in retainedPrimitives) {
            primitive.decreaseReferenceCount()
        }
        retainedPrimitives.clear()
        cpuFallback?.close()
        cpuFallback = null
    }
}
