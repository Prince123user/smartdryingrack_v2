package com.example.smartdryingrack.data.hardware.rest

import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.SensorData
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

/** Plain HTTP is restricted to a private IPv4 address on the user's home network. */
fun normalizeRackUrl(value: String): String {
    val uri = try { URI(value.trim()) } catch (_: Exception) { throw IllegalArgumentException("Enter a valid rack URL.") }
    require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()) { "Use an http:// or https:// rack address." }
    require(uri.userInfo == null && uri.query == null && uri.fragment == null && uri.path in listOf("", "/")) {
        "Enter only the rack address and optional port, without a path or credentials."
    }
    require(uri.port == -1 || uri.port in 1..65535) { "Invalid port." }
    if (uri.scheme == "http") {
        val parts = uri.host.split(".").map { it.toIntOrNull() }
        require(parts.size == 4 && parts.all { it != null && it in 0..255 } &&
            (parts[0] == 10 || parts[0] == 192 && parts[1] == 168 || parts[0] == 172 && parts[1] in 16..31)) {
            "HTTP requires a private Wi-Fi IPv4 address, such as http://192.168.1.50. Use HTTPS elsewhere."
        }
    }
    return uri.toString().trimEnd('/')
}

data class RackSnapshot(val state: RackState, val sensors: SensorData, val firmware: String?,
                        val buzzerEnabled: Boolean? = null, val rainRaw: Int? = null, val motionReason: String? = null, val mode: RackMode? = null, val stopLatched: Boolean? = null, val buzzerAutoRequired: Boolean? = null, val buzzerAvailable: Boolean? = null,
                        /** True when limit switches confirm the position (firmware 1.2.0+). */
                        val positionMeasured: Boolean? = null,
                        /** The rack's own fresh forecast peak, 0..100 (firmware 1.2.0+). */
                        val forecastRainProbability: Int? = null)

fun parseRackSnapshot(body: String, receivedAt: Long): RackSnapshot {
    val json = JSONObject(body)
    val state = RackState.valueOf(json.getString("state"))
    val sensors = json.getJSONObject("sensors")
    require(sensors.get("temperature") is Number && sensors.get("humidity") is Number && sensors.get("rainDetected") is Boolean) { "Invalid sensor value types." }
    val dryness = sensors.opt("clothesDryPercentage")
    require(dryness == null || dryness == JSONObject.NULL || (dryness is Number && dryness.toDouble() in 0.0..100.0 && dryness.toDouble() % 1.0 == 0.0)) { "Invalid dryness reading." }
    val data = SensorData(
        temperature = sensors.getDouble("temperature").toFloat(),
        humidity = sensors.getDouble("humidity").toFloat(),
        rainDetected = sensors.getBoolean("rainDetected"),
        clothesDryPercentage = if (sensors.has("clothesDryPercentage") && !sensors.isNull("clothesDryPercentage"))
            sensors.getInt("clothesDryPercentage") else null,
        timestamp = receivedAt
    )
    require(data.isValid) { "The rack returned invalid sensor readings." }
    val buzzer = json.opt("buzzerEnabled").takeUnless { it == JSONObject.NULL }
    require(buzzer == null || buzzer is Boolean) { "Invalid buzzer setting." }
    val availableBuzzer = json.opt("buzzerAvailable").takeUnless { it == JSONObject.NULL }
    require(availableBuzzer == null || availableBuzzer is Boolean) { "Invalid buzzer availability." }
    val autoBuzzer = json.opt("buzzerAutoRequired").takeUnless { it == JSONObject.NULL }
    require(autoBuzzer == null || autoBuzzer is Boolean) { "Invalid automatic buzzer policy." }
    val raw = sensors.opt("rainRaw").takeUnless { it == JSONObject.NULL }
    require(raw == null || raw is Number && raw.toDouble() in 0.0..4095.0 && raw.toDouble() % 1.0 == 0.0) { "Invalid rain sensor reading." }
    val mode = json.opt("mode").takeUnless { it == JSONObject.NULL }
    require(mode == null || mode is String && mode in setOf("AUTO", "MANUAL")) { "Invalid device mode." }
    val stop = json.opt("stopLatched").takeUnless { it == JSONObject.NULL }
    require(stop == null || stop is Boolean) { "Invalid STOP latch." }
    val positionMeasured = json.opt("positionMeasured").takeUnless { it == JSONObject.NULL } as? Boolean
    val forecast = (json.opt("forecastRainProbability") as? Number)?.toInt()?.takeIf { it in 0..100 }
    return RackSnapshot(state, data, json.optString("firmwareVersion").takeIf { it.isNotBlank() },
        buzzer as Boolean?, (raw as Number?)?.toInt(), json.optString("motionReason").takeIf { it.isNotBlank() },
        (mode as String?)?.let(RackMode::valueOf), stop as Boolean?, autoBuzzer as Boolean?, availableBuzzer as Boolean?,
        positionMeasured, forecast)
}

