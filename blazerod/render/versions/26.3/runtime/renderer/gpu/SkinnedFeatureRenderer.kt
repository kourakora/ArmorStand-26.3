package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.systems.ScissorState
import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.buffers.GpuBufferSlice
import com.mojang.renderpearl.api.commands.RenderPass
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.feature.FeatureFrameContext
import net.minecraft.client.renderer.feature.FeatureRenderer
import net.minecraft.client.renderer.feature.FeatureRendererType
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit
import net.minecraft.client.renderer.oit.OitStage
import top.fifthlight.blazerod.render.version_1_21_8.render.setIndexBuffer
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderPrimitive
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderTexture

// One primitive of one model, drawn by the GPU path. Made by VertexShaderTransformRenderer.render(), which
// also holds a reference of the primitive until the frame is drawn.
//
// It goes into the game's "translucent models" phase (TranslucentSubmit), so the game sorts it with the other
// translucent entities by distance, or draws it with "improved transparency" (OIT) when that is on.
class SkinnedDrawSubmit(
    val frame: SkinnedFrameData,
    val primitive: RenderPrimitive,
    val texture: RenderTexture,
    val pipelineKey: SkinnedPipelines.Key,
    val drawBlock: SkinnedFrameData.DrawBlock,
    private val distanceToCameraSq: Float,
) : TranslucentSubmit {
    // Filled by SkinnedFeatureRenderer.prepareGroup
    var dynamicTransforms: GpuBufferSlice? = null
    var drawSlice: GpuBufferSlice? = null
    var jointsBuffer: GpuBuffer? = null
    var morphWeightsBuffer: GpuBuffer? = null
    var morphIndicesBuffer: GpuBuffer? = null
    var scissorState: ScissorState? = null

    override fun distanceToCameraSq(): Float = distanceToCameraSq

    override fun featureType(): FeatureRendererType<SkinnedDrawSubmit> = SkinnedFeatureRenderer.TYPE
}

// 26.3: our own drawer in the game's flow. The game calls it like its own feature renderers:
// prepareGroup after the frame is collected, executeGroup with the game's render pass (or with an OIT stage).
// It is put into the game by the Fabric API (FeatureRendererRegistry, see BlazeRodFabric).
class SkinnedFeatureRenderer private constructor() : FeatureRenderer<SkinnedDrawSubmit> {
    companion object {
        @JvmField
        val TYPE: FeatureRendererType<SkinnedDrawSubmit> = FeatureRendererType.create("BlazeRod skinned model")

        // True once the game made our feature renderer. Without it the game can't draw our submits,
        // so the GPU path is not available (VertexShaderTransformRenderer.Type.isAvailable).
        @Volatile
        var registered: Boolean = false
            private set

        @JvmStatic
        fun create(): SkinnedFeatureRenderer {
            registered = true
            return SkinnedFeatureRenderer()
        }
    }

    override fun prepareGroup(
        context: FeatureFrameContext,
        submits: List<SkinnedDrawSubmit>,
        strictlyOrdered: Boolean,
    ) {
        // Same as the game's RenderType.prepare: the view matrix of this moment, and the scissor
        val dynamicTransforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy())
        val scissorState = ScissorState(RenderSystem.getScissorStateForRenderTypeDraws())
        for (submit in submits) {
            val frame = submit.frame
            frame.uploadTexelData()
            submit.dynamicTransforms = dynamicTransforms
            submit.scissorState = scissorState
            submit.drawSlice = frame.writeDrawBlock(submit.drawBlock)
            submit.jointsBuffer = frame.jointsBuffer
            submit.morphWeightsBuffer = frame.morphWeightsBuffer
            submit.morphIndicesBuffer = frame.morphIndicesBuffer
        }
    }

    override fun executeGroup(
        context: FeatureFrameContext,
        stage: OitStage?,
        renderPass: RenderPass,
        groupIndex: Int,
        submits: List<SkinnedDrawSubmit>,
        strictlyOrdered: Boolean,
    ) {
        val samplerCache = RenderSystem.getSamplerCache()
        val overlayView = Minecraft.getInstance().gameRenderer.overlayTexture().textureView
        val linearClamp = samplerCache.getClampToEdge(FilterMode.LINEAR)
        val lightmap = context.lightmap()

        for (submit in submits) {
            val primitive = submit.primitive
            val vertexBuffer = primitive.gpuVertexBuffer ?: continue
            val drawSlice = submit.drawSlice ?: continue
            val dynamicTransforms = submit.dynamicTransforms ?: continue
            val key = submit.pipelineKey
            val pipelines = SkinnedPipelines.get(key)
            val pipeline = if (stage != null) pipelines.oit.getPipeline(stage) else pipelines.normal

            // Compiled while collecting (SkinnedPipelines.isUsable). If the game's cache was cleared since
            // (resource reload) and it can't compile again, skip the draw instead of stopping the game.
            val compiled = SkinnedPipelines.compiledOrNull(pipeline) ?: continue
            renderPass.pushDebugGroup { "BlazeRod skinned model" }
            renderPass.setPipeline(compiled)
            submit.scissorState?.let { scissor ->
                if (scissor.enabled()) {
                    renderPass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height())
                }
            }
            RenderSystem.bindDefaultUniforms(renderPass)
            renderPass.setUniform("DynamicTransforms", dynamicTransforms)
            renderPass.setUniform("BlazeRodDraw", drawSlice)
            renderPass.setUniform("Sampler0", submit.texture.view, submit.texture.sampler)
            // Same as the game's entity render types: overlay and light map, linear and clamped
            renderPass.setUniform("Sampler1", overlayView, linearClamp)
            renderPass.setUniform("Sampler2", lightmap, linearClamp)
            if (key.skinned) {
                val joints = submit.jointsBuffer ?: run {
                    renderPass.popDebugGroup()
                    continue
                }
                renderPass.setUniform("Joints", joints)
            }
            if (key.morphed) {
                val targets = primitive.targets
                val weights = submit.morphWeightsBuffer
                val indices = submit.morphIndicesBuffer
                val position = targets?.position?.gpuBuffer
                val color = targets?.color?.gpuBuffer
                val texCoord = targets?.texCoord?.gpuBuffer
                if (weights == null || indices == null || position == null || color == null || texCoord == null) {
                    renderPass.popDebugGroup()
                    continue
                }
                renderPass.setUniform("MorphPositionData", position)
                renderPass.setUniform("MorphColorData", color)
                renderPass.setUniform("MorphTexCoordData", texCoord)
                renderPass.setUniform("MorphWeights", weights)
                renderPass.setUniform("MorphTargetIndices", indices)
            }
            renderPass.setVertexBuffer(0, vertexBuffer.inner.slice())
            val indexBuffer = primitive.indexBuffer
            if (indexBuffer != null) {
                renderPass.setIndexBuffer(indexBuffer)
                renderPass.drawIndexed(indexBuffer.length, 1, 0, 0, 0)
            } else {
                renderPass.draw(primitive.vertices, 1, 0, 0)
            }
            renderPass.popDebugGroup()
        }
    }
}
