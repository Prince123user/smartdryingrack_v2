#pragma once
// Over-the-air firmware updates with ArduinoOTA (Arduino IDE "Network port"
// or espota.py), protected by the rack's API token as the upload password.
// Included by SmartDryingRack.ino; it uses the sketch's globals.
//
// Needs a partition scheme with two app slots, for example
// Tools > Partition Scheme > "No FS 4MB (2MB APP x2)". The 1.9 MB slots of
// "Minimal SPIFFS" are too small for this sketch with Arduino-ESP32 3.3.
// "Huge APP" has no second slot: an OTA upload then fails and the rack keeps
// running the current firmware.
//
// During an upload (about 30 s) the main loop does not run: the rack holds
// its position and rain protection pauses. Upload while it is dry, or with
// the rack retracted. The rack stops any movement when an upload starts and
// boots into its normal safe retraction afterwards.

bool otaStarted = false;
bool otaInProgress = false;
uint32_t otaErrors = 0;

void beginOta() {
  if (otaStarted) return;
  ArduinoOTA.setHostname("smart-drying-rack");
  ArduinoOTA.setPassword(apiToken.c_str());
  ArduinoOTA.setMdnsEnabled(false);  // startMdns() advertises the OTA port.
  ArduinoOTA.onStart([]() {
    otaInProgress = true;
    if (moving) stopMotion();
    stopBuzzer();
    // The upload runs inside ArduinoOTA.handle() for many seconds.
    unwatchLoop();
    Serial.println("OTA update started");
  });
  ArduinoOTA.onEnd([]() {
    otaInProgress = false;
    Serial.println("OTA update finished; restarting");
  });
  ArduinoOTA.onError([](ota_error_t error) {
    otaInProgress = false;
    ++otaErrors;
    watchLoop();
    Serial.print("OTA update failed, error "); Serial.println((int)error);
  });
  ArduinoOTA.begin();
  otaStarted = true;
}

void updateOta() {
  if (!otaStarted) {
    if (WiFi.status() == WL_CONNECTED) beginOta();
    return;
  }
  ArduinoOTA.handle();
}
