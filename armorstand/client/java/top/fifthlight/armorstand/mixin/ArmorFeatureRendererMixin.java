package top.fifthlight.armorstand.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.fifthlight.armorstand.config.ConfigHolder;
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal;

@Mixin(HumanoidArmorLayer.class)
public class ArmorFeatureRendererMixin {
    // 26.3: render(..., MultiBufferSource, ...) became submit(..., SubmitNodeCollector, ...)
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V", at = @At("HEAD"), cancellable = true)
    public void disableRendering(PoseStack poseStack, SubmitNodeCollector collector, int light, HumanoidRenderState state, float limbAngle, float limbDistance, CallbackInfo ci) {
        // 26.3: mannequins also use AvatarRenderState and this layer. Keep them as the game draws them
        // (an AvatarRenderState without a player uuid). Other mobs stay as before.
        if (state instanceof AvatarRenderState && ((PlayerRenderStateExtInternal) state).armorstand$getUuid() == null) {
            return;
        }
        if (ConfigHolder.INSTANCE.getConfig().getValue().getHidePlayerArmor()) {
            ci.cancel();
        }
    }
}
