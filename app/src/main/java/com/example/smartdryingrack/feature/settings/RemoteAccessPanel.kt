package com.example.smartdryingrack.feature.settings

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
                Text("Rack access token", fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text(if (token != null) "Saved on this phone · ends …${token!!.takeLast(4)}"
                    else "Not set. Firmware 1.2.0 needs it to accept commands over Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("The app receives it automatically over the encrypted Bluetooth pairing. Without Bluetooth, type the token the rack prints on its Serial Monitor.",
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonAction("Get over Bluetooth", Icons.Outlined.Bluetooth, { viewModel.fetchToken(rotate = false) },
                enabled = !status.busy && bluetooth == ConnectionState.ONLINE, modifier = Modifier.weight(1f))
            NeonAction("New token", Icons.Outlined.Autorenew, { viewModel.fetchToken(rotate = true) },
                enabled = !status.busy && bluetooth == ConnectionState.ONLINE, modifier = Modifier.weight(1f), accent = AppColors.Warning)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = manual, onValueChange = { manual = it.trim() }, label = { Text("Token from Serial Monitor") },
            singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            trailingIcon = { TextButton(onClick = { viewModel.saveToken(manual); manual = "" }, enabled = manual.length == 32) { Text("Save") } })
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
                Text("Remote access (MQTT)", fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text(when {
                    !saved.enabled -> "Off. Control the rack away from home through your own MQTT broker."
                    connection == ConnectionState.ONLINE -> "Connected through ${saved.host}"
                    else -> linkMessage ?: "Connecting to ${saved.host}…"
                }, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        if (enabled) {
            Spacer(Modifier.height(8.dp))
            Text("Use a broker that requires a password, with TLS when it is on the internet (for example HiveMQ Cloud). " +
                "Home Assistant finds the rack on the same broker automatically.",
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            OutlinedTextField(host, { host = it.trim() }, label = { Text("Broker host") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                Text("TLS", color = AppColors.TextPrimary)
                Switch(checked = tls, onCheckedChange = { tls = it; port = if (it) "8883" else "1883" })
            }
            OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            if (saved.deviceId == null) {
                Text("Connect to the rack once at home so the app learns which rack to control.",
                    style = MaterialTheme.typography.bodySmall, color = AppColors.Warning)
            }
        }
        Spacer(Modifier.height(8.dp))
        NeonAction("Save", Icons.Outlined.Save, {
            viewModel.saveRemote(MqttRemoteConfig(enabled, host, port.toIntOrNull() ?: 0, tls, username, password, saved.deviceId))
        }, enabled = !status.busy, modifier = Modifier.fillMaxWidth())
        StatusText(status)
    }
}
