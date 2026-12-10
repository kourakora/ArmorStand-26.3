package top.fifthlight.armorstand.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import top.fifthlight.armorstand.config.ConfigHolder;

// 26.3: Camera was rewritten (it keeps its own rotation, matrices and projection, and
// GameRenderer.getProjectionMatrix is gone). Only the third person distance is kept here. Using the
// camera of the model (getXRot/getYRot/rotation/getPosition, and FrustumMixin / GameRendererMixin) is
// moved to its own step (see the migration note 4b).
@Mixin(Camera.class)
public class CameraMixin {
    // 26.3: setup() became update() -> alignWithEntity(); getMaxZoom is called there
    @ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    public float thirdPersonDistance(float f) {
        return f * ConfigHolder.INSTANCE.getConfig().getValue().getThirdPersonDistanceScale();
    }
}
