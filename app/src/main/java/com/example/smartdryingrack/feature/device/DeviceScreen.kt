package com.example.smartdryingrack.feature.device

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.data.hardware.rest.DiscoveredRack
import com.example.smartdryingrack.domain.model.ConnectionState
import kotlinx.coroutines.delay

@Composable
fun DeviceRoute(viewModel: DeviceViewModel = hiltViewModel()) {
    ScreenColumn { DeviceConnectionPanel(viewModel) }
}

@Composable
fun DeviceConnectionPanel(viewModel: DeviceViewModel = hiltViewModel(), includeBluetooth: Boolean = true) {
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val savedAddress by viewModel.address.collectAsStateWithLifecycle()
    val sensors by viewModel.sensorData.collectAsStateWithLifecycle()
    val firmware by viewModel.firmware.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val validation by viewModel.validation.collectAsStateWithLifecycle()
    val attempts by viewModel.failedAttempts.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DeviceConnectionContent(connection, savedAddress, sensors?.timestamp, firmware, message, validation, attempts,
        onConnect = viewModel::connect, onDisconnect = viewModel::disconnect,
        onWifiSettings = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
        search = search, onFindRacks = viewModel::findRacks, onConnectFound = viewModel::connectTo)
    if (includeBluetooth) BluetoothPanel()
}

@Composable
fun DeviceConnectionContent(connection: ConnectionState, savedAddress: String, lastReading: Long?,
                            firmware: String?, message: String?, validation: String?, failedAttempts: Int,
                            onConnect: (String) -> Unit, onDisconnect: () -> Unit, onWifiSettings: () -> Unit,
                            search: RackSearch = RackSearch(), onFindRacks: (() -> Unit)? = null,
                            onConnectFound: (DiscoveredRack) -> Unit = {}) {
    val focus = LocalFocusManager.current
    var address by rememberSaveable(savedAddress) { mutableStateOf(savedAddress) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastReading) {
        if (lastReading != null) while (true) { now = System.currentTimeMillis(); delay(5000) }
    }
    val connecting = connection == ConnectionState.CONNECTING
    val online = connection == ConnectionState.ONLINE
    val edited = address.trim() != savedAddress
    val connect = { focus.clearFocus(); onConnect(address) }
    val accent = when (connection) {
        ConnectionState.ONLINE -> AppColors.Success
        ConnectionState.ERROR -> AppColors.Warning
        else -> AppColors.Primary
    }
    Text(stringResource(R.string.device_rack_connection), style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
    Text(stringResource(R.string.device_stay_connected_to_your_rack), color = AppColors.TextSecondary)
    GlassCard(Modifier.fillMaxWidth(), accent) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonIcon(if (online) Icons.Outlined.Wifi else Icons.Outlined.Router, accent)
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(when (connection) {
                    ConnectionState.ONLINE -> stringResource(R.string.device_rack_connected)
                    ConnectionState.CONNECTING -> stringResource(R.string.device_connecting_to_your_rack)
                    ConnectionState.ERROR -> stringResource(R.string.device_connection_needs_attention)
                    ConnectionState.OFFLINE -> stringResource(R.string.device_ready_to_connect)
                }, style = MaterialTheme.typography.titleMedium, color = AppColors.TextPrimary, fontWeight = FontWeight.Bold)
                Text(when (connection) {
                    ConnectionState.ONLINE -> stringResource(R.string.device_receiving_device_readings)
                    ConnectionState.CONNECTING -> stringResource(R.string.device_waiting_for_the_esp32_to)
                    ConnectionState.ERROR -> if (failedAttempts > 0) stringResource(R.string.device_retrying, failedAttempts) else stringResource(R.string.device_checking_connection_automatically)
                    ConnectionState.OFFLINE -> stringResource(R.string.device_automatic_reconnect_is_paused)
                }, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        if (connecting) {
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = AppColors.Primary)
        }
        if (connection == ConnectionState.ERROR) {
            Spacer(Modifier.height(12.dp))
            Text(message ?: stringResource(R.string.device_check_rack_power_wi_fi), color = AppColors.Warning,
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.device_read_only_checks_retry_after),
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp))
        }
        if (lastReading != null) {
            Text(stringResource(if (online) R.string.device_last_reading_at else R.string.device_last_reading_stale_at,
                DateUtils.getRelativeTimeSpanString(lastReading, now, DateUtils.SECOND_IN_MILLIS)),
                color = if (online) AppColors.TextSecondary else AppColors.Warning,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.control_connection_settings), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = AppColors.TextPrimary)
        Spacer(Modifier.height(12.dp))
        if (onFindRacks != null) {
            OutlinedButton(onClick = onFindRacks, enabled = !search.searching && !connecting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                if (search.searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp)); Text(if (search.searching) stringResource(R.string.device_searching_this_wi_fi) else stringResource(R.string.device_find_my_rack))
            }
            search.found?.let { found ->
                if (found.isEmpty()) Text(stringResource(R.string.device_no_rack_found_check_that),
                    color = AppColors.Warning, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                found.forEach { rack ->
                    TextButton(onClick = { focus.clearFocus(); onConnectFound(rack) }, enabled = !connecting,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.device_connect_to, rack.name, rack.address.removePrefix("http://")), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text(stringResource(R.string.device_rack_address)) },
            placeholder = { Text("http://192.168.1.50") }, singleLine = true, enabled = !connecting,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (address.isNotBlank() && !connecting) connect() }),
            isError = validation != null, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(validation ?: stringResource(R.string.device_or_use_the_current_ip)) })
        if (edited) Text(stringResource(R.string.device_new_address_connect_to_save), color = AppColors.Warning,
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        NeonAction(when {
            connecting -> stringResource(R.string.conn_connecting)
            edited -> stringResource(R.string.device_save_address_connect)
            online -> stringResource(R.string.device_check_connection)
            connection == ConnectionState.ERROR -> stringResource(R.string.device_retry_now)
            else -> stringResource(R.string.home_connect)
        }, Icons.Outlined.Wifi, onClick = connect, enabled = address.isNotBlank() && !connecting,
            modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onWifiSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.device_open_wi_fi_settings))
        }
        if (connection != ConnectionState.OFFLINE) {
            TextButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.device_disconnect_pause_retries), color = AppColors.TextSecondary)
            }
        }
        if (connection == ConnectionState.OFFLINE && message != null) {
            Text(message, color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.device_connection_guide), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = AppColors.TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text("1. Power on the ESP32.\n2. Join the same Wi-Fi network on your phone.\n3. Tap Find my rack, or enter the rack’s current address and connect.",
            color = AppColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.device_local_wi_fi_works_without),
            color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (showHelp) stringResource(R.string.device_hide_device_details) else stringResource(R.string.device_device_details_troubleshooting))
        }
        if (showHelp) {
            Text(stringResource(R.string.device_details, firmware ?: stringResource(R.string.device_not_reported), savedAddress.ifBlank { stringResource(R.string.device_not_set) }),
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.device_if_the_ip_changes_after),
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
