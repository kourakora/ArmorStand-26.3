package top.fifthlight.armorstand.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import top.fifthlight.armorstand.PlayerRenderer;
import top.fifthlight.armorstand.config.ConfigHolder;
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal;

import java.util.List;

@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {
    // 26.3: the shadow is no longer drawn inside render(); the game collects shadow pieces in the render
    // state and submit() draws them when the list is not empty. For players (the states that got a uuid
    // from PlayerRendererMixin), the list is reported as empty when the shadow is hidden.
    @WrapOperation(
            method = "submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z")
    )
    public boolean renderShadows(List<?> shadowPieces, Operation<Boolean> original, EntityRenderState state) {
        if (!(state instanceof PlayerRenderStateExtInternal stateInternal) || stateInternal.armorstand$getUuid() == null) {
            return original.call(shadowPieces);
        }
        if (ConfigHolder.INSTANCE.getConfig().getValue().getHidePlayerShadow()) {
            return true;
        } else if (stateInternal.armorstand$isFirstPersonSelf()) {
            // VRMC 変更7: 一人称の自分の影は描かない（バニラの一人称と同じ）
            return true;
        } else {
            return original.call(shadowPieces);
        }
    }

    // While a camera of the model is in use, yourself always passes this check (the culling frustum may not
    // hold you). 26.3: shouldRender got one more argument (partialTicks). The game still checks after this that
    // the section you stand in is ready and visible (LevelExtractor.isEntityVisible), as 1.21.8 did.
    // Only when the camera is really in use (not just a number left chosen), so that it stops with the model.
    @ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
    public boolean shouldRenderer(boolean original, Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTicks) {
        if (PlayerRenderer.getCurrentCameraTransform() == null) {
            return original;
        }
        var client = Minecraft.getInstance();
        if (client.player == entity) {
            return true;
        } else {
            return original;
        }
    }
}
