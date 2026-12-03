package com.example.smartdryingrack.data.hardware

import java.io.IOException

/**
 * The rack answered and deliberately refused a movement command (for example ALREADY_RETRACTED,
 * RAIN_PROTECTION or FORECAST_RAIN). The link and the rack are fine: this is not a device fault.
 */
class RackCommandRefusedException(val reason: String?) : IOException("Rack refused the command: ${reason ?: "unknown reason"}.")

/** Plain-language explanation of a firmware refusal reason. */
fun refusalMessage(reason: String?): String = when (reason) {
    "ALREADY_RETRACTED" -> "The rack is already retracted."
    "ALREADY_EXTENDED" -> "The rack is already extended."
    "RAIN_PROTECTION" -> "Rain is detected, so the rack stays in."
    "FORECAST_RAIN" -> "Rain is forecast soon, so AUTO keeps the rack in. Switch to MANUAL to extend anyway."
    "SENSOR_UNAVAILABLE" -> "The temperature/humidity sensor is not responding, so the rack will not extend."
    "SERVO_UNAVAILABLE" -> "The rack's motor output is unavailable. Check the servo wiring."
    "UNKNOWN_ACTION" -> "The rack did not recognise the command. Update the ESP32 firmware."
    null, "" -> "The rack refused the command."
    else -> "The rack refused the command (${reason.lowercase().replace('_', ' ')})."
}
