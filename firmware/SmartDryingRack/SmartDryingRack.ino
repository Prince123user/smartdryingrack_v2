/* Release 1.2.0: security, safety and connectivity.
 * - Wi-Fi API token and Bluetooth passkey are random per device (Security.h);
 *   every changing Wi-Fi request needs "Authorization: Bearer <token>".
 *   The wildcard CORS headers are gone, so web pages cannot drive the rack.
 * - Optional limit switches confirm the real rack position (LIMIT_SWITCHES_ENABLED).
 * - Task watchdog restarts a hung sketch; boot always retracts first.
 * - AUTO fail-safes: retract after a long DHT22 outage, and while a fresh
 *   rain forecast says rain is likely (Forecast.h, fetched by the rack).
 * - Rain board can be powered only while sampling (RAIN_POWER_PIN).
 * - Over-the-air updates (RackOta.h), MQTT remote control and Home Assistant
 *   discovery (RackMqtt.h). Sketch split into Lighting.h and BleLink.h.
 * Needs the PubSubClient library and an OTA partition scheme; see docs/ESP32_FIRMWARE.md.
 */
/* Release 1.1.8: central buzzer pitch and approximate PWM loudness settings.
 * Checked tone output and failure reporting are retained.
 * AUTO requires sound; MANUAL retains its optional sound preference.
 * Common-cathode RGB remains enabled on R26/G32/B33 with one resistor/color.
 * Retains schema 2, per-zone guarded writes, boot sessions, revisions,
 * buzzerEnabled, nested rainRaw, latched STOP and stable-dry AUTO behavior.
 * Configure Wi-Fi locally. RGB configuration follows the user-supplied diagram;
 * physical pin order, current limiting and operation still require validation.
 */
/* Integration revision 1.1.1: based on the supplied SmartDryingRack_complete.ino.
 * Preserves uploaded rack automation, STOP latch, wiring, PWM allocation and legacy APIs.
 * Adds schema-2 lighting metadata/per-zone routes and Android buzzer compatibility.
 * Credentials below are placeholders; configure them locally before uploading.
 * Physical wiring, LED current limits and RGB pinout still require confirmation.
 */
/*
 * LIGHTING ADDITION 1.1.0 - Read before wiring
 * This is the complete uploaded working 1.0.2 sketch plus lighting additions.
 * Six ordinary single-color LEDs: front D23, left D22, right D21, back D17,
 * CR D16, balcony D25. Input polarity is configurable; release 1.1.8 defaults to active-low.
 * Never connect an unresisted LED or a 5 V LED load directly to GPIO.
 * Use individually sized current limiting and a suitably rated driver/supply.
 * All driver/supply grounds join ESP32 GND. Servo keeps its external supply.
 * Channel allocation: servo timer 0; houses 2/3,4/5,6/7 at 1000 Hz, 8-bit;
 * buzzer channel 14 remains in the other LEDC speed group on CLASSIC ESP32.
 * Do not enable extra ESP32Servo timers or add other PWM consumers blindly.
 *
 * New API (requires corresponding mobile-app changes):
 * GET /api/lights -> {lights:[{id,power,brightness,available,type,outputDuty}],
 *                    statusIndicator:{automatic,hardwareEnabled,reason,r,g,b}}
 * POST /api/lights Content-Type: application/json
 *   {"id":"front","power":true,"brightness":40}
 *   {"id":"front","power":false}
 *   {"id":"cr","brightness":15}
 * brightness 0..100; power=false keeps the selected brightness for later.
 * All house lights start OFF with remembered brightness 100 after reset.
 * Settings are RAM-only. Brightness is PWM percent, not measured light output.
 * Requests use absolute state, not toggle commands. Apps should serialize
 * updates per zone, debounce sliders, and refresh GET after reconnecting.
 *
 * RGB hardware is unidentified: STATUS_RGB_ENABLED remains false. Automatic
 * status LOGIC/API works; no RGB physical light is claimed until enabled.
 * Optional provided pin implementation is for a plain 4-pin RGB LED only:
 * R D26, G D32, B D33, one resistor per color. Verify actual pin order and
 * common-anode/cathode type. Do NOT use this for WS2812 or 2-wire RGB LEDs.
 * Set STATUS_RGB_ENABLED=true only AFTER confirming appropriate wiring.
 * Common-anode option is only for a 3.3 V common connection (no 5 V at GPIO).
 * Automatic priority: servo error yellow, DHT error yellow, rain red, STOP
 * yellow, Wi-Fi connecting blue, starting blue, motion cyan, dry extended
 * green, retracted idle white. GPIO output supports these basic colors only.
 *
 * Dependencies unchanged: ESP32Servo, DHT, Adafruit Unified Sensor,
 * ArduinoJson 7.x, ESP32 board core 3.3.x (not 4.x). Board ESP32 Dev Module, Flash DIO.
 * Software can confirm PWM command acceptance, not actual illumination.
 * Original upload had no target build evidence; integration 1.1.1 is target-compiled, not physically tested.
 */

/*
 * Smart Drying Rack - ESP32 WROOM-32 firmware
 *
 * Exact Android contract implemented here:
 *   GET  /api/status
 *   POST /api/commands
 *
 * Revision 1.0.2:
 * - AUTO: retract on confirmed rain; extend after 10 seconds of stable dry
 *   readiness (after retraction, dry debounce and valid DHT22 sample).
 * - MANUAL: no automatic extension. Enabled rain protection still retracts.
 * - STOP latches in either mode. Fresh accepted motion command resumes it.
 * - Passive piezo: 2 startup chirps, 3 rain chirps, movement chirp.
 * - GET /api/diagnostics works even if DHT22 is invalid.
 * - POST /api/buzzer/test plays 3 beeps if enabled and not in a rain alarm.
 * - Existing status, commands and config routes remain compatible.
 *
 * Upload: ESP32 Dev Module, Flash Mode DIO, Arduino-ESP32 3.3.x,
 * Partition Scheme "No FS 4MB (2MB APP x2)".
 * Serial Monitor: 115200 baud. Listen for two startup chirps.
 * Check GET /api/config shows mode AUTO, buzzerEnabled true.
 * Sensor defaults: wet AO <=1900, dry AO >=2080 (lower-is-wet mode).
 * Calibrate using Serial rainRaw values; wet boards may take time to dry.
 * Test with the servo disconnected from the mechanism first.
 * Buzzer test from Windows PowerShell:
 *   Invoke-RestMethod -Method Post http://DEVICE_IP/api/buzzer/test
 * If buzzerAvailable is true but no sound occurs, check piezo type, GPIO19 S,
 * ground and appropriate drive circuitry. Code cannot confirm physical sound.
 * DHT sample period is 2.5 s. Offsets default to zero; do not invent offsets.
 * Compare against a reference in the same stable air conditions to validate
 * accuracy. Raw and offset readings do not measure clothes moisture/dryness.
 * No physical rack-position sensors are present; states are command estimates.
 * Rain-plate disconnection cannot reliably be detected by this analog circuit.
 * Settings reset on reboot; app Auto/Manual must POST /api/config to affect it.
 *
 * Existing motion API preserved. New GET/POST /api/config supports runtime
 * settings; the Android app must be updated to call this additive endpoint.
 * STOP holds its command until a fresh movement command is accepted.
 *
 * Intended target (not hardware-tested): ESP32 Arduino core 3.3.x, board "ESP32 Dev Module".
 * Host simulation tests passed; full ESP32 build and hardware tests not performed.
 * Required libraries:
 *   - DHT sensor library by Adafruit 1.4.6+
 *   - Adafruit Unified Sensor 1.1.15+
 *   - ESP32Servo 3.2.1+
 *   - ArduinoJson 7.x
 * WiFi.h and WebServer.h are supplied by the ESP32 board package.
 */

// Supported board package: "esp32 by Espressif" 3.3.x. Older versions lack the
// Bluetooth passkey API; 4.x replaced the Bluetooth library with a new API.
#if __has_include(<esp_arduino_version.h>)
#include <esp_arduino_version.h>
#endif
#if defined(ESP_ARDUINO_VERSION) && defined(ESP_ARDUINO_VERSION_VAL)
#if ESP_ARDUINO_VERSION >= ESP_ARDUINO_VERSION_VAL(4, 0, 0)
#error "This firmware needs the esp32 board package 3.3.x. In Arduino IDE: Tools > Board > Boards Manager > esp32 by Espressif > install 3.3.13 (not 4.x)."
#elif ESP_ARDUINO_VERSION < ESP_ARDUINO_VERSION_VAL(3, 3, 0)
#error "This firmware needs the esp32 board package 3.3.x (older versions lack the Bluetooth passkey API). In Arduino IDE: Tools > Board > Boards Manager > esp32 by Espressif > install 3.3.13."
#endif
// The sketch is about 1.8-2.0 MB. The default partition scheme leaves only 1.2 MB
// ("text section exceeds available space in board"); stop early with the fix instead.
#if defined(ARDUINO_PARTITION_default) || defined(ARDUINO_PARTITION_defaultffat) || defined(ARDUINO_PARTITION_minimal) || \
    defined(ARDUINO_PARTITION_min_spiffs) || defined(ARDUINO_PARTITION_noota_3g) || defined(ARDUINO_PARTITION_noota_3gffat)
