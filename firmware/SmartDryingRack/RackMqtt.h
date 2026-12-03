#pragma once
// MQTT link: remote control away from home and Home Assistant integration.
// Included by SmartDryingRack.ino after executeCommand(); uses its globals.
//
// Off until configured with POST /api/mqtt (needs the API token):
//   {"enabled":true,"host":"broker.example.com","port":8883,"tls":true,
//    "username":"rack","password":"..."}
// Topics, with <id> = the Wi-Fi MAC address without colons, lower case:
//   smartrack/<id>/availability  online | offline (retained, last will)
//   smartrack/<id>/state         status JSON (retained, on change and every 30 s)
//   smartrack/<id>/command       EXTEND | RETRACT | STOP, or
//                                {"requestId":"..","action":"EXTEND"}
//   smartrack/<id>/result        {"requestId":"..","accepted":bool,"reason":".."}
//   smartrack/<id>/mode/set      AUTO | MANUAL
// Home Assistant MQTT discovery (prefix "homeassistant") adds a cover,
// temperature and humidity sensors, a rain binary sensor and an Auto switch.
//
// Anyone who can publish to the command topic can move the rack, so use a
// broker that requires a username and password, and TLS for any broker
// reached over the internet. Commands still pass the same rain/sensor
// safety checks as Wi-Fi and Bluetooth commands.

// TLS trusts this root certificate. ISRG Root X1 (Let's Encrypt) covers
// HiveMQ Cloud and most self-hosted brokers; replace it for a broker whose
// certificate chains to a different root.
const char MQTT_CA_CERT[] = R"PEM(
-----BEGIN CERTIFICATE-----
MIIFazCCA1OgAwIBAgIRAIIQz7DSQONZRGPgu2OCiwAwDQYJKoZIhvcNAQELBQAw
TzELMAkGA1UEBhMCVVMxKTAnBgNVBAoTIEludGVybmV0IFNlY3VyaXR5IFJlc2Vh
cmNoIEdyb3VwMRUwEwYDVQQDEwxJU1JHIFJvb3QgWDEwHhcNMTUwNjA0MTEwNDM4
WhcNMzUwNjA0MTEwNDM4WjBPMQswCQYDVQQGEwJVUzEpMCcGA1UEChMgSW50ZXJu
ZXQgU2VjdXJpdHkgUmVzZWFyY2ggR3JvdXAxFTATBgNVBAMTDElTUkcgUm9vdCBY
MTCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIBAK3oJHP0FDfzm54rVygc
h77ct984kIxuPOZXoHj3dcKi/vVqbvYATyjb3miGbESTtrFj/RQSa78f0uoxmyF+
0TM8ukj13Xnfs7j/EvEhmkvBioZxaUpmZmyPfjxwv60pIgbz5MDmgK7iS4+3mX6U
A5/TR5d8mUgjU+g4rk8Kb4Mu0UlXjIB0ttov0DiNewNwIRt18jA8+o+u3dpjq+sW
T8KOEUt+zwvo/7V3LvSye0rgTBIlDHCNAymg4VMk7BPZ7hm/ELNKjD+Jo2FR3qyH
B5T0Y3HsLuJvW5iB4YlcNHlsdu87kGJ55tukmi8mxdAQ4Q7e2RCOFvu396j3x+UC
B5iPNgiV5+I3lg02dZ77DnKxHZu8A/lJBdiB3QW0KtZB6awBdpUKD9jf1b0SHzUv
KBds0pjBqAlkd25HN7rOrFleaJ1/ctaJxQZBKT5ZPt0m9STJEadao0xAH0ahmbWn
OlFuhjuefXKnEgV4We0+UXgVCwOPjdAvBbI+e0ocS3MFEvzG6uBQE3xDk3SzynTn
jh8BCNAw1FtxNrQHusEwMFxIt4I7mKZ9YIqioymCzLq9gwQbooMDQaHWBfEbwrbw
qHyGO0aoSCqI3Haadr8faqU9GY/rOPNk3sgrDQoo//fb4hVC1CLQJ13hef4Y53CI
rU7m2Ys6xt0nUW7/vGT1M0NPAgMBAAGjQjBAMA4GA1UdDwEB/wQEAwIBBjAPBgNV
HRMBAf8EBTADAQH/MB0GA1UdDgQWBBR5tFnme7bl5AFzgAiIyBpY9umbbjANBgkq
hkiG9w0BAQsFAAOCAgEAVR9YqbyyqFDQDLHYGmkgJykIrGF1XIpu+ILlaS/V9lZL
ubhzEFnTIZd+50xx+7LSYK05qAvqFyFWhfFQDlnrzuBZ6brJFe+GnY+EgPbk6ZGQ
3BebYhtF8GaV0nxvwuo77x/Py9auJ/GpsMiu/X1+mvoiBOv/2X/qkSsisRcOj/KK
NFtY2PwByVS5uCbMiogziUwthDyC3+6WVwW6LLv3xLfHTjuCvjHIInNzktHCgKQ5
ORAzI4JMPJ+GslWYHb4phowim57iaztXOoJwTdwJx4nLCgdNbOhdjsnvzqvHu7Ur
TkXWStAmzOVyyghqpZXjFaH3pO3JLF+l+/+sKAIuvtd7u+Nxe5AW0wdeRlN8NwdC
jNPElpzVmbUq4JUagEiuTDkHzsxHpFKVK7q4+63SM1N95R1NbdWhscdCb+ZAJzVc
oyi3B43njTOQ5yOf+1CceWxG1bQVs5ZufpsMljq4Ui0/1lvh+wjChP4kqKOJ2qxq
4RgqsahDYVvTH9w7jXbyLeiNdd8XM2w9U/t7y0Ff/9yi0GE44Za4rF2LN9d11TPA
mRGunUHBcnWEvgJBQl9nJEiU0Zsnvgc/ubhPgXRR4Xq37Z0j4r7g1SgEEzwxA57d
emyPxgcYxn/eR44/KJ4EBs+lVDR3veyJm+kXQ99b21/+jh5Xos1AnX5iItreGCc=
-----END CERTIFICATE-----
)PEM";

