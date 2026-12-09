package com.example.smartdryingrack.feature.settings

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.data.security.MqttRemoteConfig
import com.example.smartdryingrack.domain.model.ConnectionState

@Composable
private fun StatusText(status: ActionStatus) {
    status.message?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = if (status.failed) AppColors.Danger else AppColors.TextSecondary)
    }
}

/** The rack's Wi-Fi access token (firmware 1.2.0+). */
@Composable
fun AccessTokenPanel(viewModel: RemoteAccessViewModel = hiltViewModel()) {
    val token by viewModel.apiToken.collectAsStateWithLifecycle()
    val status by viewModel.tokenStatus.collectAsStateWithLifecycle()
    val bluetooth by viewModel.bluetoothConnection.collectAsStateWithLifecycle()
    var manual by rememberSaveable { mutableStateOf("") }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NeonIcon(Icons.Outlined.Key)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.remote_access_rack_access_token), fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text(if (token != null) stringResource(R.string.remote_token_saved, token!!.takeLast(4))
                    else stringResource(R.string.remote_access_not_set_firmware_1_2),
                    style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.remote_access_the_app_receives_it_automatically),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonAction(stringResource(R.string.remote_access_get_over_bluetooth), Icons.Outlined.Bluetooth, { viewModel.fetchToken(rotate = false) },
                enabled = !status.busy && bluetooth == ConnectionState.ONLINE, modifier = Modifier.weight(1f))
            NeonAction(stringResource(R.string.remote_access_new_token), Icons.Outlined.Autorenew, { viewModel.fetchToken(rotate = true) },
                enabled = !status.busy && bluetooth == ConnectionState.ONLINE, modifier = Modifier.weight(1f), accent = AppColors.Warning)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = manual, onValueChange = { manual = it.trim() }, label = { Text(stringResource(R.string.remote_access_token_from_serial_monitor)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            trailingIcon = { TextButton(onClick = { viewModel.saveToken(manual); manual = "" }, enabled = manual.length == 32) { Text(stringResource(R.string.device_settings_save)) } })
        StatusText(status)
    }
}

/** Remote control away from home through the user's own MQTT broker. */
@Composable
fun RemoteAccessPanel(viewModel: RemoteAccessViewModel = hiltViewModel()) {
    val saved by viewModel.mqtt.collectAsStateWithLifecycle()
    val status by viewModel.remoteStatus.collectAsStateWithLifecycle()
    val connection by viewModel.remoteConnection.collectAsStateWithLifecycle()
    val linkMessage by viewModel.remoteMessage.collectAsStateWithLifecycle()
    var enabled by rememberSaveable(saved) { mutableStateOf(saved.enabled) }
    var host by rememberSaveable(saved) { mutableStateOf(saved.host) }
    var port by rememberSaveable(saved) { mutableStateOf(saved.port.toString()) }
    var tls by rememberSaveable(saved) { mutableStateOf(saved.tls) }
    var username by rememberSaveable(saved) { mutableStateOf(saved.username) }
    var password by rememberSaveable(saved) { mutableStateOf(saved.password) }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NeonIcon(Icons.Outlined.Cloud)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.remote_access_remote_access_mqtt), fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text(when {
                    !saved.enabled -> stringResource(R.string.remote_access_off_control_the_rack_away)
                    connection == ConnectionState.ONLINE -> stringResource(R.string.remote_connected_through, saved.host)
                    else -> linkMessage ?: stringResource(R.string.remote_connecting_to, saved.host)
                }, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        if (enabled) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.remote_access_use_a_broker_that_requires),
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            OutlinedTextField(host, { host = it.trim() }, label = { Text(stringResource(R.string.remote_access_broker_host)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.remote_access_port)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                Text(stringResource(R.string.remote_access_tls), color = AppColors.TextPrimary)
                Switch(checked = tls, onCheckedChange = { tls = it; port = if (it) "8883" else "1883" })
            }
            OutlinedTextField(username, { username = it }, label = { Text(stringResource(R.string.remote_access_username)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.remote_access_password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            if (saved.deviceId == null) {
                Text(stringResource(R.string.remote_access_connect_to_the_rack_once),
                    style = MaterialTheme.typography.bodySmall, color = AppColors.Warning)
            }
        }
        Spacer(Modifier.height(8.dp))
        NeonAction(stringResource(R.string.device_settings_save), Icons.Outlined.Save, {
            viewModel.saveRemote(MqttRemoteConfig(enabled, host, port.toIntOrNull() ?: 0, tls, username, password, saved.deviceId))
        }, enabled = !status.busy, modifier = Modifier.fillMaxWidth())
        StatusText(status)
    }
}
