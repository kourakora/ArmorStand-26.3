package top.fifthlight.armorstand.state

import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.tags.EntityTypeTags
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.Pose
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal
import top.fifthlight.armorstand.util.toRadians
import top.fifthlight.armorstand.vmc.VmcMarionetteManager
import top.fifthlight.blazerod.render.api.animation.AnimationItemInstance
import top.fifthlight.blazerod.render.api.resource.ModelInstance
import top.fifthlight.blazerod.render.api.resource.RenderExpression
import top.fifthlight.blazerod.render.api.resource.RenderExpressionGroup
import top.fifthlight.blazerod.render.api.resource.RenderScene
import top.fifthlight.blazerod.model.Expression
import top.fifthlight.blazerod.model.HumanoidTag
import top.fifthlight.blazerod.model.NodeTransform
import top.fifthlight.blazerod.model.TransformId
import top.fifthlight.blazerod.model.animation.AnimationContext
import top.fifthlight.blazerod.model.animation.AnimationState
import top.fifthlight.blazerod.render.api.animation.AnimationItemPendingValues
import top.fifthlight.blazerod.render.api.animation.MaskableAnimationItemInstance
import top.fifthlight.blazerod.render.version_1_21_8.api.animation.AnimationContextsFactory
import java.util.*
import kotlin.math.PI
import kotlin.math.sin

// 26.3: the render state keeps the current swing (null when the arm is not swinging) instead of
// the 1.21.8 fields swinging and attackArm. Same meaning as 1.21.8: the swinging arm is the main arm
// for the main hand, and the other arm for the off hand.
private val AvatarRenderState.swinging: Boolean
    get() = currentSwing != null

private val AvatarRenderState.attackArm: HumanoidArm
    get() = when (currentSwing?.hand()) {
        InteractionHand.OFF_HAND -> mainArm.opposite
        else -> mainArm
    }

sealed interface ModelController {
    companion object {
        private fun RenderScene.getBone(tag: HumanoidTag) =
            humanoidTagMap[tag]?.let { node -> JointItem(nodeIndex = node.nodeIndex) }

        private fun RenderScene.getExpression(tag: Expression.Tag) =
            expressions.firstOrNull { it.tag == tag }?.let { ExpressionItem.Expression(it) }
                ?: expressionGroups.firstOrNull { it.tag == tag }?.let { ExpressionItem.Group(it) }

        private const val NANOSECONDS_PER_SECOND = 1_000_000_000L

        fun calculateBlinkProgress(
            playerUuid: UUID,
            averageBlinkInterval: Long,
            blinkDuration: Long,
            currentTime: Long,
        ): Float {
            val seed1 = playerUuid.mostSignificantBits
            val seed2 = playerUuid.leastSignificantBits
            val seed = seed1 xor seed2

            val offsetMillis = (seed % (averageBlinkInterval * 2)).coerceAtLeast(0)
            val effectiveTime = currentTime + offsetMillis
            val cycleProgress = effectiveTime % averageBlinkInterval
            return if (cycleProgress < blinkDuration) {
                val phase = (cycleProgress.toFloat() / blinkDuration.toFloat()) * Mth.PI
                sin(phase)
            } else {
                0f
            }
        }

        fun calculateBlinkProgress(
            playerUuid: UUID,
            averageBlinkInterval: Double,
            blinkDuration: Double,
            currentTime: Long,
        ) = calculateBlinkProgress(
            playerUuid,
            (averageBlinkInterval * NANOSECONDS_PER_SECOND).toLong(),
            (blinkDuration * NANOSECONDS_PER_SECOND).toLong(),
            currentTime,
        )

        var AvatarRenderState.animationPendingValues
            get() = (this as PlayerRenderStateExtInternal).`armorstand$getAnimationPendingValues`()
            set(value) = (this as PlayerRenderStateExtInternal).`armorstand$setAnimationPendingValues`(value)
    }

    fun update(
        uuid: UUID,
        player: AbstractClientPlayer,
        renderState: AvatarRenderState,
    )

    fun apply(
        uuid: UUID,
        instance: ModelInstance,
        renderState: AvatarRenderState,
        // VRMC 変更7d: 一人称の自分を描くときだけ、カメラの左右の向き（度）。ほかは null
        firstPersonViewYaw: Float?,
    )

