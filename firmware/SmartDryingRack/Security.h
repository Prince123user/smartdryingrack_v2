#pragma once
// Per-device secrets: the Wi-Fi API token and the Bluetooth pairing passkey.
// Included by SmartDryingRack.ino after sendError(); uses the sketch's server.
//
// - Both are generated from the hardware RNG on first boot and kept in flash
//   (NVS namespace "security"), so no two racks share them and they are not
//   in the source code.
// - The app receives the API token over the encrypted, passkey-bonded
//   Bluetooth link ({"type":"token"}), then sends it on every Wi-Fi request
//   that changes something: "Authorization: Bearer <token>".
// - Both values are printed on the Serial Monitor at boot (115200 baud) so the
//   owner can pair, or type the token into the app by hand.
// - Set BLE_PASSKEY_OVERRIDE to a fixed 6-digit value only if you have no
//   access to the Serial Monitor; 0 keeps the random per-device passkey.

constexpr uint32_t BLE_PASSKEY_OVERRIDE = 0;
// Reads (status, config, diagnostics, lights) stay open on the home LAN so the
// app can find the rack before it has the token. Set true to protect them too.
constexpr bool REQUIRE_TOKEN_FOR_READS = false;
constexpr uint8_t API_TOKEN_HEX_LENGTH = 32;

String apiToken;
uint32_t blePasskey = 0;
Preferences securityStore;

String randomHex(uint8_t length) {
  static const char digits[] = "0123456789abcdef";
  String out;
  while (out.length() < length) {
    uint32_t value = esp_random();
    for (uint8_t i = 0; i < 8 && out.length() < length; ++i) {
      char c[2] = {digits[value & 0x0F], 0};
      out += c;
      value >>= 4;
    }
  }
  return out;
}

bool validApiToken(const String& token) {
  if (token.length() != API_TOKEN_HEX_LENGTH) return false;
  for (int i = 0; i < token.length(); ++i) {
    char c = token[i];
    if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
  }
  return true;
}

uint32_t randomPasskey() { return 100000UL + esp_random() % 900000UL; }

void loadSecurity() {
  securityStore.begin("security", false);
  apiToken = securityStore.getString("token", "");
  if (!validApiToken(apiToken)) {
    apiToken = randomHex(API_TOKEN_HEX_LENGTH);
    securityStore.putString("token", apiToken);
  }
  blePasskey = securityStore.getUInt("passkey", 0);
  if (blePasskey < 100000UL || blePasskey > 999999UL) {
    blePasskey = randomPasskey();
    securityStore.putUInt("passkey", blePasskey);
  }
  securityStore.end();
  if (BLE_PASSKEY_OVERRIDE >= 100000UL && BLE_PASSKEY_OVERRIDE <= 999999UL) blePasskey = BLE_PASSKEY_OVERRIDE;
  Serial.print("Bluetooth pairing passkey: "); Serial.println(blePasskey);
  Serial.print("Wi-Fi API token: "); Serial.println(apiToken);
}

// Invalidates every phone's token; each phone fetches the new one over Bluetooth.
void rotateApiToken() {
  apiToken = randomHex(API_TOKEN_HEX_LENGTH);
  securityStore.begin("security", false);
  securityStore.putString("token", apiToken);
  securityStore.end();
  Serial.print("Wi-Fi API token rotated: "); Serial.println(apiToken);
}

// Compares every byte so response timing does not reveal a matching prefix.
bool constantTimeEquals(const String& a, const String& b) {
  uint8_t diff = a.length() == b.length() ? 0 : 1;
  const int n = a.length() > b.length() ? a.length() : b.length();
  for (int i = 0; i < n; ++i) {
    char x = i < a.length() ? a[i] : 0;
    char y = i < b.length() ? b[i] : 0;
    diff |= (uint8_t)(x ^ y);
  }
  return diff == 0;
}

bool requestAuthorized() {
  if (!validApiToken(apiToken)) return false;
  return constantTimeEquals(server.header("Authorization"), String("Bearer ") + apiToken);
}

void collectAuthHeader() {
  static const char* headers[] = {"Authorization"};
  server.collectHeaders(headers, 1);
}

// Wraps a route handler so it runs only with the rack's token.
std::function<void()> requireToken(std::function<void()> handler) {
  return [handler]() {
    if (!requestAuthorized()) {
      sendError(401, "UNAUTHORIZED", "Send Authorization: Bearer <token>; the app gets it when paired over Bluetooth");
      return;
    }
    handler();
  };
}

std::function<void()> readRoute(std::function<void()> handler) {
  return REQUIRE_TOKEN_FOR_READS ? requireToken(handler) : handler;
}
