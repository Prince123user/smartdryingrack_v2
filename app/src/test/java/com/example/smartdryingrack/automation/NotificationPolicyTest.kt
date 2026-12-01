package com.example.smartdryingrack.automation

import com.example.smartdryingrack.domain.model.AutomationSettings
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.monitoring.CHANNEL_AUTOMATION
import com.example.smartdryingrack.monitoring.CHANNEL_DEVICE
import com.example.smartdryingrack.monitoring.CHANNEL_DRY
import com.example.smartdryingrack.monitoring.CHANNEL_RAIN
import com.example.smartdryingrack.monitoring.notificationChannelFor
import org.junit.Assert.*
import org.junit.Test

class NotificationPolicyTest {
    private val defaults = AutomationSettings()

    @Test fun alertEventsUseTheirChannels() {
        assertEquals(CHANNEL_RAIN, notificationChannelFor(EventType.RAIN_RETRACT, defaults))
        assertEquals(CHANNEL_RAIN, notificationChannelFor(EventType.FORECAST_RETRACT, defaults))
        assertEquals(CHANNEL_DRY, notificationChannelFor(EventType.CLOTHES_DRY, defaults))
        assertEquals(CHANNEL_AUTOMATION, notificationChannelFor(EventType.SCHEDULE_EXTEND, defaults))
        assertEquals(CHANNEL_DEVICE, notificationChannelFor(EventType.DEVICE_DISCONNECTED, defaults))
    }

    @Test fun routineEventsStayInHistory() {
        listOf(EventType.MANUAL_EXTEND, EventType.MANUAL_RETRACT, EventType.DEVICE_CONNECTED).forEach {
            assertNull(notificationChannelFor(it, defaults))
        }
    }

    @Test fun preferencesSilenceTheirCategoryAndMasterSwitchSilencesAll() {
        assertNull(notificationChannelFor(EventType.RAIN_DETECTED, defaults.copy(rainAlerts = false)))
        assertNull(notificationChannelFor(EventType.DEVICE_ERROR, defaults.copy(connectionAlerts = false)))
        assertEquals(CHANNEL_RAIN, notificationChannelFor(EventType.RAIN_DETECTED, defaults.copy(connectionAlerts = false)))
        EventType.entries.forEach { assertNull(notificationChannelFor(it, defaults.copy(pushNotifications = false))) }
    }
}
