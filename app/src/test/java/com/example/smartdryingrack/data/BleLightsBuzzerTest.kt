package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.hardware.BLUETOOTH_LIGHTING_ADDRESS
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.data.hardware.ble.*
import com.example.smartdryingrack.data.hardware.lightingAddress
import com.example.smartdryingrack.domain.model.LightSettings
import com.example.smartdryingrack.domain.model.LightingUpdate
import com.example.smartdryingrack.domain.model.LightingZone
import com.example.smartdryingrack.domain.model.Rgb
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BleLightsBuzzerTest {
    // Shape produced by writeCompactLights() in firmware/SmartDryingRack/Lighting.h.
    private val compact = """{"s":"0123456789abcdef0123456789abcdef","v":7,"z":[[1,40,7,1,"req-1"],[0,100,0,1,null],
        [0,100,0,1,null],[0,100,0,1,null],[0,100,0,0,null],[1,5,3,1,null]],"i":[0,255,255,"RACK_MOVING"]}"""

    @Test fun compactLightsMapToTheSameSnapshotAsWifi() {
        val snapshot = parseCompactLights(compact)
        assertEquals("0123456789abcdef0123456789abcdef", snapshot.deviceSession)
        assertEquals(7L, snapshot.version)
        val front = snapshot.zones.getValue(LightingZone.FRONT)
        assertEquals(LightSettings(true, 40), front.settings)
        assertEquals(7L, front.revision)
        assertEquals("req-1", front.lastRequestId)
        assertFalse(snapshot.zones.getValue(LightingZone.CR).available)
        assertEquals(LightSettings(true, 5), snapshot.zones.getValue(LightingZone.BALCONY).settings)
        assertEquals(Rgb(0, 255, 255), snapshot.indicator!!.settings.rgb)
        assertEquals(true, snapshot.indicatorHardwareEnabled)
    }

    @Test fun invalidCompactLightsAreRejected() {
        val bad = listOf(
            compact.replace("[1,40,7,1,\"req-1\"],", ""),           // five zones
            compact.replace("[1,40,7,1,", "[1,140,7,1,"),          // brightness > 100
            compact.replace("[1,40,7,1,", "[1,40,9,1,"),           // revision newer than the snapshot
            compact.replace("\"req-1\"", "\"bad id!\"")             // unsafe request id
        )
        bad.forEach { body -> assertThrows(Exception::class.java) { parseCompactLights(body) } }
        val noIndicator = parseCompactLights(compact.replace(",\"i\":[0,255,255,\"RACK_MOVING\"]", ""))
        assertNull(noIndicator.indicator)
        assertNull(noIndicator.indicatorHardwareEnabled)
    }

    @Test fun lightChangeUsesItsOwnIdSoTheRackConfirmsIt() {
        val update = LightingUpdate(LightingZone.LEFT, "session-1", 4, "change-1", LightSettings(false, 30))
        val json = JSONObject(lightRequest(update))
        assertEquals("change-1", json.getString("requestId"))
        assertEquals("light", json.getString("type"))
        assertEquals("left", json.getString("zone"))
        assertEquals("session-1", json.getString("session"))
        assertEquals(4L, json.getLong("rev"))
        assertFalse(json.getBoolean("power"))
        assertEquals(30, json.getInt("brightness"))
        // The firmware accepts at most 256 bytes per request.
        val longest = LightingUpdate(LightingZone.BALCONY, "0".repeat(32), 9007199254740990, java.util.UUID.randomUUID().toString(), LightSettings(true, 100))
        assertTrue(lightRequest(longest).length <= 256)
        assertEquals(12L, parseBleResult("""{"requestId":"change-1","accepted":true,"rev":12}""").revision)
    }

    @Test fun statusCarriesBuzzerStateOnNewFirmwareOnly() {
        val base = """{"state":"RETRACTED","mode":"MANUAL","stopLatched":false,"rainDetected":false,"dhtValid":true,
            "temperature":24.4,"humidity":61,"firmwareVersion":"1.2.0","deviceId":"24:6F:28:AA:BB:CC",
            "wifiConfigured":false,"wifiConnected":false,"wifiSsid":null,"ip":null"""
        val current = parseBleStatus("$base,\"buzzerEnabled\":false,\"buzzerAvailable\":true,\"buzzerAutoRequired\":true}", 1)
        assertEquals(false, current.buzzerEnabled)
        assertEquals(true, current.buzzerAvailable)
        assertEquals(true, current.buzzerAutoRequired)
        val old = parseBleStatus("$base}", 1)
        assertNull(old.buzzerEnabled)
        assertEquals("buzzer", JSONObject(buzzerRequest("b-1", true)).getString("type"))
    }

    @Test fun lightsFollowTheActiveLink() {
        assertEquals(BLUETOOTH_LIGHTING_ADDRESS, lightingAddress(RackLink.BLUETOOTH, "http://192.168.1.92"))
        assertEquals(BLUETOOTH_LIGHTING_ADDRESS, lightingAddress(RackLink.BLUETOOTH, null))
        assertEquals("http://192.168.1.92", lightingAddress(RackLink.WIFI, "http://192.168.1.92"))
        assertNull(lightingAddress(RackLink.NONE, null))
    }
}
