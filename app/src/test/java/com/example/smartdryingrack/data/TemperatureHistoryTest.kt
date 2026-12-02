package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.history.ClimateSample
import com.example.smartdryingrack.data.history.InMemoryHistoryStore
import com.example.smartdryingrack.data.repository.*
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackEvent
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TemperatureHistoryTest {
    private fun ExecutorService.flush() { shutdown(); assertTrue(awaitTermination(5, TimeUnit.SECONDS)) }

    @Test fun legacyHistoryRoundTripSortsRealMeasurements() {
        val samples = listOf(TemperaturePoint(2000, 32.5f), TemperaturePoint(1000, 29f))
        assertEquals(samples.sortedBy { it.timestamp }, decodeTemperatureHistory(encodeTemperatureHistory(samples)))
        assertTrue(decodeTemperatureHistory("[]").isEmpty())
    }

    @Test fun recordingRejectsInvalidAndOverFrequentSamplesAndPersistsTheNextSample() {
        val store = InMemoryHistoryStore().apply { samples += ClimateSample(1000, 28f, null) }
        val io = Executors.newSingleThreadExecutor()
        val history = TemperatureHistory(store, io) { 2000 }
        assertEquals(listOf(TemperaturePoint(1000, 28f)), history.points.value)
        history.record(2000, 29f)
        history.record(301000, Float.NaN)
        history.record(301000, 999f)
        history.record(301000, 30f, humidity = 61f)
        io.flush()
        assertEquals(listOf(TemperaturePoint(1000, 28f), TemperaturePoint(301000, 30f)), history.points.value)
        assertEquals(listOf(ClimateSample(1000, 28f, null), ClimateSample(301000, 30f, 61f)), store.loadSamples(0))
    }

    @Test fun samplesOlderThanNinetyDaysAreDropped() {
        val now = CLIMATE_RETENTION_MS + 10 * SAMPLE_INTERVAL_MS
        val store = InMemoryHistoryStore().apply { samples += ClimateSample(1, 20f, null); samples += ClimateSample(now - SAMPLE_INTERVAL_MS, 21f, 50f) }
        val io = Executors.newSingleThreadExecutor()
        val history = TemperatureHistory(store, io) { now }
        assertEquals(1, history.points.value.size)
        history.record(now, 22f, 49f)
        io.flush()
        assertEquals(listOf(now - SAMPLE_INTERVAL_MS, now), store.samples.map { it.timestamp }.sorted())
    }

    @Test fun eventLogUpdatesAtOnceAndPersistsInOrder() {
        val store = InMemoryHistoryStore().apply { events += RackEvent(7, EventType.RAIN_RETRACT, 100) }
        val io = Executors.newSingleThreadExecutor()
        val log = EventLog(store, io) { 5000 }
        log.record(EventType.CLOTHES_DRY)
        assertEquals(listOf(8L, 7L), log.events.value.map { it.id })
        log.markRead(8)
        assertTrue(log.events.value.first().read)
        io.flush()
        assertEquals(listOf(RackEvent(8, EventType.CLOTHES_DRY, 5000, read = true), RackEvent(7, EventType.RAIN_RETRACT, 100)),
            store.loadEvents(10))
    }
}
