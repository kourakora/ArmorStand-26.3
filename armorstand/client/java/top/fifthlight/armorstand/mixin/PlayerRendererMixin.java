package top.fifthlight.armorstand.mixin;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal;

// 26.3: PlayerRenderer became AvatarRenderer (it also draws mannequins, so only players are handled here).
// The game makes a new render state for every entity every frame, so the state is read at the end of
// extractRenderState (TAIL), after the game has filled it. In 1.21.8 one state was reused, and HEAD saw
// the values of the previous frame.
@Mixin(AvatarRenderer.class)
public class PlayerRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
    public void onUpdateRenderState(Avatar entity, AvatarRenderState state, float tickProgress, CallbackInfo ci) {
        if (!(entity instanceof AbstractClientPlayer player)) {
            return;
        }
        var stateInternal = ((PlayerRenderStateExtInternal) state);
        stateInternal.armorstand$setUuid(player.getUUID());
        top.fifthlight.armorstand.PlayerRenderer.updatePlayer(player, state);
    }
}
