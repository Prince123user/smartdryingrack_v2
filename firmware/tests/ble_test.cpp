#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"

JsonDocument parse(const String& body) { JsonDocument doc; assert(!deserializeJson(doc, body)); return doc; }
BLECharacteristic* characteristic(const char* uuid) { return BLEDevice::server->service->characteristics.at(uuid); }

// Simulates the phone writing CONTROL, then the sketch loop handling it.
JsonDocument request(const String& body) {
  BLECharacteristic* control = characteristic(RACK_BLE_CONTROL_UUID);
  control->setValue(body);
  control->callbacks->onWrite(control);
  int before = characteristic(RACK_BLE_RESULT_UUID)->notifications;
  updateBle();
  assert(characteristic(RACK_BLE_RESULT_UUID)->notifications == before + 1);
  return parse(characteristic(RACK_BLE_RESULT_UUID)->getValue());
}

int main() {
  setup();
  // Secure, passkey-protected service advertised under a MAC-derived name.
  assert(BLEDevice::name == "SmartRack-BBCC" && BLESecurity::passkey == blePasskey && blePasskey >= 100000 && blePasskey <= 999999 && BLESecurity::mitm);
  assert(BLEDevice::advertisingStarted && BLEDevice::advertising.serviceUuid == RACK_BLE_SERVICE_UUID);
  for (const char* uuid : {RACK_BLE_STATUS_UUID, RACK_BLE_CONTROL_UUID, RACK_BLE_RESULT_UUID}) {
    assert(characteristic(uuid)->permissions == (ESP_GATT_PERM_READ_ENC_MITM | ESP_GATT_PERM_WRITE_ENC_MITM));
  }
  BLEDevice::server->callbacks->onConnect(BLEDevice::server);

  fakeNow = 5000; dhtValid = true; lastDhtSuccessAt = fakeNow; temperatureC = 24.36f; humidityPercent = 61.04f;
  bootRetraction = false; moving = false; rackState = RETRACTED; stopLatched = false;
  rainWet = rainConfirmed = false;
  setOperatingMode(MODE_MANUAL);

  // Status fits one notification at the 517-byte MTU, even with a 32-character SSID, and never invents readings.
  wifiSsid = "12345678901234567890123456789012";
  lastBleStatusAt = 0; fakeNow += BLE_STATUS_PERIOD_MS; lastDhtSuccessAt = fakeNow; updateBle();
  String statusBody = characteristic(RACK_BLE_STATUS_UUID)->getValue();
  assert(statusBody.length() <= 514 && characteristic(RACK_BLE_STATUS_UUID)->notifications > 0);
  JsonDocument status = parse(statusBody);
  assert(status["state"] == "RETRACTED" && status["mode"] == "MANUAL" && status["dhtValid"].as<bool>());
  assert(fabs(status["temperature"].as<float>() - 24.4f) < 0.01f && status["deviceId"] == "24:6F:28:AA:BB:CC");
  assert(status["wifiConnected"].as<bool>() && status["ip"] == "192.168.1.92");
  dhtValid = false; lastBleStatusAt = 0; updateBle();
  status = parse(characteristic(RACK_BLE_STATUS_UUID)->getValue());
  assert(status["temperature"].isNull() && !status["dhtValid"].as<bool>());
  dhtValid = true; lastDhtSuccessAt = fakeNow;

  // Commands share HTTP safety checks and request-id replay protection.
  JsonDocument result = request("{\"requestId\":\"ble-1\",\"type\":\"command\",\"action\":\"EXTEND\"}");
  assert(result["requestId"] == "ble-1" && result["accepted"].as<bool>() && rackState == EXTENDING);
  stopMotion(); rackState = RETRACTED; moving = false;
  result = request("{\"requestId\":\"ble-1\",\"type\":\"command\",\"action\":\"EXTEND\"}");
  assert(result["accepted"].as<bool>() && rackState == RETRACTED); // Replayed: no second movement.
  result = request("{\"requestId\":\"ble-1\",\"type\":\"command\",\"action\":\"RETRACT\"}");
  assert(!result["accepted"].as<bool>() && result["reason"] == "REQUEST_ID_CONFLICT");
  rainConfirmed = true;
  result = request("{\"requestId\":\"ble-2\",\"type\":\"command\",\"action\":\"EXTEND\"}");
  assert(!result["accepted"].as<bool>() && result["reason"] == "RAIN_PROTECTION" && rackState == RETRACTED);
  rainConfirmed = false;

  result = request("{\"requestId\":\"ble-3\",\"type\":\"mode\",\"mode\":\"AUTO\"}");
  assert(result["accepted"].as<bool>() && operatingMode == MODE_AUTO);
  result = request("{\"requestId\":\"ble-4\",\"type\":\"mode\",\"mode\":\"SPIN\"}");
  assert(!result["accepted"].as<bool>() && operatingMode == MODE_AUTO);

  // Wi-Fi setup validates WPA2 lengths, saves to flash and reconnects immediately.
  int begins = WiFi.begins;
  result = request("{\"requestId\":\"ble-5\",\"type\":\"wifi\",\"ssid\":\"Home\",\"password\":\"short\"}");
  assert(!result["accepted"].as<bool>() && result["reason"] == "INVALID_WIFI" && WiFi.begins == begins);
  result = request("{\"requestId\":\"ble-6\",\"type\":\"wifi\",\"ssid\":\"Home Net\",\"password\":\"correct-horse\"}");
  assert(result["accepted"].as<bool>() && WiFi.ssid == "Home Net" && WiFi.password == "correct-horse");
  assert(fakeNvs["wifi"]["ssid"] == "Home Net");
  wifiSsid = ""; loadWifiCredentials(); assert(wifiSsid == "Home Net"); // Survives a reboot.

  // Malformed or unsafe requests are rejected without side effects.
  result = request("{\"requestId\":\"bad id!\",\"type\":\"command\",\"action\":\"STOP\"}");
  assert(!result["accepted"].as<bool>() && result["reason"] == "INVALID_REQUEST");
  result = request("not json");
  assert(!result["accepted"].as<bool>());

  // Unconfigured Wi-Fi waits for Bluetooth setup instead of joining a placeholder network.
  fakeNvs.clear(); WIFI_SSID = "REPLACE_WITH_WIFI_NAME"; loadWifiCredentials();
  begins = WiFi.begins; beginWifi(); assert(WiFi.begins == begins && !wifiConfigured());
  std::cout << "PASS BLE passkey security, status, shared command safety/replay, mode and Wi-Fi provisioning\n";
}
