package com.example.smartdryingrack.data.repository

import com.example.smartdryingrack.data.history.ClimateSample
import com.example.smartdryingrack.data.history.HistoryStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

data class TemperaturePoint(val timestamp: Long, val celsius: Float)

/** The 0.2.x SharedPreferences format, kept to import old history once. */
fun encodeTemperatureHistory(points: List<TemperaturePoint>): String = JSONArray().apply {
    points.forEach { put(JSONObject().put("timestamp", it.timestamp).put("celsius", it.celsius.toDouble())) }
}.toString()

fun decodeTemperatureHistory(value: String): List<TemperaturePoint> {
    val array = JSONArray(value)
    return (0 until array.length()).map {
        val point = array.getJSONObject(it)
        TemperaturePoint(point.getLong("timestamp"), point.getDouble("celsius").toFloat())
    }.filter { it.timestamp > 0 && it.celsius.isFinite() && it.celsius in -50f..80f }.sortedBy { it.timestamp }.takeLast(2016)
}

const val SAMPLE_INTERVAL_MS = 5 * 60 * 1000L
/** Ninety days of five-minute samples. */
const val CLIMATE_RETENTION_MS = 90L * 24 * 60 * 60 * 1000

/** Real climate readings at the rack, one every five minutes while connected. */
@Singleton
class TemperatureHistory internal constructor(
    private val store: HistoryStore,
    private val io: ExecutorService,
    clock: () -> Long
) {
    @Inject constructor(store: HistoryStore) : this(store, Executors.newSingleThreadExecutor(), System::currentTimeMillis)

    private val _samples = MutableStateFlow(
        runCatching { io.submit<List<ClimateSample>> { store.loadSamples(clock() - CLIMATE_RETENTION_MS) }.get() }.getOrDefault(emptyList())
    )
    val samples = _samples.asStateFlow()
    private val _points = MutableStateFlow(_samples.value.map { TemperaturePoint(it.timestamp, it.celsius) })
    val points = _points.asStateFlow()

    @Synchronized fun record(timestamp: Long, celsius: Float, humidity: Float? = null) {
        if (!celsius.isFinite() || celsius !in -50f..80f || timestamp <= 0) return
        val rh = humidity?.takeIf { it.isFinite() && it in 0f..100f }
        val latest = _samples.value.lastOrNull()
        if (latest != null && timestamp - latest.timestamp < SAMPLE_INTERVAL_MS) return
        val sample = ClimateSample(timestamp, celsius, rh)
        val cutoff = timestamp - CLIMATE_RETENTION_MS
        _samples.value = _samples.value.filter { it.timestamp >= cutoff } + sample
        _points.value = _samples.value.map { TemperaturePoint(it.timestamp, it.celsius) }
        io.execute {
            store.insertSample(sample)
            store.pruneSamples(cutoff)
        }
    }
}
