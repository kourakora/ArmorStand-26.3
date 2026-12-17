package top.fifthlight.armorstand

import com.mojang.blaze3d.vertex.PoseStack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.minecraft.client.Minecraft
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.FirstPersonHandsAndItems
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.item.ItemStackRenderState
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemStack
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import top.fifthlight.armorstand.config.ConfigHolder
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal
import top.fifthlight.armorstand.state.HeldItemModelManager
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

    // VRMC 変更7: 一人称でも自分のキャラを描くか。LevelExtractorMixin（自分を取り出す）・GameRendererMixin
    // （バニラの腕を止める）が使う。モデルのカメラを使っている間・観戦モード・寝ているときは、いつもどおり
    @JvmStatic
    fun shouldRenderFirstPersonModel(entity: Entity?): Boolean {
        val client = Minecraft.getInstance()
        val player = client.player ?: return false
        if (entity == null || entity !== player) {
            return false
        }
        if (!ConfigHolder.config.value.firstPersonModel) {
            return false
        }
        if (!client.options.cameraType.isFirstPerson || player.isSpectator || player.isSleeping) {
            return false
        }
        // 望遠鏡をのぞいている間は、本体どおり腕も体も出さない（のぞき穴の画面だけ）
        if (player.isScoping) {
            return false
        }
        if (getCurrentCameraTransform() != null) {
            return false
        }
        // load = true：一人称のまま起動したときは、自分の体を取り出す前にここでモデルの読みこみを始める
        // （ふだんは自分の体を取り出したとき〈PlayerRendererMixin〉に始まるので、一人称のままだと始まらない）。
        // 読みこみ中・失敗のときは false＝今までどおり（バニラの腕のまま）
        val item = ModelInstanceManager.getSelfItem(load = true) as? ModelInstanceManager.ModelInstanceItem.Model
            ?: return false
        // 頭と両手の骨がそろっているモデルだけ一人称で体を出す（頭が無いと顔がカメラの前に出る・
        // 片手が無いとバニラの腕と持ち物が二重になるため）。足りないモデルは今までどおり
        val tags = item.instance.scene.humanoidTagMap
        return tags[HumanoidTag.HEAD] != null &&
            tags[HumanoidTag.LEFT_HAND] != null &&
            tags[HumanoidTag.RIGHT_HAND] != null
    }

    // VRMC 変更7: このフレームで、一人称の自分のキャラを本当に描いたか（両手の骨があるときだけ true）。
    // 体を描く（LevelRenderer.render の中）のは、バニラの腕を描く（GameRenderer.renderItemInHand）より前。
    // LevelExtractorMixin が毎フレームの取り出しの初めに false にもどし、GameRendererMixin が見る
    private var firstPersonModelDrawn = false

    @JvmStatic
    fun resetFirstPersonModelDrawn() {
        firstPersonModelDrawn = false
    }

    @JvmStatic
    fun isFirstPersonModelDrawn(): Boolean = firstPersonModelDrawn

    private val eyeMatrix = Matrix4f()
    private val firstPersonOffsetVec = Vector3f()
    private val eyePosition = Vector3f()
    private val eyePositionOther = Vector3f()

    // VRMC 変更7: キャラの目が、カメラ（いつもの目の高さ）と同じ高さになるように、体を上下に動かす量。
    // 目は「左目」「右目」の骨のまんなか。無いモデルは「頭」の骨。pose はカメラから見た体の足もと（回転なし）
    // VRMC 変更7b: 横（x・z）は、頭の骨（首の上）をカメラの真下に合わせてから、見ている向きの後ろへ下げる。
    // 結果は dest（体を動かす量。カメラから見た向き）に入れる
    private val headPosition = Vector3f()

    private fun firstPersonOffset(
        instance: ModelInstance,
        pose: Matrix4f,
        lookYawDegrees: Float,
        lookPitchDegrees: Float,
        dest: Vector3f,
    ): Vector3f? {
        val lift = firstPersonLift(instance, pose) ?: return null
        val head = instance.scene.humanoidTagMap[HumanoidTag.HEAD] ?: return null
        instance.copyNodeWorldTransform(head.nodeIndex, eyeMatrix)
        eyeMatrix.getTranslation(headPosition)
        eyeMatrix.set(pose)
        eyeMatrix.scale(ConfigHolder.config.value.modelScale)
        instance.scene.renderTransform?.applyOnMatrix(eyeMatrix)
        eyeMatrix.transformPosition(headPosition)
        // 下げる量（ブロック）：いつもの分＋下を向いた分（真下で全部）。下を向くほど、首の穴や体の中が見えないように
        val config = ConfigHolder.config.value
        val pitch = Math.toRadians(lookPitchDegrees.toDouble()).toFloat()
        val down = if (pitch > 0f) kotlin.math.sin(pitch) else 0f
        val back = config.firstPersonBodyBack + config.firstPersonBodyBackDown * down
        // マイクラの向き：yaw 0 は +z。前は (-sin, 0, cos)、後ろはその逆
        val yaw = Math.toRadians(lookYawDegrees.toDouble()).toFloat()
        return dest.set(
            -headPosition.x + kotlin.math.sin(yaw) * back,
            lift,
            -headPosition.z - kotlin.math.cos(yaw) * back,
        )
    }

    private fun firstPersonLift(instance: ModelInstance, pose: Matrix4f): Float? {
        val nodeNameMap = instance.scene.nodeNameMap
        val leftEye = nodeNameMap["左目"]
        val rightEye = nodeNameMap["右目"]
        if (leftEye != null && rightEye != null) {
            instance.copyNodeWorldTransform(leftEye.nodeIndex, eyeMatrix)
            eyeMatrix.getTranslation(eyePosition)
            instance.copyNodeWorldTransform(rightEye.nodeIndex, eyeMatrix)
            eyeMatrix.getTranslation(eyePositionOther)
            eyePosition.add(eyePositionOther).mul(0.5f)
        } else {
            val head = instance.scene.humanoidTagMap[HumanoidTag.HEAD] ?: return null
            instance.copyNodeWorldTransform(head.nodeIndex, eyeMatrix)
            eyeMatrix.getTranslation(eyePosition)
        }
        // モデルの中の場所 → 体の足もとから見た場所（描くときと同じ：modelScale と renderTransform）
        eyeMatrix.set(pose)
        eyeMatrix.scale(ConfigHolder.config.value.modelScale)
        instance.scene.renderTransform?.applyOnMatrix(eyeMatrix)
        eyeMatrix.transformPosition(eyePosition)
        // カメラはこの座標の原点（一人称ではカメラ＝いつもの目の場所）。目を高さ 0 に持ってくる
        return -eyePosition.y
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
    private val heldModelRot = Quaternionf()
    private val heldModelPos = Vector3f()

    // 26.3: the held item is already resolved by the game in the render state (ItemStackRenderState,
    // with the third person display context of that arm). Hand it to the game's flow with submit.
    private fun renderHeldItem(
        instance: ModelInstance,
        itemState: ItemStackRenderState,
        // VRMC 変更8: 持ち物そのもの（3Dモデルがあるかを item_model で調べる）
        itemStack: ItemStack,
        tag: HumanoidTag,
        matrixStack: PoseStack,
        collector: SubmitNodeCollector,
        light: Int,
        overlay: Int,
        outlineColor: Int,
    ) {
        // VRMC 変更8: 持ち物の3Dモデル（models\items\）があれば、リソースパックの絵が空でもそちらを描く
        val heldModel = HeldItemModelManager.get(itemStack)
        if (heldModel == null && itemState.isEmpty) {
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

        if (heldModel != null) {
            renderHeldItemModel(heldModel, tag == HumanoidTag.LEFT_HAND, matrixStack, collector, light, overlay)
            return
        }

        matrixStack.pushPose()
        matrixStack.last().pose().mul(itemLocalMatrix)
        matrixStack.scale(config.heldItemScale, config.heldItemScale, config.heldItemScale)
        matrixStack.last().normal().set(
            itemNormalMatrix.set(matrixStack.last().pose()).invert().transpose()
        )
        itemState.submit(matrixStack, collector, light, overlay, outlineColor)
        matrixStack.popPose()
    }

    // VRMC 変更8: 持ち物の3Dモデルを、手の持ち物の場所（itemLocalMatrix。手のひら・持ち物の向き）に描く。
    // heldItemScale（0.9）はかけない＝モデルの 1 単位が 1 ブロック。.json の rotation・translation・scale をここで足す
    private fun renderHeldItemModel(
        model: HeldItemModelManager.Model,
        leftHand: Boolean,
        matrixStack: PoseStack,
        collector: SubmitNodeCollector,
        light: Int,
        overlay: Int,
    ) {
        val t = model.transform
        val sign = if (leftHand) -1f else 1f
        fun rad(list: List<Float>, i: Int) = Math.toRadians((list.getOrNull(i) ?: 0f).toDouble()).toFloat()
        matrixStack.pushPose()
        matrixStack.last().pose().mul(itemLocalMatrix)
        matrixStack.translate(
            sign * (t.translation.getOrNull(0) ?: 0f),
            t.translation.getOrNull(1) ?: 0f,
            t.translation.getOrNull(2) ?: 0f,
        )
        matrixStack.rotate(heldModelRot.rotationXYZ(rad(t.rotation, 0), sign * rad(t.rotation, 1), sign * rad(t.rotation, 2)))
        matrixStack.scale(t.scale, t.scale, t.scale)

        val instance = model.instance
        instance.lodDistance = matrixStack.last().pose().getTranslation(heldModelPos).length()
        instance.updateRenderData((System.nanoTime() - startNanoTime).toFloat() / NANOSECONDS_PER_SECOND.toFloat())
        val task = instance.createRenderTask(matrixStack.last().pose(), light, overlay)
        RendererManager.currentRenderer.render(
            collector = collector,
            task = task,
            scene = instance.scene,
        )
        task.release()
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
        // VRMC 変更7b: カメラの向き（度）。一人称の自分を、カメラの見ている向きの後ろへ下げるのに使う。
        // 描くための頭の向き（bodyRot + yRot）は、マウスで向きを変えたときにゲームの更新で遅れて追いつくので使わない
        cameraYaw: Float,
        cameraPitch: Float,
    ): Boolean {
        val entry = ModelInstanceManager.get(uuid, System.nanoTime())
        if (entry !is ModelInstanceManager.ModelInstanceItem.Model) {
            return false
        }

        val controller = entry.controller
        val instance = entry.instance

        // VRMC 変更7: 世界の中の一人称の自分だけ、頭（と、その下の髪・帽子）をつぶして描く。
        // インベントリの画面などで描くときは false なので、頭はもどる
        val firstPersonSelf = (vanillaState as PlayerRenderStateExtInternal).`armorstand$isFirstPersonSelf`()
        instance.collapsedNodeIndex = if (firstPersonSelf) {
            instance.scene.humanoidTagMap[HumanoidTag.HEAD]?.nodeIndex
        } else {
            null
        }

        val time = (System.nanoTime() - startNanoTime).toFloat() / NANOSECONDS_PER_SECOND.toFloat()
        // VRMC 変更7d: 一人称の自分は、弓を引くときにキャラをカメラの向きへ回す
        controller.apply(uuid, instance, vanillaState, if (firstPersonSelf) cameraYaw else null)
        instance.lodDistance = matrixStack.last().pose().getTranslation(Vector3f()).length()
        instance.updateRenderData(time)

        val backupItem = matrixStack.last().copy()
        matrixStack.popPose()
        matrixStack.pushPose()

        // VRMC 変更7: 一人称の自分は、キャラの目がカメラの高さに来るように体ごと上下に動かす（持ち物もいっしょに）
        // VRMC 変更7b: 横も合わせる（前かがみでも頭がカメラの下）・見ている向きの後ろへ下げる（腕が画面をふさがない・
        // 真下を向いても首の穴が見えない）
        if (firstPersonSelf) {
            firstPersonOffset(instance, matrixStack.last().pose(), cameraYaw, cameraPitch, firstPersonOffsetVec)?.let { offset ->
                matrixStack.translate(offset.x, offset.y, offset.z)
            }
        }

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

            // VRMC 変更7: 両手の骨があれば、持ち物はキャラの手に出せる＝バニラの腕を止めてよい
            if (firstPersonSelf) {
                val tags = instance.scene.humanoidTagMap
                firstPersonModelDrawn = tags[HumanoidTag.LEFT_HAND] != null && tags[HumanoidTag.RIGHT_HAND] != null
            }

            // VRMC 変更7: 一人称の自分は、本体の一人称と同じ決まりで持ち物を出す
            // （弓・クロスボウを引いている間は、使っている手の持ち物だけ。引き手に剣などを残さない）
            var showRightItem = true
            var showLeftItem = true
            if (firstPersonSelf) {
                Minecraft.getInstance().player?.let { player ->
                    val selection = FirstPersonHandsAndItems.evaluateWhichHandsToRender(player)
                    val mainIsRight = player.mainArm == HumanoidArm.RIGHT
                    showRightItem = if (mainIsRight) selection.renderMainHand else selection.renderOffHand
                    showLeftItem = if (mainIsRight) selection.renderOffHand else selection.renderMainHand
                }
            }

            if (showRightItem) renderHeldItem(
                instance = instance,
                itemState = vanillaState.rightHandItemState,
                itemStack = vanillaState.rightHandItemStack,
                tag = HumanoidTag.RIGHT_HAND,
                matrixStack = matrixStack,
                collector = collector,
                light = light,
                overlay = overlay,
                outlineColor = vanillaState.outlineColor,
            )
            if (showLeftItem) renderHeldItem(
                instance = instance,
                itemState = vanillaState.leftHandItemState,
                itemStack = vanillaState.leftHandItemStack,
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
