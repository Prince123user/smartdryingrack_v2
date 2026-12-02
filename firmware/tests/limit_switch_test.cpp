// Built with -DLIMIT_SWITCHES_ENABLED=1: measured position and travel faults.
#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"

const int ACTIVE = LOW, OPEN = HIGH;
void switches(int retracted, int extended) { digitalInputs[LIMIT_RETRACTED_PIN] = retracted; digitalInputs[LIMIT_EXTENDED_PIN] = extended; }
void run(unsigned long ms) { for (unsigned long t = 0; t < ms; t += 20) { fakeNow += 20; updateServo(); } }

int main() {
  static_assert(LIMIT_SWITCHES_ENABLED, "compile with -DLIMIT_SWITCHES_ENABLED=1");
  switches(OPEN, OPEN);
  setup();
  // Boot retraction completes only when the retracted switch closes.
  run(BOOT_RETRACT_TIME_MS + 100);
  assert(moving && rackState == RETRACTING);
  switches(ACTIVE, OPEN); run(40);
  assert(!moving && rackState == RETRACTED && positionMeasured());

  dhtValid = true; lastDhtSuccessAt = fakeNow; temperatureC = 25; humidityPercent = 60; rainWet = rainConfirmed = false;
  JsonDocument doc; server.call("/api/status", HTTP_GET);
  assert(!deserializeJson(doc, server.response.value) && doc["positionSource"] == "LIMIT_SWITCH" && doc["positionMeasured"].as<bool>());

  // Extension reaches its angle but must also close the extended switch.
  executeCommand("EXTEND"); switches(OPEN, OPEN);
  run(motionDuration + 100);
  assert(moving && rackState == EXTENDING);
  switches(OPEN, ACTIVE); run(40);
  assert(!moving && rackState == EXTENDED);

  // Moved by hand: the idle state follows the switches.
  switches(ACTIVE, OPEN); updatePosition(); assert(rackState == RETRACTED);
  switches(OPEN, OPEN); updatePosition(); assert(rackState == UNKNOWN);

  // A blocked extension never reports success; it becomes a position fault.
  rackState = RETRACTED; switches(ACTIVE, OPEN);
  executeCommand("EXTEND"); switches(OPEN, OPEN);
  run(motionDuration + LIMIT_CONFIRM_MS + 100);
  assert(!moving && rackState == ERROR_STATE && positionFault != nullptr && std::string(positionFault) == "LIMIT_NOT_REACHED");
  assert(!positionMeasured());
  // Rain still tries to bring it in after a failed extension...
  rainConfirmed = true; RAIN_PROTECTION_ENABLED = true;
  updateAutomation(); assert(moving && rackState == RETRACTING && motionReason == std::string("RAIN"));
  // ...but a failed retraction is not retried in a loop.
  run(motionDuration + LIMIT_CONFIRM_MS + 100);
  assert(rackState == ERROR_STATE && faultDuringRetract);
  updateAutomation(); assert(!moving && rackState == ERROR_STATE);
  // A manual command can still recover once the obstruction is cleared.
  rainConfirmed = false;
  assert(executeCommand("RETRACT").startsWith("{\"accepted\":true"));
  switches(ACTIVE, OPEN); run(motionDuration + 100);
  assert(rackState == RETRACTED && positionFault == nullptr);

  // Both switches closed at once is a wiring fault, cleared when it goes away.
  switches(ACTIVE, ACTIVE); updatePosition();
  assert(rackState == ERROR_STATE && std::string(positionFault) == "LIMIT_BOTH_ACTIVE");
  switches(ACTIVE, OPEN); updatePosition();
  assert(rackState == RETRACTED && positionFault == nullptr);
  std::cout << "PASS limit switches: confirmed travel, hand-moved rack, travel and wiring faults, no retry loop\n";
}
