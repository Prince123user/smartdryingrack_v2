#include <cassert>
#include <iostream>
#include "../SmartDryingRack/SmartDryingRack.ino"
int main() {
  setup(); assert(!MDNS.started);
  updateWifi();
  assert(MDNS.started && MDNS.hostname == "smart-drying-rack");
  assert(MDNS.service == "smartrack" && MDNS.port == 80);
  assert(MDNS.txt["id"] == "24:6F:28:AA:BB:CC" && MDNS.txt["fw"] == FIRMWARE_VERSION);
  updateWifi(); assert(MDNS.ends == 0); // Still connected: no re-advertisement.
  MDNS.started = false; MDNS.beginResult = false; mdnsStarted = false;
  startMdns(); assert(!MDNS.started && !mdnsStarted);
  std::cout << "PASS mDNS advertises _smartrack._tcp with device id after Wi-Fi connects\n";
}
