#pragma once
// House lights (six PWM zones) and the automatic RGB status indicator.
// Included by SmartDryingRack.ino at this point in the sketch; it uses the
// sketch's globals declared above the include.

// ---------------------------- Lighting --------------------------------------
uint8_t brightnessToDuty(uint8_t percent) {
  return (uint8_t)(((uint16_t)percent * 255U + 50U) / 100U);
}

uint8_t houseLightOutputDuty(uint8_t index, bool power, uint8_t brightness) {
  const uint8_t visibleDuty = power ? brightnessToDuty(brightness) : 0;
  return HOUSE_LIGHT_ACTIVE_LOW_BY_ZONE[index] ? 255 - visibleDuty : visibleDuty;
}

int findHouseLight(const String& id) {
  for (uint8_t i = 0; i < 6; ++i) if (id == HOUSE_LIGHT_IDS[i]) return i;
  return -1;  // Includes "status": this indicator is never manually controllable.
}

bool applyHouseLight(uint8_t index, bool power, uint8_t brightness) {
  if (index >= 6 || brightness > 100 || !houseLights[index].available) return false;
  uint8_t duty = houseLightOutputDuty(index, power, brightness);
  if (lightingVersion == MAX_LIGHT_VERSION) return false;
  if (!ledcWrite(HOUSE_LIGHT_PINS[index], duty)) {
    houseLights[index].available = false;
    houseLights[index].revision = ++lightingVersion;
    houseLights[index].lastRequestId = "";
    return false;
  }
  houseLights[index].revision = ++lightingVersion;
  houseLights[index].lastRequestId = ""; // Legacy writes invalidate prior app request identity.
  houseLights[index].power = power;
  houseLights[index].brightness = brightness;
  return true;
}

void initLighting() {
  for (uint8_t i = 0; i < 6; ++i) {
    digitalWrite(HOUSE_LIGHT_PINS[i], HOUSE_LIGHT_ACTIVE_LOW_BY_ZONE[i] ? HIGH : LOW);
    pinMode(HOUSE_LIGHT_PINS[i], OUTPUT);
    houseLights[i].power = false;
    houseLights[i].brightness = 100;
    houseLights[i].available = ledcAttachChannel(HOUSE_LIGHT_PINS[i],
        HOUSE_LIGHT_PWM_HZ, HOUSE_LIGHT_PWM_BITS, HOUSE_LIGHT_CHANNELS[i]);
    if (houseLights[i].available) {
      if (!ledcWrite(HOUSE_LIGHT_PINS[i], houseLightOutputDuty(i, false, 100))) houseLights[i].available = false;
    }
    if (!houseLights[i].available) {
      Serial.print("House-light PWM initialization failed: ");
      Serial.println(HOUSE_LIGHT_IDS[i]);
    }
  }
  if (STATUS_RGB_ENABLED) {
    const uint8_t pins[3] = {STATUS_RGB_RED_PIN, STATUS_RGB_GREEN_PIN, STATUS_RGB_BLUE_PIN};
    for (uint8_t i = 0; i < 3; ++i) {
      digitalWrite(pins[i], STATUS_RGB_COMMON_ANODE ? HIGH : LOW);
      pinMode(pins[i], OUTPUT);
    }
  }
}

