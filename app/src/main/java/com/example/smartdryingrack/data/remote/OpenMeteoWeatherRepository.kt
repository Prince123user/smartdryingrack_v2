package com.example.smartdryingrack.data.remote

import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.domain.model.WeatherData
import com.example.smartdryingrack.domain.model.WeatherLocation
import com.example.smartdryingrack.domain.repository.WeatherRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Hours ahead the forecast may influence the rack; matches the automation forecast window. */
const val FORECAST_LOOKAHEAD_MS = 3 * 60 * 60 * 1000L
private const val HOUR_MS = 60 * 60 * 1000L

/**
 * Peak rain probability over the hours that end within the lookahead window.
 * [WeatherData.forecastTime] is the end of the peak hour, so it stays in the future while that hour lasts.
 */
fun parseOpenMeteoForecast(body: String, now: Long): WeatherData {
    val json = JSONObject(body)
    val current = json.getJSONObject("current")
    val hourly = json.getJSONObject("hourly")
    val times = hourly.getJSONArray("time")
    val probabilities = hourly.getJSONArray("precipitation_probability")
    require(times.length() == probabilities.length()) { "Mismatched hourly forecast arrays." }
    var peakEnd = 0L
    var peak = -1
    for (i in 0 until times.length()) {
        if (probabilities.isNull(i)) continue
        val end = times.getLong(i) * 1000 + HOUR_MS
        if (end <= now || end > now + FORECAST_LOOKAHEAD_MS) continue
        val probability = probabilities.getInt(i)
        require(probability in 0..100) { "Invalid rain probability." }
        if (probability > peak) { peak = probability; peakEnd = end }
    }
    require(peak >= 0) { "Forecast has no upcoming hours." }
    return WeatherData(
        temperature = current.getDouble("temperature_2m"),
        humidity = current.getDouble("relative_humidity_2m").roundToInt(),
        rainProbability = peak,
        condition = weatherCondition(current.getInt("weather_code")),
        windSpeed = current.getDouble("wind_speed_10m"),
        forecastTime = peakEnd
    )
}

fun parseOpenMeteoLocations(body: String): List<WeatherLocation> {
    val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
    return (0 until results.length()).map { index ->
        val item = results.getJSONObject(index)
        val label = listOf(item.getString("name"), item.optString("admin1"), item.optString("country"))
            .filter { it.isNotBlank() }.distinct().joinToString(", ")
        WeatherLocation(label, item.getDouble("latitude"), item.getDouble("longitude"))
    }
}

/** WMO weather interpretation codes used by Open-Meteo. */
fun weatherCondition(code: Int): String = when (code) {
    0 -> "Clear sky"
    1 -> "Mainly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    in 51..57 -> "Drizzle"
    in 61..67 -> "Rain"
    in 71..77 -> "Snow"
    in 80..82 -> "Rain showers"
    85, 86 -> "Snow showers"
    in 95..99 -> "Thunderstorm"
    else -> "Unknown"
}

private fun httpGet(url: URL): String {
    // HTTPS uses Android's default (Internet) network, not the rack's local Wi-Fi binding.
    val connection = url.openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    try {
        if (connection.responseCode !in 200..299) throw IOException("Forecast service returned HTTP ${connection.responseCode}.")
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally { connection.disconnect() }
}

/** Open-Meteo forecasts (no API key). Only fetched forecasts are published; a failing source ages out. */
@Singleton
class OpenMeteoWeatherRepository @Inject constructor(settings: SettingsRepository) : WeatherRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _forecast = MutableStateFlow<WeatherData?>(null)
    override val forecast = _forecast.asStateFlow()
    private val _problem = MutableStateFlow<String?>(null)
    val problem = _problem.asStateFlow()
    private var lastSuccessAt = 0L

    init {
        scope.launch {
            settings.settings.map { it.useWeather to it.weatherLocation }.distinctUntilChanged()
                .collectLatest { (enabled, location) ->
                    _forecast.value = null
                    _problem.value = null
                    if (!enabled || location == null) return@collectLatest
                    while (true) {
                        refresh(location)
                        delay(REFRESH_MS)
                    }
                }
        }
    }

    private fun refresh(location: WeatherLocation) {
        try {
            val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}" +
                "&longitude=${location.longitude}&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m" +
                "&hourly=precipitation_probability&forecast_hours=4&timeformat=unixtime&timezone=GMT")
            _forecast.value = parseOpenMeteoForecast(httpGet(url), System.currentTimeMillis())
            lastSuccessAt = System.currentTimeMillis()
            _problem.value = null
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _problem.value = "Forecast unavailable. The rain sensor still protects the rack."
            if (System.currentTimeMillis() - lastSuccessAt > STALE_MS) _forecast.value = null
        }
    }

    suspend fun searchLocations(query: String): List<WeatherLocation> = withContext(Dispatchers.IO) {
        val name = URLEncoder.encode(query.trim(), "UTF-8")
        parseOpenMeteoLocations(httpGet(URL("https://geocoding-api.open-meteo.com/v1/search?name=$name&count=5&language=en&format=json")))
    }

    private companion object {
        const val REFRESH_MS = 30 * 60 * 1000L
        const val STALE_MS = 90 * 60 * 1000L
    }
}
