package com.example.smartdryingrack.automation

import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackEvent
import com.example.smartdryingrack.feature.history.monthStats
import org.junit.Assert.*
import org.junit.Test

class DryingEstimatorTest {
    private val minute = 60_000L

    private fun feed(estimator: DryingEstimator, humidity: (Long) -> Float, celsius: (Long) -> Float = { 28f }, minutes: Long) {
        for (m in 0..minutes) estimator.add(DryingEstimator.Reading(m * minute, humidity(m), celsius(m)))
    }

    @Test fun humidityThatFallsThenLevelsOffMeansLikelyDry() {
        val estimator = DryingEstimator().apply { rackOut(0) }
        // Wet load: 78% falling to 62% over the first hour, then flat.
        feed(estimator, { m -> if (m < 60) 78f - m * 16f / 60 else 62f + (m % 2) * 0.5f }, minutes = 100)
        assertTrue(estimator.likelyDry(100 * minute))
        assertFalse(estimator.likelyDry(50 * minute))
    }

    @Test fun stillFallingOrTooSoonIsNotDry() {
        val falling = DryingEstimator().apply { rackOut(0) }
        feed(falling, { m -> 80f - m * 0.2f }, minutes = 90)
        assertFalse(falling.likelyDry(90 * minute))
        val early = DryingEstimator().apply { rackOut(0) }
        feed(early, { 60f }, minutes = 30)
        assertFalse(early.likelyDry(30 * minute))
    }

    @Test fun flatHumidityWithNoDropIsNotAnEvidenceOfDrying() {
        val estimator = DryingEstimator().apply { rackOut(0) }
        feed(estimator, { 60f }, minutes = 120)
        assertFalse(estimator.likelyDry(120 * minute))
    }

    @Test fun coolingAirDoesNotFakeAPlateau() {
        val estimator = DryingEstimator().apply { rackOut(0) }
        feed(estimator, { m -> if (m < 60) 78f - m * 16f / 60 else 62f }, { m -> if (m < 70) 30f else 30f - (m - 70) * 0.1f }, minutes = 100)
        assertFalse(estimator.likelyDry(100 * minute))
    }

    @Test fun bringingTheRackInRestarts() {
        val estimator = DryingEstimator().apply { rackOut(0) }
        feed(estimator, { m -> if (m < 60) 78f - m * 16f / 60 else 62f }, minutes = 100)
        estimator.rackIn()
        assertFalse(estimator.likelyDry(100 * minute))
    }

    @Test fun monthStatisticsUseRealEventsOnly() {
        val now = 40L * 24 * 60 * minute
        val events = listOf(
            RackEvent(1, EventType.RAIN_RETRACT, now - 35L * 24 * 60 * minute),  // Older than 30 days.
            RackEvent(2, EventType.MANUAL_EXTEND, now - 300 * minute),
            RackEvent(3, EventType.CLOTHES_DRY, now - 120 * minute),
            RackEvent(4, EventType.SCHEDULE_EXTEND, now - 100 * minute),
            RackEvent(5, EventType.RAIN_RETRACT, now - 90 * minute),
            RackEvent(6, EventType.CLOTHES_DRY, now - 10 * minute)  // After a retraction: no duration.
        )
        val stats = monthStats(events, now)
        assertEquals(1, stats.rainRetractions)
        assertEquals(2, stats.automaticMoves)
        assertEquals(2, stats.dryLoads)
        assertEquals(180, stats.averageDryingMinutes)
    }
}
