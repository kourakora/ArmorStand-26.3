package top.fifthlight.armorstand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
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
        } else {
            return original.call(shadowPieces);
        }
    }

    // 26.3: the shouldRender part (draw yourself while the camera of the model is chosen) is moved to
    // the step for the camera of the model (4b2), together with CameraMixin.
}
