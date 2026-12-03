package com.example.smartdryingrack.data.hardware

import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.rest.LightingGateway
import com.example.smartdryingrack.domain.model.LightingAcknowledgement
import com.example.smartdryingrack.domain.model.LightingSnapshot
import com.example.smartdryingrack.domain.model.LightingUpdate

/** Lighting "address" meaning: reach the house lights over the Bluetooth link instead of Wi-Fi. */
const val BLUETOOTH_LIGHTING_ADDRESS = "bluetooth"

/** Same house-light state and rules over either link; the address chooses which one. */
class RackLightingGateway(
    private val wifi: LightingGateway,
    private val bluetooth: BleRackController
) : LightingGateway {
    override suspend fun fetch(address: String): LightingSnapshot =
        if (address == BLUETOOTH_LIGHTING_ADDRESS) bluetooth.fetchLights() else wifi.fetch(address)

    override suspend fun update(address: String, update: LightingUpdate): LightingAcknowledgement =
        if (address == BLUETOOTH_LIGHTING_ADDRESS) bluetooth.updateLight(update) else wifi.update(address, update)
}

/** Wi-Fi when it is the active link (or none is), Bluetooth when only Bluetooth reaches the rack. */
fun lightingAddress(link: RackLink, wifiAddress: String?): String? =
    if (link == RackLink.BLUETOOTH) BLUETOOTH_LIGHTING_ADDRESS else wifiAddress
