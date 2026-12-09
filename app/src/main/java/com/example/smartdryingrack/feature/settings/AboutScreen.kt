package com.example.smartdryingrack.feature.settings

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import com.example.smartdryingrack.BuildConfig
import androidx.compose.ui.Modifier
import com.example.smartdryingrack.core.designsystem.*

@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenColumn {
        SettingsHeading(stringResource(R.string.about_about), onBack)
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            Text("Version ${BuildConfig.VERSION_NAME} · Wi-Fi REST", color = AppColors.Primary)
            Text(stringResource(R.string.about_monitor_your_rack_control_movement), color = AppColors.TextSecondary)
        }
        Text(stringResource(R.string.about_settings_rack_address_and_the), color = AppColors.TextSecondary)
        Text(stringResource(R.string.about_for_reliable_unattended_operation_the), color = AppColors.TextSecondary)
    }
}