#error "Partition scheme too small for this firmware. In Arduino IDE: Tools > Partition Scheme > No FS 4MB (2MB APP x2)."
#endif
#endif

#include <WiFi.h>
#include <WebServer.h>
#include <ESPmDNS.h>
#include <ESP32Servo.h>
#include <DHT.h>
#include <ArduinoJson.h>
#include <esp_system.h>
#include <Preferences.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLESecurity.h>
#include <BLE2902.h>
#include <HTTPClient.h>
#include <WiFiClientSecure.h>
#include <ArduinoOTA.h>
#include <PubSubClient.h>
#include <esp_task_wdt.h>
#include <atomic>
#include <functional>

// ---------------------------- Wi-Fi ---------------------------------------
// Optional: credentials sent from the app over Bluetooth are saved to flash
// and take precedence. Leave the placeholders to set up Wi-Fi from the app.
const char* WIFI_SSID = "REPLACE_WITH_WIFI_NAME";
const char* WIFI_PASSWORD = "REPLACE_WITH_WIFI_PASSWORD";

// ---------------------------- Bluetooth -----------------------------------
// The six-digit pairing passkey is generated per device on first boot and
// printed on the Serial Monitor (see Security.h).
#define RACK_BLE_SERVICE_UUID "6e5a1000-3c1b-4b8e-9a2d-5f7c8e2a9b01"
#define RACK_BLE_STATUS_UUID  "6e5a1001-3c1b-4b8e-9a2d-5f7c8e2a9b01"
#define RACK_BLE_CONTROL_UUID "6e5a1002-3c1b-4b8e-9a2d-5f7c8e2a9b01"
#define RACK_BLE_RESULT_UUID  "6e5a1003-3c1b-4b8e-9a2d-5f7c8e2a9b01"
constexpr unsigned long BLE_STATUS_PERIOD_MS = 1000;

// ---------------------------- Pin wiring -----------------------------------
constexpr uint8_t RAIN_AO_PIN = 34;       // FC-37 AO, ADC input only
constexpr uint8_t RAIN_DO_PIN = 27;       // Optional FC-37 DO
constexpr bool USE_RAIN_DIGITAL_OUTPUT = false;
constexpr uint8_t DHT_PIN = 4;
constexpr uint8_t SERVO_PIN = 18;
constexpr uint8_t BUZZER_PIN = 19;

// Optional end-of-travel switches (normally open, switch to GND, internal
// pull-ups). With them the rack reports its measured position, a move counts
// as finished only when the switch closes, and a move that never reaches its
// switch becomes an ERROR instead of an assumed success.
#ifndef LIMIT_SWITCHES_ENABLED
#define LIMIT_SWITCHES_ENABLED 0
#endif
constexpr uint8_t LIMIT_RETRACTED_PIN = 13;
constexpr uint8_t LIMIT_EXTENDED_PIN = 14;
constexpr bool LIMIT_ACTIVE_LOW = true;

// Optional: power the FC-37 rain board from this GPIO only while sampling,
// which greatly slows electrolytic corrosion of the plate. Wire the board's
// VCC to this pin instead of 3.3 V (the board draws a few mA). -1 = always on.
#ifndef RAIN_POWER_PIN
#define RAIN_POWER_PIN -1
#endif
constexpr unsigned int RAIN_POWER_SETTLE_US = 2000;

// ---------------------------- Calibration ----------------------------------
// Start conservatively. Determine these values with the rack unloaded and
// the servo horn disconnected, then test with the horn attached.
constexpr int RETRACT_ANGLE = 0;
constexpr int EXTEND_ANGLE = 90;
constexpr int SERVO_SPEED_DEG_PER_SECOND = 35;

// FC-37 AO is commonly lower when wet, but modules vary. Set true if a wet
// cloth makes the ADC value go down. The digital output polarity is separate.
constexpr bool RAIN_WET_WHEN_ANALOG_BELOW = true;
constexpr bool RAIN_DIGITAL_ACTIVE_LOW = true;
int RAIN_THRESHOLD = 1900;
constexpr int RAIN_HYSTERESIS = 180;
constexpr uint8_t RAIN_CONFIRM_READINGS = 3;
constexpr uint8_t RAIN_CLEAR_READINGS = 5;

// Runtime settings; defaults restored on reboot. See GET/POST /api/config.
bool RAIN_PROTECTION_ENABLED = true;
bool BUZZER_ENABLED = true;
bool BUZZER_ON_MOVEMENT = true;
enum OperatingMode { MODE_AUTO, MODE_MANUAL };
// Startup default. Runtime mode can be changed through /api/config.
// Rain protection applies in both modes, except while STOP is latched.
// AUTO extends only after confirmed dry readings plus a stable dry interval.
constexpr OperatingMode STARTUP_MODE = MODE_AUTO;
constexpr unsigned long SENSOR_PERIOD_MS = 2500;
constexpr unsigned long RAIN_PERIOD_MS = 250;
constexpr unsigned long SERVO_STEP_PERIOD_MS = 20;
constexpr unsigned long WIFI_RETRY_PERIOD_MS = 30000;
constexpr unsigned long BOOT_RETRACT_TIME_MS = 2500;
constexpr unsigned long MAX_MOTION_TIME_MS = 15000;
// The sketch restarts if loop() stalls this long (hardware task watchdog).
constexpr uint32_t WATCHDOG_TIMEOUT_MS = 10000;
constexpr uint16_t OTA_PORT = 3232;  // ArduinoOTA default; see RackOta.h.
// AUTO fail-safe: retract an extended rack after the DHT22 has been
// unavailable this long, because drying conditions can no longer be judged.
constexpr unsigned long SENSOR_FAILSAFE_RETRACT_MS = 2UL * 60UL * 1000UL;

// Adjust only after comparing against a trusted reference instrument.
constexpr float TEMPERATURE_OFFSET_C = 0.0f;
constexpr float HUMIDITY_OFFSET_RH = 0.0f;
constexpr unsigned long AUTO_EXTEND_DRY_DELAY_MS = 10000;
constexpr unsigned long DHT_MAX_AGE_MS = 6000;
// Classic ESP32 WROOM-32 only: buzzer uses LEDC channel 14 (low-speed timer 3).
// ESP32Servo is restricted to timer 0 below to keep its 50 Hz PWM separate.
constexpr uint8_t BUZZER_LEDC_CHANNEL = 14;

// EDIT THESE SOUND SETTINGS, then upload again. Hz controls pitch.
// Volume is an approximate PWM level (not calibrated acoustic loudness).
// Keep 1..100 so AUTO cannot be muted here; MANUAL mute uses the app switch.
constexpr uint8_t BUZZER_VOLUME_PERCENT = 100;
constexpr uint16_t BUZZER_RETRACT_HZ = 1800;
constexpr uint16_t BUZZER_EXTEND_HZ = 2400;
constexpr uint16_t BUZZER_ALERT_HZ = 2400;
constexpr uint16_t BUZZER_STARTUP_HZ = 2400;
constexpr uint16_t BUZZER_TEST_HZ = 2400;
static_assert(BUZZER_VOLUME_PERCENT >= 1 && BUZZER_VOLUME_PERCENT <= 100,
    "Buzzer PWM level must be 1..100; use the MANUAL switch to mute.");
static_assert(BUZZER_RETRACT_HZ >= 200 && BUZZER_RETRACT_HZ <= 5000 &&
    BUZZER_EXTEND_HZ >= 200 && BUZZER_EXTEND_HZ <= 5000 &&
    BUZZER_ALERT_HZ >= 200 && BUZZER_ALERT_HZ <= 5000 &&
    BUZZER_STARTUP_HZ >= 200 && BUZZER_STARTUP_HZ <= 5000 &&
    BUZZER_TEST_HZ >= 200 && BUZZER_TEST_HZ <= 5000,
    "Buzzer pitches must be 200..5000 Hz; check the actual buzzer specifications.");
constexpr char FIRMWARE_VERSION[] = "1.2.0";

