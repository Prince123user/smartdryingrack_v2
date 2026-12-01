package com.example.smartdryingrack.data.hardware.rest

import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.repository.DevicePreferences
import com.example.smartdryingrack.domain.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Wi-Fi address to adopt from what the rack reports over Bluetooth, or null to keep the saved one.
 * Only used while Wi-Fi is not working, and never for a different rack than the paired one.
 */
fun wifiAddressFromBluetooth(savedAddress: String, savedDeviceId: String?, wifiConnection: ConnectionState,
                             reportedIp: String?, reportedDeviceId: String?): String? {
    if (wifiConnection == ConnectionState.ONLINE || reportedIp == null) return null
    if (savedDeviceId != null && reportedDeviceId != savedDeviceId) return null
    val address = runCatching { normalizeRackUrl("http://$reportedIp") }.getOrNull() ?: return null
    return address.takeIf { it != savedAddress }
}

/** Follows the paired rack to its new address when a router hands the ESP32 a different IP. */
@Singleton
class RackRelocator @Inject constructor(
    private val controller: WifiRackController,
    private val bluetooth: BleRackController,
    private val preferences: DevicePreferences,
    private val discovery: RackDiscovery
) {
    fun start(scope: CoroutineScope) {
        scope.launch {
            // Search after three failed polls (~15 s), then about once a minute while still failing.
            controller.failedAttempts.filter { it >= 3 && (it - 3) % 12 == 0 }.collect { relocate() }
        }
        scope.launch {
            // A rack reachable over Bluetooth reports its current Wi-Fi IP.
            combine(controller.observeConnection(), bluetooth.rackWifi, bluetooth.deviceId) { wifi, info, id ->
                Triple(wifi, info?.ip?.takeIf { info.connected }, id)
            }.distinctUntilChanged().collect { (wifi, ip, id) ->
                val address = wifiAddressFromBluetooth(preferences.address.value, preferences.deviceId.value, wifi, ip, id)
                    ?: return@collect
                preferences.saveAddress(address, id)
                controller.connect()
            }
        }
    }

    private suspend fun relocate() {
        val saved = preferences.address.value
        val found = discovery.scan()
        val savedId = preferences.deviceId.value
        // Learn the id of a manually entered rack that is still answering at its address.
        if (savedId == null) found.firstOrNull { it.address == saved && it.deviceId != null }
            ?.let { preferences.saveAddress(saved, it.deviceId) }
        val moved = chooseRelocatedRack(saved, preferences.deviceId.value, found) ?: return
        // Respect an explicit Disconnect or a different address entered during the search.
        if (controller.requestedSession.value?.address != saved || preferences.address.value != saved) return
        preferences.saveAddress(moved.address, moved.deviceId)
        controller.connect()
    }
}
