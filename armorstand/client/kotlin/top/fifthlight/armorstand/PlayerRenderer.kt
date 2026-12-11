package top.fifthlight.armorstand

import com.mojang.blaze3d.vertex.PoseStack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.item.ItemStackRenderState
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import top.fifthlight.armorstand.config.ConfigHolder
import top.fifthlight.armorstand.state.ModelInstanceManager
import top.fifthlight.armorstand.util.RendererManager
import top.fifthlight.blazerod.model.Camera
import top.fifthlight.blazerod.render.api.resource.CameraTransform
import top.fifthlight.blazerod.render.version_1_21_8.api.resource.debugRender
import top.fifthlight.blazerod.model.HumanoidTag
import top.fifthlight.blazerod.render.api.resource.ModelInstance
import java.lang.ref.WeakReference
import java.util.*

object PlayerRenderer {
    private const val NANOSECONDS_PER_SECOND = 1_000_000_000L
    private val startNanoTime = System.nanoTime()
    private var renderingWorld = false

    private var prevModelItem = WeakReference<ModelInstanceManager.ModelInstanceItem.Model?>(null)
    val selectedCameraIndex = MutableStateFlow<Int?>(null)
    private val _totalCameras = MutableStateFlow<List<Camera>?>(listOf())
    val totalCameras = _totalCameras.asStateFlow()
    private var cameraTransform: CameraTransform? = null

    @JvmStatic
    fun getCurrentCameraTransform(): CameraTransform? {
        cameraTransform?.let { return it }
        val entry = ModelInstanceManager.getSelfItem(load = false) ?: run {
            // VRMC (Migration 4b2): no model for yourself any more (taken off in the settings). Forget the cameras
            // of the old model, so the button and the choice do not stay behind.
            prevModelItem = WeakReference(null)
            selectedCameraIndex.value = null
            _totalCameras.value = listOf()
            return null
        }
        if (prevModelItem.get() != entry) {
            selectedCameraIndex.value = null
            if (entry is ModelInstanceManager.ModelInstanceItem.Model) {
                _totalCameras.value = entry.instance.scene.cameras
                prevModelItem = WeakReference(entry)
            } else {
                _totalCameras.value = listOf()
            }
            return null
        }

        val selectedIndex = selectedCameraIndex.value ?: return null
        val instance = entry.instance

        return instance.getCameraTransform(selectedIndex).also {
            cameraTransform = it
        } ?: run {
            selectedCameraIndex.value = null
            null
        }
    }

    // The projection of the camera of the model, with the numbers that CameraTransform.getMatrix uses.
    // 26.3: the level is drawn with reversed depth (near = 1, far = 0): the game's Projection makes it by
    // swapping near and far (reversedDepth = true). Culling keeps the usual order (reversedDepth = false), like
    // the game's createProjectionMatrixForCulling. Both ask the device whether depth goes from 0 to 1 (Vulkan)
    // or -1 to 1 (OpenGL); CameraTransform.getMatrix cannot be told this, so it is not used here.
    @JvmStatic
    fun getCameraProjectionMatrix(
        transform: CameraTransform,
        dest: Matrix4f,
        aspectRatio: Float,
        farPlaneDistance: Float,
        zZeroToOne: Boolean,
        reversedDepth: Boolean,
    ): Matrix4f? {
        val (zNear, zFar) = when (transform) {
            is CameraTransform.MMD -> 0.05f to farPlaneDistance
            is CameraTransform.Perspective -> transform.znear to (transform.zfar ?: farPlaneDistance)
            is CameraTransform.Orthographic -> transform.znear to transform.zfar
            // Other kinds are not made by BlazeRod; null = keep the game's projection
            else -> return null
        }
        val first = if (reversedDepth) zFar else zNear
        val second = if (reversedDepth) zNear else zFar
        return when (transform) {
            is CameraTransform.MMD -> dest.setPerspective(transform.fov, aspectRatio, first, second, zZeroToOne)
            is CameraTransform.Perspective -> dest.setPerspective(transform.yfov, aspectRatio, first, second, zZeroToOne)
            is CameraTransform.Orthographic -> {
                val xmag = transform.ymag * aspectRatio
                dest.setOrtho(-xmag, xmag, -transform.ymag, transform.ymag, first, second, zZeroToOne)
            }

            else -> null
        }
    }