void updateStatusIndicator() {
  // Independent automatic indicator. No house-light request reaches these pins.
  // Priority: servo fault -> sensor fault -> rain -> STOP -> Wi-Fi -> starting
  // -> moving -> extended/dry -> retracted/idle.
  uint8_t red = 0, green = 0, blue = 0;
  const char* reason;
  if (rackState == ERROR_STATE || !rackServo.attached()) {
    reason = "SERVO_ERROR"; red = 255; green = 255;
  } else if (millis() >= SENSOR_PERIOD_MS && !dhtReady()) {
    reason = "SENSOR_ERROR"; red = 255; green = 255;
  } else if (rainConfirmed) {
    reason = "RAIN_DETECTED"; red = 255;
  } else if (stopLatched) {
    reason = "STOPPED"; red = 255; green = 255;
  } else if (WiFi.status() != WL_CONNECTED) {
    reason = "WIFI_CONNECTING"; blue = 255;
  } else if (rainWet) {
    // Moisture has been sampled, but rain debounce has not yet confirmed it.
    // Do not mislabel an extended rack as retracted during this transition.
    reason = "RAIN_PENDING"; red = 255; green = 255;
  } else if (moving || rackState == EXTENDING || rackState == RETRACTING) {
    reason = "RACK_MOVING"; green = 255; blue = 255;
  } else if (rackState == EXTENDED) {
    reason = "DRY_EXTENDED"; green = 255;
  } else if (rackState == RETRACTED) {
    reason = "RETRACTED_IDLE"; red = green = blue = 255;
  } else if (rackState == STOPPED) {
    reason = "STOPPED"; red = 255; green = 255;
  } else {
    reason = "UNKNOWN_POSITION"; red = 255; green = 255;
  }
  bool changed = red != statusRed || green != statusGreen || blue != statusBlue || strcmp(reason, statusIndicatorReason) != 0;
  if (changed && lightingVersion < MAX_LIGHT_VERSION) ++lightingVersion;
  statusRed = red; statusGreen = green; statusBlue = blue;
  statusIndicatorReason = reason;
  static bool written = false;
  if (STATUS_RGB_ENABLED && (changed || !written)) {
    const bool activeLow = STATUS_RGB_COMMON_ANODE;
    digitalWrite(STATUS_RGB_RED_PIN, (red > 0) != activeLow ? HIGH : LOW);
    digitalWrite(STATUS_RGB_GREEN_PIN, (green > 0) != activeLow ? HIGH : LOW);
    digitalWrite(STATUS_RGB_BLUE_PIN, (blue > 0) != activeLow ? HIGH : LOW);
    written = true;
  }
}

void handleGetLights() {
  updateStatusIndicator();
  JsonDocument doc;
  doc["firmwareVersion"] = FIRMWARE_VERSION;
  doc["settingsPersist"] = false;
  // Add schema-2 fields without removing the uploaded sketch's legacy fields.
  doc["schemaVersion"] = 2;
  doc["deviceSession"] = lightingSession;
  doc["stateVersion"] = lightingVersion;
  JsonArray zones = doc["zones"].to<JsonArray>();
  for (uint8_t i = 0; i < 6; ++i) {
    JsonObject zone = zones.add<JsonObject>();
    zone["id"] = HOUSE_LIGHT_IDS[i];
    zone["power"] = houseLights[i].power;
    zone["brightness"] = houseLights[i].brightness;
    zone["available"] = houseLights[i].available;
    zone["revision"] = houseLights[i].revision;
    if (houseLights[i].lastRequestId.length()) zone["lastRequestId"] = houseLights[i].lastRequestId;
    else zone["lastRequestId"] = nullptr;
  }
  if (STATUS_RGB_ENABLED) {
    JsonObject actual = doc["indicator"].to<JsonObject>();
    actual["id"] = "system_status";
    actual["mode"] = "AUTOMATIC";
    actual["power"] = true;
    actual["brightness"] = 100; // Uploaded RGB implementation is digital ON/OFF per color.
    actual["rgb"]["r"] = statusRed;
    actual["rgb"]["g"] = statusGreen;
    actual["rgb"]["b"] = statusBlue;
    actual["meaning"] = statusIndicatorReason;
    actual["description"] = statusIndicatorReason;
    actual["pattern"] = "solid";
  } else doc["indicator"] = nullptr; // Logical desired colors are not physical RGB state.
  JsonArray lights = doc["lights"].to<JsonArray>();
  for (uint8_t i = 0; i < 6; ++i) {
    JsonObject light = lights.add<JsonObject>();
    light["id"] = HOUSE_LIGHT_IDS[i];
    light["power"] = houseLights[i].power;
    light["brightness"] = houseLights[i].brightness;
    light["available"] = houseLights[i].available;
    light["type"] = "SINGLE_COLOR";
    light["gpio"] = HOUSE_LIGHT_PINS[i];
    light["activeLow"] = HOUSE_LIGHT_ACTIVE_LOW_BY_ZONE[i];
    light["pwmDutyReadback"] = ledcRead(HOUSE_LIGHT_PINS[i]);
    light["pwmFrequencyHz"] = ledcReadFreq(HOUSE_LIGHT_PINS[i]);
    light["outputDuty"] = houseLightOutputDuty(i, houseLights[i].power, houseLights[i].brightness);
  }
  JsonObject indicator = doc["statusIndicator"].to<JsonObject>();
  indicator["automatic"] = true;
  indicator["hardwareEnabled"] = STATUS_RGB_ENABLED;
  indicator["reason"] = statusIndicatorReason;
  indicator["r"] = statusRed;
  indicator["g"] = statusGreen;
  indicator["b"] = statusBlue;
  String body;
  serializeJson(doc, body);
  sendJson(200, body);
}