constexpr unsigned long MQTT_RETRY_MS = 30000;
constexpr unsigned long MQTT_STATE_PERIOD_MS = 30000;
constexpr uint16_t MQTT_BUFFER_SIZE = 1024;

struct MqttSettings {
  bool enabled = false;
  String host;
  uint16_t port = 8883;
  bool tls = true;
  String username;
  String password;
};
MqttSettings mqttSettings;
Preferences mqttStore;
WiFiClient mqttPlainClient;
WiFiClientSecure mqttTlsClient;
PubSubClient mqtt;
unsigned long mqttLastAttemptAt = 0;
bool mqttAttempted = false;
unsigned long mqttLastStateAt = 0;
String mqttLastState;
bool mqttDiscoverySent = false;
uint32_t mqttCommands = 0;

String mqttDeviceId() {
  String mac = WiFi.macAddress();
  mac.replace(":", "");
  mac.toLowerCase();
  return mac;
}

String mqttBase() { return String("smartrack/") + mqttDeviceId(); }

void loadMqttSettings() {
  mqttStore.begin("mqtt", true);
  mqttSettings.enabled = mqttStore.getBool("enabled", false);
  mqttSettings.host = mqttStore.getString("host", "");
  mqttSettings.port = (uint16_t)mqttStore.getUInt("port", 8883);
  mqttSettings.tls = mqttStore.getBool("tls", true);
  mqttSettings.username = mqttStore.getString("user", "");
  mqttSettings.password = mqttStore.getString("pass", "");
  mqttStore.end();
  if (mqttSettings.host.isEmpty()) mqttSettings.enabled = false;
}

