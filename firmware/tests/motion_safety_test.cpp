// Flow conflicts and motion safety: commanded retraction holds AUTO, no EXTEND
// into a rain forecast, no servo jump after a blocked loop, and a warm restart
// retracts slowly from the remembered angle.
#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"

JsonDocument parse(const String& body) { JsonDocument doc; assert(!deserializeJson(doc, body)); return doc; }
void dryAuto(RackState state) {
  moving = false; bootRetraction = false; rackState = state; stopLatched = false; positionFault = nullptr;
  rainWet = rainConfirmed = false; clearReadings = RAIN_CLEAR_READINGS; operatingMode = MODE_AUTO;
  dhtValid = true; lastDhtSuccessAt = fakeNow; temperatureC = 25; humidityPercent = 60; dryTimerRunning = false;
}
void runFor(unsigned long ms) {
  for (unsigned long t = 0; t < ms; t += 20) { fakeNow += 20; lastDhtSuccessAt = fakeNow; updateAutomation(); updateServo(); }
}

int main() {
  setup();
  // Power-on boot: no remembered angle is trusted; the conservative boot retraction runs.
  assert(bootRetraction && motionReason == std::string("BOOT"));

  // 1. A RETRACT command in AUTO (phone schedule, app, MQTT) is not undone 10 s later.
  dryAuto(EXTENDED); currentAngle = EXTEND_ANGLE; autoExtendHeld = false;
  assert(executeCommand("RETRACT").startsWith("{\"accepted\":true"));
  assert(autoExtendHeld);
  runFor(10000); assert(rackState == RETRACTED && !moving);
  runFor(AUTO_EXTEND_DRY_DELAY_MS * 3); assert(rackState == RETRACTED && !moving);
  server.call("/api/status", HTTP_GET); assert(parse(server.response)["autoExtendHeld"].as<bool>());
  // An EXTEND command releases the hold.
  assert(executeCommand("EXTEND").startsWith("{\"accepted\":true") && !autoExtendHeld);
  runFor(10000); assert(rackState == EXTENDED);
  // Switching MANUAL -> AUTO also releases it; re-sending AUTO does not.
  assert(executeCommand("RETRACT").startsWith("{\"accepted\":true")); runFor(10000);
  setOperatingMode(MODE_AUTO); assert(autoExtendHeld);
  setOperatingMode(MODE_MANUAL); setOperatingMode(MODE_AUTO); assert(!autoExtendHeld);
  runFor(AUTO_EXTEND_DRY_DELAY_MS + 100); assert(moving && rackState == EXTENDING && motionReason == std::string("AUTO_DRY"));
  runFor(10000);

  // 2. EXTEND into a likely-rain forecast is refused in AUTO instead of extend-then-retract.
  dryAuto(RETRACTED); currentAngle = RETRACT_ANGLE;
  forecastEnabled = true; forecastLatitude = 14.6f; forecastLongitude = 121.0f;
  forecastHaveResult = true; forecastFetchedAt = fakeNow; forecastPeakProbability = 90; forecastRainThreshold = 60;
  String refused = executeCommand("EXTEND");
  assert(refused.indexOf("FORECAST_RAIN") >= 0 && !moving && rackState == RETRACTED);
  operatingMode = MODE_MANUAL;  // MANUAL keeps full control.
  assert(executeCommand("EXTEND").startsWith("{\"accepted\":true"));
  runFor(10000); clearForecastResult(); forecastEnabled = false;

  // 3. A loop() stall during motion never makes the servo jump.
  dryAuto(RETRACTED); operatingMode = MODE_MANUAL; currentAngle = RETRACT_ANGLE;
  assert(executeCommand("EXTEND").startsWith("{\"accepted\":true"));
  runFor(500);
  const int before = currentAngle;
  fakeNow += 8000;  // e.g. a blocking network call
  updateServo(); assert(currentAngle == before && moving);
  int last = currentAngle;
  while (moving) {
    fakeNow += 20; updateServo();
    assert(abs(currentAngle - last) <= 2);
    last = currentAngle;
  }
  assert(rackState == EXTENDED && currentAngle == EXTEND_ANGLE);
  assert(rtcServoMagic == RTC_SERVO_MAGIC && rtcServoAngle == EXTEND_ANGLE);

  // 4. Warm restart (watchdog) while extended: hold the angle, then retract at normal speed.
  fakeResetReason = ESP_RST_TASK_WDT;
  rackServo.writes = 0;
  beginBootRetraction();
  assert(!bootRetraction && moving && rackState == RETRACTING && currentAngle == EXTEND_ANGLE);
  assert(rackServo.angle == EXTEND_ANGLE);
  last = currentAngle;
  while (moving) { fakeNow += 20; updateServo(); assert(abs(currentAngle - last) <= 2); last = currentAngle; }
  assert(rackState == RETRACTED && currentAngle == RETRACT_ANGLE);
  // Power-on ignores RTC contents.
  fakeResetReason = ESP_RST_POWERON; rtcServoAngle = EXTEND_ANGLE;
  beginBootRetraction(); assert(bootRetraction && currentAngle == RETRACT_ANGLE);

  // 5. Network work is not started while the rack moves.
  assert(moving);
  mqttSettings.enabled = true; mqttAttempted = false; updateMqtt(); assert(!mqttAttempted);
  mqttSettings.enabled = false;
  std::cout << "PASS commanded-retract hold, forecast EXTEND refusal, stall-safe servo, warm-restart slow retraction\n";
}