    fun startRenderWorld() {
        renderingWorld = true
    }

    private val matrix = Matrix4f()

    private val handWorldMatrix = Matrix4f()
    private val handWorldNoScaleMatrix = Matrix4f()
    private val handWorldPos = Vector3f()
    private val handWorldRot = Quaternionf()
    private val itemLocalMatrix = Matrix4f()
    private val itemNormalMatrix = Matrix3f()
    private val restHandVec = Vector3f()
    private val restAlignRot = Quaternionf()

    // 26.3: the held item is already resolved by the game in the render state (ItemStackRenderState,
    // with the third person display context of that arm). Hand it to the game's flow with submit.
    private fun renderHeldItem(
        instance: ModelInstance,
        itemState: ItemStackRenderState,
        tag: HumanoidTag,
        matrixStack: PoseStack,
        collector: SubmitNodeCollector,
        light: Int,
        overlay: Int,
        outlineColor: Int,
    ) {
        if (itemState.isEmpty) {
            return
        }

        val config = ConfigHolder.config.value
        val node = instance.scene.humanoidTagMap[tag] ?: return
        instance.copyNodeWorldTransform(node.nodeIndex, handWorldMatrix)
        handWorldMatrix.getTranslation(handWorldPos)
        handWorldMatrix.getUnnormalizedRotation(handWorldRot)
        handWorldRot.normalize()
        handWorldNoScaleMatrix.translationRotate(
            handWorldPos.x,
            handWorldPos.y,
            handWorldPos.z,
            handWorldRot.x,
            handWorldRot.y,
            handWorldRot.z,
            handWorldRot.w,
        )

        itemLocalMatrix.identity()
        itemLocalMatrix.scale(config.modelScale)
        instance.scene.renderTransform?.applyOnMatrix(itemLocalMatrix)
        itemLocalMatrix.mul(handWorldNoScaleMatrix)

        // VRMC 変更4：何もしていない形（A ポーズなど）の手の向きと、手のひらの位置に合わせる
        val fingerTag = if (tag == HumanoidTag.LEFT_HAND) {
            HumanoidTag.LEFT_MIDDLE_PROXIMAL
        } else {
            HumanoidTag.RIGHT_MIDDLE_PROXIMAL
        }
        val fingerNode = instance.scene.humanoidTagMap[fingerTag]
        val restHandVector = (fingerNode ?: node).absoluteTransform?.getTranslation(restHandVec)
        if (restHandVector != null && restHandVector.lengthSquared() > 1e-8f) {
            if (fingerNode != null) {
                // 手首と中指の付け根のまんなか（手のひら）に持つ
                itemLocalMatrix.translate(restHandVector.x * 0.5f, restHandVector.y * 0.5f, restHandVector.z * 0.5f)
            }
            // 「真下」を、何もしていない形の手の向きに回す
            restAlignRot.rotationTo(0f, -1f, 0f, restHandVector.x, restHandVector.y, restHandVector.z)
            itemLocalMatrix.rotate(restAlignRot)
        }

        itemLocalMatrix.rotateX(Math.toRadians(config.heldItemRotX.toDouble()).toFloat())
        itemLocalMatrix.rotateY(Math.toRadians(config.heldItemRotY.toDouble()).toFloat())
        itemLocalMatrix.rotateZ(Math.toRadians(config.heldItemRotZ.toDouble()).toFloat())
        val handSign = if (tag == HumanoidTag.LEFT_HAND) -1f else 1f
        itemLocalMatrix.translate(
            handSign * config.heldItemOffsetX,
            config.heldItemOffsetY,
            config.heldItemOffsetZ,
        )
        itemLocalMatrix.getTranslation(handWorldPos)
        itemLocalMatrix.getUnnormalizedRotation(handWorldRot)
        handWorldRot.normalize()
        itemLocalMatrix.translationRotate(
            handWorldPos.x,
            handWorldPos.y,
            handWorldPos.z,
            handWorldRot.x,
            handWorldRot.y,
            handWorldRot.z,
            handWorldRot.w,
        )

        matrixStack.pushPose()
        matrixStack.last().pose().mul(itemLocalMatrix)
        matrixStack.scale(config.heldItemScale, config.heldItemScale, config.heldItemScale)
        matrixStack.last().normal().set(
            itemNormalMatrix.set(matrixStack.last().pose()).invert().transpose()
        )
        itemState.submit(matrixStack, collector, light, overlay, outlineColor)
        matrixStack.popPose()
    }

