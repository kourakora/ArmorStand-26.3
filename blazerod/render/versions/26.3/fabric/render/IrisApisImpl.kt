package top.fifthlight.blazerod.render.version_1_21_8.fabric.render

import net.fabricmc.loader.api.FabricLoader
import net.irisshaders.iris.api.v0.IrisApi
import top.fifthlight.blazerod.render.version_1_21_8.expect.IrisApis
import top.fifthlight.mergetools.api.ActualConstructor
import top.fifthlight.mergetools.api.ActualImpl

@ActualImpl(IrisApis::class)
class IrisApisImpl @ActualConstructor("create") constructor() : IrisApis {
    private val irisApi = if (FabricLoader.getInstance().isModLoaded("iris")) {
        IrisApi.getInstance()
    } else {
        null
    }

    override val shaderPackInUse: Boolean
        get() = irisApi?.isShaderPackInUse == true
}
