package com.example.smartdryingrack.data.hardware

import com.example.smartdryingrack.data.hardware.ble.BleRackController
import com.example.smartdryingrack.data.hardware.mqtt.MqttRackController
import com.example.smartdryingrack.data.hardware.rest.WifiRackController
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.SensorData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

enum class RackLink { WIFI, BLUETOOTH, REMOTE, NONE }

/** A transport the hybrid controller can use: Wi-Fi REST, Bluetooth LE or remote MQTT. */
interface RackTransport : RackController, DeviceRackSettings

/**
 * Wi-Fi wins whenever it is online; Bluetooth carries the rack nearby while Wi-Fi is unavailable;
 * the remote MQTT link is used only when neither local link reaches the rack.
 */
fun chooseLink(wifi: ConnectionState, bluetooth: ConnectionState, remote: ConnectionState = ConnectionState.OFFLINE): RackLink = when {
    wifi == ConnectionState.ONLINE -> RackLink.WIFI
    bluetooth == ConnectionState.ONLINE -> RackLink.BLUETOOTH
    remote == ConnectionState.ONLINE -> RackLink.REMOTE
    else -> RackLink.NONE
}

fun combinedConnection(wifi: ConnectionState, bluetooth: ConnectionState, remote: ConnectionState = ConnectionState.OFFLINE): ConnectionState {
    val all = listOf(wifi, bluetooth, remote)
    return when {
        ConnectionState.ONLINE in all -> ConnectionState.ONLINE
        ConnectionState.CONNECTING in all -> ConnectionState.CONNECTING
        ConnectionState.ERROR in all -> ConnectionState.ERROR
        else -> ConnectionState.OFFLINE
    }
}

@Singleton
class HybridRackController internal constructor(
    private val wifi: RackTransport,
    private val bluetooth: RackTransport,
    private val scope: CoroutineScope,
    private val remote: RackTransport? = null
) : RackController, DeviceRackSettings {
    @Inject constructor(wifi: WifiRackController, bluetooth: BleRackController, remote: MqttRackController) :
        this(wifi.asTransport(), bluetooth.asTransport(), CoroutineScope(SupervisorJob() + Dispatchers.Default), remote.asTransport())

    private val wifiConnection = wifi.observeConnection().stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)
    private val bluetoothConnection = bluetooth.observeConnection().stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)
    private val remoteConnection = (remote?.observeConnection() ?: flowOf(ConnectionState.OFFLINE))
        .stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)

    val activeLink: StateFlow<RackLink> = combine(wifiConnection, bluetoothConnection, remoteConnection, ::chooseLink)
        .stateIn(scope, SharingStarted.Eagerly, RackLink.NONE)

    private fun <T> follow(fromWifi: Flow<T>, fromBluetooth: Flow<T>, fromRemote: Flow<T>?, initial: T): StateFlow<T> =
        combine(activeLink, fromWifi, fromBluetooth, fromRemote ?: flowOf(initial)) { link, w, b, r ->
            when (link) { RackLink.BLUETOOTH -> b; RackLink.REMOTE -> r; else -> w }
        }.stateIn(scope, SharingStarted.Eagerly, initial)

    private val connection = combine(wifiConnection, bluetoothConnection, remoteConnection, ::combinedConnection)
        .stateIn(scope, SharingStarted.Eagerly, ConnectionState.OFFLINE)
    private val rackState = follow(wifi.observeRackState(), bluetooth.observeRackState(), remote?.observeRackState(), RackState.UNKNOWN)
    private val sensors = follow(wifi.observeSensorData(), bluetooth.observeSensorData(), remote?.observeSensorData(), null)
    override val deviceMode = follow(wifi.deviceMode, bluetooth.deviceMode, remote?.deviceMode, null)
    override val modeSupported = follow(wifi.modeSupported, bluetooth.modeSupported, remote?.modeSupported, false)
    override val stopLatched = follow(wifi.stopLatched, bluetooth.stopLatched, remote?.stopLatched, null)
    override val canAttemptStop: Boolean get() = wifi.canAttemptStop || bluetooth.canAttemptStop || remote?.canAttemptStop == true

    private val active: RackTransport get() = when (activeLink.value) {
        RackLink.BLUETOOTH -> bluetooth
        RackLink.REMOTE -> remote ?: wifi
        else -> wifi
    }

    override fun observeRackState(): Flow<RackState> = rackState
    override fun observeSensorData(): Flow<SensorData?> = sensors
    override fun observeConnection(): Flow<ConnectionState> = connection
    override suspend fun isConnected() = connection.value == ConnectionState.ONLINE

    override suspend fun connect() { wifi.connect(); bluetooth.connect(); remote?.connect() }
    override suspend fun disconnect() { wifi.disconnect(); bluetooth.disconnect(); remote?.disconnect() }
    override suspend fun extend() = active.extend()
    override suspend fun retract() = active.retract()
    // With no link online, STOP is still attempted over the requested Wi-Fi session.
    override suspend fun stop() = active.stop()
    override suspend fun setDeviceMode(mode: RackMode) = active.setDeviceMode(mode)
}

private fun <T> T.asTransport(): RackTransport where T : RackController, T : DeviceRackSettings =
    object : RackTransport, RackController by this, DeviceRackSettings by this {
        override val canAttemptStop: Boolean get() = this@asTransport.canAttemptStop
    }
