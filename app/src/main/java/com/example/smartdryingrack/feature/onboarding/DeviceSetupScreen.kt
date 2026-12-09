package com.example.smartdryingrack.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.feature.device.*

/** The steps of first-time setup, in order. */
enum class SetupStep(val label: Int) {
    BLUETOOTH(R.string.setup_step_bluetooth),
    PAIR(R.string.setup_step_pair),
    WIFI(R.string.setup_step_wifi),
    DONE(R.string.setup_step_done)
}

/**
 * Guided first-time setup: allow Bluetooth, pair with the passkey, optionally send Wi-Fi, done.
 * A rack already on the network can instead be reached by its Wi-Fi address.
 */
@Composable
fun DeviceSetupScreen(
    onFinishSetup: () -> Unit,
    onBack: () -> Unit = {},
    bluetooth: BluetoothViewModel = hiltViewModel(),
    device: DeviceViewModel = hiltViewModel()
) {
    val access = rememberBluetoothAccess(bluetooth)
    val pairing by bluetooth.pairing.collectAsStateWithLifecycle()
    val bleConnection by bluetooth.connection.collectAsStateWithLifecycle()
    val rackWifi by bluetooth.rackWifi.collectAsStateWithLifecycle()
    val wifiSetup by bluetooth.wifiSetup.collectAsStateWithLifecycle()
    val wifiConnection by device.connection.collectAsStateWithLifecycle()
    val paired = pairing != null && bleConnection == ConnectionState.ONLINE

    var step by rememberSaveable { mutableStateOf(SetupStep.BLUETOOTH) }
    var byAddress by rememberSaveable { mutableStateOf(false) }

    // Move forward on its own once a step is complete; never move backwards on its own.
    LaunchedEffect(access.ready, paired, wifiSetup, wifiConnection) {
        if (step == SetupStep.BLUETOOTH && access.ready) step = SetupStep.PAIR
        if (step == SetupStep.PAIR && paired) step = SetupStep.WIFI
        if (step == SetupStep.WIFI && !wifiSetup.sending && wifiSetup.message != null && !wifiSetup.failed) step = SetupStep.DONE
        if (byAddress && wifiConnection == ConnectionState.ONLINE) step = SetupStep.DONE
    }
    val goBack = {
        when (step) {
            SetupStep.BLUETOOTH -> onBack()
            SetupStep.DONE -> step = if (paired) SetupStep.WIFI else SetupStep.PAIR
            else -> step = SetupStep.entries[step.ordinal - 1]
        }
    }
    BackHandler(onBack = goBack)

    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = goBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back),
                    tint = AppColors.TextPrimary)
            }
            Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary, modifier = Modifier.semantics { heading() })
        }
        SetupProgress(step)

        AnimatedContent(step, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) }, label = "setup-step") { current ->
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.Gap)) {
                when (current) {
                    SetupStep.BLUETOOTH -> {
                        StepHeading(R.string.setup_bluetooth_heading, R.string.setup_bluetooth_body)
                        when {
                            !access.supported -> Text(stringResource(R.string.setup_bluetooth_unsupported), color = AppColors.Warning,
                                style = MaterialTheme.typography.bodyMedium)
                            !access.permitted -> NeonAction(stringResource(R.string.ble_allow), Icons.Outlined.Bluetooth,
                                access.requestPermission, modifier = Modifier.fillMaxWidth())
                            !access.enabled -> NeonAction(stringResource(R.string.ble_turn_on), Icons.Outlined.Bluetooth,
                                access.requestEnable, modifier = Modifier.fillMaxWidth())
                            else -> {
                                StatusLine(Icons.Outlined.CheckCircle, stringResource(R.string.setup_bluetooth_ready), AppColors.Success)
                                NeonAction(stringResource(R.string.continue_label), Icons.AutoMirrored.Outlined.ArrowForward,
                                    { step = SetupStep.PAIR }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    SetupStep.PAIR -> {
                        StepHeading(R.string.setup_pair_heading, R.string.setup_pair_body)
                        BluetoothPairingCard(bluetooth, access)
                        if (paired) NeonAction(stringResource(R.string.continue_label), Icons.AutoMirrored.Outlined.ArrowForward,
                            { step = SetupStep.WIFI }, modifier = Modifier.fillMaxWidth())
                    }
                    SetupStep.WIFI -> {
                        StepHeading(R.string.setup_wifi_heading, R.string.setup_wifi_body)
                        if (paired) RackWifiSetupCard(bluetooth)
                        else StatusLine(Icons.Outlined.BluetoothDisabled, stringResource(R.string.setup_wifi_lost), AppColors.Warning)
                        if (rackWifi?.connected == true) NeonAction(stringResource(R.string.continue_label), Icons.AutoMirrored.Outlined.ArrowForward,
                            { step = SetupStep.DONE }, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = { step = SetupStep.DONE }, enabled = !wifiSetup.sending,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.setup_wifi_skip)) }
                    }
                    SetupStep.DONE -> SetupDone(
                        bluetoothStatus = pairing?.let { p ->
                            p.name + " · " + stringResource(if (bleConnection == ConnectionState.ONLINE) R.string.ble_standing_by else R.string.ble_not_connected)
                        } ?: stringResource(R.string.ble_not_connected),
                        wifiStatus = rackWifi?.takeIf { it.connected }?.let { stringResource(R.string.wifi_connected_to, it.ssid ?: "Wi-Fi", it.ip ?: "") }
                            ?: if (wifiConnection == ConnectionState.ONLINE) stringResource(R.string.connection_wifi)
                            else stringResource(R.string.setup_done_wifi_none),
                        onFinish = onFinishSetup)
                }
            }
        }

        if (step != SetupStep.DONE) {
            HorizontalDivider(color = AppColors.Border)
            TextButton(onClick = { byAddress = !byAddress }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(if (byAddress) R.string.setup_by_address_hide else R.string.setup_by_address))
            }
            if (byAddress) DeviceConnectionPanel(device, includeBluetooth = false)
            TextButton(onClick = onFinishSetup, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.setup_later), color = AppColors.TextSecondary)
            }
            Text(stringResource(R.string.setup_later_note), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
    }
}

