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
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.data.hardware.ble.blePermissions
import com.example.smartdryingrack.data.hardware.ble.blePermissionsGranted
import com.example.smartdryingrack.domain.model.ConnectionState

@Composable
fun BluetoothPanel(viewModel: BluetoothViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val pairing by viewModel.pairing.collectAsStateWithLifecycle()
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val rackWifi by viewModel.rackWifi.collectAsStateWithLifecycle()
    val link by viewModel.activeLink.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val wifiSetup by viewModel.wifiSetup.collectAsStateWithLifecycle()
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
    val online = connection == ConnectionState.ONLINE
    val accent = when {
        online -> AppColors.Success
        connection == ConnectionState.ERROR -> AppColors.Warning
        else -> AppColors.Primary
    }

    GlassCard(Modifier.fillMaxWidth(), accent) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonIcon(if (online) Icons.Outlined.BluetoothConnected else Icons.Outlined.Bluetooth, accent)
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text("Bluetooth", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(when {
                    !viewModel.supported -> "This phone has no Bluetooth LE"
                    pairing == null -> "Control the rack nearby without Wi-Fi, and set up its Wi-Fi"
                    else -> "${pairing!!.name} · " + when (connection) {
                        ConnectionState.ONLINE -> if (link == RackLink.BLUETOOTH) "connected · in use while Wi-Fi is down" else "connected · standing by"
                        ConnectionState.CONNECTING -> "connecting…"
                        ConnectionState.ERROR -> "out of range · retrying"
                        ConnectionState.OFFLINE -> "not connected"
                    }
                }, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        if (!viewModel.supported) return@GlassCard
        message?.let {
            Text(it, color = AppColors.Warning, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
        when {
            !permitted -> NeonAction("Allow Bluetooth access", Icons.Outlined.Bluetooth,
                onClick = { permissionRequest.launch(blePermissions()) }, modifier = Modifier.fillMaxWidth())
            !enabled -> NeonAction("Turn on Bluetooth", Icons.Outlined.Bluetooth,
                onClick = { enableRequest.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }, modifier = Modifier.fillMaxWidth())
            pairing == null -> {
                OutlinedButton(onClick = viewModel::findRacks, enabled = !search.searching,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    if (search.searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp)); Text(if (search.searching) "Searching nearby…" else "Find racks nearby")
                }
                search.problem?.let { Text(it, color = AppColors.Warning, style = MaterialTheme.typography.bodySmall) }
                search.found?.let { found ->
                    if (found.isEmpty() && search.problem == null) Text("No rack found. Stay within a few metres of a powered rack running Bluetooth firmware" +
                        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) ", and turn on Location." else ".",
                        color = AppColors.Warning, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    found.forEach { candidate ->
                        TextButton(onClick = { viewModel.pair(candidate) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Pair ${candidate.name}", modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                Text("Android will ask for the rack's 6-digit Bluetooth passkey. It is printed on the Arduino Serial Monitor (115200 baud) when the rack starts: ‘Bluetooth pairing passkey: …’.",
                    color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            else -> {
                if (connection == ConnectionState.ERROR || connection == ConnectionState.OFFLINE) {
                    OutlinedButton(onClick = viewModel::reconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Connect") }
                }
                TextButton(onClick = viewModel::forget, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Forget this rack", color = AppColors.TextSecondary)
                }
            }
        }
    }

    if (pairing != null && online) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Rack Wi-Fi setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            Text(rackWifi?.let {
                when {
                    it.connected -> "Connected to ${it.ssid ?: "Wi-Fi"} at ${it.ip}"
                    it.configured -> "Trying to join ${it.ssid ?: "Wi-Fi"}…"
                    else -> "Not set up yet"
                }
            } ?: "Waiting for the rack…", color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            var ssid by rememberSaveable { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var showPassword by remember { mutableStateOf(false) }
            val send = { focus.clearFocus(); viewModel.sendWifi(ssid.trim(), password) }
            OutlinedTextField(value = ssid, onValueChange = { ssid = it }, label = { Text("Wi-Fi network name") },
                singleLine = true, enabled = !wifiSetup.sending, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Wi-Fi password") },
                singleLine = true, enabled = !wifiSetup.sending, modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ssid.isNotBlank()) send() }),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password")
                    }
                })
            wifiSetup.message?.let {
                Text(it, color = if (wifiSetup.failed) AppColors.Warning else AppColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Spacer(Modifier.height(8.dp))
            NeonAction(if (wifiSetup.sending) "Setting up…" else "Send Wi-Fi to rack", Icons.Outlined.Wifi,
                onClick = send, enabled = ssid.isNotBlank() && !wifiSetup.sending, modifier = Modifier.fillMaxWidth())
            Text("The ESP32 only joins 2.4 GHz networks. The password is sent over the encrypted, paired Bluetooth link.",
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
