package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.hardware.HybridRackController
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.data.hardware.RackTransport
import com.example.smartdryingrack.data.hardware.chooseLink
import com.example.smartdryingrack.data.hardware.combinedConnection
import com.example.smartdryingrack.data.hardware.rest.wifiAddressFromBluetooth
import com.example.smartdryingrack.domain.model.ConnectionState.*
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

private class FakeTransport(state: RackState) : RackTransport {
    val connection = MutableStateFlow(OFFLINE)
    val rackState = MutableStateFlow(state)
    val sensors = MutableStateFlow<SensorData?>(null)
    override val deviceMode = MutableStateFlow<RackMode?>(null)
    override val modeSupported = MutableStateFlow(true)
    override val stopLatched = MutableStateFlow<Boolean?>(false)
    val actions = mutableListOf<String>()
    override suspend fun extend() { actions += "EXTEND" }
    override suspend fun retract() { actions += "RETRACT" }
    override suspend fun stop() { actions += "STOP" }
    override fun observeRackState() = rackState
    override fun observeSensorData() = sensors
    override fun observeConnection() = connection
    override suspend fun connect() { actions += "connect" }
    override suspend fun disconnect() { actions += "disconnect" }
    override suspend fun isConnected() = connection.value == ONLINE
    override suspend fun setDeviceMode(mode: RackMode) { actions += "mode:$mode" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HybridRackControllerTest {
    @Test fun wifiWinsAndBluetoothCoversItsOutage() {
        assertEquals(RackLink.WIFI, chooseLink(ONLINE, ONLINE))
        assertEquals(RackLink.BLUETOOTH, chooseLink(ERROR, ONLINE))
        assertEquals(RackLink.NONE, chooseLink(ERROR, CONNECTING))
        assertEquals(ONLINE, combinedConnection(ERROR, ONLINE))
        assertEquals(CONNECTING, combinedConnection(ERROR, CONNECTING))
        assertEquals(ERROR, combinedConnection(ERROR, OFFLINE))
        assertEquals(OFFLINE, combinedConnection(OFFLINE, OFFLINE))
    }

    @Test fun commandsAndReadingsFollowTheActiveLink() = runTest {
        val wifi = FakeTransport(RackState.EXTENDED)
        val ble = FakeTransport(RackState.RETRACTED)
        val hybrid = HybridRackController(wifi, ble, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wifi.connection.value = ONLINE
        ble.connection.value = ONLINE
        assertEquals(RackState.EXTENDED, (hybrid.observeRackState() as StateFlow<*>).value)
        hybrid.retract()
        assertEquals(listOf("RETRACT"), wifi.actions)

        wifi.connection.value = ERROR // Wi-Fi drops: Bluetooth takes over without a gap.
        assertEquals(RackLink.BLUETOOTH, hybrid.activeLink.value)
        assertEquals(ONLINE, (hybrid.observeConnection() as StateFlow<*>).value)
        assertEquals(RackState.RETRACTED, (hybrid.observeRackState() as StateFlow<*>).value)
        hybrid.extend()
        hybrid.setDeviceMode(RackMode.MANUAL)
        assertEquals(listOf("EXTEND", "mode:MANUAL"), ble.actions)

        hybrid.connect()
        assertTrue("connect" in wifi.actions && "connect" in ble.actions)
    }

    @Test fun bluetoothTeachesTheWifiAddressOnlyWhenNeeded() {
        val id = "24:6F:28:AA:BB:CC"
        assertEquals("http://192.168.1.92", wifiAddressFromBluetooth("", null, OFFLINE, "192.168.1.92", id))
        assertEquals("http://192.168.1.92", wifiAddressFromBluetooth("http://192.168.1.50", id, ERROR, "192.168.1.92", id))
        assertNull(wifiAddressFromBluetooth("http://192.168.1.50", id, ONLINE, "192.168.1.92", id)) // Wi-Fi works.
        assertNull(wifiAddressFromBluetooth("http://192.168.1.50", id, ERROR, "192.168.1.92", "other")) // Another rack.
        assertNull(wifiAddressFromBluetooth("http://192.168.1.92", id, ERROR, "192.168.1.92", id)) // Already saved.
        assertNull(wifiAddressFromBluetooth("", null, OFFLINE, null, id))
        assertNull(wifiAddressFromBluetooth("", null, OFFLINE, "8.8.8.8", id)) // Never a public address over HTTP.
    }
}
