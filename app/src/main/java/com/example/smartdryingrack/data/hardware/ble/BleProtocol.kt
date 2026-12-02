package com.example.smartdryingrack.data.hardware.ble

import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import org.json.JSONObject
import java.util.UUID

/** GATT layout of firmware 1.1.7+ (see "Bluetooth LE" in SmartDryingRack.ino). */
object RackBle {
    val SERVICE: UUID = UUID.fromString("6e5a1000-3c1b-4b8e-9a2d-5f7c8e2a9b01")
    val STATUS: UUID = UUID.fromString("6e5a1001-3c1b-4b8e-9a2d-5f7c8e2a9b01")
    val CONTROL: UUID = UUID.fromString("6e5a1002-3c1b-4b8e-9a2d-5f7c8e2a9b01")
    val RESULT: UUID = UUID.fromString("6e5a1003-3c1b-4b8e-9a2d-5f7c8e2a9b01")
    val CLIENT_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val MTU = 517
}

/** What the rack reports about its own Wi-Fi, so the app can learn or repair the Wi-Fi address. */
data class RackWifiInfo(val configured: Boolean, val connected: Boolean, val ssid: String?, val ip: String?)

data class BleStatus(
    val state: RackState,
    val mode: RackMode,
    val stopLatched: Boolean,
    /** Readings are marked invalid (NaN) when the DHT22 is unavailable, never invented. */
    val sensors: SensorData,
    val firmware: String?,
    val deviceId: String?,
    val wifi: RackWifiInfo
)

private fun JSONObject.nullableString(key: String): String? = if (isNull(key)) null else getString(key)

fun parseBleStatus(body: String, receivedAt: Long): BleStatus {
    val json = JSONObject(body)
    val dhtValid = json.getBoolean("dhtValid")
    val temperature = if (dhtValid) json.getDouble("temperature").toFloat() else Float.NaN
    val humidity = if (dhtValid) json.getDouble("humidity").toFloat() else Float.NaN
    return BleStatus(
        state = RackState.valueOf(json.getString("state")),
        mode = RackMode.valueOf(json.getString("mode")),
        stopLatched = json.getBoolean("stopLatched"),
        sensors = SensorData(temperature, humidity, json.getBoolean("rainDetected"), null, receivedAt),
        firmware = json.optString("firmwareVersion").ifBlank { null },
        deviceId = json.optString("deviceId").ifBlank { null },
        wifi = RackWifiInfo(json.optBoolean("wifiConfigured"), json.optBoolean("wifiConnected"),
            json.nullableString("wifiSsid"), json.nullableString("ip"))
    )
}

/** [token] is present only in answers to token requests (firmware 1.2.0+). */
data class BleResult(val requestId: String, val accepted: Boolean, val reason: String?, val token: String? = null)

fun parseBleResult(body: String): BleResult = JSONObject(body).let {
    BleResult(it.getString("requestId"), it.getBoolean("accepted"), it.nullableString("reason"),
        if (it.has("token")) it.nullableString("token") else null)
}

/** Asks for the Wi-Fi access token; [rotate] replaces it, signing out every other phone. */
fun tokenRequest(requestId: String, rotate: Boolean = false): String =
    JSONObject().put("requestId", requestId).put("type", if (rotate) "rotateToken" else "token").toString()

/** Firmware tokens allow letters, digits, '.', '_' and '-'. */
fun newBleRequestId(): String = UUID.randomUUID().toString()

fun commandRequest(requestId: String, action: String): String =
    JSONObject().put("requestId", requestId).put("type", "command").put("action", action).toString()

fun modeRequest(requestId: String, mode: RackMode): String =
    JSONObject().put("requestId", requestId).put("type", "mode").put("mode", mode.name).toString()

/** Mirrors the firmware rule: SSID 1..32 bytes; password empty (open network) or 8..63 characters. */
fun wifiCredentialProblem(ssid: String, password: String): String? = when {
    ssid.isBlank() -> "Enter the Wi-Fi network name."
    ssid.toByteArray().size > 32 -> "Wi-Fi network names are at most 32 characters."
    password.isNotEmpty() && password.length !in 8..63 -> "Wi-Fi passwords are 8 to 63 characters (leave empty for an open network)."
    else -> null
}

fun wifiRequest(requestId: String, ssid: String, password: String): String =
    JSONObject().put("requestId", requestId).put("type", "wifi").put("ssid", ssid).put("password", password).toString()
