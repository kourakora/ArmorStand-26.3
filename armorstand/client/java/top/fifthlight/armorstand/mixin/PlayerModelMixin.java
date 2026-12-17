package top.fifthlight.armorstand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import top.fifthlight.armorstand.PlayerRenderer;
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal;

@Mixin(LivingEntityRenderer.class)
public abstract class PlayerModelMixin {
    @Shadow
    public static int getOverlayCoords(LivingEntityRenderState state, float whiteOverlayProgress) {
        throw new AssertionError();
    }

    @Shadow
    protected abstract float getWhiteOverlayProgress(LivingEntityRenderState state);

    // 26.3: render(..., MultiBufferSource, light) became submit(..., SubmitNodeCollector, CameraRenderState),
    // and the light is in the render state (lightCoords). The place is the same: when getRenderType gives
    // null, the game does not submit its own player model.
    @WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getRenderType(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;ZZZ)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    @Nullable
    public <T extends LivingEntity, S extends LivingEntityRenderState, M extends EntityModel<? super S>>
    RenderType render(LivingEntityRenderer<T, S, M> instance,
                      S state,
                      boolean showBody,
                      boolean translucent,
                      boolean showOutline,
                      Operation<RenderType> original,
                      S livingEntityRenderState,
                      PoseStack matrixStack,
                      SubmitNodeCollector collector,
                      CameraRenderState cameraState
    ) {
        if (!(state instanceof AvatarRenderState)) {
            return original.call(instance, state, showBody, translucent, showOutline);
        }
        var uuid = ((PlayerRenderStateExtInternal) state).armorstand$getUuid();
        if (uuid == null) {
            return original.call(instance, state, showBody, translucent, showOutline);
        }
        var overlay = getOverlayCoords(state, getWhiteOverlayProgress(livingEntityRenderState));
        if (!PlayerRenderer.appendPlayer(uuid, (AvatarRenderState) state, matrixStack, collector, state.lightCoords, overlay,
                cameraState.yRot, cameraState.xRot)) {
            return original.call(instance, state, showBody, translucent, showOutline);
        }
        return null;
    }

    // VRMC 変更7: 一人称の自分は、バニラの体につく物（よろい・マント・エリトラ・頭の飾り・肩のオウム・
    // 刺さった矢など、LivingEntityRenderer の layers）を描かない。バニラの体の形のまま、カメラのまわりに出るため。
    // 三人称・ほかの人は今までどおり
    @WrapOperation(
            method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V")
    )
    private void armorstand$hideLayersInFirstPerson(RenderLayer<?, ?> layer, PoseStack poseStack, SubmitNodeCollector collector,
                                                    int lightCoords, EntityRenderState state, float yRot, float xRot,
                                                    Operation<Void> original) {
        if (state instanceof AvatarRenderState && ((PlayerRenderStateExtInternal) state).armorstand$isFirstPersonSelf()) {
            return;
        }
        original.call(layer, poseStack, collector, lightCoords, state, yRot, xRot);
    }
}
