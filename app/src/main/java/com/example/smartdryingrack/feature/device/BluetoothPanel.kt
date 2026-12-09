package com.example.smartdryingrack.feature.device

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.data.hardware.ble.blePermissions
import com.example.smartdryingrack.data.hardware.ble.blePermissionsGranted
import com.example.smartdryingrack.domain.model.ConnectionState

/** Whether Bluetooth can be used right now, and how to ask for what is missing. */
class BluetoothAccess(
    val supported: Boolean,
    val permitted: Boolean,
    val enabled: Boolean,
    val requestPermission: () -> Unit,
    val requestEnable: () -> Unit
) {
    val ready get() = supported && permitted && enabled
}

@Composable
fun rememberBluetoothAccess(viewModel: BluetoothViewModel): BluetoothAccess {
    val context = LocalContext.current
    val pairing by viewModel.pairing.collectAsStateWithLifecycle()
    var permitted by remember { mutableStateOf(blePermissionsGranted(context)) }
    var enabled by remember { mutableStateOf(viewModel.enabled) }
    LifecycleResumeEffect(Unit) {
        permitted = blePermissionsGranted(context)
        enabled = viewModel.enabled
        onPauseOrDispose { }
    }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        permitted = granted.values.all { it }
        if (permitted && pairing != null) viewModel.reconnect()
    }
    val enableRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        enabled = viewModel.enabled
        if (enabled && pairing != null) viewModel.reconnect()
    }
    return BluetoothAccess(viewModel.supported, permitted, enabled,
        requestPermission = { permissionRequest.launch(blePermissions()) },
        requestEnable = { enableRequest.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) })
}

/** Bluetooth pairing and Wi-Fi setup, as shown in Device settings. */
@Composable
fun BluetoothPanel(viewModel: BluetoothViewModel = hiltViewModel()) {
    val access = rememberBluetoothAccess(viewModel)
    val pairing by viewModel.pairing.collectAsStateWithLifecycle()
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    BluetoothPairingCard(viewModel, access)
    if (pairing != null && connection == ConnectionState.ONLINE) RackWifiSetupCard(viewModel)
}

/** Bluetooth status, permission, search, pairing and forgetting the rack. */
@Composable
fun BluetoothPairingCard(viewModel: BluetoothViewModel, access: BluetoothAccess, modifier: Modifier = Modifier) {
    val pairing by viewModel.pairing.collectAsStateWithLifecycle()
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val link by viewModel.activeLink.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    var confirmForget by rememberSaveable { mutableStateOf(false) }
    val online = connection == ConnectionState.ONLINE
    val accent = when {
        online -> AppColors.Success
        connection == ConnectionState.ERROR -> AppColors.Warning
        else -> AppColors.Primary
    }

    GlassCard(modifier.fillMaxWidth(), accent) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonIcon(if (online) Icons.Outlined.BluetoothConnected else Icons.Outlined.Bluetooth, accent)
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(stringResource(R.string.bluetooth), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(when {
                    !access.supported -> stringResource(R.string.ble_unsupported)
                    pairing == null -> stringResource(R.string.ble_intro)
                    else -> "${pairing!!.name} · " + when (connection) {
                        ConnectionState.ONLINE -> stringResource(if (link == RackLink.BLUETOOTH) R.string.ble_in_use else R.string.ble_standing_by)
                        ConnectionState.CONNECTING -> stringResource(R.string.ble_connecting)
                        ConnectionState.ERROR -> stringResource(R.string.ble_out_of_range)
                        ConnectionState.OFFLINE -> stringResource(R.string.ble_not_connected)
                    }
                }, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        if (!access.supported) return@GlassCard
        message?.let {
            Text(it, color = AppColors.Warning, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
        when {
            !access.permitted -> NeonAction(stringResource(R.string.ble_allow), Icons.Outlined.Bluetooth,
                onClick = access.requestPermission, modifier = Modifier.fillMaxWidth())
            !access.enabled -> NeonAction(stringResource(R.string.ble_turn_on), Icons.Outlined.Bluetooth,
                onClick = access.requestEnable, modifier = Modifier.fillMaxWidth())
            pairing == null -> {
                OutlinedButton(onClick = viewModel::findRacks, enabled = !search.searching,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    if (search.searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (search.searching) R.string.ble_searching else if (search.found != null) R.string.ble_search_again else R.string.ble_find))
                }
                search.problem?.let { Text(it, color = AppColors.Warning, style = MaterialTheme.typography.bodySmall) }
                search.found?.let { found ->
                    if (found.isEmpty() && search.problem == null) Text(stringResource(
                        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) R.string.ble_none_found_location else R.string.ble_none_found),
                        color = AppColors.Warning, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    found.forEach { candidate ->
                        TextButton(onClick = { viewModel.pair(candidate) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.ble_pair, candidate.name), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                Text(stringResource(R.string.ble_passkey_hint),
                    color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            else -> {
                if (connection == ConnectionState.ERROR || connection == ConnectionState.OFFLINE) {
                    OutlinedButton(onClick = viewModel::reconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.ble_connect))
                    }
                }
                TextButton(onClick = { confirmForget = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.ble_forget), color = AppColors.TextSecondary)
                }
            }
        }
    }

    if (confirmForget) AlertDialog(onDismissRequest = { confirmForget = false },
        title = { Text(stringResource(R.string.ble_forget_title)) },
        text = { Text(stringResource(R.string.ble_forget_body)) },
        confirmButton = { TextButton(onClick = { confirmForget = false; viewModel.forget() }) { Text(stringResource(R.string.ble_forget_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.cancel)) } })
}

/** Sends Wi-Fi details to a paired, connected rack. */
@Composable
fun RackWifiSetupCard(viewModel: BluetoothViewModel, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val rackWifi by viewModel.rackWifi.collectAsStateWithLifecycle()
    val wifiSetup by viewModel.wifiSetup.collectAsStateWithLifecycle()
    GlassCard(modifier.fillMaxWidth()) {
        Text(stringResource(R.string.wifi_setup_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
        Text(rackWifi?.let {
            when {
                it.connected -> stringResource(R.string.wifi_connected_to, it.ssid ?: "Wi-Fi", it.ip ?: "")
                it.configured -> stringResource(R.string.wifi_joining, it.ssid ?: "Wi-Fi")
                else -> stringResource(R.string.wifi_not_set_up)
            }
        } ?: stringResource(R.string.wifi_waiting), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        var ssid by rememberSaveable { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var showPassword by remember { mutableStateOf(false) }
        val send = { focus.clearFocus(); viewModel.sendWifi(ssid.trim(), password) }
        OutlinedTextField(value = ssid, onValueChange = { ssid = it }, label = { Text(stringResource(R.string.wifi_ssid)) },
            singleLine = true, enabled = !wifiSetup.sending, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text(stringResource(R.string.wifi_password)) },
            singleLine = true, enabled = !wifiSetup.sending, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (ssid.isNotBlank()) send() }),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = stringResource(if (showPassword) R.string.hide_password else R.string.show_password))
                }
            })
        wifiSetup.message?.let {
            Text(it, color = if (wifiSetup.failed) AppColors.Warning else AppColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Spacer(Modifier.height(8.dp))
        NeonAction(stringResource(if (wifiSetup.sending) R.string.wifi_sending else R.string.wifi_send), Icons.Outlined.Wifi,
            onClick = send, enabled = ssid.isNotBlank() && !wifiSetup.sending, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.wifi_note),
            color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
}
