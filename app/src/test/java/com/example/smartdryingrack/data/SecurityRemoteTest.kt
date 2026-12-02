package com.example.smartdryingrack.data

import com.example.smartdryingrack.automation.desiredRackForecast
import com.example.smartdryingrack.automation.firmwareAtLeast
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.data.hardware.ble.parseBleResult
import com.example.smartdryingrack.data.hardware.ble.tokenRequest
import com.example.smartdryingrack.data.hardware.chooseLink
import com.example.smartdryingrack.data.hardware.combinedConnection
import com.example.smartdryingrack.data.hardware.mqtt.mqttCommand
import com.example.smartdryingrack.data.hardware.mqtt.parseMqttResult
import com.example.smartdryingrack.data.hardware.mqtt.parseMqttStatus
import com.example.smartdryingrack.data.hardware.rest.*
import com.example.smartdryingrack.data.security.MqttRemoteConfig
import com.example.smartdryingrack.data.security.mqttConfigProblem
import com.example.smartdryingrack.data.security.normalizeApiToken
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class SecurityRemoteTest {
    private val token = "0123456789abcdef0123456789abcdef"

    private fun withServer(run: (MockWebServer, String) -> Unit) {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        try { run(server, "http://192.168.1.50:${server.port}") } finally { server.shutdown() }
    }
    // Sends to the local test server while keeping the rack's private address in the API.
    private fun api(server: MockWebServer, header: String? = null) = RackApi { url ->
        (URL("http://127.0.0.1:${server.port}${url.path}").openConnection() as HttpURLConnection).also { c ->
            header?.let { c.setRequestProperty("Authorization", it) }
        }
    }

    @Test fun accessTokensAreValidatedAndNormalized() {
        assertEquals(token, normalizeApiToken(" 0123456789ABCDEF0123456789abcdef "))
        assertNull(normalizeApiToken("short"))
        assertNull(normalizeApiToken("0123456789abcdef0123456789abcdeg"))
    }

    @Test fun refusedTokenExplainsHowToFixIt() = withServer { server, url ->
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"UNAUTHORIZED"}"""))
        val error = assertThrows(RackUnauthorizedException::class.java) { api(server).command(url, "EXTEND") }
        assertTrue(error.message!!.contains("Bluetooth"))
        assertTrue(connectionFailureMessage(error).contains("access token"))
    }

    @Test fun forecastLocationIsSentToTheRackAndMustBeConfirmed() = withServer { server, url ->
        server.enqueue(MockResponse().setBody("""{"mode":"AUTO","forecastRainThreshold":54}"""))
        server.enqueue(MockResponse().setBody("""{"mode":"AUTO"}"""))
        val api = api(server, "Bearer $token")
        api.setForecast(url, 14.6, 121.0, 54)
        val request = server.takeRequest()
        assertEquals("/api/config", request.path)
        assertEquals("Bearer $token", request.getHeader("Authorization"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals(14.6, body.getDouble("forecastLatitude"), 1e-9)
        assertEquals(54, body.getInt("forecastRainThreshold"))
        assertThrows(java.io.IOException::class.java) { api.setForecast(url, null, null, 54) } // Older firmware.
        assertTrue(JSONObject(server.takeRequest().body.readUtf8()).isNull("forecastLatitude"))
    }

    @Test fun snapshotReportsMeasuredPositionAndRackForecast() {
        val json = """{"state":"EXTENDED","firmwareVersion":"1.2.0","sensors":{"temperature":29.5,"humidity":64,"rainDetected":false,"clothesDryPercentage":null},
            "positionMeasured":true,"forecastRainProbability":70,"motionReason":"FORECAST"}"""
        val snapshot = parseRackSnapshot(json, 1L)
        assertEquals(true, snapshot.positionMeasured)
        assertEquals(70, snapshot.forecastRainProbability)
        assertEquals("FORECAST", snapshot.motionReason)
    }

    @Test fun bluetoothTokenExchange() {
        assertEquals("rotateToken", JSONObject(tokenRequest("a", rotate = true)).getString("type"))
        assertEquals(token, parseBleResult("""{"requestId":"a","accepted":true,"token":"$token"}""").token)
        assertNull(parseBleResult("""{"requestId":"a","accepted":true}""").token)
    }

    @Test fun remoteLinkIsUsedOnlyWhenNoLocalLinkWorks() {
        val on = ConnectionState.ONLINE; val off = ConnectionState.OFFLINE
        assertEquals(RackLink.WIFI, chooseLink(on, on, on))
        assertEquals(RackLink.BLUETOOTH, chooseLink(off, on, on))
        assertEquals(RackLink.REMOTE, chooseLink(off, ConnectionState.ERROR, on))
        assertEquals(RackLink.NONE, chooseLink(off, off))
        assertEquals(on, combinedConnection(off, off, on))
    }

    @Test fun mqttMessagesMatchTheFirmware() {
        val status = parseMqttStatus("""{"state":"EXTENDING","mode":"AUTO","stopLatched":false,"rainDetected":false,"dhtValid":true,
            "temperature":27.3,"humidity":55,"motionReason":"COMMAND","firmwareVersion":"1.2.0"}""", 9L)
        assertEquals(RackState.EXTENDING, status.state)
        assertEquals(RackMode.AUTO, status.mode)
        assertEquals(27.3f, status.sensors.temperature, 0.001f)
        val noSensor = parseMqttStatus("""{"state":"RETRACTED","mode":"MANUAL","stopLatched":true,"rainDetected":true,"dhtValid":false,
            "temperature":null,"humidity":null}""", 9L)
        assertFalse(noSensor.sensors.isValid)
        assertEquals("EXTEND", JSONObject(mqttCommand("id-1", "EXTEND")).getString("action"))
        val result = parseMqttResult("""{"requestId":"id-1","accepted":false,"reason":"RAIN_PROTECTION"}""")
        assertEquals("RAIN_PROTECTION", result.reason)
        assertNull(parseMqttResult("""{"requestId":null,"accepted":true}""").requestId)
    }

    @Test fun brokerSettingsMustBeSafeForTheInternet() {
        val good = MqttRemoteConfig(true, "abc.s1.eu.hivemq.cloud", 8883, true, "rack", "pw", "24:6F:28:AA:BB:CC")
        assertNull(mqttConfigProblem(good))
        assertEquals("ssl://abc.s1.eu.hivemq.cloud:8883", good.brokerUri)
        assertEquals("smartrack/246f28aabbcc", good.baseTopic)
        assertNotNull(mqttConfigProblem(good.copy(tls = false)))           // Plain MQTT over the internet.
        assertNull(mqttConfigProblem(good.copy(host = "192.168.1.10", tls = false, port = 1883)))
        assertNotNull(mqttConfigProblem(good.copy(password = "")))
        assertNotNull(mqttConfigProblem(good.copy(host = "broker.example.com/path")))
        assertNull(mqttConfigProblem(good.copy(enabled = false, host = "")))
    }

    @Test fun rackForecastFollowsTheAppSettings() {
        assertEquals(54, desiredRackForecast(true, 14.6, 121.0, 0.6f).thresholdPercent)
        assertNull(desiredRackForecast(false, 14.6, 121.0, 0.6f).latitude)
        assertEquals(14.6, desiredRackForecast(true, 14.6, 121.0, 0.6f).latitude!!, 0.0)
        assertTrue(firmwareAtLeast("1.2.0", 1, 2))
        assertTrue(firmwareAtLeast("2.0", 1, 2))
        assertFalse(firmwareAtLeast("1.1.8", 1, 2))
        assertFalse(firmwareAtLeast(null, 1, 2))
    }
}
