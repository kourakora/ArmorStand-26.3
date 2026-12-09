package top.fifthlight.blazerod.render.version_1_21_8.render

import com.mojang.renderpearl.api.GpuFormat

object BlazerodVertexFormatElements {
    const val JOINT_SEMANTIC_NAME = "Joint"
    const val WEIGHT_SEMANTIC_NAME = "Weight"

    val JOINT_FORMAT: GpuFormat = GpuFormat.RGBA16_UINT
    val WEIGHT_FORMAT: GpuFormat = GpuFormat.RGBA32_FLOAT
}
