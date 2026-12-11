package top.fifthlight.armorstand.mixin;

import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.fifthlight.armorstand.PlayerRenderer;
import top.fifthlight.blazerod.render.api.resource.CameraTransform;

// TODO: modify Frustum to match real camera
@Mixin(Frustum.class)
public abstract class FrustumMixin {
    // 26.3: the section culling calls this on a copy (SectionOcclusionGraph.offsetFrustum); the name and the
    // arguments are the same as 1.21.8. The empty cubeInFrustum hook of 1.21.8 (it did nothing) is not kept.
    @Inject(method = "offsetToFullyIncludeCameraCube", at = @At("HEAD"), cancellable = true)
    public void wrapCoverBoxAroundSetPosition(int boxSize, CallbackInfoReturnable<Frustum> cir) {
        var transform = PlayerRenderer.getCurrentCameraTransform();
        if (transform == null) {
            return;
        }
        if (transform instanceof CameraTransform.Orthographic) {
            cir.setReturnValue((Frustum) (Object) this);
        }
    }
}
