package com.example.smartdryingrack.data.hardware

import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

enum class RackLink { WIFI, BLUETOOTH, NONE }

/** A transport the hybrid controller can use: Wi-Fi REST or Bluetooth LE. */
interface RackTransport : RackController, DeviceRackSettings

/** Wi-Fi wins whenever it is online; Bluetooth carries the rack only while Wi-Fi is unavailable. */
fun chooseLink(wifi: ConnectionState, bluetooth: ConnectionState): RackLink = when {
    wifi == ConnectionState.ONLINE -> RackLink.WIFI
    bluetooth == ConnectionState.ONLINE -> RackLink.BLUETOOTH
    else -> RackLink.NONE
}

fun combinedConnection(wifi: ConnectionState, bluetooth: ConnectionState): ConnectionState = when {
    ConnectionState.ONLINE in listOf(wifi, bluetooth) -> ConnectionState.ONLINE
    ConnectionState.CONNECTING in listOf(wifi, bluetooth) -> ConnectionState.CONNECTING
    ConnectionState.ERROR in listOf(wifi, bluetooth) -> ConnectionState.ERROR
    else -> ConnectionState.OFFLINE
}

@Singleton
class HybridRackController internal constructor(
    private val wifi: RackTransport,
    private val bluetooth: RackTransport,
    private val scope: CoroutineScope
) : RackController, DeviceRackSettings {
    @Inject constructor(wifi: WifiRackController, bluetooth: BleRackController) :
        this(wifi.asTransport(), bluetooth.asTransport(), CoroutineScope(SupervisorJob() + Dispatchers.Default))

    private val wifiConnection = wifi.observeConnection().stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)
    private val bluetoothConnection = bluetooth.observeConnection().stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)

    val activeLink: StateFlow<RackLink> = combine(wifiConnection, bluetoothConnection, ::chooseLink)
        .stateIn(scope, SharingStarted.Eagerly, RackLink.NONE)

    private fun <T> follow(fromWifi: Flow<T>, fromBluetooth: Flow<T>, initial: T): StateFlow<T> =
        combine(activeLink, fromWifi, fromBluetooth) { link, w, b -> if (link == RackLink.BLUETOOTH) b else w }
            .stateIn(scope, SharingStarted.Eagerly, initial)

    private val connection = combine(wifiConnection, bluetoothConnection, ::combinedConnection)
        .stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)
    private val rackState = follow(wifi.observeRackState(), bluetooth.observeRackState(), RackState.UNKNOWN)
    private val sensors = follow(wifi.observeSensorData(), bluetooth.observeSensorData(), null)
    override val deviceMode = follow(wifi.deviceMode, bluetooth.deviceMode, null)
    override val modeSupported = follow(wifi.modeSupported, bluetooth.modeSupported, false)
    override val stopLatched = follow(wifi.stopLatched, bluetooth.stopLatched, null)
    override val canAttemptStop: Boolean get() = wifi.canAttemptStop || bluetooth.canAttemptStop

    private val active: RackTransport get() = if (activeLink.value == RackLink.BLUETOOTH) bluetooth else wifi

    override fun observeRackState(): Flow<RackState> = rackState
    override fun observeSensorData(): Flow<SensorData?> = sensors
    override fun observeConnection(): Flow<ConnectionState> = connection
    override suspend fun isConnected() = connection.value == ConnectionState.ONLINE

    override suspend fun connect() { wifi.connect(); bluetooth.connect() }
    override suspend fun disconnect() { wifi.disconnect(); bluetooth.disconnect() }
    override suspend fun extend() = active.extend()
    override suspend fun retract() = active.retract()
    // With no link online, STOP is still attempted over the requested Wi-Fi session.
    override suspend fun stop() = active.stop()
    override suspend fun setDeviceMode(mode: RackMode) = active.setDeviceMode(mode)
}

private fun <T> T.asTransport(): RackTransport where T : RackController, T : DeviceRackSettings =
    object : RackTransport, RackController by this, DeviceRackSettings by this {
        override val canAttemptStop: Boolean get() = this@asTransport.canAttemptStop
    }