    private class JointItem(
        private val nodeIndex: Int,
    ) {
        fun update(instance: ModelInstance, func: NodeTransform.Decomposed.() -> Unit) {
            instance.setTransformDecomposed(nodeIndex, TransformId.RELATIVE_ANIMATION, func)
        }

        fun updateAbsolute(instance: ModelInstance, func: NodeTransform.Decomposed.() -> Unit) {
            instance.setTransformDecomposed(nodeIndex, TransformId.ABSOLUTE, func)
        }
    }

    private sealed class ExpressionItem {
        abstract fun apply(instance: ModelInstance, weight: Float)

        fun RenderExpression.apply(instance: ModelInstance, weight: Float) = bindings.forEach { binding ->
            when (binding) {
                is RenderExpression.Binding.MorphTarget -> {
                    instance.setGroupWeight(binding.morphedPrimitiveIndex, binding.groupIndex, weight)
                }
            }
        }

        data class Expression(
            val expression: RenderExpression,
        ) : ExpressionItem() {
            override fun apply(instance: ModelInstance, weight: Float) = expression.apply(instance, weight)
        }

        data class Group(
            val group: RenderExpressionGroup,
        ) : ExpressionItem() {
            override fun apply(instance: ModelInstance, weight: Float) = group.items.forEach { item ->
                val expression = instance.scene.expressions[item.expressionIndex]
                expression.apply(instance, weight * item.influence)
            }
        }
    }

    class LiveUpdated private constructor(
        private val center: JointItem?,
        private val head: JointItem?,
        private val blinkExpression: ExpressionItem?,
    ) : ModelController {
        constructor(
            scene: RenderScene,
        ) : this(
            center = scene.getBone(HumanoidTag.HIPS),
            head = scene.getBone(HumanoidTag.HEAD),
            blinkExpression = scene.getExpression(Expression.Tag.BLINK),
        )

        override fun update(
            uuid: UUID,
            player: AbstractClientPlayer,
            renderState: AvatarRenderState,
        ) = Unit

        override fun apply(uuid: UUID, instance: ModelInstance, renderState: AvatarRenderState, firstPersonViewYaw: Float?) {
            val bedOrientation = renderState.bedOrientation
            val bodyYaw = if (renderState.hasPose(Pose.SLEEPING) && bedOrientation != null) {
                when (bedOrientation) {
                    Direction.SOUTH -> 0f
                    Direction.EAST -> PI.toFloat() * 0.5f
                    Direction.NORTH -> PI.toFloat()
                    Direction.WEST -> PI.toFloat() * 1.5f
                    else -> 0f
                }
            } else {
                Mth.PI - renderState.bodyRot.toRadians()
            }
            val headYaw = -renderState.yRot.toRadians()
            val headPitch = -renderState.xRot.toRadians()
            center?.update(instance) {
                rotation.rotationY(bodyYaw)
            }
            head?.update(instance) {
                rotation.rotationYXZ(headYaw, headPitch, 0f)
            }

            val blinkProgress = calculateBlinkProgress(
                playerUuid = uuid,
                averageBlinkInterval = 4.0,
                blinkDuration = 0.25,
                currentTime = System.nanoTime(),
            )
            blinkExpression?.apply(instance, blinkProgress)
        }
    }

    interface AnimatedModelController : ModelController {
        val animationState: AnimationState
    }

    class Predefined(
        context: AnimationContext,
        private val animationInstance: AnimationItemInstance,
    ) : AnimatedModelController {
        override val animationState: AnimationState = animationInstance.createState(context)

        override fun update(
            uuid: UUID,
            player: AbstractClientPlayer,
            renderState: AvatarRenderState,
        ) = AnimationContextsFactory.create().player(player).let { context ->
            animationState.updateTime(context)
            renderState.animationPendingValues = animationInstance.update(context, animationState)
        }

        override fun apply(uuid: UUID, instance: ModelInstance, renderState: AvatarRenderState, firstPersonViewYaw: Float?) {
            renderState.animationPendingValues?.let {
                animationInstance.apply(instance, it)
                renderState.animationPendingValues = null
            }
        }
    }

