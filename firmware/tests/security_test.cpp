// API token, per-device passkey, CORS removal and token delivery over Bluetooth.
#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"

JsonDocument parse(const String& body) { JsonDocument doc; assert(!deserializeJson(doc, body)); return doc; }
BLECharacteristic* characteristic(const char* uuid) { return BLEDevice::server->service->characteristics.at(uuid); }
JsonDocument bleRequest(const String& body) {
  BLECharacteristic* control = characteristic(RACK_BLE_CONTROL_UUID);
  control->setValue(body);
  control->callbacks->onWrite(control);
  updateBle();
  return parse(characteristic(RACK_BLE_RESULT_UUID)->getValue());
}
void authorize(const String& token) { server.requestHeaders["Authorization"] = (String("Bearer ") + token).value; }

int main() {
  setup();
  // Secrets are generated on first boot, saved, and reused after a restart.
  assert(validApiToken(apiToken) && blePasskey >= 100000 && blePasskey <= 999999);
  assert(BLESecurity::passkey == blePasskey);
  assert(fakeNvs["security"]["token"] == apiToken.value);
  const String firstToken = apiToken; const uint32_t firstPasskey = blePasskey;
  apiToken = ""; blePasskey = 0; loadSecurity();
  assert(apiToken == firstToken && blePasskey == firstPasskey);
  assert(std::find(server.collected.begin(), server.collected.end(), "Authorization") != server.collected.end());

  fakeNow = 5000; dhtValid = true; lastDhtSuccessAt = fakeNow;
  bootRetraction = false; moving = false; rackState = RETRACTED; stopLatched = false;
  rainWet = rainConfirmed = false;

  // Without the token every changing route is refused and nothing moves.
  server.requestHeaders.clear();
  server.body = "{\"requestId\":\"r1\",\"action\":\"EXTEND\"}";
  server.call("/api/commands", HTTP_POST);
  assert(server.code == 401 && parse(server.response)["error"] == "UNAUTHORIZED" && rackState == RETRACTED);
  authorize("0123456789abcdef0123456789abcdef");
  server.call("/api/commands", HTTP_POST); assert(server.code == 401 && rackState == RETRACTED);
  server.requestHeaders["Authorization"] = apiToken.value;  // Missing "Bearer ".
  server.call("/api/commands", HTTP_POST); assert(server.code == 401);
  for (const char* route : {"/api/config", "/api/buzzer", "/api/buzzer/test", "/api/lights", "/api/lights/zones/front", "/api/mqtt"}) {
    server.body = "{}"; server.call(route, HTTP_POST); assert(server.code == 401);
  }
  server.call("/api/mqtt", HTTP_GET); assert(server.code == 401);  // Shows the broker settings.
  // Reads stay open on the LAN by default.
  server.call("/api/status", HTTP_GET); assert(server.code == 200);
  server.call("/api/diagnostics", HTTP_GET); assert(server.code == 200);

  authorize(apiToken);
  server.body = "{\"requestId\":\"r2\",\"action\":\"EXTEND\"}";
  server.call("/api/commands", HTTP_POST);
  assert(server.code == 200 && rackState == EXTENDING && motionReason == std::string("COMMAND"));
  // No wildcard CORS: another web page in the phone's browser cannot use the API.
  assert(!server.responseHeaders.count("Access-Control-Allow-Origin"));

  assert(constantTimeEquals("abc", "abc") && !constantTimeEquals("abc", "abd") && !constantTimeEquals("abc", "ab"));

  // The app fetches the token over the bonded, encrypted Bluetooth link.
  BLEDevice::server->callbacks->onConnect(BLEDevice::server);
  JsonDocument result = bleRequest("{\"requestId\":\"t1\",\"type\":\"token\"}");
  assert(result["accepted"].as<bool>() && result["token"] == apiToken.value);
  result = bleRequest("{\"requestId\":\"t2\",\"type\":\"rotateToken\"}");
  assert(result["accepted"].as<bool>() && result["token"] == apiToken.value && apiToken != firstToken);
  assert(fakeNvs["security"]["token"] == apiToken.value);
  authorize(firstToken);  // The old token stops working at once.
  server.body = "{\"requestId\":\"r3\",\"action\":\"STOP\"}";
  server.call("/api/commands", HTTP_POST); assert(server.code == 401);
  // A corrupted stored token is replaced instead of accepting an empty one.
  fakeNvs["security"]["token"] = ""; loadSecurity(); assert(validApiToken(apiToken));
  apiToken = ""; server.requestHeaders["Authorization"] = "Bearer "; server.call("/api/commands", HTTP_POST);
  assert(server.code == 401);
  std::cout << "PASS per-device token and passkey, token-gated writes, no CORS, Bluetooth token delivery and rotation\n";
}
