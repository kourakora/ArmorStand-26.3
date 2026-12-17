package top.fifthlight.armorstand.mixin;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import top.fifthlight.armorstand.extension.internal.PlayerRenderStateExtInternal;
import top.fifthlight.blazerod.render.api.animation.AnimationItemPendingValues;

import java.util.UUID;

// 26.3: PlayerRenderState became AvatarRenderState (players and mannequins)
@Mixin(AvatarRenderState.class)
public abstract class PlayerEntityRenderStateMixin implements PlayerRenderStateExtInternal {
    @Unique
    private UUID armorstand$uuid;

    @Unique
    private AnimationItemPendingValues armorstand$animationPendingValues;

    @Unique
    private boolean armorstand$firstPersonSelf;

    @Override
    public void armorstand$setFirstPersonSelf(boolean firstPersonSelf) {
        this.armorstand$firstPersonSelf = firstPersonSelf;
    }

    @Override
    public boolean armorstand$isFirstPersonSelf() {
        return armorstand$firstPersonSelf;
    }

    @Override
    public void armorstand$setUuid(UUID uuid) {
        this.armorstand$uuid = uuid;
    }

    @Override
    public UUID armorstand$getUuid() {
        return armorstand$uuid;
    }

    @Override
    public void armorstand$setAnimationPendingValues(AnimationItemPendingValues pendingValues) {
        this.armorstand$animationPendingValues = pendingValues;
    }

    @Override
    @Nullable
    public AnimationItemPendingValues armorstand$getAnimationPendingValues() {
        return armorstand$animationPendingValues;
    }
}