// Six SINGLE-COLOR house LEDs, with configured output/driver polarity.
// GPIO -> driver input, NOT an unrestricted 5 V LED load. Use LED current limiting.
// Channels 2..7 use high-speed timers 1..3 on classic ESP32; servo uses timer 0.
// Buzzer channel 14 is in the other speed group, separate from house timers.
constexpr uint8_t HOUSE_LIGHT_PINS[6] = {23, 22, 21, 17, 16, 25};
// This user's reported reversed switches suggest active-low wiring/driver inputs.
// Override to 0 for active-high GPIO -> resistor -> LED -> GND circuits.
// This controls logic only: never connect an ESP32 GPIO to a 5 V LED supply.
#ifndef HOUSE_LIGHT_ACTIVE_LOW
#define HOUSE_LIGHT_ACTIVE_LOW 1
#endif
constexpr bool HOUSE_LIGHT_ACTIVE_LOW_BY_ZONE[6] = {
  HOUSE_LIGHT_ACTIVE_LOW, HOUSE_LIGHT_ACTIVE_LOW, HOUSE_LIGHT_ACTIVE_LOW,
  HOUSE_LIGHT_ACTIVE_LOW, HOUSE_LIGHT_ACTIVE_LOW, HOUSE_LIGHT_ACTIVE_LOW
};
constexpr uint8_t HOUSE_LIGHT_CHANNELS[6] = {2, 3, 4, 5, 6, 7};
constexpr uint32_t HOUSE_LIGHT_PWM_HZ = 1000;
constexpr uint8_t HOUSE_LIGHT_PWM_BITS = 8;
const char* const HOUSE_LIGHT_IDS[6] = {"front", "left", "right", "back", "cr", "balcony"};

// Enabled as common-cathode using the diagram supplied by the user.
// Confirm the actual part matches that diagram; fit one resistor per color.
// This optional implementation is for a plain FOUR-PIN, low-current RGB LED
// with separate current-limiting resistors (not a two-wire color-cycle LED,
// not WS2812, not a high-power strip). Common cathode -> GND. For common anode
// at 3.3 V only set STATUS_RGB_COMMON_ANODE=true. Never tie GPIO to 5 V.
constexpr bool STATUS_RGB_ENABLED = true;
constexpr bool STATUS_RGB_COMMON_ANODE = false;
constexpr uint8_t STATUS_RGB_RED_PIN = 26;
constexpr uint8_t STATUS_RGB_GREEN_PIN = 32;
constexpr uint8_t STATUS_RGB_BLUE_PIN = 33;

struct HouseLightState {
  bool power = false;
  uint8_t brightness = 100;  // Remembered while OFF; volatile across resets.
  bool available = false;
  uint64_t revision = 0;
  String lastRequestId;
};
constexpr uint64_t MAX_LIGHT_VERSION = 9007199254740991ULL;
uint64_t lightingVersion = 0;
String lightingSession;
HouseLightState houseLights[6];
const char* statusIndicatorReason = "STARTING";
uint8_t statusRed = 0, statusGreen = 0, statusBlue = 255;

DHT dht(DHT_PIN, DHT22);
Servo rackServo;
WebServer server(80);

enum RackState { EXTENDED, RETRACTED, EXTENDING, RETRACTING, STOPPED, ERROR_STATE, UNKNOWN };
RackState rackState = UNKNOWN;
OperatingMode operatingMode = STARTUP_MODE;
int currentAngle = RETRACT_ANGLE;
int targetAngle = RETRACT_ANGLE;
bool moving = false;
bool stopLatched = false;
int motionStartAngle = RETRACT_ANGLE;
bool bootRetraction = false;
unsigned long motionStartedAt = 0;
unsigned long motionDuration = 0;
// Why the rack last started moving: BOOT, COMMAND, RAIN, AUTO_DRY, FORECAST, SENSOR_FAILSAFE.
const char* motionReason = "BOOT";
// Set when a move reached its angle but not its limit switch, or both switches closed.
const char* positionFault = nullptr;
bool faultDuringRetract = false;  // A failed retraction is not retried automatically.
bool failSafeEnabled = true;
// A RETRACT command (from the app, a schedule, MQTT or Home Assistant) means
// "keep it in": AUTO does not extend again until an EXTEND command or a switch
// from MANUAL to AUTO. Without this, AUTO re-extended 10 s after every phone
// schedule or forecast retraction and the rack swung in and out repeatedly.
bool autoExtendHeld = false;

// Last angle written to the servo, kept across watchdog, OTA and software
// restarts (RTC memory survives those, not a power cut). A warm restart then
// retracts slowly from where the rack really is instead of jumping.
constexpr uint32_t RTC_SERVO_MAGIC = 0x52414b31;  // "RAK1"
RTC_NOINIT_ATTR uint32_t rtcServoMagic;
RTC_NOINIT_ATTR int32_t rtcServoAngle;
// A loop() pause longer than this (Wi-Fi, TLS, forecast) restarts the move
// from the current angle at normal speed instead of catching up in one jump.
constexpr unsigned long SERVO_STALL_MS = 200;

float temperatureC = NAN;
float humidityPercent = NAN;
bool dhtValid = false;
unsigned long lastSensorAt = 0;
unsigned long lastDhtSuccessAt = 0;
float rawTemperatureC = NAN;
float rawHumidityPercent = NAN;
uint32_t dhtReadFailures = 0;

int lastRainRaw = 0;
int lastRainFiltered = 0;
constexpr uint8_t RAIN_FILTER_SAMPLES = 5;
int rainSamples[RAIN_FILTER_SAMPLES] = {};
uint8_t rainSampleCount = 0, rainSampleNext = 0;


bool rainWet = false;
bool rainConfirmed = false;
uint8_t wetReadings = 0;
uint8_t clearReadings = 0;
unsigned long lastRainAt = 0;
bool previousRainConfirmed = false;
bool dryTimerRunning = false;
unsigned long dryStartedAt = 0;
bool buzzerAvailable = false;
bool buzzerToneFault = false;
bool buzzerActive = false;
bool buzzerOnPhase = false;
uint8_t buzzerPulsesRemaining = 0;
uint8_t buzzerPriority = 0;
uint16_t buzzerFrequency = BUZZER_STARTUP_HZ;
uint16_t buzzerOnMs = 250;
uint16_t buzzerOffMs = 180;
unsigned long buzzerPhaseAt = 0;

unsigned long lastServoStepAt = 0;
unsigned long lastWifiAttemptAt = 0;

struct CommandRecord {
  String requestId;
  String action;
  String response;
  int httpStatus;
  unsigned long storedAt;
};
constexpr uint8_t COMMAND_CACHE_SIZE = 16;
CommandRecord commandCache[COMMAND_CACHE_SIZE];
uint8_t commandCacheNext = 0;

String stateName(RackState state) {
  switch (state) {
    case EXTENDED: return "EXTENDED";
    case RETRACTED: return "RETRACTED";
    case EXTENDING: return "EXTENDING";
    case RETRACTING: return "RETRACTING";
    case STOPPED: return "STOPPED";
    case ERROR_STATE: return "ERROR";
    default: return "UNKNOWN";
  }
}

const char* modeName() { return operatingMode == MODE_AUTO ? "AUTO" : "MANUAL"; }

void sendJson(int statusCode, const String& body) {
  // No CORS headers: browsers must not let other web pages call the rack.
  server.sendHeader("Cache-Control", "no-store");
  server.send(statusCode, "application/json", body);
}

void sendError(int statusCode, const char* code, const char* message) {
  String body = "{\"error\":\"";
  body += code;
  body += "\",\"message\":\"";
  body += message;
  body += "\"}";
  sendJson(statusCode, body);
}

#include "Security.h"

// ---------------------------- Watchdog --------------------------------------
bool loopWatched = false;
void watchLoop() {
  if (loopWatched) return;
  esp_task_wdt_config_t config = { WATCHDOG_TIMEOUT_MS, 0, true };
  esp_task_wdt_reconfigure(&config);
  loopWatched = esp_task_wdt_add(NULL) == ESP_OK;
}
void unwatchLoop() {
  if (loopWatched) esp_task_wdt_delete(NULL);
  loopWatched = false;
}
void feedWatchdog() { if (loopWatched) esp_task_wdt_reset(); }

const char* resetReasonName() {
  switch (esp_reset_reason()) {
    case ESP_RST_POWERON: return "POWER_ON";
    case ESP_RST_TASK_WDT: return "WATCHDOG";
    case ESP_RST_PANIC: return "CRASH";
    case ESP_RST_BROWNOUT: return "BROWNOUT";
    default: return "OTHER";
  }
}

bool parseBody(JsonDocument& doc) {
  if (!server.hasArg("plain") || server.arg("plain").length() > 1024) {
    sendError(400, "INVALID_REQUEST", "JSON object of at most 1024 bytes required");
    return false;
  }
  if (deserializeJson(doc, server.arg("plain")) || !doc.is<JsonObject>()) {
    sendError(400, "INVALID_JSON", "Valid JSON object required");
    return false;
  }
  return true;
}

String statusJson(bool accepted, const char* reason = nullptr) {
  String body = "{\"accepted\":";
  body += accepted ? "true" : "false";
  if (reason != nullptr) {
    body += ",\"reason\":\"";
    body += reason;
    body += "\"";
  }
  body += "}";
  return body;
}

CommandRecord* cachedResponse(const String& requestId) {
  for (uint8_t i = 0; i < COMMAND_CACHE_SIZE; ++i) {
    if (commandCache[i].requestId == requestId && millis() - commandCache[i].storedAt < 600000UL)
      return &commandCache[i];
  }
  return nullptr;
}

