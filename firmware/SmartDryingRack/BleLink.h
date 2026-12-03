#pragma once
// Bluetooth LE link: secure GATT service, status notifications, control requests.
// Included by SmartDryingRack.ino at this point in the sketch; it uses the
// sketch's globals declared above the include.

// ---------------------------- Bluetooth LE ----------------------------------
// One bonded phone at a time. Writes to CONTROL are JSON requests:
//   {"requestId":"..","type":"command","action":"EXTEND|RETRACT|STOP"}
//   {"requestId":"..","type":"mode","mode":"AUTO|MANUAL"}
//   {"requestId":"..","type":"wifi","ssid":"..","password":".."}
//   {"requestId":"..","type":"token"}        -> result adds "token"
//   {"requestId":"..","type":"rotateToken"}  -> new token; other phones must fetch it again
//   {"requestId":"..","type":"lights"}       -> result adds "lights" (compact state, see Lighting.h)
//   {"requestId":"..","type":"light","zone":"front","session":"..","rev":3,"power":true,"brightness":40}
//                                             -> result adds "rev"; same revision/replay rules as Wi-Fi
//   {"requestId":"..","type":"buzzer","enabled":true|false}  (MANUAL sound preference)
// Every characteristic needs an encrypted, MITM-protected (passkey) bond, so
// the Wi-Fi password and the API token only travel over an encrypted link.
// RESULT notifies {"requestId":"..","accepted":bool[,"reason":".."]}.
// STATUS is a compact status document, notified every second.
BLECharacteristic* bleStatus = nullptr;
BLECharacteristic* bleResult = nullptr;
std::atomic<bool> bleConnected{false};
// The BLE stack calls back on its own task; requests are handed to loop() so
// motion and Wi-Fi changes never race the main sketch.
std::atomic<bool> bleRequestPending{false};
String bleRequestBody;
unsigned long lastBleStatusAt = 0;

String bleResultJson(const String& requestId, bool accepted, const char* reason = nullptr, const char* token = nullptr) {
  JsonDocument doc;
  doc["requestId"] = requestId;
  doc["accepted"] = accepted;
  if (reason != nullptr) doc["reason"] = reason;
  if (token != nullptr) doc["token"] = token;
  String body;
  serializeJson(doc, body);
  return body;
}

String bleStatusJson() {
  JsonDocument doc;
  doc["state"] = stateName(rackState);
  doc["mode"] = modeName();
  doc["stopLatched"] = stopLatched;
  doc["rainDetected"] = rainConfirmed;
  doc["dhtValid"] = dhtReady();
  if (dhtReady()) {
    doc["temperature"] = roundf(temperatureC * 10) / 10;
    doc["humidity"] = roundf(humidityPercent * 10) / 10;
  } else {
    doc["temperature"] = nullptr;
    doc["humidity"] = nullptr;
  }
  doc["firmwareVersion"] = FIRMWARE_VERSION;
  doc["deviceId"] = WiFi.macAddress();
  doc["buzzerEnabled"] = BUZZER_ENABLED;
  doc["buzzerAvailable"] = buzzerAvailable;
  doc["buzzerAutoRequired"] = true;
  bool online = WiFi.status() == WL_CONNECTED;
  doc["wifiConfigured"] = wifiConfigured();
  doc["wifiConnected"] = online;
  if (wifiConfigured()) doc["wifiSsid"] = wifiSsid; else doc["wifiSsid"] = nullptr;
  if (online) doc["ip"] = WiFi.localIP().toString(); else doc["ip"] = nullptr;
  String body;
  serializeJson(doc, body);
  return body;
}

