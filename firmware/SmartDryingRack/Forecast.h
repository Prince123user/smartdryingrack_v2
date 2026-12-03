#pragma once
// On-rack rain forecast from Open-Meteo (no API key), so AUTO mode keeps
// acting on the forecast when no phone is nearby.
// Included by SmartDryingRack.ino; it uses the sketch's globals.
//
// The location is set through POST /api/config:
//   {"forecastLatitude":14.6,"forecastLongitude":121.0,"forecastRainThreshold":60}
//   {"forecastLatitude":null,"forecastLongitude":null}  -> forecast off
// The peak precipitation probability over the next three hours is fetched
// every 15 minutes and trusted for at most 60 minutes. In AUTO mode a peak at
// or above the threshold retracts the rack and blocks automatic extension.
// A failed or stale forecast never blocks anything by itself; the rain
// sensor remains the primary protection.

constexpr unsigned long FORECAST_PERIOD_MS = 15UL * 60UL * 1000UL;
constexpr unsigned long FORECAST_RETRY_MS = 2UL * 60UL * 1000UL;
constexpr unsigned long FORECAST_MAX_AGE_MS = 60UL * 60UL * 1000UL;
constexpr int FORECAST_HTTP_TIMEOUT_MS = 4000;
constexpr const char* FORECAST_HOST = "http://api.open-meteo.com";

bool forecastEnabled = false;
float forecastLatitude = NAN;
float forecastLongitude = NAN;
int forecastRainThreshold = 60;
int forecastPeakProbability = -1;   // -1 = no forecast yet.
bool forecastHaveResult = false;
unsigned long forecastFetchedAt = 0;
unsigned long forecastLastAttemptAt = 0;
bool forecastAttempted = false;
bool forecastLastOk = false;
uint32_t forecastFailures = 0;
Preferences forecastStore;

bool validForecastLocation(float latitude, float longitude) {
  return isfinite(latitude) && isfinite(longitude) &&
      latitude >= -90.0f && latitude <= 90.0f && longitude >= -180.0f && longitude <= 180.0f;
}

void loadForecastSettings() {
  forecastStore.begin("forecast", true);
  forecastLatitude = forecastStore.getFloat("lat", NAN);
  forecastLongitude = forecastStore.getFloat("lon", NAN);
  forecastRainThreshold = (int)forecastStore.getUInt("threshold", 60);
  forecastStore.end();
  if (forecastRainThreshold < 1 || forecastRainThreshold > 100) forecastRainThreshold = 60;
  forecastEnabled = validForecastLocation(forecastLatitude, forecastLongitude);
}

void saveForecastSettings() {
  forecastStore.begin("forecast", false);
  if (forecastEnabled) {
    forecastStore.putFloat("lat", forecastLatitude);
    forecastStore.putFloat("lon", forecastLongitude);
  } else {
    forecastStore.remove("lat");
    forecastStore.remove("lon");
  }
  forecastStore.putUInt("threshold", (uint32_t)forecastRainThreshold);
  forecastStore.end();
}

void clearForecastResult() {
  forecastHaveResult = false;
  forecastPeakProbability = -1;
  forecastAttempted = false;
  forecastLastOk = false;
}

bool forecastFresh() {
  return forecastEnabled && forecastHaveResult && millis() - forecastFetchedAt <= FORECAST_MAX_AGE_MS;
}

// True only for a fresh forecast at or above the threshold.
bool forecastRainLikely() {
  return forecastFresh() && forecastPeakProbability >= forecastRainThreshold;
}

String forecastUrl() {
  String url = FORECAST_HOST;
  url += "/v1/forecast?latitude=" + String(forecastLatitude, 3);
  url += "&longitude=" + String(forecastLongitude, 3);
  url += "&hourly=precipitation_probability&forecast_hours=3&timezone=UTC";
  return url;
}

// Returns the peak 0..100 probability, or -1 for an unusable response.
int parseForecastPeak(const String& body) {
  JsonDocument filter;
  filter["hourly"]["precipitation_probability"] = true;
  JsonDocument doc;
  if (deserializeJson(doc, body, DeserializationOption::Filter(filter))) return -1;
  JsonArray values = doc["hourly"]["precipitation_probability"].as<JsonArray>();
  if (values.isNull() || values.size() == 0) return -1;
  int peak = -1;
  for (JsonVariant value : values) {
    if (!value.is<int>()) continue;   // Open-Meteo uses null for missing hours.
    int p = value.as<int>();
    if (p < 0 || p > 100) return -1;
    if (p > peak) peak = p;
  }
  return peak;
}

void updateForecast() {
  // The fetch can block loop() for seconds; never start it while the rack moves.
  if (!forecastEnabled || WiFi.status() != WL_CONNECTED || moving) return;
  const unsigned long wait = forecastLastOk ? FORECAST_PERIOD_MS : FORECAST_RETRY_MS;
  if (forecastAttempted && millis() - forecastLastAttemptAt < wait) return;
  forecastAttempted = true;
  forecastLastAttemptAt = millis();
  WiFiClient client;
  HTTPClient http;
  http.setConnectTimeout(FORECAST_HTTP_TIMEOUT_MS);
  http.setTimeout(FORECAST_HTTP_TIMEOUT_MS);
  int peak = -1;
  if (http.begin(client, forecastUrl())) {
    if (http.GET() == 200) peak = parseForecastPeak(http.getString());
    http.end();
  }
  forecastLastOk = peak >= 0;
  if (peak < 0) { ++forecastFailures; return; }
  forecastPeakProbability = peak;
  forecastHaveResult = true;
  forecastFetchedAt = millis();
  if (forecastRainLikely()) {
    Serial.print("Forecast: "); Serial.print(peak); Serial.println("% rain chance in the next 3 hours");
  }
}

void writeForecastJson(JsonObject out) {
  out["enabled"] = forecastEnabled;
  if (forecastEnabled) {
    out["latitude"] = forecastLatitude;
    out["longitude"] = forecastLongitude;
  } else {
    out["latitude"] = nullptr;
    out["longitude"] = nullptr;
  }
  out["rainThreshold"] = forecastRainThreshold;
  if (forecastFresh()) {
    out["peakProbability"] = forecastPeakProbability;
    out["ageMs"] = millis() - forecastFetchedAt;
  } else {
    out["peakProbability"] = nullptr;
    out["ageMs"] = nullptr;
  }
  out["rainLikely"] = forecastRainLikely();
  out["failures"] = forecastFailures;
}
