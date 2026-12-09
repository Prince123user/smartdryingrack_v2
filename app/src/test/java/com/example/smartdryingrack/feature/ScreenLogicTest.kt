package com.example.smartdryingrack.feature

import com.example.smartdryingrack.core.navigation.ConnectionBadge
import com.example.smartdryingrack.core.navigation.connectionBadge
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.domain.model.*
import com.example.smartdryingrack.feature.control.RainWarning
import com.example.smartdryingrack.feature.control.rainWarning
import com.example.smartdryingrack.feature.home.HomePrimary
import com.example.smartdryingrack.feature.home.HomeUiState
import com.example.smartdryingrack.feature.home.homePrimary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenLogicTest {
    private val now = 1_000_000_000L
    private fun sensor(rain: Boolean) = SensorData(25f, 60f, rain, null, now)
    private fun forecast(probability: Int, simulated: Boolean = false) =
        WeatherData(20.0, 70, probability, "Rain", 2.0, now + 60_000, simulated)
    // Sensitivity 0.4 -> threshold 66%.
    private val weatherOn = AutomationSettings(useWeather = true, rainSensitivity = 0.4f)

    @Test fun rainOnTheSensorAlwaysWarns() {
        assertEquals(RainWarning(detected = true), rainWarning(sensor(true), null, null, AutomationSettings(), now))
    }

    @Test fun forecastWarnsOnlyAtOrAboveTheAutomationThreshold() {
        assertNull(rainWarning(sensor(false), forecast(65), null, weatherOn, now))
        assertEquals(RainWarning(false, 66), rainWarning(sensor(false), forecast(66), null, weatherOn, now))
        // The rack's own forecast counts too, with the higher of the two shown.
        assertEquals(RainWarning(false, 80), rainWarning(sensor(false), forecast(10), 80, weatherOn, now))
    }

    @Test fun forecastIsIgnoredWhenOffSimulatedOrOutOfRange() {
        assertNull(rainWarning(sensor(false), forecast(95), 95, weatherOn.copy(useWeather = false), now))
        assertNull(rainWarning(sensor(false), forecast(95, simulated = true), null, weatherOn, now))
        assertNull(rainWarning(sensor(false), forecast(95).copy(forecastTime = now - 1), null, weatherOn, now))
    }

    @Test fun homeOffersConnectWhenOffline() {
        assertEquals(HomePrimary.CONNECT, homePrimary(HomeUiState(rackState = RackState.EXTENDED)))
    }

    @Test fun homeOffersRetractAndMakesItUrgentWhenRainIsLikely() {
        val online = HomeUiState(connection = ConnectionState.ONLINE, rackState = RackState.EXTENDED)
        assertEquals(HomePrimary.RETRACT, homePrimary(online))
        assertEquals(HomePrimary.RETRACT_URGENT, homePrimary(online.copy(rainConfirmed = true)))
        assertEquals(HomePrimary.RETRACT_URGENT, homePrimary(online.copy(weather = forecast(70), rainThreshold = 66)))
        // A forecast the user has not turned on is not used.
        assertEquals(HomePrimary.RETRACT, homePrimary(online.copy(weather = forecast(70), rainThreshold = null)))
    }

    @Test fun homeOffersControlsInAutoOrWhenRetracted() {
        val online = HomeUiState(connection = ConnectionState.ONLINE)
        assertEquals(HomePrimary.OPEN_CONTROLS, homePrimary(online.copy(rackState = RackState.RETRACTED)))
        assertEquals(HomePrimary.OPEN_CONTROLS, homePrimary(online.copy(rackState = RackState.EXTENDED, rackMode = RackMode.AUTO)))
        assertEquals(HomePrimary.MOVING, homePrimary(online.copy(rackState = RackState.RETRACTING)))
    }

    @Test fun connectionChipNamesTheLinkInUse() {
        assertEquals(ConnectionBadge.WIFI, connectionBadge(RackLink.WIFI, ConnectionState.ONLINE))
        assertEquals(ConnectionBadge.BLUETOOTH, connectionBadge(RackLink.BLUETOOTH, ConnectionState.ONLINE))
        assertEquals(ConnectionBadge.REMOTE, connectionBadge(RackLink.REMOTE, ConnectionState.ONLINE))
        assertEquals(ConnectionBadge.CONNECTING, connectionBadge(RackLink.NONE, ConnectionState.CONNECTING))
        assertEquals(ConnectionBadge.OFFLINE, connectionBadge(RackLink.NONE, ConnectionState.ERROR))
    }
}