    class LiveSwitched private constructor(
        context: AnimationContext,
        private val animationSet: FullAnimationSet,
        private val head: JointItem?,
        private val blinkExpression: ExpressionItem?,
    ) : AnimatedModelController {
        constructor(
            context: AnimationContext,
            scene: RenderScene,
            animationSet: FullAnimationSet,
        ) : this(
            context = context,
            animationSet = animationSet,
            head = scene.getBone(HumanoidTag.HEAD),
            blinkExpression = scene.getExpression(Expression.Tag.BLINK),
        )

        sealed class PlayState {
            abstract fun getItem(set: FullAnimationSet): AnimationItemInstance
            open val loop: Boolean = true

            data object Idle : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.idle
            }

            data object Walking : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.walk
            }

            data object ElytraFly : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.elytraFly
            }

            data object Swimming : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.swim
            }

            data object Sleeping : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.sleep
            }

            data object Riding : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.ride
            }

            data object OnHorse : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.onHorse
            }

            data object OnPig : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.onPig
            }

            data object OnBoat : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.onBoat
            }

            data object Dying : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.die
                override val loop: Boolean
                    get() = false
            }

            data object Sprinting : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.sprint
            }

            data object Sneaking : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.sneak
            }

            data object SneakIdle : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.sneakIdle
            }

            data object Crawling : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.crawl
            }

            data object CrawlIdle : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.crawlIdle
            }

            data object OnClimbable : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.onClimbable
            }

            data object OnClimbableUp : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.onClimbableUp
            }

            data object OnClimbableDown : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.onClimbableDown
            }

            data object LeftArmSwinging : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.swingLeft
            }

            data object RightArmSwinging : PlayState() {
                override fun getItem(set: FullAnimationSet) = set.swingRight
            }
        }

        private data class ActionSelection(
            val item: AnimationItemInstance,
            val arm: HumanoidArm,
            // VRMC 変更7: 両腕に当てる（弓・クロスボウを引く＝引き手も動かす）
            val bothArms: Boolean = false,
        )

        private class LayeredPendingValues(
            val baseItem: AnimationItemInstance,
            val basePendingValues: AnimationItemPendingValues,
            val actionItem: AnimationItemInstance?,
            val actionPendingValues: AnimationItemPendingValues?,
            val actionArm: HumanoidArm?,
            val actionBothArms: Boolean = false,
            // VRMC 変更7d: このフレームはキャラを見ている向きへ回す（弓・クロスボウを両腕で引いている）
            val faceView: Boolean = false,
        ) : AnimationItemPendingValues

        private var playState: PlayState = PlayState.Idle
        private var item: AnimationItemInstance = playState.getItem(animationSet)
        override var animationState: AnimationState = item.createState(context)

        private var actionItem: AnimationItemInstance? = null
        private var actionAnimationState: AnimationState? = null
        private var actionArm: HumanoidArm? = null
        private var actionBothArms: Boolean = false
        private var lastUsingItem: Boolean = false
        private var lastHandSwinging: Boolean = false

        // VRMC 変更7d: キャラの左右の向き（度）を、本体の体の向きと見ている向きの間で切りかえるとき、
        // 前に描いた向きから少しずつ移す。プレイヤー本体の値（yBodyRot など）は変えない
        private var faceViewLast: Boolean = false
        private var lastDrawnBodyYaw: Float? = null
        private var bodyYawBlendFrom: Float = 0f
        private var bodyYawBlendStart: Long = 0L

        private var reset = false

        // VRMC 変更7: 終わった手のモーションが当たっていた骨（マスク）の、アニメーションの動き（RELATIVE_ANIMATION）
        // だけを次の apply でもとにもどす。全身を消す clearTransform（IK・物理も消える）は使わない
        private var actionResetPending = false
        private var actionResetArm: HumanoidArm? = null
        private var actionResetBothArms = false

        private fun markActionReset() {
            val arm = actionArm ?: return
            if (actionItem == null) {
                return
            }
            if (actionResetPending && (actionResetArm != arm || actionResetBothArms != actionBothArms)) {
                // apply の前に2回変わったとき：両方をふくむ「体＋両腕」でもどす
                actionResetBothArms = true
            } else {
                actionResetBothArms = actionBothArms
            }
            actionResetArm = arm
            actionResetPending = true
        }

        private var upperBodyMaskNodeCount: Int = -1
        private var upperBodyMaskScene: RenderScene? = null
        private var leftUpperBodyMask: BooleanArray = BooleanArray(0)
        private var rightUpperBodyMask: BooleanArray = BooleanArray(0)
        private var bothArmsUpperBodyMask: BooleanArray = BooleanArray(0)

        companion object {
            // VRMC 変更7d: 体の向きを切りかえるときに移す時間（0.15 秒）
            private const val FACE_VIEW_BLEND_NANOS = 150_000_000f

            // VRMC 変更7: 使っている間（using）、反対の腕（引き手）にもモーションを当てるアイテム
            private val bothArmsUsingItems = setOf(
                net.minecraft.resources.Identifier.withDefaultNamespace("bow"),
                net.minecraft.resources.Identifier.withDefaultNamespace("crossbow"),
            )

            private val horseEntityTypes = listOf(
                EntityTypes.HORSE,
                EntityTypes.DONKEY,
                EntityTypes.MULE,
                EntityTypes.LLAMA,
                EntityTypes.SKELETON_HORSE,
                EntityTypes.ZOMBIE_HORSE,
            )
        }

        private fun HumanoidArm.toHandSide() = when (this) {
            HumanoidArm.LEFT -> AnimationSet.ItemActiveKey.HandSide.LEFT
            HumanoidArm.RIGHT -> AnimationSet.ItemActiveKey.HandSide.RIGHT
        }

        private fun getItemActiveAnimation(
            itemId: net.minecraft.resources.Identifier,
            arm: HumanoidArm,
            actionType: AnimationSet.ItemActiveKey.ActionType,
        ): AnimationItemInstance? {
            val key = AnimationSet.ItemActiveKey(
                itemName = itemId,
                hand = arm.toHandSide(),
                actionType = actionType,
            )
            return animationSet.itemActive[key]
        }

        private fun getSwingingHand(mainArm: HumanoidArm, arm: HumanoidArm): InteractionHand = if (arm == mainArm) {
            InteractionHand.MAIN_HAND
        } else {
            InteractionHand.OFF_HAND
        }

        private fun getActionSelection(
            player: AbstractClientPlayer,
            renderState: AvatarRenderState,
        ): ActionSelection? {
            if (player.isDeadOrDying) {
                return null
            }

            if (player.isUsingItem) {
                val usedArm = when (player.usedItemHand) {
                    InteractionHand.MAIN_HAND -> renderState.mainArm
                    InteractionHand.OFF_HAND -> if (renderState.mainArm == HumanoidArm.RIGHT) HumanoidArm.LEFT else HumanoidArm.RIGHT
                    else -> renderState.mainArm
                }
                val stack = player.getItemInHand(player.usedItemHand)
                val itemId = BuiltInRegistries.ITEM.getKey(stack.item)
                val itemActive = getItemActiveAnimation(
                    itemId = itemId,
                    arm = usedArm,
                    actionType = AnimationSet.ItemActiveKey.ActionType.USING,
                ) ?: return null
                return ActionSelection(item = itemActive, arm = usedArm, bothArms = itemId in bothArmsUsingItems)
            }

            if (renderState.swinging) {
                return when (renderState.attackArm) {
                    HumanoidArm.LEFT -> {
                        val stack = player.getItemInHand(getSwingingHand(renderState.mainArm, HumanoidArm.LEFT))
                        val itemId = BuiltInRegistries.ITEM.getKey(stack.item)
                        val itemActive = getItemActiveAnimation(
                            itemId = itemId,
                            arm = HumanoidArm.LEFT,
                            actionType = AnimationSet.ItemActiveKey.ActionType.SWINGING,
                        )
                        ActionSelection(item = itemActive ?: animationSet.swingLeft, arm = HumanoidArm.LEFT)
                    }

                    HumanoidArm.RIGHT -> {
                        val stack = player.getItemInHand(getSwingingHand(renderState.mainArm, HumanoidArm.RIGHT))
                        val itemId = BuiltInRegistries.ITEM.getKey(stack.item)
                        val itemActive = getItemActiveAnimation(
                            itemId = itemId,
                            arm = HumanoidArm.RIGHT,
                            actionType = AnimationSet.ItemActiveKey.ActionType.SWINGING,
                        )
                        ActionSelection(item = itemActive ?: animationSet.swingRight, arm = HumanoidArm.RIGHT)
                    }
                }
            }

            return null
        }

        private fun ensureUpperBodyMasks(scene: RenderScene) {
            val nodeCount = scene.nodes.size
            if (upperBodyMaskScene === scene && upperBodyMaskNodeCount == nodeCount) {
                return
            }
            upperBodyMaskScene = scene
            upperBodyMaskNodeCount = nodeCount

            fun BooleanArray.enable(tag: HumanoidTag) {
                scene.humanoidTagMap[tag]?.let { node ->
                    val idx = node.nodeIndex
                    if (idx in indices) {
                        this[idx] = true
                    }
                }
            }

            fun BooleanArray.enableAll(tags: Array<HumanoidTag>) {
                for (tag in tags) {
                    enable(tag)
                }
            }

            val torsoTags = arrayOf(
                HumanoidTag.SPINE,
                HumanoidTag.CHEST,
                HumanoidTag.UPPER_CHEST,
                HumanoidTag.NECK,
                HumanoidTag.HEAD,
            )

            val leftArmTags = arrayOf(
                HumanoidTag.LEFT_SHOULDER,
                HumanoidTag.LEFT_UPPER_ARM,
                HumanoidTag.LEFT_LOWER_ARM,
                HumanoidTag.LEFT_HAND,
                HumanoidTag.LEFT_THUMB_METACARPAL,
                HumanoidTag.LEFT_THUMB_PROXIMAL,
                HumanoidTag.LEFT_THUMB_DISTAL,
                HumanoidTag.LEFT_INDEX_PROXIMAL,
                HumanoidTag.LEFT_INDEX_INTERMEDIATE,
                HumanoidTag.LEFT_INDEX_DISTAL,
                HumanoidTag.LEFT_MIDDLE_PROXIMAL,
                HumanoidTag.LEFT_MIDDLE_INTERMEDIATE,
                HumanoidTag.LEFT_MIDDLE_DISTAL,
                HumanoidTag.LEFT_RING_PROXIMAL,
                HumanoidTag.LEFT_RING_INTERMEDIATE,
                HumanoidTag.LEFT_RING_DISTAL,
                HumanoidTag.LEFT_LITTLE_PROXIMAL,
                HumanoidTag.LEFT_LITTLE_INTERMEDIATE,
                HumanoidTag.LEFT_LITTLE_DISTAL,
            )

            val rightArmTags = arrayOf(
                HumanoidTag.RIGHT_SHOULDER,
                HumanoidTag.RIGHT_UPPER_ARM,
                HumanoidTag.RIGHT_LOWER_ARM,
                HumanoidTag.RIGHT_HAND,
                HumanoidTag.RIGHT_THUMB_METACARPAL,
                HumanoidTag.RIGHT_THUMB_PROXIMAL,
                HumanoidTag.RIGHT_THUMB_DISTAL,
                HumanoidTag.RIGHT_INDEX_PROXIMAL,
                HumanoidTag.RIGHT_INDEX_INTERMEDIATE,
                HumanoidTag.RIGHT_INDEX_DISTAL,
                HumanoidTag.RIGHT_MIDDLE_PROXIMAL,
                HumanoidTag.RIGHT_MIDDLE_INTERMEDIATE,
                HumanoidTag.RIGHT_MIDDLE_DISTAL,
                HumanoidTag.RIGHT_RING_PROXIMAL,
                HumanoidTag.RIGHT_RING_INTERMEDIATE,
                HumanoidTag.RIGHT_RING_DISTAL,
                HumanoidTag.RIGHT_LITTLE_PROXIMAL,
                HumanoidTag.RIGHT_LITTLE_INTERMEDIATE,
                HumanoidTag.RIGHT_LITTLE_DISTAL,
            )

            leftUpperBodyMask = BooleanArray(nodeCount)
            rightUpperBodyMask = BooleanArray(nodeCount)
            bothArmsUpperBodyMask = BooleanArray(nodeCount)
            leftUpperBodyMask.enableAll(torsoTags)
            rightUpperBodyMask.enableAll(torsoTags)
            bothArmsUpperBodyMask.enableAll(torsoTags)
            leftUpperBodyMask.enableAll(leftArmTags)
            rightUpperBodyMask.enableAll(rightArmTags)
            bothArmsUpperBodyMask.enableAll(leftArmTags)
            bothArmsUpperBodyMask.enableAll(rightArmTags)
        }

        private fun getBaseState(
            player: AbstractClientPlayer,
            renderState: AvatarRenderState,
        ): PlayState {
            val vehicleType = player.vehicle?.type
            return when {
                player.isDeadOrDying -> PlayState.Dying

                vehicleType in horseEntityTypes -> PlayState.OnHorse
                vehicleType == EntityTypes.PIG -> PlayState.OnPig
                vehicleType?.builtInRegistryHolder()?.`is`(EntityTypeTags.BOAT) == true -> PlayState.OnBoat
                vehicleType != null -> PlayState.Riding

                renderState.pose == Pose.SLEEPING -> PlayState.Sleeping
                renderState.pose == Pose.FALL_FLYING -> PlayState.ElytraFly
                player.isSwimming -> PlayState.Swimming
                renderState.pose == Pose.SWIMMING -> if (renderState.walkAnimationSpeed > .01) {
                    PlayState.Crawling
                } else {
                    PlayState.CrawlIdle
                }

                player.onClimbable() -> when {
                    player.deltaMovement.y > 0.1 -> PlayState.OnClimbableUp
                    player.deltaMovement.y < -0.1 -> PlayState.OnClimbableDown
                    player.isShiftKeyDown -> PlayState.OnClimbable
                    else -> PlayState.Idle
                }

                renderState.pose == Pose.CROUCHING -> if (renderState.walkAnimationSpeed > .01) {
                    PlayState.Sneaking
                } else {
                    PlayState.SneakIdle
                }

                player.isSprinting -> PlayState.Sprinting

                renderState.walkAnimationSpeed > .01 -> PlayState.Walking
                else -> PlayState.Idle
            }
        }

        override fun update(
            uuid: UUID,
            player: AbstractClientPlayer,
            renderState: AvatarRenderState,
        ): Unit = AnimationContextsFactory.create().player(player).let { context ->
            val newState = getBaseState(player, renderState)
            if (newState != playState) {
                this.playState = newState
            }
            val newItem = newState.getItem(animationSet)
            if (newItem != item) {
                item = newItem
                animationState = newItem.createState(context)
                reset = true
            }
            animationState.updateTime(context)
            val basePending = item.update(context, animationState)

            val actionSelection = getActionSelection(player, renderState)
            if (actionSelection == null) {
                // VRMC 変更7: 手のモーション（弓など）が終わったら、そのモーションが当たっていた骨（引き手の手首など）の
                // アニメーションの動きだけをもとにもどす。ふだんのモーション（idle など）が手首にキーを持たないと、
                // 弓を引いた形のまま残るため
                markActionReset()
                actionItem = null
                actionAnimationState = null
                actionArm = null
                actionBothArms = false
                lastUsingItem = player.isUsingItem
                lastHandSwinging = renderState.swinging
                renderState.animationPendingValues = LayeredPendingValues(
                    baseItem = item,
                    basePendingValues = basePending,
                    actionItem = null,
                    actionPendingValues = null,
                    actionArm = null,
                )
                return@let
            }

            val needRestartByEdge = (player.isUsingItem && !lastUsingItem) || (renderState.swinging && !lastHandSwinging)

            if (needRestartByEdge || actionSelection.item != actionItem || actionSelection.arm != actionArm) {
                // VRMC 変更7: 別の手のモーションに変わるとき（弓→盾など）も、前のモーションが当たっていた骨をもとにもどす
                if (actionSelection.item != actionItem || actionSelection.arm != actionArm) {
                    markActionReset()
                }
                actionItem = actionSelection.item
                actionAnimationState = actionSelection.item.createState(context)
                actionArm = actionSelection.arm
                actionBothArms = actionSelection.bothArms
            }

            val currentActionItem = actionItem
            val currentActionAnimationState = actionAnimationState
            val currentActionArm = actionArm
            if (currentActionItem == null || currentActionAnimationState == null || currentActionArm == null) {
                lastUsingItem = player.isUsingItem
                lastHandSwinging = renderState.swinging
                renderState.animationPendingValues = LayeredPendingValues(
                    baseItem = item,
                    basePendingValues = basePending,
                    actionItem = null,
                    actionPendingValues = null,
                    actionArm = null,
                )
                return@let
            }

            currentActionAnimationState.updateTime(context)
            val actionPending = currentActionItem.update(context, currentActionAnimationState)
            renderState.animationPendingValues = LayeredPendingValues(
                baseItem = item,
                basePendingValues = basePending,
                actionItem = currentActionItem,
                actionPendingValues = actionPending,
                actionArm = currentActionArm,
                actionBothArms = actionBothArms,
                // VRMC 変更7d: 乗っているとき（体の向きは乗り物が決める）・さかさま（名前が Dinnerbone など）・
                // エリトラで飛ぶ・泳ぐ・激流のトライデントで回るとき（体が進む向きに倒れる）は回さない
                faceView = actionBothArms && !player.isPassenger && !renderState.isUpsideDown &&
                    !player.isFallFlying && !player.isVisuallySwimming && !player.isAutoSpinAttack,
            )

            lastUsingItem = player.isUsingItem
            lastHandSwinging = renderState.swinging
        }

        override fun apply(uuid: UUID, instance: ModelInstance, renderState: AvatarRenderState, firstPersonViewYaw: Float?) {
            if (reset) {
                instance.clearTransform()
                reset = false
            }
            if (actionResetPending) {
                ensureUpperBodyMasks(instance.scene)
                val resetMask = if (actionResetBothArms) {
                    bothArmsUpperBodyMask
                } else if (actionResetArm == HumanoidArm.LEFT) {
                    leftUpperBodyMask
                } else {
                    rightUpperBodyMask
                }
                for (nodeIndex in resetMask.indices) {
                    if (resetMask[nodeIndex]) {
                        instance.setTransformDecomposed(nodeIndex, TransformId.RELATIVE_ANIMATION) {
                            translation.set(0f)
                            rotation.identity()
                            scale.set(1f)
                        }
                    }
                }
                actionResetPending = false
            }
            val pending = renderState.animationPendingValues
            // VRMC 変更7d: 下で animationPendingValues を空にする前に取っておく
            val faceView = (pending as? LayeredPendingValues)?.faceView ?: false
            when (pending) {
                is LayeredPendingValues -> {
                    pending.baseItem.apply(instance, pending.basePendingValues)
                    if (pending.actionItem != null && pending.actionPendingValues != null && pending.actionArm != null) {
                        ensureUpperBodyMasks(instance.scene)
                        val mask = if (pending.actionBothArms) {
                            bothArmsUpperBodyMask
                        } else if (pending.actionArm == HumanoidArm.LEFT) {
                            leftUpperBodyMask
                        } else {
                            rightUpperBodyMask
                        }
                        val maskable = pending.actionItem as? MaskableAnimationItemInstance
                        if (maskable != null) {
                            maskable.applyMasked(instance, pending.actionPendingValues, mask)
                        } else {
                            pending.actionItem.apply(instance, pending.actionPendingValues)
                        }
                    }
                    renderState.animationPendingValues = null
                }

                null -> Unit

                else -> {
                    item.apply(instance, pending)
                    renderState.animationPendingValues = null
                }
            }

            // VRMC 変更7d: 弓・クロスボウを両腕で引いている間は、キャラ（と手の持ち物）を見ている向きへ回す。
            // ArmorStand はキャラを体の向き（bodyRot）で回し、頭の骨だけを見ている向きにする。本体の体は、止まっていると
            // 頭が50°をこえて回るまで回らず、横歩きでは歩く向きを向くので、体に付いた弓が見ている向きからずれる
            // （バニラの腕は頭の向きを足すのでずれない）。見ている向きは、一人称の自分ならカメラの向き（マウスにすぐ合う）、
            // ほかは頭の向き（bodyRot + yRot）。描く向きだけを変え、renderState とプレイヤー本体の値は変えない
            // （バニラのよろい・マントなどは今までどおり本体の体の向き）。切りかえ（引きはじめ・放したあと）は 0.15 秒で移す
            val vanillaBodyYaw = renderState.bodyRot
            val viewYaw = firstPersonViewYaw ?: (renderState.bodyRot + renderState.yRot)
            val targetBodyYaw = if (faceView) viewYaw else vanillaBodyYaw
            val now = System.nanoTime()
            if (faceView != faceViewLast) {
                faceViewLast = faceView
                val previousDrawn = lastDrawnBodyYaw
                bodyYawBlendFrom = if (previousDrawn != null) Mth.wrapDegrees(previousDrawn - targetBodyYaw) else 0f
                bodyYawBlendStart = now
            }
            val blendProgress = ((now - bodyYawBlendStart).toFloat() / FACE_VIEW_BLEND_NANOS).coerceIn(0f, 1f)
            val blendRemain = 1f - blendProgress * blendProgress * (3f - 2f * blendProgress)
            val drawnBodyYaw: Float
            val drawnHeadYaw: Float
            if (!faceView && blendRemain <= 0f) {
                // ふだん（引いていない・移し終わった）は、今までと同じ値をそのまま使う
                drawnBodyYaw = vanillaBodyYaw
                drawnHeadYaw = renderState.yRot
            } else {
                drawnBodyYaw = targetBodyYaw + bodyYawBlendFrom * blendRemain
                drawnHeadYaw = Mth.wrapDegrees(renderState.bodyRot + renderState.yRot - drawnBodyYaw)
            }
            lastDrawnBodyYaw = drawnBodyYaw

            val bedOrientation = renderState.bedOrientation
            val bodyYaw = if (renderState.hasPose(Pose.SLEEPING) && bedOrientation != null) {
                when (bedOrientation) {
                    Direction.SOUTH -> 0f
                    Direction.EAST -> PI.toFloat() * 0.5f
                    Direction.NORTH -> PI.toFloat()
                    Direction.WEST -> PI.toFloat() * 1.5f
                    else -> 0f
                }
            } else {
                Mth.PI - drawnBodyYaw.toRadians()
            }

            val headYaw = -drawnHeadYaw.toRadians()
            val headPitch = -renderState.xRot.toRadians()
            instance.setTransformDecomposed(instance.scene.rootNode.nodeIndex, TransformId.RELATIVE_ANIMATION) {
                rotation.rotationY(bodyYaw)
            }
            head?.update(instance) {
                rotation.rotationYXZ(headYaw, headPitch, 0f)
            }

            val blinkProgress = calculateBlinkProgress(
                playerUuid = uuid,
                averageBlinkInterval = 4.0,
                blinkDuration = 0.25,
                currentTime = System.nanoTime(),
            )
            blinkExpression?.apply(instance, blinkProgress)
        }
    }

    class Vmc(
        private val scene: RenderScene,
    ) : ModelController {
        private val bones = mutableMapOf<HumanoidTag, Optional<JointItem>>()
        private val expressions = mutableMapOf<Expression.Tag, Optional<ExpressionItem>>()

        override fun update(uuid: UUID, player: AbstractClientPlayer, renderState: AvatarRenderState) = Unit

        override fun apply(uuid: UUID, instance: ModelInstance, renderState: AvatarRenderState, firstPersonViewYaw: Float?) {
            val state = VmcMarionetteManager.getState() ?: return
            state.rootTransform?.let {
                instance.setTransformDecomposed(scene.rootNode.nodeIndex, TransformId.ABSOLUTE) {
                    translation.set(it.position)
                    rotation.set(it.rotation)
                }
            }
            state.boneTransforms.forEach { (bone, value) ->
                val item = bones.getOrPut(bone) { Optional.ofNullable(scene.getBone(bone)) }
                item.ifPresent {
                    it.updateAbsolute(instance) {
                        translation.set(value.position)
                        rotation.set(value.rotation)
                    }
                }
            }
            state.blendShapes.forEach { (tag, value) ->
                val item = expressions.getOrPut(tag) { Optional.ofNullable(scene.getExpression(tag)) }
                item.ifPresent {
                    it.apply(instance, value)
                }
            }
        }
    }
}
