package top.fifthlight.blazerod.render.version_1_21_8.expect

import top.fifthlight.mergetools.api.ExpectFactory

interface IrisApis {
    val shaderPackInUse: Boolean

    @ExpectFactory
    interface Factory {
        fun create(): IrisApis
    }

    companion object : IrisApis by IrisApisFactory.create()
}
