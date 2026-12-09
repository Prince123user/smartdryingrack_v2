package com.example.smartdryingrack.feature.voice

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.R
import com.example.smartdryingrack.data.hardware.HybridRackController
import com.example.smartdryingrack.data.hardware.RackLightingGateway
import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.lightingAddress
import com.example.smartdryingrack.data.hardware.rest.LightingApi
import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.data.hardware.rest.WifiTransport
import com.example.smartdryingrack.data.remote.OpenMeteoWeatherRepository
import com.example.smartdryingrack.data.repository.LightCommandPhase
import com.example.smartdryingrack.data.repository.LightingConnection
import com.example.smartdryingrack.data.repository.LightingRepository
import com.example.smartdryingrack.data.repository.RackRepository
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.domain.model.*
import com.example.smartdryingrack.feature.control.rainWarning
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** [confirm] is set when a command needs a tap before it runs (extending into likely rain). */
data class VoiceUiState(
    val working: Boolean = false,
    val heard: String? = null,
    val message: String? = null,
    val failed: Boolean = false,
    val confirm: VoiceCommand? = null,
    val showHelp: Boolean = false
)

/**
 * Runs spoken commands through the same repositories as the buttons, so every safety check,
 * refusal and emergency hold applies exactly as it does on screen.
 */
@HiltViewModel
class VoiceViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rack: RackRepository,
    private val wifi: WifiRackController,
    transport: WifiTransport,
    bluetooth: BleRackController,
    private val hybrid: HybridRackController,
    private val weather: OpenMeteoWeatherRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    private val lights = LightingRepository(RackLightingGateway(LightingApi(transport::onUnauthorized, transport::openConnection), bluetooth), viewModelScope)
    private val _state = MutableStateFlow(VoiceUiState())
    val state = _state.asStateFlow()
    private var running: Job? = null

    /** Called with everything the recogniser heard, best guess first. */
    fun onHeard(alternatives: List<String>) {
        val heard = alternatives.firstOrNull()?.trim().orEmpty()
        val command = parseVoiceAlternatives(alternatives)
        if (command == null) {
            _state.value = VoiceUiState(heard = heard, failed = true, showHelp = true,
                message = context.getString(R.string.voice_not_understood, heard))
            return
        }
        // Stop never waits behind another voice command.
        if (command == VoiceCommand.Stop) running?.cancel()
        if (command == VoiceCommand.Extend && rack.mode.value == RackMode.MANUAL && rainLikely()) {
            _state.value = VoiceUiState(heard = heard, confirm = command)
            return
        }
        run(command, heard)
    }

    fun confirm() { _state.value.confirm?.let { run(it, _state.value.heard) } }
    fun dismiss() { _state.value = VoiceUiState() }
    fun showHelp() { _state.value = VoiceUiState(showHelp = true) }

    private fun rainLikely(): Boolean =
        rainWarning(rack.sensorData.value, weather.forecast.value, wifi.rackForecast.value, settings.settings.value) != null

    private fun run(command: VoiceCommand, heard: String?) {
        _state.value = VoiceUiState(working = true, heard = heard, message = context.getString(R.string.voice_working))
        running = viewModelScope.launch {
            val (ok, message) = when (command) {
                VoiceCommand.Stop -> move(RackAction.STOP, CommandSource.EMERGENCY, R.string.voice_stopping)
                VoiceCommand.Extend -> move(RackAction.EXTEND, CommandSource.MANUAL, R.string.voice_extending)
                VoiceCommand.Retract -> move(RackAction.RETRACT, CommandSource.MANUAL, R.string.voice_retracting)
                is VoiceCommand.Mode -> {
                    rack.setMode(command.mode)
                    true to context.getString(if (command.mode == RackMode.AUTO) R.string.voice_mode_auto else R.string.voice_mode_manual)
                }
                is VoiceCommand.Lights -> setLights(command)
            }
            _state.value = VoiceUiState(heard = heard, message = message, failed = !ok)
        }
    }

    private suspend fun move(action: RackAction, source: CommandSource, done: Int): Pair<Boolean, String> =
        when (val result = rack.send(action, source)) {
            CommandResult.Accepted -> true to context.getString(done)
            is CommandResult.Rejected -> false to (rack.refusal.value?.takeIf { result.reason == RejectReason.DEVICE_REFUSED }
                ?: context.getString(when (result.reason) {
                    RejectReason.OFFLINE -> R.string.reject_offline
                    RejectReason.ALREADY_THERE -> R.string.reject_already
                    RejectReason.BUSY -> R.string.reject_busy
                    RejectReason.ERROR -> R.string.reject_error
                    RejectReason.EMERGENCY_HOLD -> R.string.reject_hold
                    RejectReason.NOT_A_COMMAND -> R.string.reject_none
                    RejectReason.DEVICE_REFUSED -> R.string.reject_refused
                }))
        }

    private suspend fun setLights(command: VoiceCommand.Lights): Pair<Boolean, String> {
        val target = lightingAddress(hybrid.activeLink.value, wifi.requestedSession.value?.address)
            ?: return false to context.getString(R.string.voice_lights_offline)
        lights.open(target)
        try {
            val ready = withTimeoutOrNull(READY_MS) {
                lights.state.first { it.connection != LightingConnection.LOADING && it.connection != LightingConnection.DISCONNECTED }
            }
            if (ready?.connection != LightingConnection.READY) return false to context.getString(R.string.voice_lights_unreachable)
            val usable = command.zones.filter { ready.zones.getValue(it).confirmed?.available == true }
            if (usable.isEmpty()) return false to context.getString(R.string.voice_lights_unavailable)
            usable.forEach { zone ->
                val current = ready.zones.getValue(zone).confirmed?.settings
                // "Turn on" a light left at 0 % would give no visible light, so bring it up to full.
                val level = command.brightness ?: if (command.power == true && current?.brightness == 0) 100 else null
                level?.let { lights.brightness(zone, it) }
                command.power?.let { lights.power(zone, it) }
            }
            val settled = withTimeoutOrNull(CONFIRM_MS) {
                lights.state.first { s -> usable.all { s.zones.getValue(it).pending == null || s.zones.getValue(it).pending?.phase == LightCommandPhase.FAILED } }
            }
            val failed = settled == null || usable.any { settled.zones.getValue(it).pending != null }
            if (failed) return false to context.getString(R.string.voice_lights_not_confirmed)
            val which = if (usable.size == LightingZone.entries.size) context.getString(R.string.voice_all_lights)
                else usable.joinToString { it.label }
            return true to when {
                command.power == false -> context.getString(R.string.voice_lights_off, which)
                command.brightness != null -> context.getString(R.string.voice_lights_level, which, command.brightness)
                else -> context.getString(R.string.voice_lights_on, which)
            }
        } finally {
            lights.stop()
        }
    }

    private companion object {
        const val READY_MS = 8_000L
        const val CONFIRM_MS = 10_000L
    }
}
