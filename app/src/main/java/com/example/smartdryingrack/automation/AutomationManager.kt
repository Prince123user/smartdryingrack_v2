package com.example.smartdryingrack.automation

import com.example.smartdryingrack.data.hardware.rest.RackRelocator
import com.example.smartdryingrack.data.remote.FORECAST_LOOKAHEAD_MS
import com.example.smartdryingrack.data.repository.EventLog
import com.example.smartdryingrack.monitoring.RackNotifier
import com.example.smartdryingrack.data.repository.TemperatureHistory
import com.example.smartdryingrack.data.repository.RackRepository
import com.example.smartdryingrack.data.repository.ScheduleRepository
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.RackAction
import com.example.smartdryingrack.domain.model.SensorData
import com.example.smartdryingrack.domain.repository.WeatherRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Runs the automation loop for the whole app process: sensors in, rack commands out. */
@Singleton
class AutomationManager @Inject constructor(
    private val rack: RackRepository,
    private val settings: SettingsRepository,
    private val schedules: ScheduleRepository,
    private val weather: WeatherRepository,
    private val temperatureHistory: TemperatureHistory,
    private val events: EventLog,
    private val notifier: RackNotifier,
    private val relocator: RackRelocator,
    private val rackSettingsSync: RackSettingsSync
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = DryingDecisionEngine()
    private val debouncer = RainDebouncer(required = 3)
    private val estimator = DryingEstimator()
    private val _likelyDry = MutableStateFlow(false)
    /** True when the humidity estimate says the current load has probably dried (no moisture sensor). */
    val likelyDry = _likelyDry.asStateFlow()

    private var started = false
    private var rainActive = false
    private var dryNotified = false
    private var sensorInvalidReported = false
    private var lastWaitReason: String? = null

    fun start() {
        if (started) return
        started = true
        notifier.start(scope)
        relocator.start(scope)
        rackSettingsSync.start(scope)
        scope.launch { rack.connect() }
        scope.launch {
            var previous = ConnectionState.OFFLINE
            rack.connection.collect { now ->
                if (now == ConnectionState.ONLINE && previous != ConnectionState.ONLINE) {
                    events.record(EventType.DEVICE_CONNECTED)
                }
                if (previous == ConnectionState.ONLINE && now != ConnectionState.ONLINE) {
                    events.record(EventType.DEVICE_DISCONNECTED)
                }
                previous = now
            }
        }
        scope.launch {
            var lastTimestamp: Long? = null
            while (true) {
                val data = rack.sensorData.value
                if (rack.connection.value == ConnectionState.ONLINE && data != null &&
                    System.currentTimeMillis() - data.timestamp in 0..6000) {
                    onSensor(data, data.timestamp != lastTimestamp)
                    lastTimestamp = data.timestamp
                } else {
                    debouncer.reset()
                    rainActive = false
                    rack.setRainConfirmed(false)
                    lastTimestamp = null
                    estimator.rackIn()
                    _likelyDry.value = false
                }
                delay(1000)
            }
        }
    }

    private suspend fun onSensor(data: SensorData, newReading: Boolean) {
        if (!data.isValid) {
            if (!sensorInvalidReported) {
                sensorInvalidReported = true
                events.record(EventType.SENSOR_INVALID)
            }
            return
        }
        sensorInvalidReported = false
        if (newReading) temperatureHistory.record(data.timestamp, data.temperature, data.humidity)

        val s = settings.settings.value
        if (newReading) debouncer.onReading(data.rainDetected)
        val rainConfirmed = debouncer.permitsRainRetraction(data.rainDetected)
        if (rainConfirmed && !rainActive) events.record(EventType.RAIN_DETECTED)
        rainActive = rainConfirmed
        rack.setRainConfirmed(rainConfirmed)

        if (rack.rackState.value == RackState.EXTENDED) estimator.rackOut(data.timestamp) else estimator.rackIn()
        if (newReading) estimator.add(DryingEstimator.Reading(data.timestamp, data.humidity, data.temperature))
        val estimated = data.clothesDryPercentage == null && estimator.likelyDry(data.timestamp)
        _likelyDry.value = estimated
        val dry = data.clothesDryPercentage?.let { engine.isDry(it, s.dryThresholdPercent) } ?: estimated
        if (dry && !dryNotified && s.clothesDryAlert) {
            dryNotified = true
            events.record(EventType.CLOTHES_DRY)
        } else if (!dry) {
            dryNotified = false
        }

        val nowMs = System.currentTimeMillis()
        val phoneProbability = weather.forecast.value
            ?.takeIf { s.useWeather && !it.isSimulated && it.forecastTime - nowMs in 0..FORECAST_LOOKAHEAD_MS }
            ?.rainProbability
        // The rack refuses EXTEND in AUTO while its own forecast says rain; decide with the same
        // information so a schedule waits instead of sending a command the rack must reject.
        val rackProbability = rackSettingsSync.rackForecastProbability?.takeIf { s.useWeather }
        val probability = listOfNotNull(phoneProbability, rackProbability).maxOrNull()

        val decision = engine.decide(
            DecisionInput(
                // Accepted intent matters for rain protection even before movement telemetry arrives.
                rackState = when (rack.pendingMovement.value) {
                    RackState.EXTENDED -> RackState.EXTENDING
                    RackState.RETRACTED -> RackState.RETRACTING
                    else -> rack.rackState.value
                },
                mode = rack.mode.value,
                rainConfirmed = rainConfirmed,
                forecastRainProbability = probability,
                rainThresholdPercent = DryingDecisionEngine.sensitivityToThreshold(s.rainSensitivity),
                scheduleWantsRackOut = schedules.schedule.value.wantsRackOut(LocalDateTime.now())
            )
        )

        when (decision.action) {
            RackAction.EXTEND, RackAction.RETRACT -> rack.send(decision.action, decision.source)
            RackAction.WAIT ->
                if (decision.reason != lastWaitReason) events.record(EventType.FORECAST_SKIP)
            else -> Unit
        }
        lastWaitReason = if (decision.action == RackAction.WAIT) decision.reason else null
    }
}
