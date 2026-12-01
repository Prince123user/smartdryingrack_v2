package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.hardware.ble.*
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BleProtocolTest {
    // Shape produced by bleStatusJson() in firmware/SmartDryingRack/SmartDryingRack.ino.
    private val status = """{"state":"EXTENDED","mode":"AUTO","stopLatched":false,"rainDetected":true,"dhtValid":true,
        "temperature":24.4,"humidity":61,"firmwareVersion":"1.1.7","deviceId":"24:6F:28:AA:BB:CC",
        "wifiConfigured":true,"wifiConnected":true,"wifiSsid":"Home Net","ip":"192.168.1.92"}"""

    @Test fun statusMapsToRackModel() {
        val parsed = parseBleStatus(status, 1234)
        assertEquals(RackState.EXTENDED, parsed.state)
        assertEquals(RackMode.AUTO, parsed.mode)
        assertTrue(parsed.sensors.isValid && parsed.sensors.rainDetected)
        assertEquals(24.4f, parsed.sensors.temperature, 0.001f)
        assertEquals(1234, parsed.sensors.timestamp)
        assertNull(parsed.sensors.clothesDryPercentage)
        assertEquals("24:6F:28:AA:BB:CC", parsed.deviceId)
        assertEquals(RackWifiInfo(true, true, "Home Net", "192.168.1.92"), parsed.wifi)
    }

    @Test fun failedSensorIsReportedInvalidNotInvented() {
        val parsed = parseBleStatus(status.replace("\"dhtValid\":true", "\"dhtValid\":false")
            .replace("24.4", "null").replace("\"humidity\":61", "\"humidity\":null"), 1)
        assertFalse(parsed.sensors.isValid)
    }

    @Test fun unconfiguredWifiHasNoAddress() {
        val parsed = parseBleStatus(status.replace("\"wifiConnected\":true", "\"wifiConnected\":false")
            .replace("\"ip\":\"192.168.1.92\"", "\"ip\":null"), 1)
        assertFalse(parsed.wifi.connected)
        assertNull(parsed.wifi.ip)
    }

    @Test fun requestsCarryIdsTheFirmwareAccepts() {
        val id = newBleRequestId()
        assertTrue(id.matches(Regex("[A-Za-z0-9._-]{1,96}")))
        assertEquals("EXTEND", JSONObject(commandRequest(id, "EXTEND")).getString("action"))
        assertEquals("MANUAL", JSONObject(modeRequest(id, RackMode.MANUAL)).getString("mode"))
        val wifi = JSONObject(wifiRequest(id, "Home Net", "correct-horse"))
        assertEquals("wifi", wifi.getString("type"))
        assertEquals("correct-horse", wifi.getString("password"))
    }

    @Test fun resultsParseAcceptedAndRejected() {
        assertEquals(BleResult("a", true, null), parseBleResult("""{"requestId":"a","accepted":true}"""))
        assertEquals(BleResult("b", false, "RAIN_PROTECTION"), parseBleResult("""{"requestId":"b","accepted":false,"reason":"RAIN_PROTECTION"}"""))
    }

    @Test fun wifiCredentialsFollowFirmwareRules() {
        assertNull(wifiCredentialProblem("Home", "correct-horse"))
        assertNull(wifiCredentialProblem("Cafe", "")) // Open network.
        assertNotNull(wifiCredentialProblem(" ", "correct-horse"))
        assertNotNull(wifiCredentialProblem("Home", "short"))
        assertNotNull(wifiCredentialProblem("x".repeat(33), "correct-horse"))
        assertNotNull(wifiCredentialProblem("Home", "y".repeat(64)))
    }
}
