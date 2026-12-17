package top.fifthlight.blazerod.render.version_1_21_8.runtime.node.component

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.util.CommonColors
import org.joml.Matrix4f
import org.joml.Vector3f
import top.fifthlight.blazerod.render.version_1_21_8.runtime.ModelInstanceImpl
import top.fifthlight.blazerod.render.version_1_21_8.runtime.node.RenderNodeImpl
import top.fifthlight.blazerod.render.version_1_21_8.runtime.node.UpdatePhase
import top.fifthlight.blazerod.render.version_1_21_8.runtime.node.getWorldTransform

class JointComponent(
    val skinIndex: Int,
    val jointIndex: Int,
) : RenderNodeComponent<JointComponent>() {
    override fun onClosed() {}

    override val type: Type<JointComponent>
        get() = Type.Joint

    companion object {
        private val updatePhases = listOf(UpdatePhase.Type.RENDER_DATA_UPDATE, UpdatePhase.Type.DEBUG_RENDER)
        private const val COLLAPSE_SCALE = 1e-4f
    }

    override val updatePhases
        get() = Companion.updatePhases

    private val cacheMatrix = Matrix4f()
    private val normalSourceMatrix = Matrix4f()
    private val collapsePosition = Vector3f()

    override fun update(phase: UpdatePhase, node: RenderNodeImpl, instance: ModelInstanceImpl) {
        when (phase) {
            is UpdatePhase.RenderDataUpdate -> {
                val cacheMatrix = cacheMatrix
                val collapsedRoot = instance.collapsedNodeIndex
                val collapsedMask = instance.collapsedNodeMask
                val collapsed = collapsedRoot != null && collapsedMask != null &&
                    node.nodeIndex in collapsedMask.indices && collapsedMask[node.nodeIndex]
                if (collapsed) {
                    // VRMC 変更7: この骨に付いた頂点を、つぶす木のいちばん上の骨（頭）の場所の1点に集める。
                    // 0 にすると法線の行列が割り算で NaN になるので、とても小さい数にする
                    instance.getWorldTransform(collapsedRoot!!).getTranslation(collapsePosition)
                    cacheMatrix.translation(collapsePosition).scale(COLLAPSE_SCALE)
                } else {
                    cacheMatrix.set(instance.getWorldTransform(node))
                }
                val skin = instance.scene.skins[skinIndex]
                val skinBuffer = instance.modelData.skinBuffers[skinIndex]
                val inverseMatrix = skin.inverseBindMatrices?.get(jointIndex)
                skinBuffer.edit {
                    inverseMatrix?.let { cacheMatrix.mul(it) }
                    if (collapsed) {
                        // 法線は、つぶす前の骨の行列から作る
                        normalSourceMatrix.set(instance.getWorldTransform(node))
                        inverseMatrix?.let { normalSourceMatrix.mul(it) }
                        setMatrix(jointIndex, cacheMatrix, normalSourceMatrix)
                    } else {
                        setMatrix(jointIndex, cacheMatrix)
                    }
                }
            }

            is UpdatePhase.DebugRender -> {
                if (node.hasComponentOfType(Type.InfluenceSource)) {
                    return
                }
                // TODO: find the real parent joint
                node.parent?.let { parentJoint ->
                    // Compute the matrices now: the game calls the lambda below later.
                    val parent =
                        phase.viewProjectionMatrix.mul(instance.getWorldTransform(parentJoint), Matrix4f())
                    val self = phase.viewProjectionMatrix.mul(instance.getWorldTransform(node), Matrix4f())
                    phase.collector.submitCustomGeometry(PoseStack(), RenderTypes.lines()) { _, buffer ->
                        buffer.addVertex(parent, 0f, 0f, 0f).setColor(CommonColors.YELLOW).setNormal(0f, 1f, 0f)
                            .setLineWidth(DEBUG_LINE_WIDTH)
                        buffer.addVertex(self, 0f, 0f, 0f).setColor(CommonColors.RED).setNormal(0f, 1f, 0f)
                            .setLineWidth(DEBUG_LINE_WIDTH)
                    }
                }
            }

            else -> {}
        }
    }
}
