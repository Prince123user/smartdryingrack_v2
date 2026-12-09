package com.example.smartdryingrack.feature.control

import com.example.smartdryingrack.automation.DryingDecisionEngine
import com.example.smartdryingrack.data.remote.FORECAST_LOOKAHEAD_MS
import com.example.smartdryingrack.domain.model.AutomationSettings
import com.example.smartdryingrack.domain.model.SensorData
import com.example.smartdryingrack.domain.model.WeatherData

/** Why extending now is likely a bad idea: rain on the sensor, or a forecast above the user's threshold. */
data class RainWarning(val detected: Boolean, val probability: Int? = null)

/** Uses the same forecast sources and threshold as automation, so the warning matches what AUTO would do. */
fun rainWarning(sensor: SensorData?, phoneForecast: WeatherData?, rackForecast: Int?, settings: AutomationSettings,
                nowMs: Long = System.currentTimeMillis()): RainWarning? {
    if (sensor?.rainDetected == true) return RainWarning(detected = true)
    val phone = phoneForecast?.takeIf { settings.useWeather && !it.isSimulated && it.forecastTime - nowMs in 0..FORECAST_LOOKAHEAD_MS }
        ?.rainProbability
    val probability = listOfNotNull(phone, rackForecast?.takeIf { settings.useWeather }).maxOrNull() ?: return null
    return if (probability >= DryingDecisionEngine.sensitivityToThreshold(settings.rainSensitivity)) RainWarning(false, probability) else null
}