String handleBleRequest(const String& body) {
  JsonDocument doc;
  if (body.length() > 256 || deserializeJson(doc, body) || !doc.is<JsonObject>() ||
      !doc["requestId"].is<const char*>() || !validLightToken(doc["requestId"].as<const char*>()) ||
      !doc["type"].is<const char*>()) {
    return bleResultJson("", false, "INVALID_REQUEST");
  }
  String requestId = doc["requestId"].as<const char*>();
  String type = doc["type"].as<const char*>();
  if (type == "command") {
    if (!doc["action"].is<const char*>()) return bleResultJson(requestId, false, "INVALID_REQUEST");
    String action = doc["action"].as<const char*>();
    // Same cache as HTTP: a retried requestId never moves the rack twice.
    CommandRecord* previous = cachedResponse(requestId);
    String response;
    if (previous != nullptr) {
      response = previous->action == action ? previous->response : statusJson(false, "REQUEST_ID_CONFLICT");
    } else {
      response = executeCommand(action);
      cacheResponse(requestId, action, response, response.startsWith("{\"accepted\":true") ? 200 : 409);
    }
    JsonDocument result;
    deserializeJson(result, response);
    return bleResultJson(requestId, result["accepted"].as<bool>(),
        result["reason"].is<const char*>() ? result["reason"].as<const char*>() : nullptr);
  }
  if (type == "mode") {
    String mode = doc["mode"].is<const char*>() ? doc["mode"].as<const char*>() : "";
    if (mode != "AUTO" && mode != "MANUAL") return bleResultJson(requestId, false, "INVALID_MODE");
    setOperatingMode(mode == "AUTO" ? MODE_AUTO : MODE_MANUAL);
    return bleResultJson(requestId, true);
  }
  if (type == "wifi") {
    if (!doc["ssid"].is<const char*>() || !doc["password"].is<const char*>()) return bleResultJson(requestId, false, "INVALID_WIFI");
    String ssid = doc["ssid"].as<const char*>();
    String password = doc["password"].as<const char*>();
    // WPA2 passphrases are 8..63 characters; an empty password joins an open network.
    if (ssid.isEmpty() || ssid.length() > 32 || (!password.isEmpty() && (password.length() < 8 || password.length() > 63))) {
      return bleResultJson(requestId, false, "INVALID_WIFI");
    }
    saveWifiCredentials(ssid, password);
    Serial.print("Wi-Fi set over Bluetooth: "); Serial.println(ssid);
    beginWifi();
    return bleResultJson(requestId, true);
  }
  if (type == "lights") {
    JsonDocument result;
    result["requestId"] = requestId;
    result["accepted"] = true;
    writeCompactLights(result["lights"].to<JsonObject>());
    String body;
    serializeJson(result, body);
    return body;
  }
  if (type == "light") {
    const int index = doc["zone"].is<const char*>() ? findHouseLight(doc["zone"].as<const char*>()) : -1;
    if (index < 0 || !doc["session"].is<const char*>() || !validLightToken(doc["session"].as<const char*>()) ||
        !doc["rev"].is<uint64_t>() || doc["rev"].as<uint64_t>() > MAX_LIGHT_VERSION || !doc["power"].is<bool>() ||
        !doc["brightness"].is<int>() || doc["brightness"].as<int>() < 0 || doc["brightness"].as<int>() > 100) {
      return bleResultJson(requestId, false, "INVALID_LIGHT");
    }
    String response, code;
    const int status = applyAppLight((uint8_t)index, requestId, doc["session"].as<const char*>(), doc["rev"].as<uint64_t>(),
        doc["power"].as<bool>(), (uint8_t)doc["brightness"].as<int>(), response, code);
    if (status != 200) return bleResultJson(requestId, false, code.c_str());
    JsonDocument ack;
    deserializeJson(ack, response);
    JsonDocument result;
    result["requestId"] = requestId;
    result["accepted"] = true;
    result["rev"] = ack["revision"];
    String body;
    serializeJson(result, body);
    return body;
  }
  if (type == "buzzer") {
    if (!doc["enabled"].is<bool>()) return bleResultJson(requestId, false, "INVALID_REQUEST");
    if (!buzzerAvailable) return bleResultJson(requestId, false, "BUZZER_UNAVAILABLE");
    String response, code;
    if (applyBuzzerSetting(requestId, doc["enabled"].as<bool>(), response, code) != 200) {
      return bleResultJson(requestId, false, code.c_str());
    }
    return bleResultJson(requestId, true);
  }
  if (type == "token") return bleResultJson(requestId, true, nullptr, apiToken.c_str());
  if (type == "rotateToken") {
    rotateApiToken();
    return bleResultJson(requestId, true, nullptr, apiToken.c_str());
  }
  return bleResultJson(requestId, false, "UNKNOWN_TYPE");
}

class RackBleServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer*) override { bleConnected = true; }
  void onDisconnect(BLEServer*) override { bleConnected = false; }
};

class RackBleControlCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* characteristic) override {
    if (bleRequestPending) return; // Busy: the app times out and retries with the same requestId.
    bleRequestBody = characteristic->getValue();
    bleRequestPending = true;
  }
};

void initBle() {
  String mac = WiFi.macAddress();
  String name = "SmartRack-" + mac.substring(12, 14) + mac.substring(15, 17);
  BLEDevice::init(name);
  BLEDevice::setMTU(517); // Status JSON exceeds the 20-byte default payload; the app requests 517 too.
  BLESecurity* security = new BLESecurity();
  security->setPassKey(true, blePasskey);
  security->setCapability(ESP_IO_CAP_OUT);
  security->setAuthenticationMode(true, true, true);

  BLEServer* bleServer = BLEDevice::createServer();
  bleServer->setCallbacks(new RackBleServerCallbacks());
  bleServer->advertiseOnDisconnect(true);
  BLEService* service = bleServer->createService(RACK_BLE_SERVICE_UUID);
  const uint16_t secured = ESP_GATT_PERM_READ_ENC_MITM | ESP_GATT_PERM_WRITE_ENC_MITM;
  bleStatus = service->createCharacteristic(RACK_BLE_STATUS_UUID,
      BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_NOTIFY | BLECharacteristic::PROPERTY_READ_AUTHEN);
  bleStatus->setAccessPermissions(secured);
  bleStatus->addDescriptor(new BLE2902());
  BLECharacteristic* control = service->createCharacteristic(RACK_BLE_CONTROL_UUID,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_AUTHEN);
  control->setAccessPermissions(secured);
  control->setCallbacks(new RackBleControlCallbacks());
  bleResult = service->createCharacteristic(RACK_BLE_RESULT_UUID,
      BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_NOTIFY | BLECharacteristic::PROPERTY_READ_AUTHEN);
  bleResult->setAccessPermissions(secured);
  bleResult->addDescriptor(new BLE2902());
  bleStatus->setValue(bleStatusJson());
  service->start();

  BLEAdvertising* advertising = BLEDevice::getAdvertising();
  advertising->addServiceUUID(RACK_BLE_SERVICE_UUID);
  advertising->setScanResponse(true);
  BLEDevice::startAdvertising();
  Serial.print("Bluetooth ready as "); Serial.print(name);
  Serial.print(" (pairing passkey "); Serial.print(blePasskey); Serial.println(")");
}

void updateBle() {
  if (bleStatus == nullptr) return;
  if (bleRequestPending) {
    String result = handleBleRequest(bleRequestBody);
    bleRequestPending = false;
    bleResult->setValue(result);
    if (bleConnected) bleResult->notify();
  }
  if (millis() - lastBleStatusAt < BLE_STATUS_PERIOD_MS) return;
  lastBleStatusAt = millis();
  bleStatus->setValue(bleStatusJson());
  if (bleConnected) bleStatus->notify();
}
