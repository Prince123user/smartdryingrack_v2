package com.example.smartdryingrack

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.example.smartdryingrack.core.navigation.SmartDryingRackRoot
import dagger.hilt.android.AndroidEntryPoint
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.data.repository.DevicePreferences
import com.example.smartdryingrack.data.repository.SettingsRepository
import com.example.smartdryingrack.monitoring.RackMonitorService
import com.example.smartdryingrack.monitoring.canPostNotifications

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var rackConnection: WifiRackController
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var devicePreferences: DevicePreferences

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { rackConnection.resumeRequestedConnection() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SmartDryingRackRoot() }
        // Ask once, after a rack is configured, so alerts can reach the user.
        val prefs = getSharedPreferences("rack_permissions", MODE_PRIVATE)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(settings.settings, devicePreferences.address) { s, address ->
                    (s.backgroundMonitoring && address.isNotBlank()) to (s.pushNotifications && address.isNotBlank())
                }.distinctUntilChanged().collect { (monitor, notify) ->
                    // Started only while visible: Android blocks foreground-service starts from the background.
                    RackMonitorService.sync(this@MainActivity, monitor)
                    if (notify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !canPostNotifications(this@MainActivity) && !prefs.getBoolean("notificationsAsked", false)) {
                        prefs.edit().putBoolean("notificationsAsked", true).apply()
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }
}
