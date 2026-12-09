package com.example.smartdryingrack.feature.lighting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.data.hardware.HybridRackController
import com.example.smartdryingrack.data.hardware.RackLightingGateway
import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.lightingAddress
import com.example.smartdryingrack.data.hardware.rest.LightingApi
import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.data.hardware.rest.WifiTransport
import com.example.smartdryingrack.data.repository.LightingRepository
import com.example.smartdryingrack.domain.model.LightingZone
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HouseLightsViewModel @Inject constructor(
    private val rack: WifiRackController,
    transport: WifiTransport,
    bluetooth: BleRackController,
    private val hybrid: HybridRackController
) : ViewModel(), LightingActions {
    private val repository = LightingRepository(RackLightingGateway(LightingApi(transport::onUnauthorized, transport::openConnection), bluetooth), viewModelScope)
    private var active = false
    val state = repository.state
    private fun target() = lightingAddress(hybrid.activeLink.value, rack.requestedSession.value?.address)
    init {
        viewModelScope.launch {
            // Follow the link: Wi-Fi at home, Bluetooth nearby without Wi-Fi.
            combine(hybrid.activeLink, rack.requestedSession) { link, session -> lightingAddress(link, session?.address) }
                .distinctUntilChanged()
                .collect { if (active) repository.open(it) }
        }
    }
    fun activate() { active = true; repository.open(target()) }
    fun deactivate() { active = false; repository.stop() }
    override fun refresh() = repository.refresh()
    override fun power(zone: LightingZone, enabled: Boolean) = repository.power(zone, enabled)
    override fun brightness(zone: LightingZone, percent: Int) = repository.brightness(zone, percent)
    override fun retry(zone: LightingZone) = repository.retry(zone)
    override fun discard(zone: LightingZone) = repository.discard(zone)
}
