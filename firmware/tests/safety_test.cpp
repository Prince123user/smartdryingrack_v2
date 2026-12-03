// Built with -DRAIN_POWER_PIN=15: watchdog, fail-safes, rack-side forecast and pulsed rain power.
#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"

JsonDocument parse(const String& body) { JsonDocument doc; assert(!deserializeJson(doc, body)); return doc; }
void extendedAuto() {
  moving = false; bootRetraction = false; rackState = EXTENDED; stopLatched = false; positionFault = nullptr;
  rainWet = rainConfirmed = false; operatingMode = MODE_AUTO;
  dhtValid = true; lastDhtSuccessAt = fakeNow; temperatureC = 25; humidityPercent = 60;
}
void post(const char* route, const char* body) { server.body = body; server.call(route, HTTP_POST); }

int main() {
  setup();
  server.requestHeaders["Authorization"] = (String("Bearer ") + apiToken).value;
  // The loop is watched by the task watchdog and fed every pass.
  assert(loopWatched && wdtSubscribed && wdtTimeoutMs == WATCHDOG_TIMEOUT_MS);
  int resets = wdtResets; loop(); assert(wdtResets == resets + 1);
  fakeResetReason = ESP_RST_TASK_WDT; assert(std::string(resetReasonName()) == "WATCHDOG");
  server.call("/api/diagnostics", HTTP_GET);
  JsonDocument diag = parse(server.response);
  assert(diag["resetReason"] == "WATCHDOG" && diag["watchdogActive"].as<bool>() && diag["rainPowerPin"] == 15);

  // The rain board is powered only around each sample.
  fakeNow = 100000; lastRainAt = 0; microsDelayed = 0; digitalLevels[15] = HIGH;
  updateRain();
  assert(digitalLevels[15] == LOW && microsDelayed == RAIN_POWER_SETTLE_US);

  // Sensor fail-safe: a long DHT22 outage in AUTO brings the rack in.
  extendedAuto();
  dhtValid = false; fakeNow += SENSOR_FAILSAFE_RETRACT_MS - 1000; updateAutomation();
  assert(rackState == EXTENDED && !moving);
  fakeNow += 1000; updateAutomation();
  assert(moving && rackState == RETRACTING && motionReason == std::string("SENSOR_FAILSAFE"));
  // Not in MANUAL, and it can be switched off.
  extendedAuto(); operatingMode = MODE_MANUAL; dhtValid = false; fakeNow += SENSOR_FAILSAFE_RETRACT_MS; updateAutomation();
  assert(rackState == EXTENDED);
  extendedAuto(); post("/api/config", "{\"failSafeEnabled\":false}"); assert(server.code == 200 && !failSafeEnabled);
  dhtValid = false; fakeNow += SENSOR_FAILSAFE_RETRACT_MS; updateAutomation(); assert(rackState == EXTENDED);
  post("/api/config", "{\"failSafeEnabled\":true}");

  // Rain in an unconfirmed position still retracts.
  extendedAuto(); rackState = UNKNOWN; rainConfirmed = true; updateAutomation();
  assert(moving && rackState == RETRACTING && motionReason == std::string("RAIN"));

  // Forecast location is validated, saved and survives a reboot.
  post("/api/config", "{\"forecastLatitude\":14.6}"); assert(server.code == 400 && !forecastEnabled);
  post("/api/config", "{\"forecastLatitude\":95,\"forecastLongitude\":121}"); assert(server.code == 400);
  post("/api/config", "{\"forecastLatitude\":14.6,\"forecastLongitude\":121.0,\"forecastRainThreshold\":50}");
  assert(server.code == 200 && forecastEnabled && forecastRainThreshold == 50);
  JsonDocument config = parse(server.response);
  assert(fabs(config["forecastLatitude"].as<float>() - 14.6f) < 0.001f && config["forecastRainThreshold"] == 50);
  forecastEnabled = false; loadForecastSettings(); assert(forecastEnabled && fabs(forecastLongitude - 121.0f) < 0.001f);

  // Fetch: peak of the next three hours, Open-Meteo null hours skipped.
  fakeHttpBody = "{\"hourly\":{\"time\":[\"a\",\"b\",\"c\"],\"precipitation_probability\":[10,null,70]}}";
  httpUrls.clear(); updateForecast(); assert(httpUrls.empty());  // Never while the rack moves.
  moving = false; rackState = RETRACTED; updateForecast();
  assert(httpUrls.size() == 1 && httpUrls[0].find("latitude=14.600") != std::string::npos);
  assert(forecastPeakProbability == 70 && forecastRainLikely());
  updateForecast(); assert(httpUrls.size() == 1);  // Not again within 15 minutes.

  // AUTO retracts on a likely-rain forecast and will not extend into it.
  extendedAuto(); updateAutomation();
  assert(moving && rackState == RETRACTING && motionReason == std::string("FORECAST"));
  moving = false; rackState = RETRACTED; clearReadings = RAIN_CLEAR_READINGS;
  updateAutomation(); fakeNow += AUTO_EXTEND_DRY_DELAY_MS; updateAutomation();
  assert(!moving && rackState == RETRACTED);
  // The status reports it so the app can explain the retraction.
  dhtValid = true; lastDhtSuccessAt = fakeNow; server.call("/api/status", HTTP_GET);
  assert(parse(server.response)["forecastRainProbability"] == 70);

  // A stale forecast stops counting; failures never block on their own.
  fakeNow += FORECAST_MAX_AGE_MS + 1; assert(!forecastRainLikely());
  fakeHttpCode = 500; updateForecast(); assert(!forecastRainLikely() && forecastFailures == 1);
  fakeHttpCode = 200; fakeHttpBody = "{\"hourly\":{\"precipitation_probability\":[150]}}";
  fakeNow += FORECAST_RETRY_MS; updateForecast(); assert(forecastFailures == 2 && !forecastRainLikely());
  fakeHttpBody = "{\"hourly\":{\"precipitation_probability\":[5,20,30]}}";
  fakeNow += FORECAST_RETRY_MS; updateForecast(); assert(forecastPeakProbability == 30 && !forecastRainLikely());
  dhtValid = true; lastDhtSuccessAt = fakeNow; rackState = RETRACTED; moving = false;
  updateAutomation(); fakeNow += AUTO_EXTEND_DRY_DELAY_MS; lastDhtSuccessAt = fakeNow; updateAutomation();
  assert(moving && rackState == EXTENDING && motionReason == std::string("AUTO_DRY"));

  // Turning the forecast off forgets the location.
  post("/api/config", "{\"forecastLatitude\":null,\"forecastLongitude\":null}");
  assert(server.code == 200 && !forecastEnabled && !fakeNvs["forecast"].count("lat"));
  std::cout << "PASS watchdog, pulsed rain power, sensor fail-safe, unknown-position rain retraction and rack-side forecast\n";
}