void cacheResponse(const String& requestId, const String& action, const String& response, int code) {
  commandCache[commandCacheNext] = { requestId, action, response, code, millis() };
  commandCacheNext = (commandCacheNext + 1) % COMMAND_CACHE_SIZE;
}

bool buzzerSoundEnabled() { return operatingMode == MODE_AUTO || BUZZER_ENABLED; }

void stopBuzzer() {
  if (buzzerAvailable) ledcWriteTone(BUZZER_PIN, 0);
  buzzerActive = false;
  buzzerOnPhase = false;
  buzzerPulsesRemaining = 0;
  buzzerPriority = 0;
}

// A nonzero requested frequency must produce a nonzero timer frequency.
// This validates peripheral configuration, not audible sound or load current.
uint16_t buzzerDutyForPercent(uint8_t percent) {
  // ledcWriteTone uses 10-bit PWM. Limit output to 0..511 (about 50% duty).
  return ((uint32_t)percent * 511U + 50U) / 100U;
}

bool writeBuzzerTone(uint16_t frequency) {
  if (ledcWriteTone(BUZZER_PIN, frequency) > 0 &&
      ledcWrite(BUZZER_PIN, buzzerDutyForPercent(BUZZER_VOLUME_PERCENT))) return true;
  ledcWrite(BUZZER_PIN, 0);
  buzzerToneFault = true;
  stopBuzzer();
  buzzerAvailable = false; // Latched until reboot/reinitialization.
  Serial.println("Buzzer tone output failed; PWM marked unavailable");
  return false;
}

void startBuzzerPattern(uint16_t frequency, uint16_t onMs, uint16_t offMs,
                       uint8_t count, uint8_t priority) {
  if (!buzzerSoundEnabled() || !buzzerAvailable || count == 0) return;
  if (buzzerActive && priority < buzzerPriority) return;
  buzzerFrequency = frequency;
  buzzerOnMs = onMs;
  buzzerOffMs = offMs;
  buzzerPulsesRemaining = count;
  buzzerPriority = priority;
  buzzerPhaseAt = millis();
  buzzerActive = true;
  buzzerOnPhase = true;
  writeBuzzerTone(buzzerFrequency);
}

void beep(uint16_t frequency, uint16_t duration) {
  startBuzzerPattern(frequency, duration, 0, 1, 1);
}

void updateBuzzer() {
  if (!buzzerSoundEnabled()) { stopBuzzer(); return; }
  if (!buzzerActive) return;
  unsigned long elapsed = millis() - buzzerPhaseAt;
  if (buzzerOnPhase && elapsed >= buzzerOnMs) {
    ledcWriteTone(BUZZER_PIN, 0);
    buzzerOnPhase = false;
    buzzerPhaseAt = millis();
    if (--buzzerPulsesRemaining == 0) stopBuzzer();
  } else if (!buzzerOnPhase && elapsed >= buzzerOffMs) {
    if (writeBuzzerTone(buzzerFrequency)) {
      buzzerOnPhase = true;
      buzzerPhaseAt = millis();
    }
  }
}

bool dhtReady() {
  return dhtValid && millis() - lastDhtSuccessAt <= DHT_MAX_AGE_MS;
}

void writeServo(int angle) {
  rackServo.write(angle);
  rtcServoAngle = angle;
  rtcServoMagic = RTC_SERVO_MAGIC;
}

void setServoError() {
  moving = false;
  bootRetraction = false;
  rackState = ERROR_STATE;
  stopBuzzer();
}

void beginMotion(bool retract) {
  dryTimerRunning = false;
  Serial.println(retract ? "Rack command: RETRACT" : "Rack command: EXTEND");
  targetAngle = retract ? RETRACT_ANGLE : EXTEND_ANGLE;
  targetAngle = constrain(targetAngle, 0, 180);
  int distance = abs(targetAngle - currentAngle);
  motionDuration = max(1000UL, (unsigned long)distance * 1000UL / max(1, SERVO_SPEED_DEG_PER_SECOND));
  motionStartAngle = currentAngle;
  lastServoStepAt = millis();
  motionStartedAt = millis();
  moving = true;
  bootRetraction = false;
  rackState = retract ? RETRACTING : EXTENDING;
  beep(retract ? BUZZER_RETRACT_HZ : BUZZER_EXTEND_HZ, 350); // Effective mode policy gates sound, never the legacy movement flag.
}

// Sets why the rack moves, for status, MQTT and diagnostics.
void beginMotionFor(bool retract, const char* reason) {
  motionReason = reason;
  positionFault = nullptr;
  faultDuringRetract = false;
  beginMotion(retract);
}

bool limitActive(uint8_t pin) { return digitalRead(pin) == (LIMIT_ACTIVE_LOW ? LOW : HIGH); }
bool positionMeasured() { return LIMIT_SWITCHES_ENABLED && positionFault == nullptr; }
constexpr unsigned long LIMIT_CONFIRM_MS = 2000;

// Safety retraction is attempted from any state that is not already in,
// including an unconfirmed position, but never against a latched STOP or
// without a working servo output.
bool safetyRetractAllowed() {
  if (stopLatched || !rackServo.attached()) return false;
  if (rackState == ERROR_STATE) return positionFault != nullptr && !faultDuringRetract;
  return rackState == EXTENDED || rackState == EXTENDING || rackState == STOPPED || rackState == UNKNOWN;
}

void setPositionFault(const char* fault) {
  positionFault = fault;
  moving = false;
  bootRetraction = false;
  rackState = ERROR_STATE;
  stopBuzzer();
  Serial.print("Position fault: "); Serial.println(fault);
}

// With limit switches, a move is complete only when its switch closes.
// Returns true once confirmed; sets a position fault after the grace period.
bool limitConfirmed(bool retracting, unsigned long elapsed, unsigned long expected) {
  if (!LIMIT_SWITCHES_ENABLED) return true;
  if (limitActive(retracting ? LIMIT_RETRACTED_PIN : LIMIT_EXTENDED_PIN)) return true;
  if (elapsed >= expected + LIMIT_CONFIRM_MS) {
    setPositionFault("LIMIT_NOT_REACHED");
    faultDuringRetract = retracting;
  }
  return false;
}

// Idle position follows the switches, so a rack moved by hand is reported honestly.
void updatePosition() {
  if (!LIMIT_SWITCHES_ENABLED || moving) return;
  const bool in = limitActive(LIMIT_RETRACTED_PIN);
  const bool out = limitActive(LIMIT_EXTENDED_PIN);
  if (in && out) {
    if (positionFault == nullptr || strcmp(positionFault, "LIMIT_BOTH_ACTIVE") != 0) setPositionFault("LIMIT_BOTH_ACTIVE");
    return;
  }
  if (rackState == ERROR_STATE) {
    if (positionFault != nullptr && strcmp(positionFault, "LIMIT_BOTH_ACTIVE") == 0) {
      positionFault = nullptr;   // Switch fault cleared; report what the switches show.
      rackState = in ? RETRACTED : out ? EXTENDED : UNKNOWN;
    }
    return;
  }
  if (rackState == STOPPED) return;
  if (in) rackState = RETRACTED;
  else if (out) rackState = EXTENDED;
  else if (rackState == RETRACTED || rackState == EXTENDED) rackState = UNKNOWN;
}

void beginBootRetraction() {
  // After a watchdog, OTA or software restart the last servo angle is known:
  // hold it, then retract at the normal slow speed.
  const bool warm = esp_reset_reason() != ESP_RST_POWERON && rtcServoMagic == RTC_SERVO_MAGIC &&
      rtcServoAngle >= 0 && rtcServoAngle <= 180;
  if (warm && rtcServoAngle != RETRACT_ANGLE) {
    currentAngle = rtcServoAngle;
    writeServo(currentAngle);
    beginMotionFor(true, "BOOT");
    return;
  }
  // Power-on: there is no position memory. Move to the conservative angle
  // immediately, then expose RETRACTING until the travel window has elapsed.
  currentAngle = RETRACT_ANGLE;
  targetAngle = RETRACT_ANGLE;
  writeServo(RETRACT_ANGLE);
  moving = true;
  bootRetraction = true;
  motionStartedAt = millis();
  motionDuration = BOOT_RETRACT_TIME_MS;
  motionReason = "BOOT";
  rackState = RETRACTING;
}

void stopMotion() {
  dryTimerRunning = false;
  stopLatched = true;
  moving = false;
  bootRetraction = false;
  rackState = STOPPED;
  stopBuzzer();
}