open class RackHttpException(val statusCode: Int, val body: String? = null) : IOException("Rack returned HTTP $statusCode.")

/** Firmware 1.2.0+ refuses changes without the rack's access token. */
class RackUnauthorizedException : RackHttpException(401) {
    override val message: String
        get() = "The rack needs its access token. Connect over Bluetooth once (Settings → Device) " +
            "or enter the token shown on the rack's Serial Monitor."
}

/** Never retries a motor command; firmware must deduplicate its requestId. */
class RackApi(
    private val onUnauthorized: () -> Unit = {},
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    fun status(baseUrl: String): RackSnapshot =
        parseRackSnapshot(request(baseUrl, "/api/status"), System.currentTimeMillis())

    fun command(baseUrl: String, action: String) {
        require(action in setOf("EXTEND", "RETRACT", "STOP"))
        val body = JSONObject().put("action", action).put("requestId", UUID.randomUUID().toString()).toString()
        val text = try {
            request(baseUrl, "/api/commands", body)
        } catch (e: RackHttpException) {
            // 409 carries {"accepted":false,"reason":...}: a deliberate refusal, not a fault.
            if (e.statusCode == 409 && e.body != null) e.body else throw e
        }
        val response = JSONObject(text)
        if (!response.optBoolean("accepted", false)) {
            throw com.example.smartdryingrack.data.hardware.RackCommandRefusedException(response.optString("reason").ifBlank { null })
        }
    }

    fun setBuzzer(baseUrl: String, enabled: Boolean): Boolean {
        val body = JSONObject().put("enabled", enabled).put("requestId", UUID.randomUUID().toString()).toString()
        val response = JSONObject(request(baseUrl, "/api/buzzer", body))
        if (response.opt("accepted") != true || response.opt("buzzerEnabled") !is Boolean || response.getBoolean("buzzerEnabled") != enabled) {
            throw IOException("The rack did not confirm the requested buzzer setting. Update the ESP32 firmware.")
        }
        return response.getBoolean("buzzerEnabled")
    }

    fun setMode(baseUrl: String, mode: RackMode): RackMode {
        val body = JSONObject().put("mode", mode.name).toString()
        val actual = JSONObject(request(baseUrl, "/api/config", body))
        if (actual.opt("mode") != mode.name) throw IOException("The ESP32 did not confirm the requested mode.")
        return mode
    }

    /** Rack-side forecast (firmware 1.2.0+): null location turns it off. */
    fun setForecast(baseUrl: String, latitude: Double?, longitude: Double?, thresholdPercent: Int) {
        require(thresholdPercent in 1..100)
        require((latitude == null) == (longitude == null))
        val body = JSONObject()
            .put("forecastLatitude", latitude ?: JSONObject.NULL)
            .put("forecastLongitude", longitude ?: JSONObject.NULL)
            .put("forecastRainThreshold", thresholdPercent)
        val actual = JSONObject(request(baseUrl, "/api/config", body.toString()))
        if (actual.optInt("forecastRainThreshold", -1) != thresholdPercent) {
            throw IOException("The rack did not confirm its forecast settings. Update the ESP32 firmware to 1.2.0.")
        }
    }

    /** Points the rack at the user's MQTT broker (firmware 1.2.0+). */
    fun setMqtt(baseUrl: String, enabled: Boolean, host: String, port: Int, tls: Boolean, username: String, password: String) {
        val body = JSONObject().put("enabled", enabled).put("host", host).put("port", port).put("tls", tls)
            .put("username", username).put("password", password).toString()
        val actual = JSONObject(request(baseUrl, "/api/mqtt", body))
        if (actual.optBoolean("enabled") != enabled || actual.optString("host") != host) {
            throw IOException("The rack did not confirm its MQTT settings.")
        }
    }

    internal fun request(baseUrl: String, path: String, body: String? = null): String {
        val connection = connectionFactory(URI(normalizeRackUrl(baseUrl) + path).toURL())
        try {
            connection.connectTimeout = 2500
            connection.readTimeout = 2500
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Connection", "close")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            if (connection.responseCode == 401) { onUnauthorized(); throw RackUnauthorizedException() }
            if (connection.responseCode !in 200..299) {
                val error = try {
                    connection.errorStream?.bufferedReader()?.use { reader ->
                        val buffer = CharArray(4096)
                        val read = reader.read(buffer)
                        if (read > 0) String(buffer, 0, read) else null
                    }
                } catch (_: IOException) { null }
                throw RackHttpException(connection.responseCode, error)
            }
            return connection.inputStream.bufferedReader().use {
                val buffer = CharArray(65537)
                var count = 0
                while (count < buffer.size) {
                    val read = it.read(buffer, count, buffer.size - count)
                    if (read < 0) break
                    count += read
                }
                require(count <= 65536) { "Rack response is too large." }
                String(buffer, 0, count)
            }
        } finally {
            connection.disconnect()
        }
    }
}
