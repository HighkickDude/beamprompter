package com.beamprompter.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun BeamPrompterApp(
    viewModel: AppViewModel,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val state by viewModel.ui.collectAsStateWithLifecycle()

    BeamPrompterTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            when (state.screen) {
                Screen.LIBRARY -> LibraryScreen(state, viewModel, hasMicPermission, onRequestMicPermission)
                Screen.SETTINGS -> {
                    BackHandler(onBack = viewModel::closeSettings)
                    SettingsScreen(state, viewModel)
                }
                Screen.PROMPTER -> {
                    BackHandler(onBack = viewModel::exitPrompter)
                    PrompterScreen(state, viewModel, hasMicPermission, onRequestMicPermission)
                }
            }
        }
    }
}
