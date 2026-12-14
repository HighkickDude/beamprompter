package com.beamprompter.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState
    data class Available(val build: AppBuild) : UpdateState
    data class Downloading(val build: AppBuild, val progress: Float) : UpdateState
    data class ReadyToInstall(val build: AppBuild, val apk: File) : UpdateState
    data class Installing(val build: AppBuild) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Finds newer builds on the repository's Releases page, downloads only the app (the speech model is
 * stored separately and kept), and installs it with Android's package installer.
 */
class AppUpdater(
    private val context: Context,
    private val github: GitHubReleases,
    val currentBuild: Int
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    var lastCheckedAt = 0L
        private set

    private val updatesDir = File(context.cacheDir, "updates")

    init {
        // Leftovers of an update that has been installed.
        updatesDir.listFiles()?.forEach { f ->
            val n = Regex("build-(\\d+)").find(f.name)?.groupValues?.get(1)?.toIntOrNull()
            if (n == null || n <= currentBuild) f.delete()
        }
    }

    suspend fun check(): UpdateState = withContext(Dispatchers.IO) {
        val busy = _state.value
        if (busy is UpdateState.Downloading || busy is UpdateState.Installing) return@withContext busy
        _state.value = UpdateState.Checking
        val result = runCatching {
            val latest = GitHubReleases.latestBuild(github.listReleases())
            lastCheckedAt = System.currentTimeMillis()
            when {
                latest == null || latest.number <= currentBuild -> UpdateState.UpToDate(lastCheckedAt)
                else -> {
                    val file = apkFile(latest)
                    if (file.exists() && file.length() == latest.apk.size) UpdateState.ReadyToInstall(latest, file)
                    else UpdateState.Available(latest)
                }
            }
        }.getOrElse { UpdateState.Failed(it.message ?: "Couldn't check for updates.") }
        _state.value = result
        result
    }

    suspend fun download(build: AppBuild): UpdateState = withContext(Dispatchers.IO) {
        _state.value = UpdateState.Downloading(build, 0f)
        val file = apkFile(build)
        val ctx = currentCoroutineContext()
        val result = runCatching {
            github.download(build.apk, file, isActive = { ctx.isActive }) { done, total ->
                _state.value = UpdateState.Downloading(build, if (total > 0) done.toFloat() / total else 0f)
            }
            UpdateState.ReadyToInstall(build, file)
        }.getOrElse { UpdateState.Failed(it.message ?: "Update download failed.") }
        _state.value = result
        result
    }

    /** Whether the user has let BeamPrompter install apps (Settings → Install unknown apps). */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Hands the APK to Android. On Android 12+ an app updating itself installs without a prompt;
     * otherwise Android shows its usual "Update this app?" dialog. The app restarts afterwards.
     */
    suspend fun install(ready: UpdateState.ReadyToInstall) = withContext(Dispatchers.IO) {
        _state.value = UpdateState.Installing(ready.build)
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(ready.apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, ready.apk.length()).use { out ->
                    ready.apk.inputStream().use { it.copyTo(out, 1 shl 20) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val callback = PendingIntent.getBroadcast(
                    context, sessionId, Intent(context, InstallResultReceiver::class.java), flags
                )
                session.commit(callback.intentSender)
            }
        }.onFailure {
            _state.value = UpdateState.Failed("Couldn't start the install: ${it.message}")
        }
    }

    /** Called by [InstallResultReceiver] when Android reports that the install didn't go through. */
    fun onInstallFailed(message: String) {
        // The downloaded APK is kept, so "Check" finds it again without downloading.
        _state.value = UpdateState.Failed(message)
    }

    private fun apkFile(build: AppBuild) = File(updatesDir, "BeamPrompter-build-${build.number}.apk")

    companion object {
        /** Set by the app so the receiver can report back. */
        @Volatile var instance: AppUpdater? = null
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android wants the user to confirm: show its install dialog.
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { confirm ->
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the new version replaces this process
            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val message = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Update cancelled."
                    PackageInstaller.STATUS_FAILURE_CONFLICT,
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Android couldn't update over this install (it was signed differently). Uninstall BeamPrompter once and install the new APK from the Releases page."
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage for the update."
                    else -> "Update failed${detail?.let { ": $it" } ?: "."}"
                }
                AppUpdater.instance?.onInstallFailed(message)
            }
        }
    }
}
