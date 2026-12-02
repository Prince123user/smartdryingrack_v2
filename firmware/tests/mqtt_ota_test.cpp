// MQTT remote control, Home Assistant discovery and OTA setup.
#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"

JsonDocument parse(const std::string& body) { JsonDocument doc; assert(!deserializeJson(doc, body)); return doc; }
void post(const char* route, const char* body) { server.body = body; server.call(route, HTTP_POST); }

int main() {
  setup();
  server.requestHeaders["Authorization"] = (String("Bearer ") + apiToken).value;
  PubSubClient& broker = *PubSubClient::instance;
  fakeNow = 5000; dhtValid = true; lastDhtSuccessAt = fakeNow; temperatureC = 27.25f; humidityPercent = 55.0f;
  bootRetraction = false; moving = false; rackState = RETRACTED; stopLatched = false; rainWet = rainConfirmed = false;

  // Off until configured; settings are validated and the password never comes back.
  updateMqtt(); assert(broker.connects == 0);
  post("/api/mqtt", "{\"enabled\":true}"); assert(server.code == 400);
  post("/api/mqtt", "{\"enabled\":true,\"host\":\"bad host/\"}"); assert(server.code == 400);
  post("/api/mqtt", "{\"enabled\":true,\"host\":\"broker.example.com\",\"port\":8883,\"tls\":true,\"username\":\"rack\",\"password\":\"s3cret\"}");
  assert(server.code == 200);
  JsonDocument settings = parse(server.response.value);
  assert(settings["passwordSet"].as<bool>() && !settings["password"].is<const char*>() && settings["baseTopic"] == "smartrack/246f28aabbcc");
  assert(fakeNvs["mqtt"]["host"] == "broker.example.com");
  mqttSettings = MqttSettings(); loadMqttSettings(); assert(mqttSettings.enabled && mqttSettings.password == "s3cret");

  // Connects with TLS, credentials and a retained last will; announces itself.
  updateMqtt();
  assert(broker.connects == 1 && broker.host == "broker.example.com" && broker.port == 8883);
  assert(broker.user == "rack" && broker.pass == "s3cret" && mqttTlsClient.ca == MQTT_CA_CERT);
  assert(broker.willTopic == "smartrack/246f28aabbcc/availability" && broker.willMessage == "offline");
  assert(broker.last("smartrack/246f28aabbcc/availability")->payload == "online");
  const std::string base = "smartrack/246f28aabbcc";
  assert(std::count(broker.subscriptions.begin(), broker.subscriptions.end(), base + "/command") == 1);

  // Home Assistant discovery: cover, sensors, rain and an Auto switch.
  const FakePublish* cover = broker.last("homeassistant/cover/smartrack_246f28aabbcc/config");
  assert(cover && cover->retained);
  JsonDocument coverDoc = parse(cover->payload);
  assert(coverDoc["command_topic"] == base + "/command" && coverDoc["payload_open"] == "EXTEND" && coverDoc["availability_topic"] == base + "/availability");
  assert(broker.last("homeassistant/sensor/smartrack_246f28aabbcc_temperature/config"));
  assert(broker.last("homeassistant/sensor/smartrack_246f28aabbcc_humidity/config"));
  assert(broker.last("homeassistant/binary_sensor/smartrack_246f28aabbcc_rain/config"));
  assert(broker.last("homeassistant/switch/smartrack_246f28aabbcc_auto/config"));
  JsonDocument state = parse(broker.last(base + "/state")->payload);
  assert(state["state"] == "RETRACTED" && fabs(state["temperature"].as<float>() - 27.3f) < 0.01f && broker.last(base + "/state")->retained);

  // Commands from Home Assistant (plain) and the app (JSON with a request id).
  broker.deliver(base + "/command", "EXTEND");
  assert(rackState == EXTENDING && motionReason == std::string("COMMAND"));
  assert(parse(broker.last(base + "/result")->payload)["accepted"].as<bool>());
  stopMotion(); rackState = RETRACTED; moving = false; stopLatched = false;
  broker.deliver(base + "/command", "{\"requestId\":\"m-1\",\"action\":\"EXTEND\"}");
  JsonDocument result = parse(broker.last(base + "/result")->payload);
  assert(result["requestId"] == "m-1" && result["accepted"].as<bool>() && rackState == EXTENDING);
  stopMotion(); rackState = RETRACTED; moving = false; stopLatched = false;
  broker.deliver(base + "/command", "{\"requestId\":\"m-1\",\"action\":\"EXTEND\"}");
  assert(rackState == RETRACTED);  // Replay of the same request does not move twice.
  // Same safety rules as every other link.
  rainConfirmed = true;
  broker.deliver(base + "/command", "{\"requestId\":\"m-2\",\"action\":\"EXTEND\"}");
  result = parse(broker.last(base + "/result")->payload);
  assert(!result["accepted"].as<bool>() && result["reason"] == "RAIN_PROTECTION");
  rainConfirmed = false;
  broker.deliver(base + "/command", "{\"requestId\":\"bad id!\",\"action\":\"STOP\"}");
  assert(parse(broker.last(base + "/result")->payload)["accepted"] == false);
  broker.deliver(base + "/mode/set", "MANUAL"); assert(operatingMode == MODE_MANUAL);
  broker.deliver(base + "/mode/set", "SPIN"); assert(operatingMode == MODE_MANUAL);

  // State is republished on change.
  size_t before = broker.published.size(); updateMqtt();
  assert(broker.published.size() == before + 1 && parse(broker.last(base + "/state")->payload)["mode"] == "MANUAL");
  updateMqtt(); assert(broker.published.size() == before + 1);

  // Lost broker: retried every 30 s, not on every loop.
  broker.isConnected = false; broker.connectResult = false; int connects = broker.connects;
  fakeNow += MQTT_RETRY_MS;
  updateMqtt(); assert(broker.connects == connects + 1);
  updateMqtt(); assert(broker.connects == connects + 1);
  fakeNow += MQTT_RETRY_MS; updateMqtt(); assert(broker.connects == connects + 2);

  // OTA starts once Wi-Fi is up, uses the API token as its password and the
  // rack is advertised to the Arduino IDE.
  otaStarted = false; ArduinoOTA.begun = false; updateOta();
  assert(otaStarted && ArduinoOTA.begun && ArduinoOTA.password == apiToken.value && !ArduinoOTA.mdns);
  updateWifi(); assert(MDNS.arduinoPort == OTA_PORT && MDNS.arduinoAuth);
  // An upload stops movement and releases the watchdog; a failure re-arms it.
  executeCommand("RETRACT"); rackState = EXTENDED; beginMotionFor(true, "COMMAND");
  ArduinoOTA.start(); assert(otaInProgress && !moving && !wdtSubscribed);
  ArduinoOTA.error(1); assert(!otaInProgress && otaErrors == 1 && wdtSubscribed);
  std::cout << "PASS MQTT settings, TLS connect, Home Assistant discovery, commands with safety/replay, retry, OTA\n";
}
