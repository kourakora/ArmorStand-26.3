package top.fifthlight.armorstand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.entity.Entity;
import top.fifthlight.armorstand.PlayerRenderer;
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal;

// VRMC (Migration 4b2): the game counts the visible sections again only when the camera turned by 2 degrees
// or more (or the section graph asks for it). The camera of the model can jump (choosing / letting go) or
// change its field of view without that, so while it is in use, and on the frame after it is let go, the
// sections are counted again every frame.
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
    @Unique
    private boolean armorstand$modelCameraLastFrame;

    @WrapOperation(
            method = "extract",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;consumeFrustumUpdate()Z")
    )
    private boolean countSectionsForModelCamera(SectionOcclusionGraph graph, Operation<Boolean> original) {
        // Always ask the game first, so its own request is used up as before
        boolean requested = original.call(graph);
        boolean inUse = PlayerRenderer.getCurrentCameraTransform() != null;
        boolean force = inUse || armorstand$modelCameraLastFrame;
        armorstand$modelCameraLastFrame = inUse;
        return requested || force;
    }

    // VRMC 変更7: 毎フレームの取り出しの初めに「一人称の自分を描いた」をもどす（描いたフレームだけバニラの腕を止めるため）
    @Inject(method = "extract", at = @At("HEAD"))
    private void armorstand$resetFirstPersonModelDrawn(DeltaTracker deltaTracker, Camera camera, float partialTicks, CallbackInfo ci) {
        PlayerRenderer.resetFirstPersonModelDrawn();
    }

    // VRMC 変更7: 本体は「カメラが体から離れていない（一人称）とき、自分は取り出さない」。
    // 一人称でも自分のキャラを描くときは、自分のところだけ「離れている」と答える（この行の isDetached は、
    // 取り出そうとしているのがカメラの体のときだけよばれる）
    @WrapOperation(
            method = "extractVisibleEntities",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z")
    )
    private boolean armorstand$drawSelfInFirstPerson(Camera camera, Operation<Boolean> original) {
        return original.call(camera) || PlayerRenderer.shouldRenderFirstPersonModel(camera.entity());
    }

    // VRMC 変更7: 取り出した state に「一人称の自分」の印をつける（頭をつぶす・体を上下に動かすのは、この印があるときだけ）
    @WrapOperation(
            method = "extractVisibleEntities",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;")
    )
    private EntityRenderState armorstand$markFirstPersonSelf(LevelExtractor extractor, Entity entity, float partialTicks,
                                                             Operation<EntityRenderState> original, Camera camera) {
        EntityRenderState state = original.call(extractor, entity, partialTicks);
        if (state instanceof PlayerRenderStateExtInternal stateInternal) {
            boolean firstPersonSelf =
                    entity == camera.entity() && !camera.isDetached() && PlayerRenderer.shouldRenderFirstPersonModel(entity);
            stateInternal.armorstand$setFirstPersonSelf(firstPersonSelf);
            if (firstPersonSelf) {
                // 体の炎（燃えているとき）は描かない。一人称では画面の炎（バニラ）が出るので、それだけにする
                state.displayFireAnimation = false;
            }
        }
        return state;
    }
}
