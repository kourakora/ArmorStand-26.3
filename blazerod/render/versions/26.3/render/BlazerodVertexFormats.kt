package top.fifthlight.blazerod.render.version_1_21_8.render

import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.vertex.VertexFormat

// 並びと大きさは 1.21.8 と同じ。builder(0) は「頂点ごと」。
// addAttribute(名前, 大きさ, 形式) は、置いたあと「大きさ」ぶん進める（うしろにすき間ができる）。
object BlazerodVertexFormats {
    val POSITION: VertexFormat = DefaultVertexFormat.POSITION                                                    // 12 12

    val POSITION_COLOR_TEXTURE: VertexFormat = VertexFormat.builder(0)
        .addAttribute(DefaultVertexFormat.POSITION_SEMANTIC_NAME, GpuFormat.RGB32_FLOAT)                        // 12 12
        .addAttribute(DefaultVertexFormat.COLOR_SEMANTIC_NAME, GpuFormat.RGBA8_UNORM)                           // 4  16
        .addAttribute(DefaultVertexFormat.UV0_SEMANTIC_NAME, 16, GpuFormat.RG32_FLOAT)                          // 8+8 32
        .build()

    val POSITION_COLOR_TEXTURE_JOINT_WEIGHT: VertexFormat = VertexFormat.builder(0)
        .addAttribute(DefaultVertexFormat.POSITION_SEMANTIC_NAME, GpuFormat.RGB32_FLOAT)                        // 12 12
        .addAttribute(DefaultVertexFormat.COLOR_SEMANTIC_NAME, GpuFormat.RGBA8_UNORM)                           // 4  16
        .addAttribute(DefaultVertexFormat.UV0_SEMANTIC_NAME, GpuFormat.RG32_FLOAT)                              // 8  24
        .addAttribute(BlazerodVertexFormatElements.JOINT_SEMANTIC_NAME, BlazerodVertexFormatElements.JOINT_FORMAT)    // 8  32
        .addAttribute(BlazerodVertexFormatElements.WEIGHT_SEMANTIC_NAME, BlazerodVertexFormatElements.WEIGHT_FORMAT) // 16 48
        .build()

    val POSITION_COLOR_TEXTURE_NORMAL: VertexFormat = VertexFormat.builder(0)
        .addAttribute(DefaultVertexFormat.POSITION_SEMANTIC_NAME, GpuFormat.RGB32_FLOAT)                        // 12 12
        .addAttribute(DefaultVertexFormat.COLOR_SEMANTIC_NAME, GpuFormat.RGBA8_UNORM)                           // 4  16
        .addAttribute(DefaultVertexFormat.UV0_SEMANTIC_NAME, GpuFormat.RG32_FLOAT)                              // 8  24
        .addAttribute(DefaultVertexFormat.NORMAL_SEMANTIC_NAME, 8, GpuFormat.RGB8_SNORM)                        // 3+5 32
        .build()

    val POSITION_COLOR_TEXTURE_NORMAL_JOINT_WEIGHT: VertexFormat = VertexFormat.builder(0)
        .addAttribute(DefaultVertexFormat.POSITION_SEMANTIC_NAME, GpuFormat.RGB32_FLOAT)                        // 12 12
        .addAttribute(DefaultVertexFormat.COLOR_SEMANTIC_NAME, GpuFormat.RGBA8_UNORM)                           // 4  16
        .addAttribute(DefaultVertexFormat.UV0_SEMANTIC_NAME, GpuFormat.RG32_FLOAT)                              // 8  24
        .addAttribute(DefaultVertexFormat.NORMAL_SEMANTIC_NAME, 8, GpuFormat.RGB8_SNORM)                        // 3+5 32
        .addAttribute(BlazerodVertexFormatElements.JOINT_SEMANTIC_NAME, 16, BlazerodVertexFormatElements.JOINT_FORMAT) // 8+8 48
        .addAttribute(BlazerodVertexFormatElements.WEIGHT_SEMANTIC_NAME, BlazerodVertexFormatElements.WEIGHT_FORMAT)   // 16 64
        .build()
}
