package top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.Identifier
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderTexture
import java.util.IdentityHashMap

// 26.3: RenderTypes.entityTranslucent(Identifier) looks the texture up in the TextureManager by name.
// Give each RenderTexture a name, and register a holder that only borrows its texture, view and sampler.
class RenderTextureIds {
    // RenderTexture owns the GPU objects. The holder keeps one reference while registered,
    // and only gives that reference back when the TextureManager closes it.
    private class Holder(private val renderTexture: RenderTexture) : AbstractTexture() {
        private var released = false

        init {
            renderTexture.increaseReferenceCount()
            texture = renderTexture.texture
            textureView = renderTexture.view
            sampler = renderTexture.sampler
        }

        override fun releaseTextures() {
            if (released) {
                return
            }
            released = true
            texture = null
            textureView = null
            renderTexture.decreaseReferenceCount()
        }
    }

    // Names are given out from one shared place, because every renderer registers into the same
    // TextureManager: two renderers must never use the same name.
    private companion object Names {
        private var nextId = 0L

        // RenderTypes.entityTranslucent remembers one RenderType per name forever, so reuse released names
        // instead of making new ones for every loaded model.
        private val freeIds = ArrayDeque<Identifier>()

        fun take(): Identifier = freeIds.removeFirstOrNull()
            ?: Identifier.fromNamespaceAndPath("blazerod", "dynamic/texture_${nextId++}")

        fun giveBack(id: Identifier) = freeIds.addLast(id)
    }

    // Only the names this renderer registered
    private val ids = IdentityHashMap<RenderTexture, Identifier>()

    fun get(texture: RenderTexture): Identifier = ids.getOrPut(texture) {
        val id = take()
        Minecraft.getInstance().textureManager.register(id, Holder(texture))
        id
    }

    // Called once a frame, after the frame is drawn: unregister textures that only the holder still uses
    // (the model was closed). TextureManager.release closes the holder, which gives the last reference back.
    fun releaseUnused() {
        val iterator = ids.entries.iterator()
        while (iterator.hasNext()) {
            val (texture, id) = iterator.next()
            if (texture.referenceCount <= 1) {
                iterator.remove()
                Minecraft.getInstance().textureManager.release(id)
                giveBack(id)
            }
        }
    }

    fun releaseAll() {
        val textureManager = Minecraft.getInstance().textureManager
        // Only this renderer's own names: other renderers keep theirs
        for (id in ids.values) {
            textureManager.release(id)
            giveBack(id)
        }
        ids.clear()
    }
}
