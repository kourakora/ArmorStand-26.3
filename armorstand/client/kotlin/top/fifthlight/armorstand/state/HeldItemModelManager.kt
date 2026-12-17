package top.fifthlight.armorstand.state

import com.mojang.logging.LogUtils
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import top.fifthlight.armorstand.ArmorStand
import top.fifthlight.armorstand.manage.ModelManagerHolder
import top.fifthlight.blazerod.model.formats.ModelFileLoaders
import top.fifthlight.blazerod.render.api.loader.ModelLoaderFactory
import top.fifthlight.blazerod.render.api.resource.ModelInstance
import top.fifthlight.blazerod.render.api.resource.ModelInstanceFactory
import top.fifthlight.blazerod.render.api.resource.RenderScene
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.inputStream

// VRMC 変更8: 持ち物の3Dモデル。models\items\<名前空間>\<名前>.glb（.gltf も可）があれば、
// その持ち物をキャラの手に持たせるとき、マイクラの持ち物の絵の代わりにこの3Dモデルを描く。
// 名前は持ち物の item_model（ふつうは持ち物の id。例 minecraft:golden_spear → items\minecraft\golden_spear.glb、
// 名前に / があればフォルダ。例 vrmc:props/homa → items\vrmc\props\homa.glb）。
// 同じ名前の .json（rotation・translation・scale）があれば、手の中の向き・場所・大きさを合わせる。
// モデルは動かない（骨・モーション・物理は使わない）。PMX・VRM は物理・IK を持つので受けつけない。
// 1 ゲーム内の単位＝1 ブロック（glTF の 1m）。読みこんだモデルと .json は、ゲームを起動しなおすか
// 描き方（レンダラー）を切りかえるまで読みなおさない。
object HeldItemModelManager {
    private val LOGGER = LogUtils.getLogger()
    private val extensions = listOf("glb", "gltf")
    // 無かった持ち物は、この時間がたったらもう一度ファイルを探す（遊んでいる間に置いても出るように）
    private const val MISSING_RETRY_NS = 5L * 1_000_000_000L
    // 読みこみに失敗したファイルは、30 秒たったらもう一度読む（こわれたファイルを毎秒読みなおさないように）
    private const val FAILED_RETRY_NS = 30L * 1_000_000_000L

    private val itemsDir: Path
        get() = ModelManagerHolder.modelDir.resolve("items")
    private val scope
        get() = ArmorStand.instance.scope

    // 手の中で合わせる量。rotation は度（X→Y→Z の順、マイクラのリソースパックの display と同じ）、
    // translation はブロック、scale は倍率。左手では本体の持ち物と同じく、translation の x と rotation の y・z を反対にする
    // （場所と向きだけ。モデルの形は左右反転しない＝左右対称でないモデルは、左手でも同じ形のまま）
    @Serializable
    data class Transform(
        val rotation: List<Float> = listOf(0f, 0f, 0f),
        val translation: List<Float> = listOf(0f, 0f, 0f),
        val scale: Float = 1f,
    )

    private class LoadedScene(
        val scene: RenderScene,
        val transform: Transform,
    )

    class Model(
        val scene: RenderScene,
        val instance: ModelInstance,
        val transform: Transform,
    )

    private sealed class Entry {
        class Loading(val deferred: Deferred<LoadedScene?>) : Entry()
        class Missing(val time: Long, val retryNs: Long = MISSING_RETRY_NS) : Entry()
        class Ready(val model: Model) : Entry()
    }

    private val entries = mutableMapOf<Identifier, Entry>()

    // 描き方を切りかえたときに、まだ読みこみ中だったもの。終わったら（描くスレッドで）シーンを返す。
    // 読みこみは途中で止めない（止めると、できたシーンを受けとる所がなくなるため）
    private val orphans = mutableListOf<Deferred<LoadedScene?>>()

    fun keyOf(stack: ItemStack): Identifier =
        stack.get(DataComponents.ITEM_MODEL) ?: BuiltInRegistries.ITEM.getKey(stack.item)

    private fun findFile(key: Identifier): Path? {
        val dir = itemsDir.toAbsolutePath().normalize()
        // 名前空間をフォルダに、名前の / もフォルダにする（vrmc:props/homa と vrmc:props.homa が同じファイルにならない）
        val base = dir.resolve(key.namespace).resolve(key.path).normalize()
        // 名前に .. があっても items の外は見ない
        if (!base.startsWith(dir) || base == dir) {
            return null
        }
        return extensions.asSequence()
            .map { base.resolveSibling(base.fileName.toString() + "." + it) }
            .firstOrNull { Files.isRegularFile(it) }
    }

