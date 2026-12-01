package com.example.smartdryingrack.data.hardware.rest

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.Inet4Address
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** A rack advertising `_smartrack._tcp`; [deviceId] is its Wi-Fi MAC address when the firmware reports one. */
data class DiscoveredRack(val name: String, val address: String, val deviceId: String?, val firmware: String?)

/**
 * The rack to move to after its saved address stopped answering, or null to keep the saved one.
 * A known device id must match; without one, only an unambiguous single rack is adopted.
 */
fun chooseRelocatedRack(savedAddress: String, savedDeviceId: String?, found: List<DiscoveredRack>): DiscoveredRack? {
    val candidate = if (savedDeviceId != null) found.firstOrNull { it.deviceId == savedDeviceId }
        else found.singleOrNull()
    return candidate?.takeIf { it.address != savedAddress }
}

@Singleton
class RackDiscovery @Inject constructor(@ApplicationContext context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)

    /** Racks found on the local network until cancelled. A rack may be emitted more than once. */
    fun discover(): Flow<DiscoveredRack> = callbackFlow {
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info) }
            override fun onStartDiscoveryFailed(type: String, code: Int) { close(IOException("Rack search could not start ($code).")) }
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        // Older Android versions reject concurrent resolves, so resolve one service at a time.
        val resolver = launch { for (info in found) resolve(info)?.let { send(it) } }
        awaitClose {
            resolver.cancel()
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    /** Collects racks for [durationMs]; an unavailable search returns what was found so far. */
    suspend fun scan(durationMs: Long = 6_000): List<DiscoveredRack> {
        val racks = linkedMapOf<String, DiscoveredRack>()
        try {
            withTimeoutOrNull(durationMs) { discover().collect { racks[it.address] = it } }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
        return racks.values.toList()
    }

    @Suppress("DEPRECATION") // resolveService/host remain the only option below API 34.
    private suspend fun resolve(info: NsdServiceInfo): DiscoveredRack? = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { continuation ->
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host as? Inet4Address
                    val port = if (resolved.port == 80) "" else ":${resolved.port}"
                    val address = host?.hostAddress?.let { runCatching { normalizeRackUrl("http://$it$port") }.getOrNull() }
                    fun text(key: String) = resolved.attributes[key]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
                    if (continuation.isActive) continuation.resume(address?.let {
                        DiscoveredRack(resolved.serviceName, it, text("id"), text("fw"))
                    })
                }
                override fun onResolveFailed(failed: NsdServiceInfo, code: Int) {
                    if (continuation.isActive) continuation.resume(null)
                }
            })
        }
    }

    private companion object {
        const val SERVICE_TYPE = "_smartrack._tcp"
    }
}