void handleSetLight() {
  JsonDocument doc;
  if (!parseBody(doc)) return;
  JsonObject obj = doc.as<JsonObject>();
  // Reject unknown fields, including color and attempts to alter the RGB status.
  for (JsonPair pair : obj) {
    String key = pair.key().c_str();
    if (key != "id" && key != "power" && key != "brightness") {
      sendError(400, "INVALID_LIGHT", "Only id, power and brightness are accepted");
      return;
    }
  }
  if (!obj["id"].is<const char*>()) {
    sendError(400, "INVALID_LIGHT", "A house-light id is required");
    return;
  }
  int index = findHouseLight(obj["id"].as<const char*>());
  if (index < 0) {
    sendError(400, "INVALID_LIGHT", "Use front, left, right, back, cr or balcony; status is automatic");
    return;
  }
  bool hasPower = obj.containsKey("power");
  bool hasBrightness = obj.containsKey("brightness");
  if ((!hasPower && !hasBrightness) ||
      (hasPower && !obj["power"].is<bool>()) ||
      (hasBrightness && (!obj["brightness"].is<int>() ||
          obj["brightness"].as<int>() < 0 || obj["brightness"].as<int>() > 100))) {
    sendError(400, "INVALID_LIGHT", "Provide boolean power and/or integer brightness 0..100");
    return;
  }
  bool power = hasPower ? obj["power"].as<bool>() : houseLights[index].power;
  uint8_t brightness = hasBrightness ? obj["brightness"].as<int>() : houseLights[index].brightness;
  if (!applyHouseLight((uint8_t)index, power, brightness)) {
    sendError(503, "LIGHT_UNAVAILABLE", "House-light PWM initialization/write failed");
    return;
  }
  handleGetLights();
}


// App-compatible additive API. IDs, revisions and session prevent stale/replayed changes.
bool validLightToken(const char* value) {
  if (!value || !*value || strlen(value) > 96) return false;
  for (const char* c = value; *c; ++c) {
    if (!((*c >= 'a' && *c <= 'z') || (*c >= 'A' && *c <= 'Z') || (*c >= '0' && *c <= '9') ||
          *c == '.' || *c == '_' || *c == '-')) return false;
  }
  return true;
}
// ArduinoJson keeps the last duplicate key. Reject duplicates in these flat app schemas.
bool uniqueFlatFields(const String& body, size_t expected) {
  bool quoted = false, escaped = false;
  unsigned depth = 0;
  size_t fields = 0;
  for (unsigned i = 0; i < body.length(); ++i) {
    char c = body[i];
    if (quoted) {
      if (escaped) escaped = false;
      else if (c == '\\') escaped = true;
      else if (c == '"') quoted = false;
    } else if (c == '"') quoted = true;
    else if (c == '{') ++depth;
    else if (c == '}') --depth;
    else if (c == ':' && depth == 1) ++fields;
  }
  return fields == expected;
}
struct LightCommandRecord {
  String id, response;
  uint8_t zone = 0;
  bool power = false;
  uint8_t brightness = 0;
  uint64_t expectedRevision = 0;
};
LightCommandRecord lightCommands[32];
uint8_t nextLightCommand = 0;
// Shared by Wi-Fi and Bluetooth: one revision check, one replay cache, one output path.
// Returns 200 with the acknowledgement in response, or 409/503 with an error code.
int applyAppLight(uint8_t index, const String& id, const String& session, uint64_t expected,
                  bool power, uint8_t brightness, String& response, String& code) {
  if (lightingSession != session) { code = "SESSION_CHANGED"; return 409; }
  for (const auto& cached : lightCommands) {
    if (cached.id == id) {
      if (cached.zone != index || cached.power != power || cached.brightness != brightness || cached.expectedRevision != expected) {
        code = "REQUEST_ID_REUSE"; return 409;
      }
      response = cached.response; return 200;
    }
  }
  if (houseLights[index].revision != expected) { code = "REVISION_CONFLICT"; return 409; }
  if (!applyHouseLight(index, power, brightness)) { code = "LIGHT_UNAVAILABLE"; return 503; }
  houseLights[index].lastRequestId = id;
  JsonDocument ack;
  ack["accepted"] = true;
  ack["requestId"] = id;
  ack["zone"] = HOUSE_LIGHT_IDS[index];
  ack["deviceSession"] = lightingSession;
  ack["revision"] = houseLights[index].revision;
  serializeJson(ack, response);
  auto& cached = lightCommands[nextLightCommand];
  cached.id = id; cached.zone = index; cached.power = power; cached.brightness = brightness;
  cached.expectedRevision = expected; cached.response = response;
  nextLightCommand = (nextLightCommand + 1) % 32;
  return 200;
}