void saveMqttSettings() {
  mqttStore.begin("mqtt", false);
  mqttStore.putBool("enabled", mqttSettings.enabled);
  mqttStore.putString("host", mqttSettings.host);
  mqttStore.putUInt("port", mqttSettings.port);
  mqttStore.putBool("tls", mqttSettings.tls);
  mqttStore.putString("user", mqttSettings.username);
  mqttStore.putString("pass", mqttSettings.password);
  mqttStore.end();
}

String mqttStateJson() {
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
  doc["motionReason"] = motionReason;
  doc["positionMeasured"] = positionMeasured();
  if (forecastFresh()) doc["forecastRainProbability"] = forecastPeakProbability;
  else doc["forecastRainProbability"] = nullptr;
  doc["firmwareVersion"] = FIRMWARE_VERSION;
  doc["deviceId"] = WiFi.macAddress();
  String body;
  serializeJson(doc, body);
  return body;
}

void mqttPublishJson(const String& topic, JsonDocument& doc, bool retained) {
  String body;
  serializeJson(doc, body);
  mqtt.publish(topic.c_str(), body.c_str(), retained);
}

void addHaDevice(JsonDocument& doc) {
  JsonObject device = doc["device"].to<JsonObject>();
  device["identifiers"][0] = String("smartrack_") + mqttDeviceId();
  device["name"] = "Smart Drying Rack";
  device["model"] = "ESP32 drying rack";
  device["sw_version"] = FIRMWARE_VERSION;
  doc["availability_topic"] = mqttBase() + "/availability";
}

void publishHomeAssistantDiscovery() {
  const String id = mqttDeviceId();
  const String base = mqttBase();
  {
    JsonDocument doc;
    doc["name"] = "Rack";
    doc["unique_id"] = String("smartrack_") + id + "_cover";
    doc["command_topic"] = base + "/command";
    doc["payload_open"] = "EXTEND";
    doc["payload_close"] = "RETRACT";
    doc["payload_stop"] = "STOP";
    doc["state_topic"] = base + "/state";
    doc["value_template"] =
        "{% set s = value_json.state %}{{ 'open' if s == 'EXTENDED' else 'closed' if s == 'RETRACTED' "
        "else 'opening' if s == 'EXTENDING' else 'closing' if s == 'RETRACTING' else 'stopped' }}";
    addHaDevice(doc);
    mqttPublishJson(String("homeassistant/cover/smartrack_") + id + "/config", doc, true);
  }
  const char* sensorKeys[2] = {"temperature", "humidity"};
  const char* sensorUnits[2] = {"\xC2\xB0" "C", "%"};
  for (uint8_t i = 0; i < 2; ++i) {
    JsonDocument doc;
    doc["name"] = i == 0 ? "Temperature" : "Humidity";
    doc["unique_id"] = String("smartrack_") + id + "_" + sensorKeys[i];
    doc["device_class"] = sensorKeys[i];
    doc["state_class"] = "measurement";
    doc["unit_of_measurement"] = sensorUnits[i];
    doc["state_topic"] = base + "/state";
    doc["value_template"] = String("{{ value_json.") + sensorKeys[i] + " }}";
    addHaDevice(doc);
    mqttPublishJson(String("homeassistant/sensor/smartrack_") + id + "_" + sensorKeys[i] + "/config", doc, true);
  }
  {
    JsonDocument doc;
    doc["name"] = "Rain";
    doc["unique_id"] = String("smartrack_") + id + "_rain";
    doc["device_class"] = "moisture";
    doc["state_topic"] = base + "/state";
    doc["value_template"] = "{{ 'ON' if value_json.rainDetected else 'OFF' }}";
    addHaDevice(doc);
    mqttPublishJson(String("homeassistant/binary_sensor/smartrack_") + id + "_rain/config", doc, true);
  }
  {
    JsonDocument doc;
    doc["name"] = "Auto mode";
    doc["unique_id"] = String("smartrack_") + id + "_auto";
    doc["command_topic"] = base + "/mode/set";
    doc["payload_on"] = "AUTO";
    doc["payload_off"] = "MANUAL";
    doc["state_topic"] = base + "/state";
    doc["value_template"] = "{{ value_json.mode }}";
    doc["state_on"] = "AUTO";
    doc["state_off"] = "MANUAL";
    addHaDevice(doc);
    mqttPublishJson(String("homeassistant/switch/smartrack_") + id + "_auto/config", doc, true);
  }
  mqttDiscoverySent = true;
}

