package com.example.smartdryingrack.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.automation.firmwareAtLeast
import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.mqtt.MqttRackController
import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.data.security.MqttRemoteConfig
import com.example.smartdryingrack.data.security.RackCredentials
import com.example.smartdryingrack.data.security.mqttConfigProblem
import com.example.smartdryingrack.data.security.normalizeApiToken
import com.example.smartdryingrack.domain.model.ConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ActionStatus(val busy: Boolean = false, val message: String? = null, val failed: Boolean = false)

@HiltViewModel
class RemoteAccessViewModel @Inject constructor(
    private val credentials: RackCredentials,
    private val bluetooth: BleRackController,
    private val wifi: WifiRackController,
    remote: MqttRackController
) : ViewModel() {
    val apiToken = credentials.apiToken
    val mqtt = credentials.mqtt
    val bluetoothConnection = bluetooth.observeConnection()
    val remoteConnection = remote.observeConnection()
    val remoteMessage = remote.message
    private val _tokenStatus = MutableStateFlow(ActionStatus())
    val tokenStatus = _tokenStatus.asStateFlow()
    private val _remoteStatus = MutableStateFlow(ActionStatus())
    val remoteStatus = _remoteStatus.asStateFlow()

    private fun run(status: MutableStateFlow<ActionStatus>, success: String, block: suspend () -> Unit) {
        if (status.value.busy) return
        status.value = ActionStatus(busy = true)
        viewModelScope.launch {
            status.value = try {
                block(); ActionStatus(message = success)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                ActionStatus(message = e.message ?: "That did not work.", failed = true)
            }
        }
    }

    fun fetchToken(rotate: Boolean) = run(_tokenStatus,
        if (rotate) "New access token saved. Other phones must connect over Bluetooth again." else "Access token saved.") {
        check(bluetooth.observeConnection().value == ConnectionState.ONLINE) { "Connect to the rack over Bluetooth first." }
        bluetooth.fetchApiToken(rotate)
        check(credentials.apiToken.value != null) { "This rack's firmware does not use an access token (older than 1.2.0)." }
    }

    fun saveToken(text: String) = run(_tokenStatus, "Access token saved.") {
        credentials.saveApiToken(requireNotNull(normalizeApiToken(text)) { "The access token is 32 characters, 0-9 and a-f." })
    }

    /** Saves the phone's broker settings and, when the rack is reachable on Wi-Fi, gives it the same broker. */
    fun saveRemote(config: MqttRemoteConfig) = run(_remoteStatus, "Remote access saved.") {
        mqttConfigProblem(config)?.let { throw IllegalArgumentException(it) }
        val withId = config.copy(deviceId = config.deviceId ?: credentials.mqtt.value.deviceId)
        credentials.saveMqtt(withId)
        if (wifi.observeConnection().value == ConnectionState.ONLINE && firmwareAtLeast(wifi.firmware.value, 1, 2)) {
            wifi.setMqtt(config.enabled, config.host.trim(), config.port, config.tls, config.username, config.password)
        } else if (config.enabled) {
            _remoteStatus.value = ActionStatus(message = "Saved on this phone. Connect to the rack on home Wi-Fi to give it the broker settings too.")
            return@run
        }
    }
}
