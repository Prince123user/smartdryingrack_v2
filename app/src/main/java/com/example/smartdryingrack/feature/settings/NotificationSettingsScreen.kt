package com.example.smartdryingrack.feature.settings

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
        SettingsHeading("Notification Settings", onBack)
        RackHero(RackState.EXTENDED, showPosition = false, modifier = Modifier.heightIn(min = 170.dp, max = 225.dp))
        NeonToggleRow("Phone notifications", "Alerts also appear in your local alert history", Icons.Outlined.Notifications,
            checked = alertsOn, onChange = { enabled ->
                viewModel.update { it.copy(pushNotifications = enabled) }
                if (enabled && !permitted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
        if (alertsOn && !permitted) {
            GlassCard(Modifier.fillMaxWidth(), AppColors.Warning) {
                Text("Notifications are blocked for this app.", style = MaterialTheme.typography.titleSmall, color = AppColors.Warning)
                Text("Alerts are still recorded in the app. Allow notifications in Android settings to receive them.",
                    style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open notification settings") }
            }
        }
        NeonToggleRow("Rain alerts", "Rain detected and rain or forecast retractions", Icons.Outlined.Umbrella,
            checked = settings.rainAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(rainAlerts = enabled) } })
        NeonToggleRow("Clothes-dry alerts", "Notify when the measured dryness target is reached", Icons.Outlined.DryCleaning,
            checked = settings.clothesDryAlert, onChange = { enabled -> viewModel.update { it.copy(clothesDryAlert = enabled) } })
        NeonToggleRow("Device & connection alerts", "Connection lost for over a minute, device errors and emergency stops", Icons.Outlined.Wifi,
            checked = settings.connectionAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(connectionAlerts = enabled) } })
        NeonToggleRow("Schedule alerts", "Scheduled extensions and retractions", Icons.Outlined.Schedule,
            checked = settings.scheduleAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(scheduleAlerts = enabled) } })
        NeonToggleRow("Forecast alerts", "Scheduled extension skipped because rain is likely", Icons.Outlined.Cloud,
            checked = settings.forecastAlerts, enabled = alertsOn, onChange = { enabled -> viewModel.update { it.copy(forecastAlerts = enabled) } })
        NeonToggleRow("Background monitoring", "Keeps watching the rack when the app is closed. Shows a silent ongoing notification.",
            Icons.Outlined.Sensors, checked = settings.backgroundMonitoring,
            onChange = { enabled -> viewModel.update { it.copy(backgroundMonitoring = enabled) } })
        Text("Without background monitoring, alerts and phone automation stop when Android closes the app. Rain protection in the ESP32 firmware works either way.",
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
    }
}
