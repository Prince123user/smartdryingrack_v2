package com.example.smartdryingrack.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.data.repository.RackRepository
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import com.example.smartdryingrack.domain.model.WeatherData
import com.example.smartdryingrack.domain.repository.WeatherRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.example.smartdryingrack.automation.AutomationManager
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.smartdryingrack.domain.model.RackAction
import com.example.smartdryingrack.domain.model.CommandSource
import com.example.smartdryingrack.domain.model.CommandResult
import com.example.smartdryingrack.domain.model.RejectReason

data class HomeUiState(
    val sensorData: SensorData? = null,
    val rackState: RackState = RackState.UNKNOWN,
    val rackMode: RackMode = RackMode.MANUAL,
    val connection: ConnectionState = ConnectionState.OFFLINE,
    val rainConfirmed: Boolean = false,
    val weather: WeatherData? = null,
    val dryThreshold: Int = 90,
    /** Forecast chance at or above which automation treats rain as likely; null when forecasts are off. */
    val rainThreshold: Int? = null
) {
    /** A forecast the user asked to use, and that says rain is likely. */
    val rainForecast: Int? get() = weather?.takeIf { rainThreshold != null && !it.isSimulated && it.rainProbability >= rainThreshold }?.rainProbability
}

/** The one main action Home offers, chosen from what the rack is doing. */
enum class HomePrimary { CONNECT, RETRACT, RETRACT_URGENT, MOVING, OPEN_CONTROLS }

fun homePrimary(state: HomeUiState): HomePrimary = when {
    state.connection != ConnectionState.ONLINE -> HomePrimary.CONNECT
    state.rackState == RackState.EXTENDING || state.rackState == RackState.RETRACTING -> HomePrimary.MOVING
    state.rackMode == RackMode.MANUAL && state.rackState in setOf(RackState.EXTENDED, RackState.STOPPED, RackState.UNKNOWN) ->
        if (state.rainConfirmed || state.sensorData?.rainDetected == true || state.rainForecast != null) HomePrimary.RETRACT_URGENT
        else HomePrimary.RETRACT
    else -> HomePrimary.OPEN_CONTROLS
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val rack: RackRepository,
    weather: WeatherRepository,
    settings: SettingsRepository,
    automation: AutomationManager
) : ViewModel() {
    val likelyDry = automation.likelyDry

    private val _message = MutableStateFlow<String?>(null)
    val message = combine(_message, rack.modeMessage) { local, mode -> mode ?: local }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun setAutoMode(enabled: Boolean) { rack.setMode(if (enabled) RackMode.AUTO else RackMode.MANUAL) }

    fun retract() { viewModelScope.launch {
        _message.value = when (val result = rack.send(RackAction.RETRACT, CommandSource.MANUAL)) {
            CommandResult.Accepted -> "Retraction accepted. Waiting for telemetry."
            is CommandResult.Rejected -> rack.refusal.value?.takeIf { result.reason == RejectReason.DEVICE_REFUSED }
                ?: "Retraction unavailable. Check connection, mode and rack status in Controls."
        }
    } }

    private val base = combine(
        rack.sensorData, rack.rackState, rack.mode, rack.connection, rack.rainConfirmed
    ) { sensor, state, mode, conn, rain ->
        HomeUiState(sensorData = sensor, rackState = state, rackMode = mode, connection = conn, rainConfirmed = rain)
    }

    val uiState: StateFlow<HomeUiState> = combine(base, weather.forecast, settings.settings) { b, w, s ->
        b.copy(weather = w, dryThreshold = s.dryThresholdPercent,
            rainThreshold = if (s.useWeather) com.example.smartdryingrack.automation.DryingDecisionEngine.sensitivityToThreshold(s.rainSensitivity) else null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
