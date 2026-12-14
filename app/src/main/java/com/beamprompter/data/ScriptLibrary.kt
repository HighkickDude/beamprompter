package com.beamprompter.data

import com.beamprompter.engine.VoiceSyncAligner

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Project(val id: String, val name: String, val createdAt: Long)

data class Script(
    val id: String,
    val projectId: String,
    val title: String,
    val body: String,
    val updatedAt: Long
) {
    /** The title, or the script's first line when it has none. */
    val displayTitle: String
        get() = title.ifBlank { body.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(60) ?: "Untitled" }

    /** Words to speak; [bracketed cues] don't count. */
    val wordCount: Int
        get() = VoiceSyncAligner.tokenize(body).size
}

data class Library(val projects: List<Project>, val scripts: List<Script>) {
    fun project(id: String?): Project? = projects.firstOrNull { it.id == id }
    fun script(id: String?): Script? = scripts.firstOrNull { it.id == id }
    fun scriptsIn(projectId: String?): List<Script> =
        scripts.filter { it.projectId == projectId }.sortedByDescending { it.updatedAt }
    fun countIn(projectId: String): Int = scripts.count { it.projectId == projectId }
}

/** JSON form of the library, kept separate so it can be unit tested. */
object LibraryJson {
    fun encode(library: Library): String = JSONObject().apply {
        put("version", 1)
        put("projects", JSONArray().apply {
            library.projects.forEach { p ->
                put(JSONObject().put("id", p.id).put("name", p.name).put("createdAt", p.createdAt))
            }
        })
        put("scripts", JSONArray().apply {
            library.scripts.forEach { s ->
                put(
                    JSONObject()
                        .put("id", s.id).put("projectId", s.projectId).put("title", s.title)
                        .put("body", s.body).put("updatedAt", s.updatedAt)
                )
            }
        })
    }.toString()

    fun decode(json: String): Library {
        val root = JSONObject(json)
        val projectsJson = root.optJSONArray("projects") ?: JSONArray()
        val scriptsJson = root.optJSONArray("scripts") ?: JSONArray()
        val projects = (0 until projectsJson.length()).map { i ->
            val o = projectsJson.getJSONObject(i)
            Project(o.getString("id"), o.optString("name", "Project"), o.optLong("createdAt"))
        }
        val scripts = (0 until scriptsJson.length()).map { i ->
            val o = scriptsJson.getJSONObject(i)
            Script(
                id = o.getString("id"),
                projectId = o.getString("projectId"),
                title = o.optString("title", ""),
                body = o.optString("body", ""),
                updatedAt = o.optLong("updatedAt")
            )
        }
        return Library(projects, scripts)
    }
}

/**
 * Projects and their scripts, kept in one JSON file in the app's private storage.
 * Edits update memory at once and are written to disk shortly after (and on [flush]).
 */
class ScriptLibrary(private val file: File, private val scope: CoroutineScope) {

    private val _library = MutableStateFlow(load())
    val library: StateFlow<Library> = _library.asStateFlow()

    private var saveJob: Job? = null

    private fun load(): Library {
        val loaded = runCatching { if (file.exists()) LibraryJson.decode(file.readText()) else null }.getOrNull()
        if (loaded != null && loaded.projects.isNotEmpty()) return loaded

        val now = System.currentTimeMillis()
        val project = Project(newId(), "My Scripts", now)
        val welcome = Script(newId(), project.id, "Welcome", WELCOME_SCRIPT, now)
        return Library(listOf(project), listOf(welcome)).also { write(it) }
    }

    fun createProject(name: String): Project {
        val project = Project(newId(), name.trim().ifBlank { "New project" }, System.currentTimeMillis())
        change { it.copy(projects = it.projects + project) }
        return project
    }

    fun renameProject(id: String, name: String) = change { lib ->
        lib.copy(projects = lib.projects.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })
    }

    /** Deletes a project with all of its scripts. The last project can't be deleted. */
    fun deleteProject(id: String) = change { lib ->
        if (lib.projects.size <= 1) lib
        else lib.copy(projects = lib.projects.filterNot { it.id == id }, scripts = lib.scripts.filterNot { it.projectId == id })
    }

    fun createScript(projectId: String, title: String = "", body: String = ""): Script {
        val script = Script(newId(), projectId, title, body, System.currentTimeMillis())
        change { it.copy(scripts = it.scripts + script) }
        return script
    }

    fun updateScript(id: String, title: String? = null, body: String? = null) = change { lib ->
        lib.copy(scripts = lib.scripts.map {
            if (it.id != id) it
            else it.copy(title = title ?: it.title, body = body ?: it.body, updatedAt = System.currentTimeMillis())
        })
    }

    fun duplicateScript(id: String): Script? {
        val source = _library.value.script(id) ?: return null
        val copy = source.copy(id = newId(), title = "${source.displayTitle} (copy)", updatedAt = System.currentTimeMillis())
        change { it.copy(scripts = it.scripts + copy) }
        return copy
    }

    fun moveScript(id: String, projectId: String) = change { lib ->
        lib.copy(scripts = lib.scripts.map { if (it.id == id) it.copy(projectId = projectId) else it })
    }

    fun deleteScript(id: String) = change { lib -> lib.copy(scripts = lib.scripts.filterNot { it.id == id }) }

    /** Writes pending changes now (before the app is stopped or updated). */
    fun flush() {
        saveJob?.cancel()
        write(_library.value)
    }

    private fun change(transform: (Library) -> Library) {
        _library.update(transform)
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(500)
            write(_library.value)
        }
    }

    @Synchronized
    private fun write(library: Library) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(LibraryJson.encode(library))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private fun newId() = UUID.randomUUID().toString()

    companion object {
        val WELCOME_SCRIPT = """
Welcome back to the studio. Today we are testing our new offline voice-synced teleprompter running right on the Galaxy Tab S8 Plus.

Because the speech recognition model runs completely offline on the tablet's processor, there is no internet latency and zero cloud subscription required.

If you pause to catch your breath, or go off-script for a moment to add a quick side note, the prompter simply waits for you. The moment you pick back up on the script, the text glides smoothly back into sync with your eye line.
""".trimIndent()
    }
}
