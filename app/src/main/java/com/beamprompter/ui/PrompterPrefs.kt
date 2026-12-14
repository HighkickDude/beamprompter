package com.beamprompter.ui

import android.content.Context

/** Keeps the script and rig setup between launches, so a mounted tablet comes back ready to go. */
class PrompterPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("beamprompter", Context.MODE_PRIVATE)

    fun load(defaults: TeleprompterUiState): TeleprompterUiState = defaults.copy(
        script = prefs.getString(KEY_SCRIPT, null) ?: defaults.script,
        mirrorHorizontal = prefs.getBoolean(KEY_MIRROR_H, defaults.mirrorHorizontal),
        mirrorVertical = prefs.getBoolean(KEY_MIRROR_V, defaults.mirrorVertical),
        fontSizeSp = prefs.getFloat(KEY_FONT, defaults.fontSizeSp),
        horizontalMarginDp = prefs.getFloat(KEY_MARGIN, defaults.horizontalMarginDp),
        eyeLineRatio = prefs.getFloat(KEY_EYE, defaults.eyeLineRatio),
        manualWpm = prefs.getInt(KEY_WPM, defaults.manualWpm),
        syncMode = prefs.getString(KEY_SYNC, null)
            ?.let { runCatching { SyncMode.valueOf(it) }.getOrNull() } ?: defaults.syncMode
    )

    fun save(state: TeleprompterUiState) {
        prefs.edit()
            .putString(KEY_SCRIPT, state.script)
            .putBoolean(KEY_MIRROR_H, state.mirrorHorizontal)
            .putBoolean(KEY_MIRROR_V, state.mirrorVertical)
            .putFloat(KEY_FONT, state.fontSizeSp)
            .putFloat(KEY_MARGIN, state.horizontalMarginDp)
            .putFloat(KEY_EYE, state.eyeLineRatio)
            .putInt(KEY_WPM, state.manualWpm)
            .putString(KEY_SYNC, state.syncMode.name)
            .apply()
    }

    private companion object {
        const val KEY_SCRIPT = "script"
        const val KEY_MIRROR_H = "mirror_h"
        const val KEY_MIRROR_V = "mirror_v"
        const val KEY_FONT = "font_sp"
        const val KEY_MARGIN = "margin_dp"
        const val KEY_EYE = "eye_line"
        const val KEY_WPM = "wpm"
        const val KEY_SYNC = "sync_mode"
    }
}