void publishMqttResult(const String& requestId, const String& response) {
  JsonDocument parsed;
  deserializeJson(parsed, response);
  JsonDocument doc;
  if (requestId.isEmpty()) doc["requestId"] = nullptr; else doc["requestId"] = requestId;
  doc["accepted"] = parsed["accepted"].as<bool>();
  if (parsed["reason"].is<const char*>()) doc["reason"] = parsed["reason"].as<const char*>();
  mqttPublishJson(mqttBase() + "/result", doc, false);
}

void handleMqttCommand(const String& payload) {
  String requestId, action;
  if (payload.startsWith("{")) {
    JsonDocument doc;
    if (payload.length() > 256 || deserializeJson(doc, payload) || !doc["action"].is<const char*>() ||
        !doc["requestId"].is<const char*>() || !validLightToken(doc["requestId"].as<const char*>())) {
      publishMqttResult("", statusJson(false, "INVALID_REQUEST"));
      return;
    }
    requestId = doc["requestId"].as<const char*>();
    action = doc["action"].as<const char*>();
  } else {
    action = payload;
    action.trim();
  }
  ++mqttCommands;
  String response;
  CommandRecord* previous = requestId.isEmpty() ? nullptr : cachedResponse(requestId);
  if (previous != nullptr) {
    response = previous->action == action ? previous->response : statusJson(false, "REQUEST_ID_CONFLICT");
  } else {
    response = executeCommand(action);
    if (!requestId.isEmpty()) cacheResponse(requestId, action, response, response.startsWith("{\"accepted\":true") ? 200 : 409);
  }
  publishMqttResult(requestId, response);
  mqttLastStateAt = 0;  // Publish the new state promptly.
}

void onMqttMessage(char* topic, uint8_t* payload, unsigned int length) {
  if (length > 256) return;
  std::string text((const char*)payload, length);
  String body(text.c_str());
  String t(topic);
  const String base = mqttBase();
  if (t == base + "/command") {
    handleMqttCommand(body);
  } else if (t == base + "/mode/set") {
    body.trim();
    if (body == "AUTO" || body == "MANUAL") {
      setOperatingMode(body == "AUTO" ? MODE_AUTO : MODE_MANUAL);
      mqttLastStateAt = 0;
    }
  }
}

void stopMqtt() {
  if (mqtt.connected()) {
    mqtt.publish((mqttBase() + "/availability").c_str(), "offline", true);
    mqtt.disconnect();
  }
  mqttAttempted = false;
  mqttDiscoverySent = false;
}

void connectMqtt() {
  mqttAttempted = true;
  mqttLastAttemptAt = millis();
  if (mqttSettings.tls) {
    mqttTlsClient.setCACert(MQTT_CA_CERT);
    mqttTlsClient.setHandshakeTimeout(5);
    mqtt.setClient(mqttTlsClient);
  } else {
    mqtt.setClient(mqttPlainClient);
  }
  mqtt.setServer(mqttSettings.host.c_str(), mqttSettings.port);
  mqtt.setCallback(onMqttMessage);
  mqtt.setBufferSize(MQTT_BUFFER_SIZE);
  mqtt.setSocketTimeout(3);
  mqtt.setKeepAlive(30);
  const String base = mqttBase();
  const String availability = base + "/availability";
  const String clientId = String("smartrack-") + mqttDeviceId();
  feedWatchdog();  // A TLS handshake can take a few seconds.
  bool ok = mqtt.connect(clientId.c_str(),
      mqttSettings.username.isEmpty() ? nullptr : mqttSettings.username.c_str(),
      mqttSettings.password.isEmpty() ? nullptr : mqttSettings.password.c_str(),
      availability.c_str(), 1, true, "offline");
  feedWatchdog();
  if (!ok) {
    Serial.print("MQTT connect failed, state "); Serial.println(mqtt.state());
    return;
  }
  Serial.println("MQTT connected");
  mqtt.publish(availability.c_str(), "online", true);
  mqtt.subscribe((base + "/command").c_str());
  mqtt.subscribe((base + "/mode/set").c_str());
  publishHomeAssistantDiscovery();
  mqttLastStateAt = 0;
}

