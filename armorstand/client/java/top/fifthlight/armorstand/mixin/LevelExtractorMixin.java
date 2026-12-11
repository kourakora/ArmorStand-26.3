package top.fifthlight.armorstand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import top.fifthlight.armorstand.PlayerRenderer;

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
}
