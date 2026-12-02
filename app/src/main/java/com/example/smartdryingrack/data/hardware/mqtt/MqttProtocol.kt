package com.example.smartdryingrack.data.hardware.mqtt

import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import org.json.JSONObject

/** Retained state the rack publishes on smartrack/<id>/state (firmware 1.2.0+). */
data class MqttRackStatus(
    val state: RackState,
    val mode: RackMode,
    val stopLatched: Boolean,
    /** Readings are NaN when the rack's DHT22 is unavailable, never invented. */
    val sensors: SensorData,
    val motionReason: String?,
    val firmware: String?
)

fun parseMqttStatus(body: String, receivedAt: Long): MqttRackStatus {
    val json = JSONObject(body)
    val dhtValid = json.getBoolean("dhtValid")
    val temperature = if (dhtValid) json.getDouble("temperature").toFloat() else Float.NaN
    val humidity = if (dhtValid) json.getDouble("humidity").toFloat() else Float.NaN
    return MqttRackStatus(
        state = RackState.valueOf(json.getString("state")),
        mode = RackMode.valueOf(json.getString("mode")),
        stopLatched = json.getBoolean("stopLatched"),
        sensors = SensorData(temperature, humidity, json.getBoolean("rainDetected"), null, receivedAt),
        motionReason = json.optString("motionReason").ifBlank { null },
        firmware = json.optString("firmwareVersion").ifBlank { null }
    )
}

data class MqttResult(val requestId: String?, val accepted: Boolean, val reason: String?)

fun parseMqttResult(body: String): MqttResult = JSONObject(body).let {
    MqttResult(if (it.isNull("requestId")) null else it.getString("requestId"), it.getBoolean("accepted"),
        if (it.has("reason") && !it.isNull("reason")) it.getString("reason") else null)
}

fun mqttCommand(requestId: String, action: String): String =
    JSONObject().put("requestId", requestId).put("action", action).toString()

/** A retained state older than this is not live telemetry (the rack republishes every 30 s). */
const val MQTT_STATE_MAX_AGE_MS = 75_000L
