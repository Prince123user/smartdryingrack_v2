package com.example.smartdryingrack.monitoring

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.smartdryingrack.MainActivity
import com.example.smartdryingrack.R
import com.example.smartdryingrack.data.repository.EventLog
import com.example.smartdryingrack.data.repository.RackRepository
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.domain.model.AutomationSettings
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.EventType
import com.example.smartdryingrack.domain.model.RackEvent
import com.example.smartdryingrack.feature.alerts.descRes
import com.example.smartdryingrack.feature.alerts.titleRes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

const val CHANNEL_RAIN = "rain"
const val CHANNEL_DRY = "dry"
const val CHANNEL_AUTOMATION = "automation"
const val CHANNEL_DEVICE = "device"
const val CHANNEL_MONITOR = "monitor"

/** The channel an event is announced on, or null when it stays in the in-app history only. */
fun notificationChannelFor(type: EventType, settings: AutomationSettings): String? {
    if (!settings.pushNotifications) return null
    return when (type) {
        EventType.RAIN_DETECTED, EventType.RAIN_RETRACT, EventType.FORECAST_RETRACT ->
            CHANNEL_RAIN.takeIf { settings.rainAlerts }
        EventType.FORECAST_SKIP -> CHANNEL_AUTOMATION.takeIf { settings.forecastAlerts }
        EventType.SCHEDULE_EXTEND, EventType.SCHEDULE_RETRACT -> CHANNEL_AUTOMATION.takeIf { settings.scheduleAlerts }
        EventType.CLOTHES_DRY -> CHANNEL_DRY.takeIf { settings.clothesDryAlert }
        EventType.DEVICE_DISCONNECTED, EventType.DEVICE_ERROR, EventType.SENSOR_INVALID, EventType.EMERGENCY_STOP ->
            CHANNEL_DEVICE.takeIf { settings.connectionAlerts }
        EventType.MANUAL_EXTEND, EventType.MANUAL_RETRACT, EventType.DEVICE_CONNECTED -> null
    }
}

fun createNotificationChannels(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannels(listOf(
        NotificationChannel(CHANNEL_RAIN, "Rain alerts", NotificationManager.IMPORTANCE_HIGH),
        NotificationChannel(CHANNEL_DRY, "Clothes dry", NotificationManager.IMPORTANCE_DEFAULT),
        NotificationChannel(CHANNEL_AUTOMATION, "Schedules and forecast", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel(CHANNEL_DEVICE, "Device and connection", NotificationManager.IMPORTANCE_DEFAULT),
        NotificationChannel(CHANNEL_MONITOR, "Background monitoring", NotificationManager.IMPORTANCE_MIN)
    ))
}

fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(context, 0,
    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

fun canPostNotifications(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** Turns newly recorded alert events into system notifications. */
@Singleton
class RackNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val events: EventLog,
    private val settings: SettingsRepository,
    private val rack: RackRepository
) {
    private val manager = NotificationManagerCompat.from(context)
    private var pendingDisconnect: Job? = null

    fun start(scope: CoroutineScope) {
        createNotificationChannels(context)
        scope.launch {
            var lastSeen = events.events.value.maxOfOrNull { it.id } ?: 0L
            events.events.collect { list ->
                val fresh = list.filter { it.id > lastSeen }.sortedBy { it.id }
                lastSeen = maxOf(lastSeen, list.maxOfOrNull { it.id } ?: lastSeen)
                fresh.forEach { onEvent(it, scope) }
            }
        }
    }

    private fun onEvent(event: RackEvent, scope: CoroutineScope) {
        when (event.type) {
            EventType.DEVICE_CONNECTED -> {
                pendingDisconnect?.cancel()
                manager.cancel(DISCONNECT_ID)
            }
            // Brief Wi-Fi drops recover on their own; only announce a lasting loss.
            EventType.DEVICE_DISCONNECTED -> {
                pendingDisconnect?.cancel()
                pendingDisconnect = scope.launch {
                    delay(DISCONNECT_GRACE_MS)
                    if (rack.connection.value != ConnectionState.ONLINE) post(event, DISCONNECT_ID)
                }
            }
            else -> post(event, event.type.ordinal + 1)
        }
    }

    private fun post(event: RackEvent, id: Int) {
        val channel = notificationChannelFor(event.type, settings.settings.value) ?: return
        if (!canPostNotifications(context)) return
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(event.type.titleRes()))
            .setContentText(context.getString(event.type.descRes()))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(event.type.descRes())))
            .setWhen(event.timestamp)
            .setShowWhen(true)
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .build()
        try { manager.notify(id, notification) } catch (_: SecurityException) { /* Permission revoked meanwhile. */ }
    }

    private companion object {
        const val DISCONNECT_ID = 1000
        const val DISCONNECT_GRACE_MS = 60_000L
    }
}