@Composable
private fun SetupProgress(step: SetupStep) {
    val total = SetupStep.entries.size
    Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(R.string.setup_step, step.ordinal + 1, total, stringResource(step.label)),
            style = MaterialTheme.typography.labelLarge, color = AppColors.Primary)
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(progress = { (step.ordinal + 1f) / total }, modifier = Modifier.fillMaxWidth(),
            color = AppColors.Primary, trackColor = AppColors.Border)
    }
}

@Composable
private fun StepHeading(title: Int, body: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        color = AppColors.TextPrimary, modifier = Modifier.semantics { heading() })
    Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
}

@Composable
private fun StatusLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = color)
        Text(text, color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SetupDone(bluetoothStatus: String, wifiStatus: String, onFinish: () -> Unit) {
    StatusLine(Icons.Outlined.CheckCircle, stringResource(R.string.setup_done_heading), AppColors.Success)
    GlassCard(Modifier.fillMaxWidth(), AppColors.Success) {
        Text(stringResource(R.string.setup_done_bluetooth, bluetoothStatus), color = AppColors.TextPrimary)
        Text(stringResource(R.string.setup_done_wifi, wifiStatus), color = AppColors.TextPrimary)
    }
    NeonFeatureRow(stringResource(R.string.setup_works_bluetooth_title), stringResource(R.string.setup_works_bluetooth), Icons.Outlined.Bluetooth)
    NeonFeatureRow(stringResource(R.string.setup_works_wifi_title), stringResource(R.string.setup_works_wifi), Icons.Outlined.Wifi)
    NeonAction(stringResource(R.string.setup_open_home), Icons.AutoMirrored.Outlined.ArrowForward, onFinish, modifier = Modifier.fillMaxWidth())
}