void updateServo() {
  if (!moving) return;
  const unsigned long now = millis();
  const unsigned long elapsed = now - motionStartedAt;
  if (bootRetraction) {
    if (elapsed >= BOOT_RETRACT_TIME_MS) {
      if (!limitConfirmed(true, elapsed, BOOT_RETRACT_TIME_MS)) return;
      moving = false;
      bootRetraction = false;
      rackState = RETRACTED;  // Command estimate only.
    }
    return;
  }
  if (currentAngle == targetAngle && LIMIT_SWITCHES_ENABLED) {
    // Servo is at its angle; only the switch confirmation is outstanding.
    if (limitConfirmed(targetAngle == RETRACT_ANGLE, elapsed, motionDuration)) {
      moving = false;
      rackState = targetAngle == RETRACT_ANGLE ? RETRACTED : EXTENDED;
    }
    return;
  }
  if (now - lastServoStepAt > SERVO_STALL_MS && currentAngle != targetAngle) {
    // loop() was blocked: continue from here at normal speed, never jump.
    motionStartAngle = currentAngle;
    motionStartedAt = now;
    motionDuration = max(1000UL, (unsigned long)abs(targetAngle - currentAngle) * 1000UL / max(1, SERVO_SPEED_DEG_PER_SECOND));
    lastServoStepAt = now;
    return;
  }
  if (elapsed >= MAX_MOTION_TIME_MS && currentAngle != targetAngle) {
    setServoError();  // Hold last commanded angle; do not jump to endpoint.
    return;
  }
  if (now - lastServoStepAt < SERVO_STEP_PERIOD_MS) return;
  lastServoStepAt = now;
  const unsigned long travel = min((unsigned long)abs(targetAngle - motionStartAngle),
      elapsed * (unsigned long)SERVO_SPEED_DEG_PER_SECOND / 1000UL);
  currentAngle = motionStartAngle + (targetAngle >= motionStartAngle ? (int)travel : -(int)travel);
  writeServo(currentAngle);
  if (currentAngle == targetAngle) {
    if (!limitConfirmed(targetAngle == RETRACT_ANGLE, elapsed, motionDuration)) return;
    moving = false;
    rackState = targetAngle == RETRACT_ANGLE ? RETRACTED : EXTENDED;
  }
}

void updateDht() {
  if (millis() - lastSensorAt < SENSOR_PERIOD_MS) return;
  lastSensorAt = millis();
  float h = dht.readHumidity();
  float t = dht.readTemperature();
  if (isfinite(h) && isfinite(t) && t >= -40.0f && t <= 80.0f && h >= 0.0f && h <= 100.0f) {
    rawTemperatureC = t;
    rawHumidityPercent = h;
    temperatureC = t + TEMPERATURE_OFFSET_C;
    humidityPercent = h + HUMIDITY_OFFSET_RH;
    dhtValid = isfinite(temperatureC) && isfinite(humidityPercent) &&
        temperatureC >= -40.0f && temperatureC <= 80.0f &&
        humidityPercent >= 0.0f && humidityPercent <= 100.0f;
    if (dhtValid) lastDhtSuccessAt = millis();
  } else {
    dhtValid = false;
  }
  if (!dhtReady()) ++dhtReadFailures;
}

// One sample per normal rain tick: no delays or blocking ADC bursts.
int filterRainSample(int sample) {
  rainSamples[rainSampleNext] = sample;
  rainSampleNext = (rainSampleNext + 1) % RAIN_FILTER_SAMPLES;
  if (rainSampleCount < RAIN_FILTER_SAMPLES) ++rainSampleCount;
  int sorted[RAIN_FILTER_SAMPLES];
  for (uint8_t i = 0; i < rainSampleCount; ++i) {
    sorted[i] = rainSamples[i];
    for (uint8_t j = i; j > 0 && sorted[j] < sorted[j - 1]; --j) {
      int previous = sorted[j - 1]; sorted[j - 1] = sorted[j]; sorted[j] = previous;
    }
  }
  return sorted[rainSampleCount / 2];
}

bool readRainWet() {
  if (USE_RAIN_DIGITAL_OUTPUT) {
    if (RAIN_POWER_PIN >= 0) {
      digitalWrite(RAIN_POWER_PIN, HIGH);
      delayMicroseconds(RAIN_POWER_SETTLE_US);
    }
    bool active = digitalRead(RAIN_DO_PIN) == (RAIN_DIGITAL_ACTIVE_LOW ? LOW : HIGH);
    lastRainRaw = digitalRead(RAIN_DO_PIN);
    if (RAIN_POWER_PIN >= 0) digitalWrite(RAIN_POWER_PIN, LOW);
    lastRainFiltered = lastRainRaw;
    rainWet = active;
    return active;
  }
  if (RAIN_POWER_PIN >= 0) {
    digitalWrite(RAIN_POWER_PIN, HIGH);
    delayMicroseconds(RAIN_POWER_SETTLE_US);
  }
  lastRainRaw = analogRead(RAIN_AO_PIN);
  if (RAIN_POWER_PIN >= 0) digitalWrite(RAIN_POWER_PIN, LOW);
  lastRainFiltered = filterRainSample(lastRainRaw);
  if (RAIN_WET_WHEN_ANALOG_BELOW) {
    if (!rainWet && lastRainFiltered <= RAIN_THRESHOLD) rainWet = true;
    if (rainWet && lastRainFiltered >= RAIN_THRESHOLD + RAIN_HYSTERESIS) rainWet = false;
  } else {
    if (!rainWet && lastRainFiltered >= RAIN_THRESHOLD) rainWet = true;
    if (rainWet && lastRainFiltered <= RAIN_THRESHOLD - RAIN_HYSTERESIS) rainWet = false;
  }
  return rainWet;
}

void updateRain() {
  if (millis() - lastRainAt < RAIN_PERIOD_MS) return;
  lastRainAt = millis();
  bool wet = readRainWet();
  if (wet) {
    dryTimerRunning = false;
    clearReadings = 0;
    if (wetReadings < RAIN_CONFIRM_READINGS) wetReadings++;
    if (wetReadings >= RAIN_CONFIRM_READINGS) rainConfirmed = true;
  } else {
    wetReadings = 0;
    if (clearReadings < RAIN_CLEAR_READINGS) clearReadings++;
    if (clearReadings >= RAIN_CLEAR_READINGS) rainConfirmed = false;
  }
  if (RAIN_PROTECTION_ENABLED && rainConfirmed && !previousRainConfirmed) {
    Serial.println("Rain CONFIRMED: protection active if enabled");
    startBuzzerPattern(BUZZER_ALERT_HZ, 300, 200, 3, 3);
    if (safetyRetractAllowed()) beginMotionFor(true, "RAIN");
  }
  if (!rainConfirmed && previousRainConfirmed) Serial.println("Rain cleared: waiting for stable dry period");
  previousRainConfirmed = rainConfirmed;
}

#include "Forecast.h"

bool sensorFailsafeDue() {
  if (dhtReady()) return false;
  // Never valid since boot counts from boot.
  return millis() - lastDhtSuccessAt >= SENSOR_FAILSAFE_RETRACT_MS;
}

void updateAutomation() {
  if (RAIN_PROTECTION_ENABLED && rainConfirmed) {
    dryTimerRunning = false;
    if (safetyRetractAllowed()) beginMotionFor(true, "RAIN");
    return;
  }
  if (stopLatched || rackState == ERROR_STATE || !rackServo.attached()) {
    dryTimerRunning = false;
    return;
  }
  // AUTO fail-safes: an outward rack comes in when conditions cannot be
  // judged (sensor outage) or a fresh forecast says rain is likely.
  if (operatingMode == MODE_AUTO && failSafeEnabled && (rackState == EXTENDED || rackState == EXTENDING || rackState == UNKNOWN)) {
    if (forecastRainLikely()) { dryTimerRunning = false; beginMotionFor(true, "FORECAST"); return; }
    if (sensorFailsafeDue()) { dryTimerRunning = false; beginMotionFor(true, "SENSOR_FAILSAFE"); return; }
  }
  // A single wet sample cancels dry readiness, before wet debounce completes.
  bool ready = operatingMode == MODE_AUTO && !rainWet && !rainConfirmed && !forecastRainLikely() &&
      clearReadings >= RAIN_CLEAR_READINGS && dhtReady() && !autoExtendHeld &&
      rackState == RETRACTED && !moving;
  if (!ready) { dryTimerRunning = false; return; }
  if (!dryTimerRunning) {
    dryStartedAt = millis();
    dryTimerRunning = true;
    Serial.println("AUTO: dry confirmed; extending in 10 seconds if conditions remain valid");
  } else if (millis() - dryStartedAt >= AUTO_EXTEND_DRY_DELAY_MS) {
    beginMotionFor(false, "AUTO_DRY");
  }
}

