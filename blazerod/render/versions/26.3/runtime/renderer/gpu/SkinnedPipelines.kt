package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline
import com.mojang.renderpearl.api.pipeline.BindGroupLayout
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.CompareOp
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.pipeline.UniformType
import com.mojang.renderpearl.api.vertex.VertexFormat
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.oit.OitPipelineSet
import net.minecraft.client.renderer.oit.OitStage
import net.minecraft.resources.Identifier
import org.slf4j.LoggerFactory
import top.fifthlight.blazerod.render.common.BlazeRod

// 26.3: the pipelines of the GPU path. They are the game's entity_translucent (and its OIT set, used when
// "improved transparency" is on), with our vertex shader (skinning and morph targets) and the game's own
// fragment shader (core/entity). Only the public parts of the game are used: RenderType.create is not public,
// so the pipelines are drawn by our own FeatureRenderer (SkinnedFeatureRenderer), not through a RenderType.
object SkinnedPipelines {
    private val VERTEX_SHADER: Identifier = Identifier.fromNamespaceAndPath("blazerod", "core/skinned_entity")
    private val FRAGMENT_SHADER: Identifier = Identifier.fromNamespaceAndPath("minecraft", "core/entity")

    // Same as the game's ALPHA_CUTOUT of entity_translucent
    private const val ALPHA_CUTOUT = 0.1f

    // One block per draw (see include/skinning.glsl)
    val DRAW: BindGroupLayout = BindGroupLayout.builder()
        .withUniform("BlazeRodDraw", UniformType.UNIFORM_BUFFER)
        .build()

    // Texel buffers. 26.3 binds them as a whole buffer only (no slice), so every draw has an offset in BlazeRodDraw.
    val JOINTS: BindGroupLayout = BindGroupLayout.builder()
        .withUniform("Joints", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
        .build()

    val MORPH: BindGroupLayout = BindGroupLayout.builder()
        .withUniform("MorphPositionData", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
        .withUniform("MorphColorData", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
        .withUniform("MorphTexCoordData", UniformType.TEXEL_BUFFER, GpuFormat.RG32_FLOAT)
        .withUniform("MorphWeights", UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)
        .withUniform("MorphTargetIndices", UniformType.TEXEL_BUFFER, GpuFormat.R32_SINT)
        .build()

    data class Key(
        // The vertex format of the material, as the GPU reads it (BlazerodVertexFormats.gpuView)
        val vertexFormat: VertexFormat,
        // Vanilla material: lit by the game's two lights (per face, like entity_translucent).
        // Unlit material: no light directions (NO_CARDINAL_LIGHTING), like the 1.21.8 unlit shader.
        val lit: Boolean,
        val hasNormal: Boolean,
        val skinned: Boolean,
        val morphed: Boolean,
        // 1.21.8 culled the back faces when the material is not double sided
        val cull: Boolean,
    ) {
        val suffix: String
            get() = buildString {
                append(if (lit) "lit" else "unlit")
                if (hasNormal) append("_normal")
                if (skinned) append("_skinned")
                if (morphed) append("_morphed")
                if (cull) append("_cull")
            }
    }

    class Pipelines(
        val normal: RenderPipeline,
        val oit: OitPipelineSet,
    )

    private val LOGGER = LoggerFactory.getLogger(SkinnedPipelines::class.java)

    private val cache = HashMap<Key, Pipelines>()

    // Keys whose pipelines all compiled, and keys where one of them failed
    private val usableKeys = HashSet<Key>()
    private val failedKeys = HashSet<Key>()

    // Pipelines are only descriptions: the game compiles them the first time they are used.
    fun get(key: Key): Pipelines = cache.getOrPut(key) { build(key) }

    // Called while the frame is collected (render thread). The first time a key is used, compile all its
    // pipelines (normal and the three OIT stages, so switching "improved transparency" can't fail later).
    // When one of them doesn't compile (shader error, driver), the key is remembered as failed and
    // the primitives with it go to the CPU path, so the game doesn't stop while drawing.
    fun isUsable(key: Key): Boolean {
        if (key in usableKeys) {
            return true
        }
        if (key in failedKeys) {
            return false
        }
        val pipelines = get(key)
        val all = listOf(pipelines.normal) + OitStage.entries.map { pipelines.oit.getPipeline(it) }
        val failed = all.firstOrNull { compiledOrNull(it) == null }
        return if (failed == null) {
            usableKeys.add(key)
            true
        } else {
            failedKeys.add(key)
            LOGGER.error("BlazeRod: can't compile pipeline {}, this kind of material is drawn by the CPU path", failed.location)
            false
        }
    }

    // The game's cache gives null when it can't compile. The game's own getCompiledPipeline throws then.
    fun compiledOrNull(pipeline: RenderPipeline): CompiledRenderPipeline? = try {
        RenderSystem.getCompiledPipelineNullable(pipeline)
    } catch (e: Exception) {
        LOGGER.error("BlazeRod: error while compiling pipeline {}", pipeline.location, e)
        null
    }

    private fun RenderPipeline.Builder.withCommon(key: Key): RenderPipeline.Builder {
        withVertexShader(VERTEX_SHADER)
        withFragmentShader(FRAGMENT_SHADER)
        withVertexBinding(0, key.vertexFormat)
        withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        withShaderDefine("ALPHA_CUTOUT", ALPHA_CUTOUT)
        withBindGroupLayout(DRAW)
        if (!key.lit) {
            withShaderDefine("NO_CARDINAL_LIGHTING")
        }
        if (key.hasNormal) {
            withShaderDefine("HAS_NORMAL")
        }
        if (key.skinned) {
            withShaderDefine("SKINNED")
            withBindGroupLayout(JOINTS)
        }
        if (key.morphed) {
            withShaderDefine("MORPHED")
            withShaderDefine("MAX_ENABLED_MORPH_TARGETS", BlazeRod.MAX_ENABLED_MORPH_TARGETS)
            withBindGroupLayout(MORPH)
        }
        withCull(key.cull)
        return this
    }

    private fun build(key: Key): Pipelines {
        // Same as the game's ENTITY_SNIPPET + entity_translucent
        val normal = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.LIGHTING)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER1)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
            .withDepthStencilState(DepthStencilState.DEFAULT)
            .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCommon(key)
            .apply {
                if (key.lit) {
                    withShaderDefine("PER_FACE_LIGHTING")
                }
            }
            .withLocation(Identifier.fromNamespaceAndPath("blazerod", "pipeline/skinned_entity_${key.suffix}"))
            .build()

        // Same as the game's OIT_ENTITY_SNIPPET + OIT_ENTITY. The game adds the OIT parts of each stage.
        val oitBase = RenderPipeline.builder()
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.LIGHTING)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCommon(key)
        val oit = OitPipelineSet.builder("blazerod_skinned_entity_${key.suffix}", oitBase)
            .withAccumulateModifier { accumulate ->
                if (key.lit) {
                    accumulate.withShaderDefine("PER_FACE_LIGHTING")
                }
                accumulate.withBindGroupLayout(BindGroupLayouts.SAMPLER1)
                accumulate.withBindGroupLayout(BindGroupLayouts.SAMPLER2)
            }
            .build()

        return Pipelines(normal, oit)
    }
}
