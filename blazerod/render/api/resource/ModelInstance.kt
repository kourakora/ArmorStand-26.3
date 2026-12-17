package top.fifthlight.blazerod.render.api.resource

import org.joml.Matrix4f
import org.joml.Matrix4fc
import top.fifthlight.blazerod.render.api.refcount.RefCount
import top.fifthlight.blazerod.model.NodeTransform
import top.fifthlight.blazerod.model.NodeTransformView
import top.fifthlight.blazerod.model.TransformId
import top.fifthlight.mergetools.api.ExpectFactory
import java.util.function.Consumer

interface ModelInstance : RefCount {
    val scene: RenderScene
    var lodDistance: Float

    fun clearTransform()
    fun setTransformMatrix(nodeIndex: Int, transformId: TransformId, matrix: Matrix4f)
    fun setTransformMatrix(nodeIndex: Int, transformId: TransformId, updater: Consumer<NodeTransform.Matrix>)
    fun setTransformMatrix(nodeIndex: Int, transformId: TransformId, updater: NodeTransform.Matrix.() -> Unit)
    fun setTransformDecomposed(nodeIndex: Int, transformId: TransformId, decomposed: NodeTransformView.Decomposed)
    fun setTransformDecomposed(nodeIndex: Int, transformId: TransformId, updater: Consumer<NodeTransform.Decomposed>)
    fun setTransformDecomposed(nodeIndex: Int, transformId: TransformId, updater: NodeTransform.Decomposed.() -> Unit)
    fun setTransformBedrock(nodeIndex: Int, transformId: TransformId, updater: NodeTransform.Bedrock.() -> Unit)
    fun getIkEnabled(index: Int): Boolean
    fun setIkEnabled(index: Int, enabled: Boolean)
    fun setGroupWeight(morphedPrimitiveIndex: Int, targetGroupIndex: Int, weight: Float)

    fun copyNodeWorldTransform(nodeIndex: Int, dest: Matrix4f)
    fun getCameraTransform(index: Int): CameraTransform?

    fun updateRenderData(time: Float)

    /**
     * VRMC 変更7（一人称でキャラの腕を見せる）: この骨と、その下の骨（髪・帽子など）に付いた頂点を、
     * 描くときだけその骨の場所の1点につぶす。骨の動き・物理は変えない。null で元にもどす。
     * 次の updateRenderData から効く。
     */
    var collapsedNodeIndex: Int?
        get() = null
        set(@Suppress("UNUSED_PARAMETER") value) {}

    fun createRenderTask(
        modelMatrix: Matrix4fc,
        light: Int,
        overlay: Int = 0,
    ): RenderTask

    @ExpectFactory
    interface Factory {
        fun of(scene: RenderScene): ModelInstance
    }
}
