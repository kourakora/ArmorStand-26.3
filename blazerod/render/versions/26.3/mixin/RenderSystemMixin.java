package top.fifthlight.blazerod.render.version_1_21_8.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.fifthlight.blazerod.render.api.event.RenderEvents;

@Mixin(RenderSystem.class)
public abstract class RenderSystemMixin {
    @Inject(method = "initRenderer", at = @At("TAIL"))
    private static void afterInitRenderer(GpuDevice device, CallbackInfo ci) {
        RenderEvents.INITIALIZE_DEVICE.getInvoker().onDeviceInitialized();
    }
}
