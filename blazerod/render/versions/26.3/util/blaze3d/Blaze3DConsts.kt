package top.fifthlight.blazerod.render.version_1_21_8.util.blaze3d

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.textures.AddressMode
import com.mojang.renderpearl.api.textures.FilterMode
import top.fifthlight.blazerod.model.Primitive
import top.fifthlight.blazerod.model.Texture

// 26.3: VertexFormat.Mode -> PrimitiveTopology. 26.3 has no thick LINE_STRIP; DEBUG_LINE_STRIP is the only strip of lines.
val Primitive.Mode.blaze3d: PrimitiveTopology?
    get() = when (this) {
        Primitive.Mode.POINTS -> null
        Primitive.Mode.LINE_STRIP -> PrimitiveTopology.DEBUG_LINE_STRIP
        Primitive.Mode.LINE_LOOP -> null
        Primitive.Mode.LINES -> PrimitiveTopology.LINES
        Primitive.Mode.TRIANGLES -> PrimitiveTopology.TRIANGLES
        Primitive.Mode.TRIANGLE_STRIP -> PrimitiveTopology.TRIANGLE_STRIP
        Primitive.Mode.TRIANGLE_FAN -> PrimitiveTopology.TRIANGLE_FAN
    }

val Primitive.Attributes.Key.usageName
    get() = when (this) {
        Primitive.Attributes.Key.POSITION -> "Position"
        Primitive.Attributes.Key.NORMAL -> "Normal"
        Primitive.Attributes.Key.TANGENT -> "Tangent"
        Primitive.Attributes.Key.TEXCOORD -> "UV0"
        Primitive.Attributes.Key.COLORS -> "Color"
        Primitive.Attributes.Key.JOINTS -> "Joint"
        Primitive.Attributes.Key.WEIGHTS -> "Weight"
    }

val Texture.Sampler.WrapMode.blaze3d: AddressMode
    get() = when (this) {
        Texture.Sampler.WrapMode.REPEAT -> AddressMode.REPEAT
        // 26.3 has no MIRRORED_REPEAT (only REPEAT and CLAMP_TO_EDGE). Use REPEAT as the closest.
        Texture.Sampler.WrapMode.MIRRORED_REPEAT -> AddressMode.REPEAT
        Texture.Sampler.WrapMode.CLAMP_TO_EDGE -> AddressMode.CLAMP_TO_EDGE
    }

val Texture.Sampler.MinFilter.blaze3d: FilterMode
    get() = when (this) {
        Texture.Sampler.MinFilter.NEAREST -> FilterMode.NEAREST
        Texture.Sampler.MinFilter.LINEAR -> FilterMode.LINEAR
        Texture.Sampler.MinFilter.NEAREST_MIPMAP_NEAREST -> FilterMode.NEAREST
        Texture.Sampler.MinFilter.LINEAR_MIPMAP_NEAREST -> FilterMode.LINEAR
        Texture.Sampler.MinFilter.NEAREST_MIPMAP_LINEAR -> FilterMode.NEAREST
        Texture.Sampler.MinFilter.LINEAR_MIPMAP_LINEAR -> FilterMode.LINEAR
    }

val Texture.Sampler.MinFilter.useMipmap
    get() = when (this) {
        Texture.Sampler.MinFilter.NEAREST_MIPMAP_NEAREST,
        Texture.Sampler.MinFilter.LINEAR_MIPMAP_NEAREST,
        Texture.Sampler.MinFilter.NEAREST_MIPMAP_LINEAR,
        Texture.Sampler.MinFilter.LINEAR_MIPMAP_LINEAR,
            -> true

        else -> false
    }

val Texture.Sampler.MagFilter.blaze3d: FilterMode
    get() = when (this) {
        Texture.Sampler.MagFilter.NEAREST -> FilterMode.NEAREST
        Texture.Sampler.MagFilter.LINEAR -> FilterMode.LINEAR
    }