void printDiagnostics() {
  static unsigned long lastReportAt = 0;
  if (millis() - lastReportAt < 5000UL) return;
  lastReportAt = millis();
  Serial.print("Rain raw="); Serial.print(lastRainRaw);
  Serial.print(" filtered="); Serial.print(lastRainFiltered);
  Serial.print(" wet="); Serial.print(rainWet);
  Serial.print(" confirmed="); Serial.print(rainConfirmed);
  Serial.print(" WiFi="); Serial.print((int)WiFi.status());
  Serial.print(" mode="); Serial.print(modeName());
  Serial.print(" stop="); Serial.print(stopLatched);
  Serial.print(" DHT valid="); Serial.print(dhtReady());
  if (dhtReady()) {
    Serial.print(" T="); Serial.print(temperatureC, 1);
    Serial.print("C RH="); Serial.print(humidityPercent, 1);
  }
  Serial.print(" failures="); Serial.println(dhtReadFailures);
}

// Advertises _smartrack._tcp so the app can find the rack after a DHCP address change.
// The MAC-based id lets the app reconnect only to the rack it was paired with.
String wifiSsid;
String wifiPassword;
Preferences wifiStore;

bool wifiConfigured() { return !wifiSsid.isEmpty() && wifiSsid != "REPLACE_WITH_WIFI_NAME"; }

// Credentials saved over Bluetooth win over the compile-time ones.
void loadWifiCredentials() {
  wifiStore.begin("wifi", true);
  wifiSsid = wifiStore.getString("ssid", WIFI_SSID);
  wifiPassword = wifiStore.getString("password", WIFI_PASSWORD);
  wifiStore.end();
}

void saveWifiCredentials(const String& ssid, const String& password) {
  wifiStore.begin("wifi", false);
  wifiStore.putString("ssid", ssid);
  wifiStore.putString("password", password);
  wifiStore.end();
  wifiSsid = ssid;
  wifiPassword = password;
}

void beginWifi() {
  lastWifiAttemptAt = millis();
  if (!wifiConfigured()) return; // Waiting for Wi-Fi setup from the app.
  WiFi.disconnect(false, false);
  WiFi.begin(wifiSsid.c_str(), wifiPassword.c_str());
}

bool mdnsStarted = false;
void startMdns() {
  if (mdnsStarted) MDNS.end();
  mdnsStarted = MDNS.begin("smart-drying-rack");
  if (!mdnsStarted) { Serial.println("mDNS unavailable; connect with the IP address"); return; }
  MDNS.addService("smartrack", "tcp", 80);
  MDNS.addServiceTxt("smartrack", "tcp", "id", WiFi.macAddress().c_str());
  MDNS.addServiceTxt("smartrack", "tcp", "fw", FIRMWARE_VERSION);
  MDNS.enableArduino(OTA_PORT, true);  // Lets the Arduino IDE list the rack as a network port.
}

void updateWifi() {
  static bool wasConnected = false;
  if (WiFi.status() == WL_CONNECTED) {
    if (!wasConnected) {
      Serial.print("Device URL: http://");
      Serial.println(WiFi.localIP());
      startMdns();
    }
    wasConnected = true;
    return;
  }
  wasConnected = false;
  if (millis() - lastWifiAttemptAt < WIFI_RETRY_PERIOD_MS) return;
  beginWifi();
}

void handleStatus() {
  // A failed DHT sample is deliberately unavailable rather than silently
  // presenting cached readings as current. Rain protection continues locally.
  if (!dhtReady()) {
    // Keep HTTP 503 and original error fields for API compatibility. Include
    // independent device information so the app can distinguish a sensor
    // failure from a lost network connection. Never invent sensor readings.
    JsonDocument doc;
    doc["error"] = "SENSOR_FAILURE";
    doc["message"] = "DHT22 reading unavailable";
    doc["state"] = stateName(rackState);
    doc["firmwareVersion"] = FIRMWARE_VERSION;
    doc["deviceResponding"] = true;
    doc["dhtValid"] = false;
    doc["mode"] = modeName();
    doc["stopLatched"] = stopLatched;
    doc["autoExtendHeld"] = autoExtendHeld;
    doc["positionSource"] = positionMeasured() ? "LIMIT_SWITCH" : "COMMAND_ESTIMATE";
    doc["positionMeasured"] = positionMeasured();
    doc["motionReason"] = motionReason;
    if (positionFault != nullptr) doc["positionFault"] = positionFault;
    doc["rainProtectionEnabled"] = RAIN_PROTECTION_ENABLED;
    doc["rainRaw"] = lastRainRaw;
    JsonObject sensors = doc["sensors"].to<JsonObject>();
    sensors["temperature"] = nullptr;
    sensors["humidity"] = nullptr;
    sensors["rainDetected"] = rainConfirmed;
    sensors["clothesDryPercentage"] = nullptr;
    doc["diagnosticsPath"] = "/api/diagnostics";
    String failureBody;
    serializeJson(doc, failureBody);
    sendJson(503, failureBody);
    return;
  }
  String body = "{\"state\":\"" + stateName(rackState) + "\",\"firmwareVersion\":\"" + FIRMWARE_VERSION + "\",\"sensors\":{";
  body += "\"temperature\":" + String(temperatureC, 1);
  body += ",\"humidity\":" + String(humidityPercent, 1);
  body += ",\"rainDetected\":" + String(rainConfirmed ? "true" : "false");
  body += ",\"clothesDryPercentage\":null";
  body += ",\"rainRaw\":" + String(lastRainRaw);
  body += positionMeasured() ? "},\"positionSource\":\"LIMIT_SWITCH\",\"positionMeasured\":true"
                              : "},\"positionSource\":\"COMMAND_ESTIMATE\",\"positionMeasured\":false";
  body += ",\"motionReason\":\"" + String(motionReason) + "\"";
  if (positionFault != nullptr) body += ",\"positionFault\":\"" + String(positionFault) + "\"";
  if (forecastFresh()) body += ",\"forecastRainProbability\":" + String(forecastPeakProbability);
  body += ",\"mode\":\"" + String(modeName()) + "\"";
  body += ",\"rainProtectionEnabled\":" + String(RAIN_PROTECTION_ENABLED ? "true" : "false");
  body += ",\"rainRaw\":" + String(lastRainRaw);
  body += ",\"dhtSampleAgeMs\":" + String(millis() - lastDhtSuccessAt);
  body += ",\"buzzerAvailable\":" + String(buzzerAvailable ? "true" : "false");
  body += ",\"buzzerToneFault\":" + String(buzzerToneFault ? "true" : "false");
  body += ",\"buzzerEnabled\":" + String(BUZZER_ENABLED ? "true" : "false");
  body += ",\"buzzerAutoRequired\":true";
  body += ",\"buzzerEffectiveEnabled\":" + String(buzzerSoundEnabled() ? "true" : "false");
  body += ",\"stopLatched\":" + String(stopLatched ? "true" : "false");
  body += ",\"autoExtendHeld\":" + String(autoExtendHeld ? "true" : "false");
  body += "}";
  sendJson(200, body);
}

String executeCommand(const String& action);

void handleCommand() {
  if (!server.hasArg("plain")) {
    sendError(400, "INVALID_REQUEST", "JSON request body is required");
    return;
  }
  JsonDocument doc;
  if (!parseBody(doc)) return;
  if (!doc["requestId"].is<const char*>() || !doc["action"].is<const char*>()) {
    sendError(400, "INVALID_REQUEST", "action and requestId must be strings");
    return;
  }
  String requestId = doc["requestId"].as<String>();
  String action = doc["action"].as<String>();
  if (requestId.isEmpty() || requestId.length() > 128 || action.isEmpty()) {
    sendError(400, "INVALID_REQUEST", "action and requestId are required");
    return;
  }
  CommandRecord* previous = cachedResponse(requestId);
  if (previous != nullptr) {
    if (previous->action != action) {
      sendJson(409, statusJson(false, "REQUEST_ID_CONFLICT"));
    } else sendJson(previous->httpStatus, previous->response);
    return;
  }

  String response = executeCommand(action);
  int code = response.startsWith("{\"accepted\":true") ? 200 : 409;
  cacheResponse(requestId, action, response, code);
  sendJson(code, response);
}

// Shared by HTTP and Bluetooth so both apply the same movement safety checks.
String executeCommand(const String& action) {
  String response;
  if (action == "STOP") {
    stopMotion();
    response = statusJson(true);
  } else if (action == "RETRACT") {
    if (!rackServo.attached()) response = statusJson(false, "SERVO_UNAVAILABLE");
    else if (rackState == RETRACTED && !moving) response = statusJson(false, "ALREADY_RETRACTED");
    else {
      stopLatched = false;
      autoExtendHeld = true;
      beginMotionFor(true, "COMMAND");
      response = statusJson(true);
    }
  } else if (action == "EXTEND") {
    if (!rackServo.attached()) response = statusJson(false, "SERVO_UNAVAILABLE");
    else if (RAIN_PROTECTION_ENABLED && rainConfirmed) response = statusJson(false, "RAIN_PROTECTION");
    else if (!dhtReady()) response = statusJson(false, "SENSOR_UNAVAILABLE");
    // AUTO would retract again at once for the forecast; refuse instead of swinging.
    else if (operatingMode == MODE_AUTO && failSafeEnabled && forecastRainLikely()) response = statusJson(false, "FORECAST_RAIN");
    else if ((rackState == EXTENDED) && !moving) response = statusJson(false, "ALREADY_EXTENDED");
    else {
      stopLatched = false;
      autoExtendHeld = false;
      beginMotionFor(false, "COMMAND");
      response = statusJson(true);
    }
  } else {
    response = statusJson(false, "UNKNOWN_ACTION");
  }
  return response;
}