// Compact lighting state for Bluetooth (the Wi-Fi document is ~2 KB, one BLE
// message holds ~500 bytes): {"s":session,"v":version,"z":[[power,brightness,
// revision,available,lastRequestId|null] x6 in zone order],"i":[r,g,b,reason]}.
void writeCompactLights(JsonObject out) {
  updateStatusIndicator();
  out["s"] = lightingSession;
  out["v"] = lightingVersion;
  JsonArray zones = out["z"].to<JsonArray>();
  for (uint8_t i = 0; i < 6; ++i) {
    JsonArray zone = zones.add<JsonArray>();
    zone.add(houseLights[i].power ? 1 : 0);
    zone.add(houseLights[i].brightness);
    zone.add(houseLights[i].revision);
    zone.add(houseLights[i].available ? 1 : 0);
    if (houseLights[i].lastRequestId.length()) zone.add(houseLights[i].lastRequestId); else zone.add(nullptr);
  }
  if (STATUS_RGB_ENABLED) {
    JsonArray indicator = out["i"].to<JsonArray>();
    indicator.add(statusRed); indicator.add(statusGreen); indicator.add(statusBlue); indicator.add(statusIndicatorReason);
  }
}

void handleAppLight(uint8_t index) {
  JsonDocument doc;
  if (!parseBody(doc)) return;
  JsonObject obj = doc.as<JsonObject>();
  for (JsonPair pair : obj) {
    String key = pair.key().c_str();
    if (key != "requestId" && key != "deviceSession" && key != "expectedRevision" && key != "power" && key != "brightness") {
      sendError(400, "INVALID_LIGHT", "Only requestId, deviceSession, expectedRevision, power and brightness are accepted"); return;
    }
  }
  if (!uniqueFlatFields(server.arg("plain"), 5) || !obj["requestId"].is<const char*>() || !validLightToken(obj["requestId"].as<const char*>()) ||
      !obj["deviceSession"].is<const char*>() || !validLightToken(obj["deviceSession"].as<const char*>()) ||
      !obj["expectedRevision"].is<uint64_t>() || obj["expectedRevision"].as<uint64_t>() > MAX_LIGHT_VERSION ||
      !obj["power"].is<bool>() || !obj["brightness"].is<int>() ||
      obj["brightness"].as<int>() < 0 || obj["brightness"].as<int>() > 100) {
    sendError(400, "INVALID_LIGHT", "Strict tokens, revision, boolean power and integer brightness 0..100 required"); return;
  }
  String code;
  String response;
  const int status = applyAppLight(index, obj["requestId"].as<const char*>(), obj["deviceSession"].as<const char*>(),
      obj["expectedRevision"].as<uint64_t>(), obj["power"].as<bool>(), (uint8_t)obj["brightness"].as<int>(), response, code);
  if (status == 200) { sendJson(200, response); return; }
  if (code == "SESSION_CHANGED") sendError(409, "SESSION_CHANGED", "Device restarted; fetch actual state");
  else if (code == "REQUEST_ID_REUSE") sendError(409, "REQUEST_ID_REUSE", "Request ID already used for another setting");
  else if (code == "REVISION_CONFLICT") sendError(409, "REVISION_CONFLICT", "Zone changed; fetch actual state");
  else sendError(503, "LIGHT_UNAVAILABLE", "PWM output unavailable; no success confirmed");
}
void handleReadOnlyIndicator() { sendError(403, "READ_ONLY_INDICATOR", "RGB status is automatic"); }
