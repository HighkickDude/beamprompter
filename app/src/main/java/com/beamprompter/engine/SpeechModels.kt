package com.beamprompter.engine

import android.content.Context
import com.beamprompter.update.GitHubException
import com.beamprompter.update.GitHubReleases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import java.util.Properties

data class ModelSpec(
    val id: String,
    val label: String,
    val summary: String,
    /** sherpa-onnx model type; empty lets sherpa-onnx read it from the model (NeMo models). */
    val modelType: String,
    val approxSizeMb: Int
)

object ModelCatalog {
    val all = listOf(
        ModelSpec(
            id = "nemotron-en-0.6b-160ms",
            label = "Nemotron 0.6B",
            summary = "NVIDIA's streaming model. Most accurate on natural speech; needs a fast tablet.",
            modelType = "",
            approxSizeMb = 640
        ),
        ModelSpec(
            id = "zipformer-en-fp32",
            label = "Zipformer",
            summary = "Lighter and faster. Trained on audiobooks, so less accurate on casual speech.",
            modelType = "zipformer2",
            approxSizeMb = 290
        )
    )
    val default = all.first()
    fun byId(id: String?): ModelSpec = all.firstOrNull { it.id == id } ?: default

    /** The four files every model release has, under these names. */
    val FILES = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
}

/** Where a loadable model lives: inside the APK (local builds) or downloaded to app storage. */
sealed interface ModelLocation {
    val label: String
    val modelType: String

    data class Bundled(override val label: String, override val modelType: String) : ModelLocation
    data class Downloaded(val spec: ModelSpec, val dir: File) : ModelLocation {
        override val label get() = spec.label
        override val modelType get() = spec.modelType
    }
}

sealed interface ModelState {
    data object NotInstalled : ModelState
    data class Downloading(val progress: Float, val doneMb: Int, val totalMb: Int) : ModelState
    data object Installed : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Downloads speech models once from the repository's model-<id> releases into app storage, so app
 * updates stay small. A model put inside the APK by a local build (assets/model) is used as is.
 */
class SpeechModels(private val context: Context, private val github: GitHubReleases) {

    private val root = File(context.filesDir, "models")

    private val _states = MutableStateFlow(ModelCatalog.all.associate { it.id to stateOnDisk(it) })
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    /** A model bundled into the APK by a local build, if any. */
    val bundled: ModelLocation.Bundled? by lazy {
        runCatching {
            val props = Properties().apply { context.assets.open("model/model.properties").use { load(it) } }
            ModelLocation.Bundled(props.getProperty("label", "Bundled model"), props.getProperty("modelType", ""))
        }.getOrNull()
    }

    fun dirFor(spec: ModelSpec) = File(root, spec.id)

    fun isInstalled(spec: ModelSpec) = File(dirFor(spec), ".complete").exists()

    /** The model to load for [activeId]: the downloaded one, else a bundled one, else null. */
    fun locate(activeId: String): ModelLocation? {
        val spec = ModelCatalog.byId(activeId)
        if (isInstalled(spec)) return ModelLocation.Downloaded(spec, dirFor(spec))
        return bundled
    }

    suspend fun download(spec: ModelSpec): Result<Unit> = withContext(Dispatchers.IO) {
        val ctx = currentCoroutineContext()
        setState(spec, ModelState.Downloading(0f, 0, spec.approxSizeMb))
        runCatching {
            val release = github.releaseByTag("model-${spec.id}")
            val assets = ModelCatalog.FILES.map { name ->
                release.assets.firstOrNull { it.name == name }
                    ?: throw GitHubException("The model release is missing $name. Has the build finished publishing it?")
            }
            val total = assets.sumOf { it.size }
            val dir = dirFor(spec).apply { mkdirs() }
            var finished = 0L
            for (asset in assets) {
                val part = File(dir, "${asset.name}.part")
                val target = File(dir, asset.name)
                if (target.exists() && target.length() == asset.size) {
                    finished += asset.size
                    continue
                }
                github.download(asset, part, isActive = { ctx.isActive }) { done, _ ->
                    val all = finished + done
                    setState(
                        spec,
                        ModelState.Downloading(all.toFloat() / total, (all / 1_000_000).toInt(), (total / 1_000_000).toInt())
                    )
                }
                if (!part.renameTo(target)) throw GitHubException("Couldn't save ${asset.name}.")
                finished += asset.size
            }
            File(dir, ".complete").writeText(release.tag)
            setState(spec, ModelState.Installed)
        }.onFailure { err ->
            val message = if (err is CancellationException) "Paused. Tap Retry to resume where it stopped."
            else err.message ?: "Download failed"
            setState(spec, ModelState.Failed(message))
        }
    }

    fun delete(spec: ModelSpec) {
        dirFor(spec).deleteRecursively()
        setState(spec, ModelState.NotInstalled)
    }

    private fun stateOnDisk(spec: ModelSpec): ModelState =
        if (File(File(root, spec.id), ".complete").exists()) ModelState.Installed else ModelState.NotInstalled

    private fun setState(spec: ModelSpec, state: ModelState) = _states.update { it + (spec.id to state) }
}
