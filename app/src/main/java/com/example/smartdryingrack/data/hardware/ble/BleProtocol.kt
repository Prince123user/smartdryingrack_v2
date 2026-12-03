package com.example.smartdryingrack.data.hardware.ble

import com.example.smartdryingrack.domain.model.ConfirmedZone
import com.example.smartdryingrack.domain.model.LightSettings
import com.example.smartdryingrack.domain.model.LightingSnapshot
import com.example.smartdryingrack.domain.model.LightingUpdate
import com.example.smartdryingrack.domain.model.LightingZone
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.Rgb
import com.example.smartdryingrack.domain.model.StatusLightSettings
import com.example.smartdryingrack.domain.model.SystemStatusLight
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
    val wifi: RackWifiInfo,
    /** Null on firmware before 1.2.0, which has no buzzer control over Bluetooth. */
    val buzzerEnabled: Boolean? = null,
    val buzzerAvailable: Boolean? = null,
    val buzzerAutoRequired: Boolean? = null
)

private fun JSONObject.optBool(key: String): Boolean? = if (has(key) && !isNull(key)) getBoolean(key) else null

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
            json.nullableString("wifiSsid"), json.nullableString("ip")),
        buzzerEnabled = json.optBool("buzzerEnabled"),
        buzzerAvailable = json.optBool("buzzerAvailable"),
        buzzerAutoRequired = json.optBool("buzzerAutoRequired")
    )
}

/**
 * [token] is present only in answers to token requests (firmware 1.2.0+); [lights] (compact JSON)
 * in answers to lights requests and [revision] in answers to light changes.
 */
data class BleResult(val requestId: String, val accepted: Boolean, val reason: String?, val token: String? = null,
                     val lights: String? = null, val revision: Long? = null)

fun parseBleResult(body: String): BleResult = JSONObject(body).let {
    BleResult(it.getString("requestId"), it.getBoolean("accepted"), it.nullableString("reason"),
        if (it.has("token")) it.nullableString("token") else null,
        it.optJSONObject("lights")?.toString(),
        if (it.has("rev") && !it.isNull("rev")) it.getLong("rev") else null)
}

fun lightsRequest(requestId: String): String =
    JSONObject().put("requestId", requestId).put("type", "lights").toString()

/** Uses the lighting change's own id, so the rack's lastRequestId confirms it exactly like over Wi-Fi. */
fun lightRequest(update: LightingUpdate): String = JSONObject()
    .put("requestId", update.requestId).put("type", "light").put("zone", update.zone.id)
    .put("session", update.deviceSession).put("rev", update.expectedRevision)
    .put("power", update.settings.power).put("brightness", update.settings.brightness).toString()

fun buzzerRequest(requestId: String, enabled: Boolean): String =
    JSONObject().put("requestId", requestId).put("type", "buzzer").put("enabled", enabled).toString()

private val bleLightToken = Regex("[A-Za-z0-9_.-]{1,96}")

/**
 * Compact lighting state sent over Bluetooth (firmware 1.2.0+):
 * {"s":session,"v":version,"z":[[power 0|1,brightness,revision,available 0|1,lastRequestId|null] x6],"i":[r,g,b,reason]}.
 * Zones are in [LightingZone] order. Validated as strictly as the Wi-Fi document.
 */
fun parseCompactLights(body: String): LightingSnapshot {
    val json = JSONObject(body)
    val session = json.getString("s")
    require(bleLightToken.matches(session)) { "Invalid lighting session." }
    val version = json.getLong("v")
    require(version >= 0) { "Invalid lighting version." }
    val array = json.getJSONArray("z")
    require(array.length() == LightingZone.entries.size) { "The rack must report all six house-light zones." }
    val zones = LightingZone.entries.mapIndexed { index, zone ->
        val item = array.getJSONArray(index)
        require(item.length() == 5) { "Invalid ${zone.label} lighting entry." }
        val power = item.getInt(0)
        val brightness = item.getInt(1)
        val revision = item.getLong(2)
        val available = item.getInt(3)
        require(power in 0..1 && available in 0..1 && brightness in 0..100 && revision in 0..version) {
            "Invalid ${zone.label} lighting values."
        }
        val last = if (item.isNull(4)) null else item.getString(4).also { require(bleLightToken.matches(it)) { "Invalid lighting request id." } }
        zone to ConfirmedZone(LightSettings(power == 1, brightness), revision, last, available == 1)
    }.toMap()
    val indicator = json.optJSONArray("i")?.let { status ->
        require(status.length() == 4) { "Invalid status-light entry." }
        val reason = status.getString(3)
        require(reason.isNotBlank() && reason.length <= 64) { "Invalid status-light meaning." }
        SystemStatusLight(StatusLightSettings(true, Rgb(status.getInt(0), status.getInt(1), status.getInt(2)), 100), reason, reason, "solid")
    }
    return LightingSnapshot(session, version, zones, indicator, if (indicator != null) true else null)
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
