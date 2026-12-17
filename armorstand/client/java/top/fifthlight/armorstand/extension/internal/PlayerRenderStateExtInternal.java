package top.fifthlight.armorstand.extension.internal;

import org.jetbrains.annotations.Nullable;
import top.fifthlight.blazerod.render.api.animation.AnimationItemPendingValues;

import java.util.UUID;

public interface PlayerRenderStateExtInternal {
    void armorstand$setUuid(UUID uuid);

    UUID armorstand$getUuid();

    void armorstand$setAnimationPendingValues(AnimationItemPendingValues pendingValues);

    @Nullable
    AnimationItemPendingValues armorstand$getAnimationPendingValues();

    // VRMC 変更7: 世界を描くときに、一人称（カメラが体から離れていない）の自分として取り出された state か
    void armorstand$setFirstPersonSelf(boolean firstPersonSelf);

    boolean armorstand$isFirstPersonSelf();
}