void setOperatingMode(OperatingMode mode) {
  if (mode == MODE_AUTO && operatingMode != MODE_AUTO) autoExtendHeld = false;
  operatingMode = mode;
  dryTimerRunning = false;
  if (!buzzerSoundEnabled()) stopBuzzer();
}

// Additive API: requires mobile app integration; settings reset on restart.
void handleGetConfig() {
  JsonDocument doc;
  doc["mode"] = modeName();
  doc["rainProtectionEnabled"] = RAIN_PROTECTION_ENABLED;
  doc["buzzerEnabled"] = BUZZER_ENABLED; // Retained MANUAL preference, not the AUTO override.
  doc["buzzerAutoRequired"] = true;
  doc["buzzerEffectiveEnabled"] = buzzerSoundEnabled();
  doc["buzzerAvailable"] = buzzerAvailable;
  doc["buzzerToneFault"] = buzzerToneFault;
  doc["buzzerVolumePercent"] = BUZZER_VOLUME_PERCENT;
  doc["buzzerOnMovement"] = BUZZER_ON_MOVEMENT;
  doc["rainThreshold"] = RAIN_THRESHOLD;
  doc["failSafeEnabled"] = failSafeEnabled;
  if (forecastEnabled) {
    doc["forecastLatitude"] = forecastLatitude;
    doc["forecastLongitude"] = forecastLongitude;
  } else {
    doc["forecastLatitude"] = nullptr;
    doc["forecastLongitude"] = nullptr;
  }
  doc["forecastRainThreshold"] = forecastRainThreshold;
  String body;
  serializeJson(doc, body);
  sendJson(200, body);
}

void handleSetConfig() {
  JsonDocument doc;
  if (!parseBody(doc)) return;
  JsonObject obj = doc.as<JsonObject>();
  if (obj.size() == 0) {
    sendError(400, "INVALID_CONFIG", "At least one setting required");
    return;
  }
  // Validate all fields before applying any changes.
  for (JsonPair pair : obj) {
    String key = pair.key().c_str();
    JsonVariant value = pair.value();
    bool valid = false;
    if (key == "mode") {
      valid = value.is<const char*>() &&
          (String(value.as<const char*>()) == "AUTO" || String(value.as<const char*>()) == "MANUAL");
    } else if (key == "rainProtectionEnabled" || key == "buzzerEnabled" || key == "buzzerOnMovement") {
      valid = value.is<bool>();
    } else if (key == "rainThreshold") {
      valid = value.is<int>() && value.as<int>() >= RAIN_HYSTERESIS && value.as<int>() <= 4095 - RAIN_HYSTERESIS;
    } else if (key == "failSafeEnabled") {
      valid = value.is<bool>();
    } else if (key == "forecastLatitude" || key == "forecastLongitude") {
      valid = value.isNull() || value.is<float>();
    } else if (key == "forecastRainThreshold") {
      valid = value.is<int>() && value.as<int>() >= 1 && value.as<int>() <= 100;
    }
    if (!valid) {
      sendError(400, "INVALID_CONFIG", "Unknown setting or invalid value");
      return;
    }
  }
  // Latitude and longitude change together: both numbers in range, or both null.
  const bool forecastChange = obj.containsKey("forecastLatitude") || obj.containsKey("forecastLongitude");
  float nextLatitude = NAN, nextLongitude = NAN;
  if (forecastChange) {
    const bool bothNull = obj["forecastLatitude"].isNull() && obj["forecastLongitude"].isNull() &&
        obj.containsKey("forecastLatitude") && obj.containsKey("forecastLongitude");
    if (!bothNull) {
      nextLatitude = obj["forecastLatitude"].as<float>();
      nextLongitude = obj["forecastLongitude"].as<float>();
      if (!obj["forecastLatitude"].is<float>() || !obj["forecastLongitude"].is<float>() ||
          !validForecastLocation(nextLatitude, nextLongitude)) {
        sendError(400, "INVALID_CONFIG", "Send forecastLatitude -90..90 and forecastLongitude -180..180 together, or both null");
        return;
      }
    }
  }
  if (obj["mode"].is<const char*>()) setOperatingMode(String(obj["mode"].as<const char*>()) == "AUTO" ? MODE_AUTO : MODE_MANUAL);
  if (obj["rainProtectionEnabled"].is<bool>()) RAIN_PROTECTION_ENABLED = obj["rainProtectionEnabled"].as<bool>();
  if (obj["buzzerEnabled"].is<bool>()) BUZZER_ENABLED = obj["buzzerEnabled"].as<bool>();
  if (obj["buzzerOnMovement"].is<bool>()) BUZZER_ON_MOVEMENT = obj["buzzerOnMovement"].as<bool>();
  if (obj["rainThreshold"].is<int>()) {
    RAIN_THRESHOLD = obj["rainThreshold"].as<int>();
    wetReadings = clearReadings = 0;
  }
  if (obj["failSafeEnabled"].is<bool>()) failSafeEnabled = obj["failSafeEnabled"].as<bool>();
  if (forecastChange) {
    forecastLatitude = nextLatitude;
    forecastLongitude = nextLongitude;
    forecastEnabled = validForecastLocation(nextLatitude, nextLongitude);
    clearForecastResult();
  }
  if (obj["forecastRainThreshold"].is<int>()) forecastRainThreshold = obj["forecastRainThreshold"].as<int>();
  if (forecastChange || obj["forecastRainThreshold"].is<int>()) saveForecastSettings();
  dryTimerRunning = false;
  if (!buzzerSoundEnabled()) stopBuzzer();
  handleGetConfig();
}

// Diagnostics remains available even if DHT22 has failed.
void writeConnectivityDiagnostics(JsonDocument& doc);  // After the OTA and MQTT modules.

void handleDiagnostics() {
  JsonDocument doc;
  doc["rainRaw"] = lastRainRaw;
  doc["rainFiltered"] = lastRainFiltered;
  doc["rainFilterSamples"] = RAIN_FILTER_SAMPLES;
  doc["rainSamplePeriodMs"] = RAIN_PERIOD_MS;
  doc["rainWetWhenBelow"] = RAIN_WET_WHEN_ANALOG_BELOW;
  doc["rainHysteresis"] = RAIN_HYSTERESIS;
  doc["rainWet"] = rainWet;
  doc["rainDetected"] = rainConfirmed;
  doc["rainThreshold"] = RAIN_THRESHOLD;
  doc["mode"] = modeName();
  doc["state"] = stateName(rackState);
  doc["stopLatched"] = stopLatched;
  doc["dhtValid"] = dhtReady();
  doc["dhtReadFailures"] = dhtReadFailures;
  doc["temperatureOffsetC"] = TEMPERATURE_OFFSET_C;
  doc["humidityOffsetRH"] = HUMIDITY_OFFSET_RH;
  if (dhtReady()) {
    doc["rawTemperatureC"] = rawTemperatureC;
    doc["rawHumidityRH"] = rawHumidityPercent;
    doc["sampleAgeMs"] = millis() - lastDhtSuccessAt;
  } else {
    doc["rawTemperatureC"] = nullptr;
    doc["rawHumidityRH"] = nullptr;
    doc["sampleAgeMs"] = nullptr;
  }
  doc["buzzerEnabled"] = BUZZER_ENABLED; // Retained MANUAL preference, not the AUTO override.
  doc["buzzerAutoRequired"] = true;
  doc["buzzerEffectiveEnabled"] = buzzerSoundEnabled();
  doc["buzzerAvailable"] = buzzerAvailable;
  doc["buzzerToneFault"] = buzzerToneFault;
  doc["buzzerVolumePercent"] = BUZZER_VOLUME_PERCENT;
  doc["dryTimerRunning"] = dryTimerRunning;
  doc["autoExtendHeld"] = autoExtendHeld;
  doc["dryDelayMs"] = AUTO_EXTEND_DRY_DELAY_MS;
  doc["firmwareVersion"] = FIRMWARE_VERSION;
  doc["resetReason"] = resetReasonName();
  doc["watchdogActive"] = loopWatched;
  doc["watchdogTimeoutMs"] = WATCHDOG_TIMEOUT_MS;
  doc["uptimeMs"] = millis();
  doc["motionReason"] = motionReason;
  doc["failSafeEnabled"] = failSafeEnabled;
  doc["rainPowerPin"] = RAIN_POWER_PIN;
  JsonObject limits = doc["limitSwitches"].to<JsonObject>();
  limits["enabled"] = (bool)LIMIT_SWITCHES_ENABLED;
  if (LIMIT_SWITCHES_ENABLED) {
    limits["retracted"] = limitActive(LIMIT_RETRACTED_PIN);
    limits["extended"] = limitActive(LIMIT_EXTENDED_PIN);
  }
  if (positionFault != nullptr) limits["fault"] = positionFault; else limits["fault"] = nullptr;
  writeForecastJson(doc["forecast"].to<JsonObject>());
  writeConnectivityDiagnostics(doc);
  String body;
  serializeJson(doc, body);
  sendJson(200, body);
}

