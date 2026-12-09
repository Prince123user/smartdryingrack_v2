package com.example.smartdryingrack.data.hardware.ble

import com.example.smartdryingrack.data.hardware.rest.LightingProtocolException
import com.example.smartdryingrack.data.hardware.rest.RackHttpException
import com.example.smartdryingrack.domain.model.LightingAcknowledgement
import com.example.smartdryingrack.domain.model.LightingSnapshot
import com.example.smartdryingrack.domain.model.LightingUpdate
import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.example.smartdryingrack.data.hardware.DeviceRackSettings
import com.example.smartdryingrack.data.hardware.RackController
import com.example.smartdryingrack.data.repository.DevicePreferences
import com.example.smartdryingrack.data.security.RackCredentials
import com.example.smartdryingrack.data.security.normalizeApiToken
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class BleRackCandidate(val name: String, val address: String, val rssi: Int)

fun blePermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

fun blePermissionsGranted(context: Context): Boolean = blePermissions().all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

private class PairingFailedException(message: String) : IOException(message)

private class GattEvent(val status: Int, val value: ByteArray? = null)

/**
 * Bluetooth LE link to the rack's GATT service. Only bonded (passkey-authenticated) links can read
 * or write it. Commands share the firmware's request-id replay protection, so a retry never moves
 * the rack twice.
 */
