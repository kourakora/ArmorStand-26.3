package top.fifthlight.armorstand.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import top.fifthlight.armorstand.PlayerRenderer;

// VRMC 変更7: 一人称で自分のキャラを描いたフレームは、バニラの腕と持ち物（画面の右下・左下）を描かない。
// 持ち物は、キャラの手に持たせたもの（PlayerRenderer.renderHeldItem）だけが見える。
// F1（HUD を隠す）のときは、本体がここまで来ない（バニラの腕は消える）が、キャラの体と持ち物は世界の一部なので見えたまま
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @WrapOperation(
            method = "renderItemInHand",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;submitHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;)V")
    )
    private void armorstand$hideVanillaHands(FirstPersonHandsAndItemsRenderer renderer, float partialTicks, PoseStack poseStack,
                                             SubmitNodeCollector collector, PlayerRenderState playerState,
                                             FirstPersonHandsAndItemsRenderState handsState, Operation<Void> original) {
        // このフレームで一人称の自分のキャラを本当に描いたときだけ（読みこみ中・区画の準備ができていない・
        // 手の骨が無いモデルなどでは、今までどおりバニラの腕と持ち物を描く）
        if (PlayerRenderer.isFirstPersonModelDrawn()) {
            return;
        }
        original.call(renderer, partialTicks, poseStack, collector, playerState, handsState);
    }
}