    // 読みこみが終わった Deferred から結果を受けとる。失敗・止まったときは null
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun takeCompleted(deferred: Deferred<LoadedScene?>): LoadedScene? =
        runCatching { deferred.getCompleted() }.getOrNull()

    // 描き方を切りかえる前に読みこみ中だったものが終わっていたら、シーンを返す
    private fun releaseOrphans() {
        if (orphans.isEmpty()) {
            return
        }
        orphans.removeAll { deferred ->
            if (deferred.isCompleted) {
                takeCompleted(deferred)?.scene?.decreaseReferenceCount()
                true
            } else {
                false
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun readTransform(modelPath: Path): Transform {
        val name = modelPath.fileName.toString().substringBeforeLast('.') + ".json"
        val path = modelPath.resolveSibling(name)
        if (!Files.isRegularFile(path)) {
            return Transform()
        }
        return try {
            path.inputStream().use { Json { ignoreUnknownKeys = true }.decodeFromStream<Transform>(it) }
        } catch (ex: Exception) {
            LOGGER.warn("Bad held item model transform: {}", path, ex)
            Transform()
        }
    }

    private suspend fun load(path: Path): LoadedScene? = try {
        val result = ModelFileLoaders.probeAndLoad(path)
        val model = result?.model
        if (model == null) {
            LOGGER.warn("Held item model has no model: {}", path)
            null
        } else {
            val scene = ModelLoaderFactory.create().loadModel(model)
            if (scene == null) {
                LOGGER.warn("Held item model contains no scene: {}", path)
                null
            } else {
                scene.increaseReferenceCount()
                LoadedScene(scene, readTransform(path))
            }
        }
    } catch (ex: Exception) {
        LOGGER.warn("Held item model load failed: {}", path, ex)
        null
    }

    // 描くとき（描くスレッド）に呼ぶ。読みこみ中・無いときは null（いつもの持ち物の絵を描く）
    fun get(stack: ItemStack): Model? {
        releaseOrphans()
        if (stack.isEmpty) {
            return null
        }
        val key = keyOf(stack)
        val now = System.nanoTime()
        when (val entry = entries[key]) {
            is Entry.Ready -> return entry.model
            is Entry.Missing -> if (now - entry.time < entry.retryNs) return null
            is Entry.Loading -> {
                if (!entry.deferred.isCompleted) {
                    return null
                }
                // ここだけで受けとる（描くスレッド）。失敗したら、いつもの持ち物の絵にして、あとでもう一度探す
                val loaded = takeCompleted(entry.deferred)
                if (loaded == null) {
                    entries[key] = Entry.Missing(now, FAILED_RETRY_NS)
                    return null
                }
                // ModelInstanceManager と同じく、入れ物（ModelInstance）は描くスレッドで作る
                val instance = try {
                    ModelInstanceFactory.of(loaded.scene)
                } catch (ex: Exception) {
                    LOGGER.warn("Held item model instance failed for {}", key, ex)
                    loaded.scene.decreaseReferenceCount()
                    entries[key] = Entry.Missing(now, FAILED_RETRY_NS)
                    return null
                }
                instance.increaseReferenceCount()
                // シーンの参照は Model が持ったまま（cleanAll で返す。ModelInstanceManager のキャッシュと同じ持ち方）
                val model = Model(loaded.scene, instance, loaded.transform)
                entries[key] = Entry.Ready(model)
                LOGGER.info("Loaded held item model for {}", key)
                return model
            }

            null -> Unit
        }
        val path = findFile(key)
        if (path == null) {
            entries[key] = Entry.Missing(now)
            return null
        }
        entries[key] = Entry.Loading(scope.async(Dispatchers.Default, start = CoroutineStart.DEFAULT) { load(path) })
        return null
    }

    // 描く係を取りかえるとき（RendererManager、描くスレッド）。次に持ったときに読みなおす
    fun cleanAll() {
        entries.values.forEach { entry ->
            when (entry) {
                is Entry.Ready -> {
                    entry.model.instance.decreaseReferenceCount()
                    entry.model.scene.decreaseReferenceCount()
                }
                // 終わっていなければ orphans へ。終わったときに releaseOrphans が返す
                is Entry.Loading -> orphans.add(entry.deferred)

                is Entry.Missing -> Unit
            }
        }
        entries.clear()
        releaseOrphans()
    }
}
