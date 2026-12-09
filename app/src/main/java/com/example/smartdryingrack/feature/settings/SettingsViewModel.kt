package com.example.smartdryingrack.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.data.remote.OpenMeteoWeatherRepository
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.data.repository.DevicePreferences
import com.example.smartdryingrack.domain.model.AutomationSettings
import com.example.smartdryingrack.domain.model.WeatherLocation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LocationSearch(val searching: Boolean = false, val results: List<WeatherLocation> = emptyList(), val message: String? = null)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    preferences: DevicePreferences,
    private val weather: OpenMeteoWeatherRepository
) : ViewModel() {
    val address = preferences.address
    val settings: StateFlow<AutomationSettings> = settingsRepository.settings
    val forecast = weather.forecast
    val forecastProblem = weather.problem
    private val _locationSearch = MutableStateFlow(LocationSearch())
    val locationSearch = _locationSearch.asStateFlow()

    fun isOnboardingCompleted() = settingsRepository.isOnboardingCompleted()
    fun completeOnboarding() = settingsRepository.completeOnboarding()

    fun update(transform: (AutomationSettings) -> AutomationSettings) {
        settingsRepository.update(transform)
    }

    fun searchLocation(query: String) {
        if (query.isBlank() || _locationSearch.value.searching) return
        _locationSearch.value = LocationSearch(searching = true)
        viewModelScope.launch {
            _locationSearch.value = try {
                val results = weather.searchLocations(query)
                LocationSearch(results = results, message = if (results.isEmpty()) "No places found for \"${query.trim()}\"." else null)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                LocationSearch(message = "Place search needs an Internet connection. Try again.")
            }
        }
    }

    fun chooseLocation(location: WeatherLocation) {
        update { it.copy(weatherLocation = location, useWeather = true) }
        _locationSearch.value = LocationSearch()
    }
}
