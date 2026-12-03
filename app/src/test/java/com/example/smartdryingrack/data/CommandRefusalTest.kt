package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.hardware.RackCommandRefusedException
import com.example.smartdryingrack.data.hardware.rest.RackApi
import com.example.smartdryingrack.data.hardware.rest.RackHttpException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class CommandRefusalTest {
    @Test fun firmware409RefusalCarriesItsReason() {
        val server = MockWebServer()
        server.start()
        try {
            val api = RackApi { url -> URL("http://127.0.0.1:${server.port}${url.path}").openConnection() as HttpURLConnection }
            server.enqueue(MockResponse().setResponseCode(409).setBody("{\"accepted\":false,\"reason\":\"ALREADY_RETRACTED\"}"))
            try { api.command("http://192.168.1.50", "RETRACT"); fail("refusal must throw") }
            catch (e: RackCommandRefusedException) { assertEquals("ALREADY_RETRACTED", e.reason) }
            // Other HTTP errors stay real failures.
            server.enqueue(MockResponse().setResponseCode(500).setBody("{}"))
            try { api.command("http://192.168.1.50", "RETRACT"); fail("500 must throw") }
            catch (e: RackHttpException) { assertEquals(500, e.statusCode) }
        } finally { server.shutdown() }
    }
}