// Every Bluetooth call happens after blePermissionsGranted() in the session loop or a guarded entry point.
@SuppressLint("MissingPermission")
@Singleton
class BleRackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: DevicePreferences,
    private val credentials: RackCredentials
) : RackController, DeviceRackSettings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)
    private val state = MutableStateFlow(RackState.UNKNOWN)
    private val sensors = MutableStateFlow<SensorData?>(null)
    private val connection = MutableStateFlow(ConnectionState.OFFLINE)
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _rackWifi = MutableStateFlow<RackWifiInfo?>(null)
    val rackWifi = _rackWifi.asStateFlow()
    private val _deviceId = MutableStateFlow<String?>(null)
    val deviceId = _deviceId.asStateFlow()
    private val _deviceMode = MutableStateFlow<RackMode?>(null)
    override val deviceMode = _deviceMode.asStateFlow()
    private val _modeSupported = MutableStateFlow(false)
    override val modeSupported = _modeSupported.asStateFlow()
    private val _stopLatched = MutableStateFlow<Boolean?>(null)
    override val stopLatched = _stopLatched.asStateFlow()
    override val canAttemptStop: Boolean get() = connection.value == ConnectionState.ONLINE
    private val _buzzerEnabled = MutableStateFlow<Boolean?>(null)
    val buzzerEnabled = _buzzerEnabled.asStateFlow()
    private val _buzzerAvailable = MutableStateFlow<Boolean?>(null)
    val buzzerAvailable = _buzzerAvailable.asStateFlow()
    private val _buzzerAutoRequired = MutableStateFlow<Boolean?>(null)
    val buzzerAutoRequired = _buzzerAutoRequired.asStateFlow()

    val supported: Boolean get() = bluetooth?.adapter != null
    val enabled: Boolean get() = bluetooth?.adapter?.isEnabled == true

    private val results = MutableSharedFlow<BleResult>(extraBufferCapacity = 8)
    private val operations = Mutex()
    private val lifecycle = Mutex()
    @Volatile private var pending: CompletableDeferred<GattEvent>? = null
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var control: BluetoothGattCharacteristic? = null
    @Volatile private var lastStatusAt = 0L
    private var session: Job? = null
    private var reconnectEnabled = false

    init {
        scope.launch {
            preferences.blePairing.drop(1).collect { lifecycle.withLock { if (reconnectEnabled) restart() } }
        }
    }

    override fun observeRackState() = state.asStateFlow()
    override fun observeSensorData() = sensors.asStateFlow()
    override fun observeConnection() = connection.asStateFlow()
    override suspend fun isConnected() = connection.value == ConnectionState.ONLINE

    override suspend fun connect() = lifecycle.withLock {
        reconnectEnabled = true
        restart()
    }

    override suspend fun disconnect() = lifecycle.withLock {
        reconnectEnabled = false
        session?.cancel()
        session = null
        closeGatt()
        reset(ConnectionState.OFFLINE)
        _message.value = null
    }

    private fun restart() {
        session?.cancel()
        session = scope.launch { runLoop() }
    }

    private suspend fun runLoop() {
        while (scope.isActive) {
            val pairing = preferences.blePairing.value
            if (pairing == null) { reset(ConnectionState.OFFLINE); _message.value = null; return }
            val problem = when {
                !supported -> "This phone has no Bluetooth LE."
                !blePermissionsGranted(context) -> "Allow Bluetooth access to use the Bluetooth connection."
                !enabled -> "Turn on Bluetooth to reach the rack nearby."
                else -> null
            }
            if (problem != null) {
                reset(ConnectionState.OFFLINE)
                _message.value = problem
                delay(10_000)
                continue
            }
            try {
                runSession(pairing.address)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _message.value = e.message ?: "Bluetooth connection lost."
                if (e is PairingFailedException) { closeGatt(); reset(ConnectionState.ERROR); return }
            } finally { closeGatt() }
            reset(ConnectionState.ERROR)
            delay(5_000)
        }
    }

    private suspend fun runSession(address: String) {
        connection.value = ConnectionState.CONNECTING
        val device = bluetooth.adapter.getRemoteDevice(address)
        val connected = CompletableDeferred<Unit>()
        val disconnected = CompletableDeferred<Unit>()
        val g = device.connectGatt(context, false, Callback(connected, disconnected), BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("Bluetooth connection could not start.")
        gatt = g
        withTimeoutOrNull(CONNECT_TIMEOUT_MS) { connected.await() } ?: throw IOException("Rack not found nearby over Bluetooth.")
        awaitBond(device)
        gattOp { g.requestMtu(RackBle.MTU) }
        gattOp { g.discoverServices() }
        val service = g.getService(RackBle.SERVICE)
            ?: throw IOException("This device has no drying-rack Bluetooth service. Update the ESP32 firmware.")
        val status = service.getCharacteristic(RackBle.STATUS)
        val result = service.getCharacteristic(RackBle.RESULT)
        control = service.getCharacteristic(RackBle.CONTROL)
        if (status == null || result == null || control == null) throw IOException("Rack Bluetooth service is incomplete. Update the ESP32 firmware.")
        enableNotifications(g, status)
        enableNotifications(g, result)
        gattOp { read(g, status) }.value?.let(::onStatus)
        // The bonded link is the trusted channel for the Wi-Fi access token.
        if (credentials.apiToken.value == null) scope.launch { runCatching { fetchApiToken(rotate = false) } }
        // Firmware notifies status every second; silence means the link is stale.
        while (!disconnected.isCompleted) {
            delay(2_000)
            if (System.currentTimeMillis() - lastStatusAt > STATUS_TIMEOUT_MS) throw IOException("Rack stopped answering over Bluetooth.")
        }
        throw IOException("Bluetooth connection lost.")
    }

    // The firmware requires an encrypted, passkey-authenticated link before any read or write.
    private suspend fun awaitBond(device: BluetoothDevice) {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        _message.value = "Enter the rack's Bluetooth passkey when Android asks."
        if (device.bondState == BluetoothDevice.BOND_NONE) device.createBond()
        val deadline = System.currentTimeMillis() + PAIRING_TIMEOUT_MS
        var bonding = false
        while (true) {
            when (device.bondState) {
                BluetoothDevice.BOND_BONDED -> { _message.value = null; return }
                BluetoothDevice.BOND_BONDING -> bonding = true
                else -> if (bonding) throw PairingFailedException("Pairing failed. Check the passkey and tap Connect to try again.")
            }
            if (System.currentTimeMillis() > deadline) throw PairingFailedException("Pairing timed out. Tap Connect to try again.")
            delay(500)
        }
    }

    private suspend fun enableNotifications(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        if (!g.setCharacteristicNotification(characteristic, true)) throw IOException("Rack notifications could not be enabled.")
        val descriptor = characteristic.getDescriptor(RackBle.CLIENT_CONFIG) ?: throw IOException("Rack notifications are unavailable.")
        gattOp { writeDescriptor(g, descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
    }

    /** Android allows one outstanding GATT operation; each waits for its callback. */
    private suspend fun gattOp(start: () -> Boolean): GattEvent {
        val event = operations.withLock {
            val done = CompletableDeferred<GattEvent>()
            pending = done
            try {
                if (!start()) throw IOException("Bluetooth request was refused.")
                withTimeoutOrNull(OPERATION_TIMEOUT_MS) { done.await() } ?: throw IOException("Bluetooth request timed out.")
            } finally { pending = null }
        }
        if (event.status != BluetoothGatt.GATT_SUCCESS) throw IOException("Bluetooth request failed (status ${event.status}).")
        return event
    }

    @Suppress("DEPRECATION")
    private fun read(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) = g.readCharacteristic(characteristic)

    @Suppress("DEPRECATION")
    private fun write(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            characteristic.value = bytes
            g.writeCharacteristic(characteristic)
        }

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, bytes: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(descriptor, bytes) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = bytes
            g.writeDescriptor(descriptor)
        }

    private fun onStatus(bytes: ByteArray) {
        val status = runCatching { parseBleStatus(bytes.decodeToString(), System.currentTimeMillis()) }.getOrNull() ?: return
        lastStatusAt = System.currentTimeMillis()
        state.value = status.state
        sensors.value = status.sensors
        _deviceMode.value = status.mode
        _modeSupported.value = true
        _stopLatched.value = status.stopLatched
        _rackWifi.value = status.wifi
        _deviceId.value = status.deviceId
        _buzzerEnabled.value = status.buzzerEnabled
        _buzzerAvailable.value = status.buzzerAvailable
        _buzzerAutoRequired.value = status.buzzerAutoRequired
        status.deviceId?.let(credentials::rememberDeviceId)
        if (connection.value != ConnectionState.ONLINE) _message.value = null
        connection.value = ConnectionState.ONLINE
    }

    private fun onNotification(uuid: java.util.UUID, bytes: ByteArray) {
        when (uuid) {
            RackBle.STATUS -> onStatus(bytes)
            RackBle.RESULT -> runCatching { parseBleResult(bytes.decodeToString()) }.getOrNull()?.let { results.tryEmit(it) }
        }
    }

    private inner class Callback(
        private val connected: CompletableDeferred<Unit>,
        private val disconnected: CompletableDeferred<Unit>
    ) : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) connected.complete(Unit)
            else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected.completeExceptionally(IOException("Rack not reachable over Bluetooth (status $status)."))
                disconnected.complete(Unit)
                pending?.complete(GattEvent(BluetoothGatt.GATT_FAILURE))
            }
        }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { pending?.complete(GattEvent(status)) }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { pending?.complete(GattEvent(status)) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { pending?.complete(GattEvent(status)) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { pending?.complete(GattEvent(status)) }
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            pending?.complete(GattEvent(status, value))
        }
        @Deprecated("Called below Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pending?.complete(GattEvent(status, c.value))
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onNotification(c.uuid, value)
        }
        @Deprecated("Called below Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            c.value?.let { onNotification(c.uuid, it) }
        }
    }

    /** Writes a request and waits for its RESULT. One retry reuses the id, so the rack acts at most once. */
    private suspend fun request(id: String = newBleRequestId(), body: (String) -> String): BleResult {
        check(connection.value == ConnectionState.ONLINE) { "Rack is not connected over Bluetooth." }
        val g = gatt ?: throw IOException("Rack is not connected over Bluetooth.")
        val c = control ?: throw IOException("Rack is not connected over Bluetooth.")
        val bytes = body(id).toByteArray()
        return coroutineScope {
            val answer = async(start = CoroutineStart.UNDISPATCHED) { results.first { it.requestId == id } }
            repeat(2) {
                gattOp { write(g, c, bytes) }
                withTimeoutOrNull(RESULT_TIMEOUT_MS) { answer.await() }?.let { return@coroutineScope it }
            }
            answer.cancel()
            throw IOException("Rack did not confirm the Bluetooth request. Check the rack before retrying.")
        }
    }

    private suspend fun command(action: String) {
        val result = request { commandRequest(it, action) }
        if (!result.accepted) throw com.example.smartdryingrack.data.hardware.RackCommandRefusedException(result.reason)
    }

    override suspend fun extend() = command("EXTEND")
    override suspend fun retract() = command("RETRACT")
    override suspend fun stop() = command("STOP")

    override suspend fun setDeviceMode(mode: RackMode) {
        val result = request { modeRequest(it, mode) }
        if (!result.accepted) throw IOException("Rack refused the mode change.")
        _deviceMode.value = mode
    }

    /** House-light state over Bluetooth (firmware 1.2.0+; older firmware reports no lighting support). */
    suspend fun fetchLights(): LightingSnapshot {
        val result = request { lightsRequest(it) }
        if (!result.accepted) {
            if (result.reason == "UNKNOWN_TYPE") throw RackHttpException(501)
            throw IOException("The rack did not report its house lights over Bluetooth.")
        }
        val body = result.lights ?: throw IOException("The rack did not report its house lights over Bluetooth.")
        return try { parseCompactLights(body) } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw LightingProtocolException("The rack sent invalid house-light data over Bluetooth.")
        }
    }

    /** Same revision and replay rules as Wi-Fi: the change's own id is the Bluetooth request id. */
    suspend fun updateLight(update: LightingUpdate): LightingAcknowledgement {
        val result = request(update.requestId) { lightRequest(update) }
        if (!result.accepted) throw IOException(when (result.reason) {
            "REVISION_CONFLICT" -> "This light was changed elsewhere. Refresh and try again."
            "SESSION_CHANGED" -> "The rack restarted. Review its lights before retrying."
            "LIGHT_UNAVAILABLE" -> "This light's output is unavailable. Check the wiring."
            "UNKNOWN_TYPE" -> "Update the rack firmware to 1.2.0 to control lights over Bluetooth."
            else -> "The rack rejected this light change."
        })
        val revision = result.revision ?: throw IOException("The rack did not confirm the light change.")
        return LightingAcknowledgement(update.requestId, update.zone, update.deviceSession, revision)
    }

    /** MANUAL-mode sound preference over Bluetooth (firmware 1.2.0+). */
    suspend fun setBuzzer(enabled: Boolean): Boolean {
        check(_buzzerEnabled.value != null) { "Update the rack firmware to 1.2.0 to change the buzzer over Bluetooth." }
        val result = request { buzzerRequest(it, enabled) }
        if (!result.accepted) throw if (result.reason == "BUZZER_UNAVAILABLE" || result.reason == "BUZZER_TONE_FAILED")
            com.example.smartdryingrack.data.hardware.rest.RackHttpException(503) else IOException("The rack did not confirm the buzzer setting.")
        _buzzerEnabled.value = enabled
        return enabled
    }

    /** Sends Wi-Fi credentials; the rack saves them and joins immediately. */
    suspend fun provisionWifi(ssid: String, password: String) {
        wifiCredentialProblem(ssid, password)?.let { throw IllegalArgumentException(it) }
        val result = request { wifiRequest(it, ssid, password) }
        if (!result.accepted) throw IOException("Rack rejected the Wi-Fi settings (${result.reason ?: "unknown reason"}).")
    }

    /**
     * Reads the rack's Wi-Fi access token over the encrypted bond and saves it.
     * Firmware older than 1.2.0 answers UNKNOWN_TYPE and needs no token.
     */
    suspend fun fetchApiToken(rotate: Boolean) {
        val result = request { tokenRequest(it, rotate) }
        if (!result.accepted) {
            if (result.reason == "UNKNOWN_TYPE") return
            throw IOException("Rack refused the access-token request.")
        }
        val token = result.token?.let(::normalizeApiToken) ?: throw IOException("Rack sent an invalid access token.")
        credentials.saveApiToken(token)
    }

    /** Racks advertising the drying-rack service nearby, until cancelled. */
    fun scan(): Flow<BleRackCandidate> = callbackFlow {
        val scanner = bluetooth?.adapter?.bluetoothLeScanner
        if (scanner == null || !blePermissionsGranted(context) || !enabled) {
            close(IOException("Turn on Bluetooth and allow access to search for racks."))
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val record = result.scanRecord
                val name = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
                // The service ID can sit in the scan response instead of the advert, so also accept the rack's name.
                val isRack = record?.serviceUuids?.contains(ParcelUuid(RackBle.SERVICE)) == true ||
                    name?.startsWith("SmartRack", ignoreCase = true) == true
                if (isRack) trySend(BleRackCandidate(name ?: "Drying rack", result.device.address, result.rssi))
            }
            override fun onScanFailed(errorCode: Int) { close(IOException("Bluetooth search failed ($errorCode).")) }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    private fun closeGatt() {
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null
        control = null
    }

    private fun reset(next: ConnectionState) {
        connection.value = next
        state.value = RackState.UNKNOWN
        sensors.value = null
        _deviceMode.value = null
        _modeSupported.value = false
        _stopLatched.value = null
        _buzzerEnabled.value = null
        _buzzerAvailable.value = null
        _buzzerAutoRequired.value = null
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val PAIRING_TIMEOUT_MS = 90_000L
        const val OPERATION_TIMEOUT_MS = 10_000L
        const val RESULT_TIMEOUT_MS = 3_000L
        const val STATUS_TIMEOUT_MS = 8_000L
    }
}
