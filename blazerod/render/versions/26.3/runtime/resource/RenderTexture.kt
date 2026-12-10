package top.fifthlight.blazerod.render.version_1_21_8.runtime.resource

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.textures.GpuSampler
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.renderpearl.api.textures.GpuTextureView
import top.fifthlight.blazerod.render.common.util.refcount.AbstractRefCount
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RenderTexture(
    val texture: GpuTexture,
    val view: GpuTextureView,
    // Borrowed from RenderSystem.getSamplerCache(). Shared, so never close it here.
    val sampler: GpuSampler,
) : AbstractRefCount() {

    override fun onClosed() {
        view.close()
        texture.close()
    }

    override val typeId: String
        get() = "gpu_texture"

    companion object {
        val WHITE_RGBA_TEXTURE by lazy {
            // One white pixel (RGBA8, 4 bytes)
            val buffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply {
                putInt(0, 0xFFFFFFFFu.toInt())
            }
            RenderSystem.getDevice().let { device ->
                val texture = device.createTexture(
                    "White RGBA texture",
                    GpuTexture.USAGE_TEXTURE_BINDING or GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM,
                    1,
                    1,
                    1,
                    1
                )
                // (texture, data, mipLevel, depthOrLayer, destX, destY, width, height)
                device.createCommandEncoder().writeToTexture(texture, buffer, 0, 0, 0, 0, 1, 1)
                RenderTexture(
                    texture,
                    device.createTextureView(texture),
                    RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST),
                )
            }.apply {
                // Increase ref count to keep it from being closed
                increaseReferenceCount()
            }
        }
    }
}
