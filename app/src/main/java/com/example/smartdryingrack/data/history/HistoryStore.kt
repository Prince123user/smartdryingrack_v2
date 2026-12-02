package com.example.smartdryingrack.data.history

import com.example.smartdryingrack.domain.model.RackEvent

/** One five-minute climate reading at the rack. Humidity is null when it was not measured. */
data class ClimateSample(val timestamp: Long, val celsius: Float, val humidity: Float?)

/**
 * Durable history behind [com.example.smartdryingrack.data.repository.EventLog] and
 * [com.example.smartdryingrack.data.repository.TemperatureHistory]. Calls block; callers run them
 * on a background thread.
 */
interface HistoryStore {
    fun loadEvents(limit: Int): List<RackEvent>
    fun insertEvent(event: RackEvent)
    fun markRead(id: Long)
    fun markAllRead()
    fun clearEvents()
    fun pruneEvents(olderThan: Long, keepNewest: Int)
    fun loadSamples(since: Long): List<ClimateSample>
    fun insertSample(sample: ClimateSample)
    fun pruneSamples(olderThan: Long)
}

/** For tests and previews. */
class InMemoryHistoryStore : HistoryStore {
    val events = mutableListOf<RackEvent>()
    val samples = mutableListOf<ClimateSample>()
    @Synchronized override fun loadEvents(limit: Int) = events.sortedByDescending { it.id }.take(limit)
    @Synchronized override fun insertEvent(event: RackEvent) { events.removeAll { it.id == event.id }; events += event }
    @Synchronized override fun markRead(id: Long) { events.replaceAll { if (it.id == id) it.copy(read = true) else it } }
    @Synchronized override fun markAllRead() { events.replaceAll { it.copy(read = true) } }
    @Synchronized override fun clearEvents() = events.clear()
    @Synchronized override fun pruneEvents(olderThan: Long, keepNewest: Int) {
        val keep = events.sortedByDescending { it.id }.take(keepNewest).filter { it.timestamp >= olderThan }
        events.retainAll(keep)
    }
    @Synchronized override fun loadSamples(since: Long) = samples.filter { it.timestamp >= since }.sortedBy { it.timestamp }
    @Synchronized override fun insertSample(sample: ClimateSample) { samples.removeAll { it.timestamp == sample.timestamp }; samples += sample }
    @Synchronized override fun pruneSamples(olderThan: Long) { samples.removeAll { it.timestamp < olderThan } }
}
