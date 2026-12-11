package top.fifthlight.armorstand.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.fifthlight.armorstand.PlayerRenderer;
import top.fifthlight.armorstand.config.ConfigHolder;

// 26.3: Camera was rewritten. update() computes the place and the turn once (alignWithEntity), then the
// culling frustum and the projection, and keeps them in fields that the game reads directly (the getters
// are no longer the only way in, and GameRenderer.getProjectionMatrix is gone). So the camera of the model
// is written into those fields at the same points, instead of overriding the getters as before.
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private Entity entity;

    @Shadow
    private float xRot;

    @Shadow
    private float yRot;

    @Shadow
    @Final
    private Quaternionf rotation;

    @Shadow
    @Final
    private Vector3f forwards;

    @Shadow
    @Final
    private Vector3f up;

    @Shadow
    @Final
    private Vector3f left;

    @Shadow
    private int matrixPropertiesDirty;

    @Shadow
    private float depthFar;

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    // 26.3: setup() became update() -> alignWithEntity(); getMaxZoom is called there
    @ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    public float thirdPersonDistance(float f) {
        return f * ConfigHolder.INSTANCE.getConfig().getValue().getThirdPersonDistanceScale();
    }

    // The turn and the place of the camera of the model (before: getXRot / getYRot / rotation / getPosition).
    // Written after the game has placed the camera, and before the culling frustum is made from them.
    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void useModelCameraTransform(float partialTicks, CallbackInfo ci) {
        var transform = PlayerRenderer.getCurrentCameraTransform();
        if (transform == null) {
            return;
        }
        this.rotation.set(transform.getRotationQuaternion());
        // Same as setRotation(): the directions follow the turn, and the cached view matrices are made again
        this.forwards.set(0.0F, 0.0F, -1.0F).rotate(this.rotation);
        this.up.set(0.0F, 1.0F, 0.0F).rotate(this.rotation);
        this.left.set(-1.0F, 0.0F, 0.0F).rotate(this.rotation);
        this.matrixPropertiesDirty |= 3;
        // xRot / yRot in the game's own way (degrees, yRot 0 = south, xRot + = looking down), found from the
        // forward direction. 1.21.8 gave BlazeRod's Euler angles (radians) here; the game uses these numbers
        // to decide when to count the visible sections again, and for the horizon.
        this.xRot = (float) Math.toDegrees(Math.asin(Mth.clamp(-this.forwards.y(), -1.0F, 1.0F)));
        this.yRot = (float) Math.toDegrees(Math.atan2(-this.forwards.x(), this.forwards.z()));

        var tickProgress = (double) partialTicks;
        var position = transform.getPosition();
        this.setPosition(new Vec3(
                position.x() + Mth.lerp(tickProgress, entity.xo, entity.getX()),
                position.y() + Mth.lerp(tickProgress, entity.yo, entity.getY()),
                position.z() + Mth.lerp(tickProgress, entity.zo, entity.getZ())
        ));
    }

    // The culling frustum uses the projection of the camera of the model (before: GameRendererMixin, which
    // replaced getProjectionMatrix, also for culling). Like the game's createProjectionMatrixForCulling, culling
    // keeps the usual depth (not reversed) but asks the device for the depth range.
    @ModifyArg(
            method = "update",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;prepareCullFrustum(Lorg/joml/Matrix4fc;Lorg/joml/Matrix4f;Lnet/minecraft/world/phys/Vec3;)V"),
            index = 1
    )
    private Matrix4f useModelCullingProjection(Matrix4f projectionMatrixForCulling) {
        var transform = PlayerRenderer.getCurrentCameraTransform();
        if (transform == null) {
            return projectionMatrixForCulling;
        }
        var window = minecraft.getWindow();
        var aspectRatio = (float) window.getWidth() / (float) window.getHeight();
        var zZeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        var matrix = PlayerRenderer.getCameraProjectionMatrix(transform, new Matrix4f(), aspectRatio, depthFar, zZeroToOne, false);
        return matrix != null ? matrix : projectionMatrixForCulling;
    }

    // The projection that the level is drawn with (before: GameRendererMixin.getProjectionMatrix). 26.3 draws
    // with reversed depth (near = 1, far = 0), so it is made by PlayerRenderer the same way as the game's
    // Projection, not with CameraTransform.getMatrix (that one always makes the usual depth from -1 to 1).
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void useModelProjection(CameraRenderState cameraState, DeltaTracker deltaTracker, CallbackInfo ci) {
        var transform = PlayerRenderer.getCurrentCameraTransform();
        if (transform == null) {
            return;
        }
        var window = minecraft.getWindow();
        var aspectRatio = (float) window.getWidth() / (float) window.getHeight();
        var zZeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        PlayerRenderer.getCameraProjectionMatrix(transform, cameraState.projectionMatrix, aspectRatio, depthFar, zZeroToOne, true);
    }
}
