package com.example.smartdryingrack.data.hardware.rest

import com.example.smartdryingrack.data.repository.DevicePreferences
import com.example.smartdryingrack.data.repository.RackRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Follows the paired rack to its new address when a router hands the ESP32 a different IP. */
@Singleton
class RackRelocator @Inject constructor(
    private val controller: WifiRackController,
    private val preferences: DevicePreferences,
    private val discovery: RackDiscovery,
    private val rack: RackRepository
) {
    fun start(scope: CoroutineScope) {
        scope.launch {
            // Search after three failed polls (~15 s), then about once a minute while still failing.
            controller.failedAttempts.filter { it >= 3 && (it - 3) % 12 == 0 }.collect { relocate() }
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
        rack.connect()
    }
}