    @JvmStatic
    fun updatePlayer(
        player: AbstractClientPlayer,
        state: AvatarRenderState,
    ) {
        val uuid = player.uuid
        val entry = ModelInstanceManager.get(uuid, System.nanoTime())
        if (entry !is ModelInstanceManager.ModelInstanceItem.Model) {
            return
        }

        val controller = entry.controller
        controller.update(uuid, player, state)
    }

    @JvmStatic
    fun appendPlayer(
        uuid: UUID,
        vanillaState: AvatarRenderState,
        matrixStack: PoseStack,
        collector: SubmitNodeCollector,
        light: Int,
        overlay: Int,
    ): Boolean {
        val entry = ModelInstanceManager.get(uuid, System.nanoTime())
        if (entry !is ModelInstanceManager.ModelInstanceItem.Model) {
            return false
        }

        val controller = entry.controller
        val instance = entry.instance

        val time = (System.nanoTime() - startNanoTime).toFloat() / NANOSECONDS_PER_SECOND.toFloat()
        controller.apply(uuid, instance, vanillaState)
        instance.lodDistance = matrixStack.last().pose().getTranslation(Vector3f()).length()
        instance.updateRenderData(time)

        val backupItem = matrixStack.last().copy()
        matrixStack.popPose()
        matrixStack.pushPose()

        if (ArmorStandClient.instance.debugBone) {
            instance.debugRender(matrixStack.last().pose(), collector, time)
        } else {
            matrix.set(matrixStack.last().pose())
            matrix.scale(ConfigHolder.config.value.modelScale)
            val currentRenderer = RendererManager.currentRenderer
            val task = instance.createRenderTask(matrix, light, overlay)
            // 26.3: hand the model to the game's flow (the collector). The CPU way computes the points
            // right here, so the task can be given back at once. There is no scheduled (batched) way
            // in 26.3 yet; it comes back with the GPU way.
            currentRenderer.render(
                collector = collector,
                task = task,
                scene = instance.scene,
            )
            task.release()

            renderHeldItem(
                instance = instance,
                itemState = vanillaState.rightHandItemState,
                tag = HumanoidTag.RIGHT_HAND,
                matrixStack = matrixStack,
                collector = collector,
                light = light,
                overlay = overlay,
                outlineColor = vanillaState.outlineColor,
            )
            renderHeldItem(
                instance = instance,
                itemState = vanillaState.leftHandItemState,
                tag = HumanoidTag.LEFT_HAND,
                matrixStack = matrixStack,
                collector = collector,
                light = light,
                overlay = overlay,
                outlineColor = vanillaState.outlineColor,
            )
        }

        matrixStack.popPose()
        matrixStack.pushPose()
        matrixStack.last().apply {
            pose().set(backupItem.pose())
            normal().set(backupItem.normal())
        }
        return true
    }

    // 26.3: nothing is scheduled (see appendPlayer), so there is nothing to draw here.
    // Kept so that the end-of-world-rendering hook stays the same.
    fun executeDraw() {
        renderingWorld = false
    }

    fun endFrame() {
        cameraTransform = null
    }
}
