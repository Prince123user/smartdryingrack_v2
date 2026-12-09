package com.example.smartdryingrack.feature.settings

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*

@Composable
fun AppearanceSettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    ScreenColumn {
        SettingsHeading(stringResource(R.string.appearance_settings_appearance), onBack)
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.appearance_settings_midnight_cyan), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.appearance_settings_dark_navy_surfaces_luminous_cyan), color = AppColors.TextSecondary)
            FuturisticToggle(stringResource(R.string.appearance_settings_dark_theme), settings.darkTheme) { dark -> viewModel.update { it.copy(darkTheme = dark) } }
        }
    }
}
