package com.example.smartdryingrack.data.hardware.mqtt

import com.example.smartdryingrack.data.hardware.DeviceRackSettings
import com.example.smartdryingrack.data.hardware.RackController
import com.example.smartdryingrack.data.security.MqttRemoteConfig
import com.example.smartdryingrack.data.security.RackCredentials
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remote link through the user's MQTT broker, for when the phone is away from home.
 * It is ONLINE only while the rack's own state is fresh, not merely while the broker answers.
 * Commands carry a request id; the rack applies the same safety checks and replay protection
 * as on Wi-Fi and Bluetooth, and acceptance is never shown as completion.
 */
@Singleton
class MqttRackController @Inject constructor(private val credentials: RackCredentials) : RackController, DeviceRackSettings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow(RackState.UNKNOWN)
    private val sensors = MutableStateFlow<SensorData?>(null)
    private val connection = MutableStateFlow(ConnectionState.OFFLINE)
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _deviceMode = MutableStateFlow<RackMode?>(null)
    override val deviceMode = _deviceMode.asStateFlow()
    private val _modeSupported = MutableStateFlow(false)
    override val modeSupported = _modeSupported.asStateFlow()
    private val _stopLatched = MutableStateFlow<Boolean?>(null)
    override val stopLatched = _stopLatched.asStateFlow()
    override val canAttemptStop: Boolean get() = connection.value == ConnectionState.ONLINE

    private val results = MutableSharedFlow<MqttResult>(extraBufferCapacity = 8)
    private val lifecycle = Mutex()
    @Volatile private var client: MqttClient? = null
    @Volatile private var lastStateAt = 0L
    private var session: Job? = null
    private var reconnectEnabled = false

    init {
        scope.launch { credentials.mqtt.drop(1).collect { lifecycle.withLock { if (reconnectEnabled) restart() } } }
    }

    override fun observeRackState() = state.asStateFlow()
    override fun observeSensorData() = sensors.asStateFlow()
    override fun observeConnection() = connection.asStateFlow()
    override suspend fun isConnected() = connection.value == ConnectionState.ONLINE

    override suspend fun connect() = lifecycle.withLock { reconnectEnabled = true; restart() }

    override suspend fun disconnect() = lifecycle.withLock {
        reconnectEnabled = false
        session?.cancel()
        session = null
        close()
        reset(ConnectionState.OFFLINE)
        _message.value = null
    }

    private fun restart() {
        session?.cancel()
        session = scope.launch { runLoop() }
    }

    private suspend fun runLoop() {
        while (scope.isActive) {
            val config = credentials.mqtt.value
            val base = config.baseTopic
            if (!config.enabled || base == null) {
                close(); reset(ConnectionState.OFFLINE)
                _message.value = if (config.enabled) "Connect to the rack once at home so the app learns its id." else null
                return
            }
            try {
                runSession(config, base)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _message.value = "Remote access: ${e.message ?: "broker connection lost"}"
            } finally { close() }
            reset(ConnectionState.ERROR)
            delay(15_000)
        }
    }

    private suspend fun runSession(config: MqttRemoteConfig, base: String) {
        connection.value = ConnectionState.CONNECTING
        val c = MqttClient(config.brokerUri, "smartrack-app-" + UUID.randomUUID().toString().take(12), MemoryPersistence())
        client = c
        c.setCallback(object : MqttCallback {
            override fun connectionLost(cause: Throwable?) { connection.value = ConnectionState.ERROR }
            override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
            override fun messageArrived(topic: String, message: MqttMessage) {
                val body = String(message.payload, Charsets.UTF_8)
                when (topic) {
                    "$base/state" -> onState(body, message.isRetained)
                    "$base/result" -> runCatching { parseMqttResult(body) }.getOrNull()?.let { results.tryEmit(it) }
                    "$base/availability" -> if (body == "offline") {
                        lastStateAt = 0; connection.value = ConnectionState.ERROR
                        _message.value = "Remote access: the rack is offline."
                    }
                }
            }
        })
        val options = MqttConnectOptions().apply {
            isCleanSession = true
            connectionTimeout = 10
            keepAliveInterval = 30
            isAutomaticReconnect = false
            userName = config.username
            password = config.password.toCharArray()
        }
        withContext(Dispatchers.IO) {
            c.connect(options)
            c.subscribe(arrayOf("$base/state", "$base/result", "$base/availability"), intArrayOf(1, 1, 1))
        }
        _message.value = "Remote access: waiting for the rack…"
        while (c.isConnected) {
            delay(2_000)
            if (connection.value == ConnectionState.ONLINE && System.currentTimeMillis() - lastStateAt > MQTT_STATE_MAX_AGE_MS) {
                connection.value = ConnectionState.CONNECTING
                _message.value = "Remote access: the rack has stopped reporting."
            }
        }
        throw IOException("broker connection lost")
    }

    private fun onState(body: String, retained: Boolean) {
        val status = runCatching { parseMqttStatus(body, System.currentTimeMillis()) }.getOrNull() ?: return
        // A retained message can be old; only a live publish proves the rack is reachable now.
        state.value = status.state
        sensors.value = status.sensors
        _deviceMode.value = status.mode
        _modeSupported.value = true
        _stopLatched.value = status.stopLatched
        if (!retained) {
            lastStateAt = System.currentTimeMillis()
            connection.value = ConnectionState.ONLINE
            _message.value = null
        }
    }

    private suspend fun publish(topic: String, body: String) = withContext(Dispatchers.IO) {
        val c = client ?: throw IOException("Remote access is not connected.")
        c.publish(topic, MqttMessage(body.toByteArray()).apply { qos = 1; isRetained = false })
    }

    private suspend fun command(action: String) {
        check(connection.value == ConnectionState.ONLINE) { "The rack is not reachable remotely." }
        val base = credentials.mqtt.value.baseTopic ?: throw IOException("Remote access is not set up.")
        val id = UUID.randomUUID().toString()
        val result = coroutineScope {
            // Listen before publishing so a fast answer is not missed.
            val answer = async(start = CoroutineStart.UNDISPATCHED) { results.first { it.requestId == id } }
            publish("$base/command", mqttCommand(id, action))
            withTimeoutOrNull(RESULT_TIMEOUT_MS) { answer.await() }.also { if (it == null) answer.cancel() }
        } ?: throw IOException("The rack did not confirm the remote command. Check it before retrying.")
        if (!result.accepted) throw IOException("Rack refused ${action.lowercase()}: ${result.reason ?: "unknown reason"}.")
    }

    override suspend fun extend() = command("EXTEND")
    override suspend fun retract() = command("RETRACT")
    override suspend fun stop() = command("STOP")

    override suspend fun setDeviceMode(mode: RackMode) {
        check(connection.value == ConnectionState.ONLINE) { "The rack is not reachable remotely." }
        val base = credentials.mqtt.value.baseTopic ?: throw IOException("Remote access is not set up.")
        publish("$base/mode/set", mode.name)
        // Confirmed by the next state publish; until then the previous mode stays shown.
    }

    private fun close() {
        client?.let { c -> runCatching { if (c.isConnected) c.disconnect(1000) }; runCatching { c.close() } }
        client = null
    }

    private fun reset(next: ConnectionState) {
        connection.value = next
        state.value = RackState.UNKNOWN
        sensors.value = null
        _deviceMode.value = null
        _modeSupported.value = false
        _stopLatched.value = null
        lastStateAt = 0
    }

    private companion object { const val RESULT_TIMEOUT_MS = 10_000L }
}
