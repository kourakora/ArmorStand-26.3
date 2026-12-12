package top.fifthlight.blazerod.render.version_1_21_8.api.render

import net.minecraft.client.renderer.SubmitNodeCollector
import top.fifthlight.blazerod.render.api.resource.RenderScene
import top.fifthlight.blazerod.render.api.resource.RenderTask
import top.fifthlight.mergetools.api.ExpectFactory

interface Renderer<R : Renderer<R, T>, T : Renderer.Type<R, T>> : AutoCloseable {
    abstract class Type<R : Renderer<R, T>, T : Type<R, T>> {
        abstract val id: String
        abstract val isAvailable: Boolean
        abstract val supportScheduling: Boolean
        abstract fun create(): R
    }

    val type: T

    // 26.3: hand the model to the game's flow (submitCustomGeometry) instead of drawing into frame buffers
    fun render(
        collector: SubmitNodeCollector,
        task: RenderTask,
        scene: RenderScene,
    )

    fun rotate()

    @ExpectFactory
    interface Factory {
        fun createVertexShaderTransform(): Renderer<*, *>
        fun createCpuTransform(): Renderer<*, *>
    }
}

interface RendererTypeHolder {
    val types: List<Renderer.Type<*, *>>

    // 26.3: the GPU path (vertex shader) came back in 引っ越し⑥. The compute shader way is not built.
    val vertexShaderTransform: Renderer.Type<*, *>
    val cpuTransform: Renderer.Type<*, *>

    @ExpectFactory
    interface Factory {
        fun of(): RendererTypeHolder
    }

    companion object : RendererTypeHolder by RendererTypeHolderFactory.of()
}

interface ScheduledRenderer<R : ScheduledRenderer<R, T>, T : Renderer.Type<R, T>> : Renderer<R, T> {
    fun schedule(task: RenderTask)

    fun executeTasks(
        collector: SubmitNodeCollector,
    )
}
