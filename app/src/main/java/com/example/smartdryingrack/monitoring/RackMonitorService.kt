package com.example.smartdryingrack.monitoring

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.smartdryingrack.R
import com.example.smartdryingrack.data.repository.RackRepository
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the app process, and therefore status polling, automation and alerts, alive while the
 * app is in the background. Firmware still owns rain protection when the phone is away.
 */
@AndroidEntryPoint
class RackMonitorService : Service() {
    @Inject lateinit var rack: RackRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels(this)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, status(rack.connection.value, rack.rackState.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        scope.launch {
            combine(rack.connection, rack.rackState) { connection, state -> connection to state }
                .distinctUntilChanged()
                .collect { (connection, state) ->
                    if (canPostNotifications(this@RackMonitorService)) try {
                        NotificationManagerCompat.from(this@RackMonitorService).notify(NOTIFICATION_ID, status(connection, state))
                    } catch (_: SecurityException) { }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun status(connection: ConnectionState, state: RackState): Notification {
        val text = when (connection) {
            ConnectionState.ONLINE -> when (state) {
                RackState.EXTENDED -> "Rack is out · watching for rain"
                RackState.RETRACTED -> "Rack is in"
                RackState.EXTENDING -> "Rack is extending"
                RackState.RETRACTING -> "Rack is retracting"
                RackState.STOPPED -> "Rack stopped"
                RackState.ERROR, RackState.UNKNOWN -> "Rack position unknown"
            }
            ConnectionState.CONNECTING -> "Connecting to your rack"
            ConnectionState.ERROR -> "Rack not responding · retrying"
            ConnectionState.OFFLINE -> "Not connected"
        }
        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Monitoring your drying rack")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1

        /** Call only while the app is in the foreground; Android blocks background starts. */
        fun sync(context: Context, enabled: Boolean) {
            val intent = Intent(context, RackMonitorService::class.java)
            if (enabled) {
                try { ContextCompat.startForegroundService(context, intent) } catch (_: IllegalStateException) { }
            } else context.stopService(intent)
        }
    }
}