void updateMqtt() {
  if (!mqttSettings.enabled || WiFi.status() != WL_CONNECTED) return;
  if (!mqtt.connected()) {
    // Connecting (TLS) can block loop() for seconds; never start it while the rack moves.
    if (moving) return;
    if (mqttAttempted && millis() - mqttLastAttemptAt < MQTT_RETRY_MS) return;
    connectMqtt();
    if (!mqtt.connected()) return;
  }
  mqtt.loop();
  String state = mqttStateJson();
  if (state != mqttLastState || mqttLastStateAt == 0 || millis() - mqttLastStateAt >= MQTT_STATE_PERIOD_MS) {
    if (mqtt.publish((mqttBase() + "/state").c_str(), state.c_str(), true)) {
      mqttLastState = state;
      mqttLastStateAt = millis();
      if (mqttLastStateAt == 0) mqttLastStateAt = 1;
    }
  }
}

void writeMqttJson(JsonDocument& doc) {
  doc["enabled"] = mqttSettings.enabled;
  doc["host"] = mqttSettings.host;
  doc["port"] = mqttSettings.port;
  doc["tls"] = mqttSettings.tls;
  doc["username"] = mqttSettings.username;
  doc["passwordSet"] = !mqttSettings.password.isEmpty();
  doc["connected"] = mqtt.connected();
  doc["baseTopic"] = mqttBase();
  doc["commandsReceived"] = mqttCommands;
}

void handleGetMqtt() {
  JsonDocument doc;
  writeMqttJson(doc);
  String body;
  serializeJson(doc, body);
  sendJson(200, body);
}

bool validMqttHost(const String& host) {
  if (host.isEmpty() || host.length() > 128) return false;
  for (int i = 0; i < host.length(); ++i) {
    char c = host[i];
    if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '-')) return false;
  }
  return true;
}

// Fields left out keep their saved values; the password is never returned.
void handleSetMqtt() {
  JsonDocument doc;
  if (!parseBody(doc)) return;
  JsonObject obj = doc.as<JsonObject>();
  MqttSettings next = mqttSettings;
  for (JsonPair pair : obj) {
    String key = pair.key().c_str();
    JsonVariant value = pair.value();
    bool valid = false;
    if (key == "enabled" || key == "tls") valid = value.is<bool>();
    else if (key == "port") valid = value.is<int>() && value.as<int>() >= 1 && value.as<int>() <= 65535;
    else if (key == "host") valid = value.is<const char*>() && (String(value.as<const char*>()).isEmpty() || validMqttHost(value.as<const char*>()));
    else if (key == "username" || key == "password") valid = value.is<const char*>() && strlen(value.as<const char*>()) <= 128;
    if (!valid) { sendError(400, "INVALID_MQTT", "Use enabled, host, port 1..65535, tls, username and password"); return; }
  }
  if (obj["enabled"].is<bool>()) next.enabled = obj["enabled"].as<bool>();
  if (obj["tls"].is<bool>()) next.tls = obj["tls"].as<bool>();
  if (obj["port"].is<int>()) next.port = (uint16_t)obj["port"].as<int>();
  if (obj["host"].is<const char*>()) next.host = obj["host"].as<const char*>();
  if (obj["username"].is<const char*>()) next.username = obj["username"].as<const char*>();
  if (obj["password"].is<const char*>()) next.password = obj["password"].as<const char*>();
  if (next.enabled && next.host.isEmpty()) { sendError(400, "INVALID_MQTT", "A broker host is required"); return; }
  stopMqtt();
  mqttSettings = next;
  saveMqttSettings();
  handleGetMqtt();
}
