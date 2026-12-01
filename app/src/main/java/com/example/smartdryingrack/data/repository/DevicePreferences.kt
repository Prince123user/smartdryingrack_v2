package com.example.smartdryingrack.data.repository

import android.content.Context
import com.example.smartdryingrack.data.hardware.rest.normalizeRackUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DevicePreferences @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("rack_device", Context.MODE_PRIVATE)
    private val _address = MutableStateFlow(prefs.getString("address", "") ?: "")
    val address = _address.asStateFlow()
    private val _deviceId = MutableStateFlow(prefs.getString("deviceId", null))
    /** The paired rack's advertised id, used to follow it across address changes. */
    val deviceId = _deviceId.asStateFlow()

    /** A null [deviceId] keeps the known id for the same address and forgets it for a new one. */
    @Synchronized
    fun saveAddress(value: String, deviceId: String? = null) {
        val normalized = normalizeRackUrl(value)
        val id = deviceId ?: _deviceId.value.takeIf { normalized == _address.value }
        prefs.edit().putString("address", normalized).putString("deviceId", id).apply()
        _address.value = normalized
        _deviceId.value = id
    }
}
