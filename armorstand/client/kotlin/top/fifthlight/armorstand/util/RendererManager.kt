package top.fifthlight.armorstand.util

import kotlinx.coroutines.launch
import top.fifthlight.armorstand.ArmorStand
import top.fifthlight.armorstand.config.ConfigHolder
import top.fifthlight.armorstand.config.GlobalConfig
import top.fifthlight.armorstand.state.HeldItemModelManager
import top.fifthlight.armorstand.state.ModelInstanceManager
import top.fifthlight.blazerod.render.version_1_21_8.api.render.Renderer
import top.fifthlight.blazerod.render.version_1_21_8.api.render.RendererTypeHolder
import top.fifthlight.blazerod.render.version_1_21_8.api.render.ScheduledRenderer

object RendererManager : AutoCloseable {
    init {
        ArmorStand.instance.scope.launch {
            ConfigHolder.config.collect { newConfig ->
                if (closed) {
                    return@collect
                }
                val newType = getRendererType(newConfig.renderer)
                if (newType != currentRenderer.type) {
                    changeRenderer(newType)
                }
            }
        }
    }

    private var closed = false

    private fun requireNotClosed() = check(!closed) { "RendererManager is closed" }

    // 26.3: a key whose way is not built yet (type is null, or not available) falls back to the CPU way
    // (the same rule as RendererKey.effective, which the renderer screen shows)
    private fun getRendererType(key: GlobalConfig.RendererKey): Renderer.Type<*, *> =
        key.effective.type ?: RendererTypeHolder.cpuTransform

    private fun getConfigRendererType() = getRendererType(ConfigHolder.config.value.renderer)

    private var _currentRenderer: Renderer<*, *>? = null
    private var currentRendererSupportScheduling = false
    val currentRenderer: Renderer<*, *>
        get() {
            requireNotClosed()
            return _currentRenderer ?: changeRenderer(getConfigRendererType())
        }
    val currentRendererScheduled: ScheduledRenderer<*, *>?
        get() {
            requireNotClosed()
            return if (currentRendererSupportScheduling) {
                currentRenderer as ScheduledRenderer<*, *>
            } else {
                null
            }
        }

    private fun changeRenderer(type: Renderer.Type<*, *>): Renderer<*, *> {
        requireNotClosed()
        val renderer = type.create()
        val oldRenderer = _currentRenderer
        if (oldRenderer != null) {
            ModelInstanceManager.cleanAll()
            // VRMC 変更8: 持ち物の3Dモデルも、古い描く係の入れ物なので作りなおす
            HeldItemModelManager.cleanAll()
            // Close the old renderer, so that its buffers and textures are given back
            oldRenderer.close()
        }
        _currentRenderer = renderer
        currentRendererSupportScheduling = renderer.type.supportScheduling
        return renderer
    }

    fun rotate() {
        _currentRenderer?.rotate()
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        _currentRenderer?.close()
    }
}
