package com.example.smartdryingrack.feature.settings

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.monitoring.canPostNotifications

@Composable
fun NotificationSettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var permitted by remember { mutableStateOf(canPostNotifications(context)) }
    LifecycleResumeEffect(Unit) { permitted = canPostNotifications(context); onPauseOrDispose { } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    val alertsOn = settings.pushNotifications
    ScreenColumn {
        SettingsHeading(stringResource(R.string.notification_settings_notification_settings), onBack)
        RackHero(RackState.EXTENDED, showPosition = false, modifier = Modifier.heightIn(min = 170.dp, max = 225.dp))
        NeonToggleRow(stringResource(R.string.notification_settings_phone_notifications), stringResource(R.string.notification_settings_alerts_also_appear_in_your), Icons.Outlined.Notifications,
            checked = alertsOn, onChange = { enabled ->
                viewModel.update { it.copy(pushNotifications = enabled) }
                if (enabled && !permitted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
        if (alertsOn && !permitted) {
            GlassCard(Modifier.fillMaxWidth(), AppColors.Warning) {
                Text(stringResource(R.string.notification_settings_notifications_are_blocked_for_this), style = MaterialTheme.typography.titleSmall, color = AppColors.Warning)
                Text(stringResource(R.string.notification_settings_alerts_are_still_recorded_in),
                    style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.notification_settings_open_notification_settings)) }
            }
        }
        NeonToggleRow(stringResource(R.string.notification_settings_rain_alerts), stringResource(R.string.notification_settings_rain_detected_and_rain_or), Icons.Outlined.Umbrella,
            checked = settings.rainAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(rainAlerts = enabled) } })
        NeonToggleRow(stringResource(R.string.stat_dry_alerts), stringResource(R.string.notification_settings_notify_when_the_measured_dryness), Icons.Outlined.DryCleaning,
            checked = settings.clothesDryAlert, onChange = { enabled -> viewModel.update { it.copy(clothesDryAlert = enabled) } })
        NeonToggleRow(stringResource(R.string.notification_settings_device_connection_alerts), stringResource(R.string.notification_settings_connection_lost_for_over_a), Icons.Outlined.Wifi,
            checked = settings.connectionAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(connectionAlerts = enabled) } })
        NeonToggleRow(stringResource(R.string.notification_settings_schedule_alerts), stringResource(R.string.notification_settings_scheduled_extensions_and_retractions), Icons.Outlined.Schedule,
            checked = settings.scheduleAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(scheduleAlerts = enabled) } })
        NeonToggleRow(stringResource(R.string.notification_settings_forecast_alerts), stringResource(R.string.notification_settings_scheduled_extension_skipped_because_rain), Icons.Outlined.Cloud,
            checked = settings.forecastAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(forecastAlerts = enabled) } })
        NeonToggleRow(stringResource(R.string.notification_settings_background_monitoring), stringResource(R.string.notification_settings_keeps_watching_the_rack_when),
            Icons.Outlined.Sensors, checked = settings.backgroundMonitoring,
            onChange = { enabled -> viewModel.update { it.copy(backgroundMonitoring = enabled) } })
        Text(stringResource(R.string.notification_settings_without_background_monitoring_alerts_and),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
    }
}
