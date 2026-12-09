package com.example.smartdryingrack.feature.settings

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.example.smartdryingrack.BuildConfig
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.feature.device.DeviceViewModel
import com.example.smartdryingrack.domain.model.*

@Composable
fun SettingsRoute(onNavigateDevice: () -> Unit, onNavigateAutomation: () -> Unit, onNavigateNotifications: () -> Unit,
                  onNavigateAppearance: () -> Unit, onNavigateAbout: () -> Unit,
                  settingsViewModel: SettingsViewModel = hiltViewModel(), deviceViewModel: DeviceViewModel = hiltViewModel()) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val connection by deviceViewModel.connection.collectAsStateWithLifecycle()
    val rackState by deviceViewModel.rackState.collectAsStateWithLifecycle()
    SettingsScreen(settings, connection, rackState, onNavigateDevice = onNavigateDevice, onNavigateAutomation = onNavigateAutomation,
        onNavigateNotifications = onNavigateNotifications, onNavigateAppearance = onNavigateAppearance, onNavigateAbout = onNavigateAbout)
}

@Composable
fun SettingsScreen(settings: AutomationSettings = AutomationSettings(), connection: ConnectionState = ConnectionState.OFFLINE,
                   rackState: RackState = RackState.UNKNOWN,
                   firmware: String? = null, onNavigateDevice: () -> Unit, onNavigateAutomation: () -> Unit,
                   onNavigateNotifications: () -> Unit, onNavigateAppearance: () -> Unit, onNavigateAbout: () -> Unit) {
    ScreenColumn {
        com.example.smartdryingrack.core.designsystem.RackHero(
            rackState,
            showPosition = false,
            modifier = Modifier.heightIn(min = 170.dp, max = 225.dp)
        )
        SettingsSection(stringResource(R.string.settings_device))
        NeonFeatureRow(stringResource(R.string.settings_esp32_rack), settings.deviceName, Icons.Outlined.Memory, onNavigateDevice)
        DeviceConnectionCard(connection, onNavigateDevice)
        NeonFeatureRow(stringResource(R.string.settings_rain_protection), stringResource(R.string.settings_connected_sensor_protection_and_device), Icons.Outlined.Umbrella, onNavigateAutomation)
        NeonFeatureRow(stringResource(R.string.notifications), stringResource(R.string.settings_in_app_alerts_and_persistent), Icons.Outlined.Notifications, onNavigateNotifications)
        NeonFeatureRow(stringResource(R.string.settings_temperature_unit), stringResource(R.string.settings_celsius_c), Icons.Outlined.Thermostat)
        NeonFeatureRow(stringResource(R.string.appearance_settings_appearance), if (settings.darkTheme) stringResource(R.string.settings_midnight_cyan_theme) else stringResource(R.string.settings_light_theme), Icons.Outlined.Palette, onNavigateAppearance)
        NeonFeatureRow(stringResource(R.string.device_settings_device_settings), stringResource(R.string.settings_address_wi_fi_status_and), Icons.Outlined.Settings, onNavigateDevice)
        NeonFeatureRow(stringResource(R.string.automation_settings_automation), stringResource(R.string.settings_manage_rain_protection_and_sensor), Icons.Outlined.Tune, onNavigateAutomation)
        NeonFeatureRow(stringResource(R.string.notification_settings_notification_settings), stringResource(R.string.settings_customize_alerts_and_events), Icons.Outlined.Notifications, onNavigateNotifications)
        NeonFeatureRow(stringResource(R.string.settings_about_smart_drying_rack), stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), Icons.Outlined.Info, onNavigateAbout)
    }
}

@Composable
private fun SettingsSection(title: String) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary) }
