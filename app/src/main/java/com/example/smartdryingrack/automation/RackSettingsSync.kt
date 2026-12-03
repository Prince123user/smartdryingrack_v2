package com.example.smartdryingrack.automation

import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.data.repository.DevicePreferences
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.data.security.RackCredentials
import com.example.smartdryingrack.domain.model.ConnectionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** What the rack's own forecast should be set to: null location = off. */
data class RackForecastSetting(val latitude: Double?, val longitude: Double?, val thresholdPercent: Int)

fun desiredRackForecast(useWeather: Boolean, latitude: Double?, longitude: Double?, sensitivity: Float): RackForecastSetting =
    RackForecastSetting(
        latitude?.takeIf { useWeather && longitude != null },
        longitude?.takeIf { useWeather && latitude != null },
        DryingDecisionEngine.sensitivityToThreshold(sensitivity)
    )

/** Firmware 1.2.0 added the rack-side forecast and MQTT settings. */
fun firmwareAtLeast(version: String?, major: Int, minor: Int): Boolean {
    val parts = version?.split(".")?.mapNotNull { it.toIntOrNull() } ?: return false
    if (parts.size < 2) return false
    return parts[0] > major || parts[0] == major && parts[1] >= minor
}

/**
 * Keeps settings that live on the rack in step with the app: the forecast location (so AUTO
 * keeps reacting to forecasts when no phone is near) and the rack's id for remote access.
 */
@Singleton
class RackSettingsSync @Inject constructor(
    private val wifi: WifiRackController,
    private val settings: SettingsRepository,
    private val devicePreferences: DevicePreferences,
    private val credentials: RackCredentials
) {
    private val _forecastSyncProblem = MutableStateFlow<String?>(null)
    val forecastSyncProblem = _forecastSyncProblem.asStateFlow()
    private var applied: Pair<String, RackForecastSetting>? = null
    /** Peak rain chance from the rack's own forecast (firmware 1.2+), when it has a fresh one. */
    val rackForecastProbability get() = wifi.rackForecast.value

    fun start(scope: CoroutineScope) {
        scope.launch {
            devicePreferences.deviceId.collect { id -> id?.let(credentials::rememberDeviceId) }
        }
        scope.launch {
            combine(wifi.observeConnection(), wifi.firmware, wifi.requestedSession, settings.settings) { connection, firmware, session, s ->
                val location = s.weatherLocation
                Triple(connection == ConnectionState.ONLINE && firmwareAtLeast(firmware, 1, 2), session?.address,
                    desiredRackForecast(s.useWeather, location?.latitude, location?.longitude, s.rainSensitivity))
            }.distinctUntilChanged().collectLatest { (ready, address, desired) ->
                if (!ready || address == null || applied == address to desired) return@collectLatest
                try {
                    wifi.setForecast(desired.latitude, desired.longitude, desired.thresholdPercent)
                    applied = address to desired
                    _forecastSyncProblem.value = null
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    _forecastSyncProblem.value = e.message ?: "The rack's forecast settings could not be updated."
                }
            }
        }
    }
}
