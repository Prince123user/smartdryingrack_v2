package com.example.smartdryingrack.automation

/**
 * Estimates when a load has likely finished drying, for racks without a clothes-moisture sensor.
 *
 * Wet clothes raise the humidity right around the rack's DHT22. As they dry, that humidity falls
 * and then levels off at the surrounding air's value. The estimate says "likely dry" once:
 *  - the rack has been out for at least [minimumOutMs],
 *  - humidity over the last [plateauWindowMs] stays within [plateauBandRh] (it has levelled off),
 *  - humidity has dropped by at least [minimumDropRh] since the load went out, and
 *  - temperature has not fallen by more than [maxTemperatureFallC] in that window
 *    (cooling air raises relative humidity and would hide or fake a plateau).
 * It is an estimate from ambient readings, never a measurement of the clothes, and the UI says so.
 */
class DryingEstimator(
    private val minimumOutMs: Long = 45 * 60_000L,
    private val plateauWindowMs: Long = 30 * 60_000L,
    private val plateauBandRh: Float = 2.5f,
    private val minimumDropRh: Float = 3f,
    private val maxTemperatureFallC: Float = 1.5f
) {
    data class Reading(val timestamp: Long, val humidity: Float, val celsius: Float)

    private val readings = ArrayDeque<Reading>()
    private var outSince: Long? = null

    /** Called when the rack is confirmed out; a new load starts a new estimate. */
    fun rackOut(timestamp: Long) {
        if (outSince == null) { outSince = timestamp; readings.clear() }
    }

    /** Called when the rack comes in or the link is lost; the estimate restarts next time. */
    fun rackIn() { outSince = null; readings.clear() }

    fun add(reading: Reading) {
        if (outSince == null || !reading.humidity.isFinite() || !reading.celsius.isFinite()) return
        if (readings.lastOrNull()?.let { reading.timestamp <= it.timestamp } == true) return
        readings.addLast(reading)
        // Keep the first reading of the load (for the drop check) plus the plateau window.
        while (readings.size > 2 && readings[1].timestamp < reading.timestamp - plateauWindowMs) readings.removeAt(1)
    }

    fun likelyDry(now: Long): Boolean {
        val start = outSince ?: return false
        if (now - start < minimumOutMs || readings.size < 3) return false
        val window = readings.filter { it.timestamp >= now - plateauWindowMs }
        if (window.size < 3 || window.first().timestamp > now - plateauWindowMs * 3 / 4) return false
        val high = window.maxOf { it.humidity }
        val low = window.minOf { it.humidity }
        if (high - low > plateauBandRh) return false
        val initial = readings.first().humidity
        if (initial - window.last().humidity < minimumDropRh) return false
        val temperatureFall = window.first().celsius - window.last().celsius
        return temperatureFall <= maxTemperatureFallC
    }
}