void handleBuzzerTest() {
  if (!buzzerAvailable) { sendError(503, "BUZZER_UNAVAILABLE", "Buzzer PWM output unavailable"); return; }
  if (!buzzerSoundEnabled()) {
    sendError(409, "BUZZER_UNAVAILABLE", "Check buzzer initialization and enabled setting");
    return;
  }
  if (buzzerActive && buzzerPriority > 2) {
    sendError(409, "BUZZER_BUSY", "Rain alert is playing");
    return;
  }
  startBuzzerPattern(BUZZER_TEST_HZ, 400, 250, 3, 2);
  if (buzzerToneFault) { sendError(503, "BUZZER_TONE_FAILED", "Tone output failed; inspect diagnostics"); return; }
  sendJson(200, statusJson(true));
}

#include "Lighting.h"

int applyBuzzerSetting(const String& requestId, bool enabled, String& response, String& code);

// Preserve uploaded /api/config and /api/buzzer/test; add the existing Android toggle contract.
void handleAppBuzzer() {
  JsonDocument doc;
  if (!parseBody(doc)) return;
  JsonObject obj = doc.as<JsonObject>();
  if (obj.size() != 2 || !uniqueFlatFields(server.arg("plain"), 2) || !obj["enabled"].is<bool>() || !obj["requestId"].is<const char*>() ||
      !validLightToken(obj["requestId"].as<const char*>())) {
    sendError(400, "INVALID_REQUEST", "enabled boolean and requestId required"); return;
  }
  if (!buzzerAvailable) { sendError(503, "BUZZER_UNAVAILABLE", "Buzzer PWM unavailable"); return; }
  String response, code;
  const int status = applyBuzzerSetting(obj["requestId"].as<const char*>(), obj["enabled"].as<bool>(), response, code);
  if (status == 200) { sendJson(200, response); return; }
  if (code == "REQUEST_ID_REUSE") sendError(409, "REQUEST_ID_REUSE", "Request ID already used");
  else sendError(503, "BUZZER_TONE_FAILED", "Tone output failed; preference not confirmed");
}

// Shared by Wi-Fi and Bluetooth. Returns 200 with the acknowledgement, or 409/503 with a code.
int applyBuzzerSetting(const String& requestId, bool enabled, String& response, String& code) {
  String key = String("buzzer:") + requestId;
  String action = enabled ? "ENABLE" : "DISABLE";
  CommandRecord* previous = cachedResponse(key);
  if (previous) {
    if (previous->action != action) { code = "REQUEST_ID_REUSE"; return 409; }
    response = previous->response; return previous->httpStatus;
  }
  const bool previousPreference = BUZZER_ENABLED;
  BUZZER_ENABLED = enabled;
  if (!buzzerSoundEnabled()) stopBuzzer();
  else if (enabled) startBuzzerPattern(BUZZER_TEST_HZ, 150, 100, 1, 1);
  if (buzzerToneFault) {
    BUZZER_ENABLED = previousPreference;
    code = "BUZZER_TONE_FAILED"; return 503;
  }
  response = "{\"accepted\":true,\"buzzerEnabled\":" + String(enabled ? "true" : "false") + "}";
  cacheResponse(key, action, response, 200);
  return 200;
}

void handleNotFound() { sendError(404, "NOT_FOUND", "Use /api/status, /api/commands, /api/config or /api/diagnostics"); }

#include "RackMqtt.h"
#include "RackOta.h"

void writeConnectivityDiagnostics(JsonDocument& doc) {
  JsonObject ota = doc["ota"].to<JsonObject>();
  ota["started"] = otaStarted;
  ota["inProgress"] = otaInProgress;
  ota["errors"] = otaErrors;
  doc["mqttEnabled"] = mqttSettings.enabled;
  doc["mqttConnected"] = mqtt.connected();
}

#include "BleLink.h"

void setup() {
  Serial.begin(115200);
  Serial.print("Reset reason: "); Serial.println(resetReasonName());
  pinMode(BUZZER_PIN, OUTPUT);
  pinMode(RAIN_AO_PIN, INPUT);
  if (USE_RAIN_DIGITAL_OUTPUT) pinMode(RAIN_DO_PIN, INPUT);
  if (RAIN_POWER_PIN >= 0) {
    digitalWrite(RAIN_POWER_PIN, LOW);
    pinMode(RAIN_POWER_PIN, OUTPUT);
  }
  if (LIMIT_SWITCHES_ENABLED) {
    pinMode(LIMIT_RETRACTED_PIN, INPUT_PULLUP);
    pinMode(LIMIT_EXTENDED_PIN, INPUT_PULLUP);
  }
  analogReadResolution(12);
  analogSetPinAttenuation(RAIN_AO_PIN, ADC_11db);

  dht.begin();
  ESP32PWM::allocateTimer(0);
  rackServo.setPeriodHertz(50);
  rackServo.attach(SERVO_PIN, 500, 2400);
  if (!rackServo.attached()) {
    setServoError();
    Serial.println("Servo PWM attach failed");
  }
  // Every boot, including a watchdog restart, starts by retracting.
  if (rackServo.attached()) beginBootRetraction();
  buzzerAvailable = ledcAttachChannel(BUZZER_PIN, BUZZER_STARTUP_HZ, 10, BUZZER_LEDC_CHANNEL);
  if (buzzerAvailable) {
    startBuzzerPattern(BUZZER_STARTUP_HZ, 250, 200, 2, 1);
  } else Serial.println("Buzzer PWM attach failed");

  initLighting();
  char session[33];
  snprintf(session, sizeof(session), "%08lx%08lx%08lx%08lx", (unsigned long)esp_random(),
      (unsigned long)esp_random(), (unsigned long)esp_random(), (unsigned long)esp_random());
  lightingSession = session;

  loadSecurity();
  loadForecastSettings();
  loadMqttSettings();

  WiFi.mode(WIFI_STA);
  WiFi.setHostname("smart-drying-rack");
  WiFi.setAutoReconnect(true);
  WiFi.persistent(false);
  loadWifiCredentials();
  if (!wifiConfigured()) Serial.println("Wi-Fi not set: use Bluetooth setup in the app");
  beginWifi();
  initBle();

  // Reads are open on the LAN (see REQUIRE_TOKEN_FOR_READS); every route that
  // changes the rack needs the API token.
  collectAuthHeader();
  server.on("/api/status", HTTP_GET, readRoute(handleStatus));
  server.on("/api/commands", HTTP_POST, requireToken(handleCommand));
  server.on("/api/config", HTTP_GET, readRoute(handleGetConfig));
  server.on("/api/config", HTTP_POST, requireToken(handleSetConfig));
  server.on("/api/diagnostics", HTTP_GET, readRoute(handleDiagnostics));
  server.on("/api/buzzer/test", HTTP_POST, requireToken(handleBuzzerTest));
  server.on("/api/lights", HTTP_GET, readRoute(handleGetLights));
  server.on("/api/lights", HTTP_POST, requireToken(handleSetLight));
  for (uint8_t i = 0; i < 6; ++i) {
    String path = String("/api/lights/zones/") + HOUSE_LIGHT_IDS[i];
    server.on(path.c_str(), HTTP_POST, requireToken([i]() { handleAppLight(i); }));
  }
  server.on("/api/lights/zones/system_status", HTTP_POST, handleReadOnlyIndicator);
  server.on("/api/buzzer", HTTP_POST, requireToken(handleAppBuzzer));
  server.on("/api/mqtt", HTTP_GET, requireToken(handleGetMqtt));
  server.on("/api/mqtt", HTTP_POST, requireToken(handleSetMqtt));
  server.onNotFound(handleNotFound);
  server.begin();
  Serial.print("SMART RACK "); Serial.println(FIRMWARE_VERSION);
  Serial.println("Smart Drying Rack API started; waiting for Wi-Fi");
  if (STATUS_RGB_ENABLED) Serial.println("RGB status enabled: common cathode/GND, R26 G32 B33, one resistor per color");
  else Serial.println("RGB status physical output disabled");
  watchLoop();
}

void loop() {
  feedWatchdog();
  server.handleClient();
  updateWifi();
  updateOta();
  updateBle();
  updateRain();
  updateDht();
  updatePosition();
  updateAutomation();
  updateServo();
  updateBuzzer();
  updateStatusIndicator();
  updateForecast();
  updateMqtt();
  printDiagnostics();
  delay(1);
}
