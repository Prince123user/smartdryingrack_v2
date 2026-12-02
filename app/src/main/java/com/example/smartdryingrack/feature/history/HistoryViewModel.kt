package com.example.smartdryingrack.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.data.repository.EventLog
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import com.example.smartdryingrack.data.repository.TemperatureHistory
import com.example.smartdryingrack.data.repository.TemperaturePoint
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class HistoryUiState(
    val rainSaves: Int = 0,
    val manualOps: Int = 0,
    val autoOps: Int = 0,
    val dryAlerts: Int = 0,
    val recent: List<RackEvent> = emptyList(),
    val temperatures: List<TemperaturePoint> = emptyList(),
    val month: MonthStats = MonthStats()
)

data class MonthStats(
    val rainRetractions: Int = 0,
    val automaticMoves: Int = 0,
    val dryLoads: Int = 0,
    /** Mean time from an extension to the following "clothes dry" event, when there is one. */
    val averageDryingMinutes: Int? = null
)

private val EXTENSIONS = setOf(EventType.MANUAL_EXTEND, EventType.SCHEDULE_EXTEND)
private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Statistics over the last 30 days of real events. */
fun monthStats(events: List<RackEvent>, now: Long): MonthStats {
    val recent = events.filter { it.timestamp in (now - 30 * DAY_MS)..now }.sortedBy { it.timestamp }
    val dryingMinutes = mutableListOf<Long>()
    var extendedAt: Long? = null
    for (event in recent) {
        when (event.type) {
            in EXTENSIONS -> extendedAt = event.timestamp
            EventType.CLOTHES_DRY -> extendedAt?.let { start ->
                val minutes = (event.timestamp - start) / 60_000
                if (minutes in 1..(DAY_MS / 60_000)) dryingMinutes += minutes
                extendedAt = null
            }
            EventType.RAIN_RETRACT, EventType.FORECAST_RETRACT, EventType.SCHEDULE_RETRACT, EventType.MANUAL_RETRACT -> extendedAt = null
            else -> Unit
        }
    }
    return MonthStats(
        rainRetractions = recent.count { it.type == EventType.RAIN_RETRACT },
        automaticMoves = recent.count { it.type in AUTOMATIC },
        dryLoads = recent.count { it.type == EventType.CLOTHES_DRY },
        averageDryingMinutes = dryingMinutes.takeIf { it.isNotEmpty() }?.average()?.toInt()
    )
}

private val MANUAL = setOf(EventType.MANUAL_EXTEND, EventType.MANUAL_RETRACT)
private val AUTOMATIC = setOf(
    EventType.RAIN_RETRACT, EventType.FORECAST_RETRACT, EventType.SCHEDULE_EXTEND, EventType.SCHEDULE_RETRACT
)

@HiltViewModel
class HistoryViewModel @Inject constructor(log: EventLog, temperatureHistory: TemperatureHistory) : ViewModel() {
    val uiState: StateFlow<HistoryUiState> = combine(log.events, temperatureHistory.points) { events, temperatures ->
        HistoryUiState(
            rainSaves = events.count { it.type == EventType.RAIN_RETRACT },
            manualOps = events.count { it.type in MANUAL },
            autoOps = events.count { it.type in AUTOMATIC },
            dryAlerts = events.count { it.type == EventType.CLOTHES_DRY },
            recent = events,
            temperatures = temperatures,
            month = monthStats(events, System.currentTimeMillis())
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())
}
