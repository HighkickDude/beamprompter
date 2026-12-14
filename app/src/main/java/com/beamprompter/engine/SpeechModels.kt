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
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import java.util.Properties

enum class ModelTier(val title: String, val detail: String) {
    LIGHT("Light", "Small downloads that run on almost any phone."),
    BALANCED("Balanced", "Mid-range phones and tablets."),
    HEAVY("Heavy", "Most accurate. Needs a fast tablet or a flagship phone.")
}

data class LanguageOption(val code: String, val label: String)

data class ModelSpec(
    val id: String,
    val label: String,
    val languages: String,
    val tier: ModelTier,
    val summary: String,
    /** sherpa-onnx model type; empty lets sherpa-onnx read it from the model (NeMo models). */
    val modelType: String,
    val approxSizeMb: Int,
    /** For models that take a language hint (Nemotron 3.5). The first option is automatic detection. */
    val languageOptions: List<LanguageOption> = emptyList()
)

/** The speech models on offer, read from assets/models.json (shared with scripts/fetch-model.sh). */
object ModelCatalog {
    /** Used when no model was ever chosen; the first builds downloaded this one without asking. */
    const val LEGACY_DEFAULT_ID = "nemotron-en-0.6b-160ms"

    @Volatile
    var all: List<ModelSpec> = emptyList()
        private set

    fun load(context: Context) {
        if (all.isNotEmpty()) return
        all = parse(context.assets.open("models.json").bufferedReader().use { it.readText() })
    }

    fun parse(json: String): List<ModelSpec> {
        val arr = JSONObject(json).getJSONArray("models")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val langs = o.optJSONArray("languageOptions")
            ModelSpec(
                id = o.getString("id"),
                label = o.getString("label"),
                languages = o.optString("languages"),
                tier = ModelTier.valueOf(o.getString("tier").uppercase()),
                summary = o.optString("summary"),
                modelType = o.optString("modelType"),
                approxSizeMb = o.optInt("sizeMb"),
                languageOptions = if (langs == null) emptyList() else (0 until langs.length()).map { j ->
                    val pair = langs.getJSONArray(j)
                    LanguageOption(pair.getString(0), pair.getString(1))
                }
            )
        }
    }

    fun find(id: String?): ModelSpec? = all.firstOrNull { it.id == id }

    /** The chosen model, or the one early builds used when nothing was chosen. */
    fun byId(id: String?): ModelSpec = find(id) ?: find(LEGACY_DEFAULT_ID) ?: all.first()

    /** The four files every model release has, under these names. */
    val FILES = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
}

/** Where a loadable model lives: inside the APK (local builds) or downloaded to app storage. */
sealed interface ModelLocation {
    val label: String
    val modelType: String

    val spec: ModelSpec?

    data class Bundled(override val label: String, override val modelType: String) : ModelLocation {
        override val spec: ModelSpec? get() = null
    }
    data class Downloaded(override val spec: ModelSpec, val dir: File) : ModelLocation {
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

    /** Disk space the downloaded models take, in MB. */
    fun installedSizeMb(spec: ModelSpec): Int =
        ((dirFor(spec).listFiles()?.sumOf { it.length() } ?: 0L) / 1_000_000).toInt()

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
