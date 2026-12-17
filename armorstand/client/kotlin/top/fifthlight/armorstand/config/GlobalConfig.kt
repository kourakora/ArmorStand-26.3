package top.fifthlight.armorstand.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import org.slf4j.LoggerFactory
import top.fifthlight.armorstand.util.GameDirectoryGetter
import top.fifthlight.blazerod.render.version_1_21_8.api.render.Renderer
import top.fifthlight.blazerod.render.version_1_21_8.api.render.RendererTypeHolder
import java.nio.file.InvalidPathException
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream

@Serializable
data class GlobalConfig(
    val model: String? = null,
    val showOtherPlayerModel: Boolean = true,
    val sendModelData: Boolean = true,
    val hidePlayerShadow: Boolean = false,
    val hidePlayerArmor: Boolean = false,
    val modelScale: Float = 1f,
    val heldItemScale: Float = 0.9f,
    val heldItemOffsetX: Float = 0f,
    val heldItemOffsetY: Float = 0f,
    val heldItemOffsetZ: Float = 0f,
    val heldItemRotX: Float = -90f,
    val heldItemRotY: Float = 0f,
    val heldItemRotZ: Float = 0f,
    val thirdPersonDistanceScale: Float = 1f,
    // VRMC 変更7: 一人称でも自分のキャラを描く（頭と髪は隠し、バニラの腕と持ち物は描かない）
    val firstPersonModel: Boolean = true,
    // VRMC 変更7b: 一人称の自分の体を、見ている向きの後ろへ下げる量（ブロック）。いつもの分と、真下を向いたときに足す分
    val firstPersonBodyBack: Float = 0.2f,
    val firstPersonBodyBackDown: Float = 0.3f,
    // 26.3: the GPU way (vertex shader) came back in 引っ越し⑥, so the default is the same as 1.21.8 again.
    // When it is not available, RendererKey.effective falls back to the CPU way.
    val renderer: RendererKey = RendererKey.VERTEX_SHADER_TRANSFORM,
    val vmcUdpPort: Int = 9000,
) {
    companion object {
        private val logger = LoggerFactory.getLogger(GlobalConfig::class.java)
    }

    // TODO: get from list, not hard coded
    // 26.3: the compute shader way is not built yet (type is null). The key stays,
    // so that a config file written by 1.21.8 ("compute") can still be read.
    @Serializable
    enum class RendererKey(
        val nameKey: String,
        val type: Renderer.Type<*, *>?,
    ) {
        @SerialName("vertex")
        VERTEX_SHADER_TRANSFORM(
            nameKey = "armorstand.renderer.vertex_shader_transform",
            type = RendererTypeHolder.vertexShaderTransform,
        ),

        @SerialName("cpu")
        CPU_TRANSFORM(
            nameKey = "armorstand.renderer.cpu_transform",
            type = RendererTypeHolder.cpuTransform,
        ),

        @SerialName("compute")
        COMPUTE_SHADER_TRANSFORM(
            nameKey = "armorstand.renderer.compute_shader_transform",
            type = null,
        ),
        ;

        // 26.3: the key that is really used. A key whose way is not built yet (or not available) falls
        // back to the CPU way. The saved value stays as it is.
        val effective: RendererKey
            get() = if (type?.isAvailable == true) this else CPU_TRANSFORM
    }

    val modelPath by lazy {
        try {
            model?.let { Path(it) }
        } catch (ex: InvalidPathException) {
            logger.warn("Bad model path", ex)
            null
        }
    }
}

object ConfigHolder {
    private val configFile = GameDirectoryGetter.configDirectory.resolve("armorstand.json")
    private val _config = MutableStateFlow(GlobalConfig())
    val config = _config.asStateFlow()

    @OptIn(ExperimentalSerializationApi::class)
    fun read() {
        runCatching {
            _config.value = configFile.inputStream().use { Json.decodeFromStream<GlobalConfig>(it) }
        }
    }

    fun update(editor: GlobalConfig.() -> GlobalConfig) {
        save(_config.updateAndGet(editor))
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun save(config: GlobalConfig) {
        configFile.parent.createDirectories()
        configFile.outputStream().use { Json.encodeToStream<GlobalConfig>(config, it) }
    }
}
