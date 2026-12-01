package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.remote.parseOpenMeteoForecast
import com.example.smartdryingrack.data.remote.parseOpenMeteoLocations
import com.example.smartdryingrack.domain.model.WeatherLocation
import org.junit.Assert.*
import org.junit.Test

class WeatherParsingTest {
    private val hour = 3_600_000L
    private val start = 1_764_000_000L // Whole hour, seconds.

    private fun forecast(probabilities: String) = """
        {"current":{"temperature_2m":29.4,"relative_humidity_2m":71,"weather_code":61,"wind_speed_10m":9.5},
         "hourly":{"time":[$start,${start + 3600},${start + 7200},${start + 10800}],"precipitation_probability":$probabilities}}
    """.trimIndent()

    @Test fun peakProbabilityWithinLookaheadEndsWithItsHour() {
        val now = start * 1000 + 20 * 60_000 // 20 minutes into the first hour.
        val weather = parseOpenMeteoForecast(forecast("[10,80,40,95]"), now)
        assertEquals(80, weather.rainProbability) // 95% hour ends after the 3-hour window.
        assertEquals(start * 1000 + 2 * hour, weather.forecastTime)
        assertEquals("Rain", weather.condition)
        assertEquals(71, weather.humidity)
        assertFalse(weather.isSimulated)
    }

    @Test fun finishedHoursAndMissingValuesAreIgnored() {
        val now = start * 1000 + hour + 1
        val weather = parseOpenMeteoForecast(forecast("[100,null,30,20]"), now)
        assertEquals(30, weather.rainProbability)
    }

    @Test fun forecastWithoutUpcomingHoursIsRejected() {
        val now = start * 1000 + 10 * hour
        assertThrows(IllegalArgumentException::class.java) { parseOpenMeteoForecast(forecast("[10,20,30,40]"), now) }
    }

    @Test fun invalidProbabilityIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { parseOpenMeteoForecast(forecast("[140,0,0,0]"), start * 1000) }
    }

    @Test fun geocodingResultsBuildReadableNames() {
        val body = """{"results":[{"name":"Cebu City","latitude":10.3,"longitude":123.9,"admin1":"Central Visayas","country":"Philippines"},
            {"name":"Singapore","latitude":1.29,"longitude":103.85,"admin1":"Singapore","country":"Singapore"}]}"""
        assertEquals(listOf(WeatherLocation("Cebu City, Central Visayas, Philippines", 10.3, 123.9),
            WeatherLocation("Singapore", 1.29, 103.85)), parseOpenMeteoLocations(body))
        assertEquals(emptyList<WeatherLocation>(), parseOpenMeteoLocations("""{"generationtime_ms":0.2}"""))
    }
}
