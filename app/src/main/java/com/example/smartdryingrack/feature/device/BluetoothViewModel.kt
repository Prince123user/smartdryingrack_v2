package com.example.smartdryingrack.feature.device

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.data.hardware.HybridRackController
import com.example.smartdryingrack.data.hardware.ble.BleRackCandidate
import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.ble.wifiCredentialProblem
import com.example.smartdryingrack.data.repository.BlePairing
import com.example.smartdryingrack.data.repository.DevicePreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** [found] is null before the first search. */
data class BleSearch(val searching: Boolean = false, val found: List<BleRackCandidate>? = null, val problem: String? = null)

data class WifiSetup(val sending: Boolean = false, val message: String? = null, val failed: Boolean = false)

@HiltViewModel
class BluetoothViewModel @Inject constructor(
    private val bluetooth: BleRackController,
    hybrid: HybridRackController,
    private val preferences: DevicePreferences
) : ViewModel() {
    val supported get() = bluetooth.supported
    val enabled get() = bluetooth.enabled
    val pairing = preferences.blePairing
    val connection = bluetooth.observeConnection()
    val message = bluetooth.message
    val rackWifi = bluetooth.rackWifi
    val activeLink = hybrid.activeLink
    private val _search = MutableStateFlow(BleSearch())
    val search = _search.asStateFlow()
    private val _wifiSetup = MutableStateFlow(WifiSetup())
    val wifiSetup = _wifiSetup.asStateFlow()

    fun findRacks() {
        if (_search.value.searching) return
        _search.value = BleSearch(searching = true)
        viewModelScope.launch {
            val found = linkedMapOf<String, BleRackCandidate>()
            val problem = try {
                withTimeoutOrNull(SCAN_MS) { bluetooth.scan().collect { found[it.address] = it } }
                null
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                e.message
            }
            _search.value = BleSearch(found = found.values.sortedByDescending { it.rssi }, problem = problem)
        }
    }

    fun pair(candidate: BleRackCandidate) {
        preferences.saveBlePairing(BlePairing(candidate.address, candidate.name))
        _search.value = BleSearch()
        reconnect()
    }

    fun forget() {
        preferences.saveBlePairing(null)
        _wifiSetup.value = WifiSetup()
    }

    fun reconnect() { viewModelScope.launch { bluetooth.connect() } }

    fun sendWifi(ssid: String, password: String) {
        if (_wifiSetup.value.sending) return
        wifiCredentialProblem(ssid, password)?.let { _wifiSetup.value = WifiSetup(message = it, failed = true); return }
        _wifiSetup.value = WifiSetup(sending = true, message = "Sending Wi-Fi settings to the rack…")
        viewModelScope.launch {
            _wifiSetup.value = try {
                bluetooth.provisionWifi(ssid, password)
                _wifiSetup.value = WifiSetup(sending = true, message = "Rack saved the settings. Waiting for it to join $ssid…")
                // The rack's Wi-Fi address is saved automatically once it reports one.
                val joined = withTimeoutOrNull(JOIN_TIMEOUT_MS) {
                    bluetooth.rackWifi.first { it?.connected == true && it.ssid == ssid && it.ip != null }
                }
                if (joined != null) WifiSetup(message = "Rack joined $ssid at ${joined.ip}. Wi-Fi is set up.")
                else WifiSetup(message = "The rack has not joined $ssid yet. Check the password and that the network is 2.4 GHz.", failed = true)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                WifiSetup(message = e.message ?: "Wi-Fi settings were not confirmed.", failed = true)
            }
        }
    }

    private companion object {
        const val SCAN_MS = 8_000L
        const val JOIN_TIMEOUT_MS = 40_000L
    }
}
