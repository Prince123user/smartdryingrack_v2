# Smart Drying Rack

Android Kotlin/Compose companion for an ESP32 rack over Wi-Fi REST. The app starts offline until a real rack address is configured. It does not manufacture sensor readings, connection details, forecasts or drying statistics.

Version **0.3.0** of the app pairs with ESP32 firmware **1.2.0**:

- **Security:** each rack has its own access token and Bluetooth passkey (printed on its Serial Monitor). The app picks the token up over the encrypted Bluetooth pairing and sends it with every Wi-Fi command; web pages can no longer call the rack.
- **Safety:** optional limit switches confirm the real rack position; a hardware watchdog restarts a hung rack, which then retracts; in AUTO the rack comes in after a long sensor outage or when its own rain forecast says rain is likely.
- **Remote access and Home Assistant:** an MQTT link through your own broker works away from home and is discovered by Home Assistant.
- **Updates over Wi-Fi** from the Arduino IDE, protected by the access token.
- **History:** 90 days of temperature and humidity, a Month view, 30-day statistics and a clearly labelled "probably dry" estimate from humidity.

The app's ID is now `io.github.prince123user.smartdryingrack`, so it installs as a new app: uninstall 0.2.x afterwards. History and settings from 0.2.x do not carry over to the new app ID. Upgrading needs both the new app and firmware 1.2.0; see [firmware 1.2.0](docs/ESP32_FIRMWARE.md#release-120) for the new library, partition scheme and wiring options.

## Develop

Use JDK 17, Gradle 8.13 and Android SDK platform 34 / build-tools 35.0.0. Open the repository root in Android Studio.

The repository includes the full Gradle 8.13 wrapper with a pinned distribution checksum. Hilt uses Kotlin kapt 1.9.24; no KSP plugin is required. Java and Android SDK paths are machine-local; there are no hardcoded Windows paths. In Android Studio, open this repository root and choose JDK 17 (recommended) or JDK 21 as the Gradle JDK. An IDE bundled with Java 25 must use a separate supported Gradle JDK. Install SDK platform 34 and build-tools 35.0.0 through SDK Manager.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# Windows: gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Firmware host tests (needs ArduinoJson 7.4.2 sources):

```bash
ARDUINOJSON_SRC=/path/to/ArduinoJson/src bash firmware/tests/run_host_tests.sh
```

GitHub Actions (`.github/workflows/ci.yml`) runs the Android build, unit tests, lint and R8 release build, the firmware host tests, and an ESP32 compile of the firmware on every push.

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`. Minimum Android version: 8.0 (API 26).

The matching ESP32 WROOM-32 Arduino sketch, wiring table, API examples, calibration procedure, and upload steps are in [ESP32_FIRMWARE.md](docs/ESP32_FIRMWARE.md) and `firmware/SmartDryingRack/SmartDryingRack.ino`.

## Connect your rack

Put the phone and rack on the same Wi-Fi network. Open Connection and tap **Find my rack**, or enter the rack's base address and tap **Save and connect**. The firmware advertises `_smartrack._tcp` over mDNS with its MAC address as a device id; when the saved address stops answering, the app searches again and follows the same rack to its new IP. The implemented firmware contract is documented in [DEVICE_API.md](docs/DEVICE_API.md): `GET /api/status`, `POST /api/commands` with request IDs, and explicit command acknowledgements. An existing firmware API specification was not supplied, so route/field adaptation may be needed.

Connection is considered online only after valid telemetry. Missing clothes-dry measurements are shown as unavailable. Commands are never presented as completed based on an acknowledgement alone.

## What works

- Real REST status polling, validated readings, retrying status after failures and explicit disconnection.
- Manual Extend/Retract/Stop, command deduplication at the app gate, emergency hold and movement timeout handling.
- Rain debouncing, wet/stale-reading extension blocking and opt-in phone schedules.
- Saved address, appearance, alert preferences, schedules and latest 100 events.
- Reference-inspired midnight navy/cyan design, detailed rack artwork, glowing controls and matching navigation.
- A real temperature-history chart, sampled every five minutes while connected, with Today/Week selection.
- Actual alert/history timelines, a real notifications feed, saved light/dark selection and responsive sensor cards.
- Android notifications for rain, clothes-dry, schedule/forecast and device alerts, each switchable in Notification Settings. A connection loss is announced only after one minute offline.
- Optional background monitoring: a `connectedDevice` foreground service with a silent ongoing notification keeps polling, automation and alerts running when the app is closed.
- Bluetooth LE: pair with the rack's passkey, set up its Wi-Fi from the phone, and keep status, Extend/Retract/Stop and Auto/Manual working nearby when Wi-Fi is down. Wi-Fi is used whenever it is online. The pairing passkey is printed on the rack's Serial Monitor; see [firmware 1.2.0](docs/ESP32_FIRMWARE.md#release-120).
- Open-Meteo rain forecast (no API key) for a place chosen in Automation settings. In Auto mode the peak rain probability over the next three hours can retract the rack early or skip a scheduled extension.

Mode starts with a local Manual default, then follows confirmed device mode on compatible firmware. Auto/Manual changes are acknowledged through `/api/config`. New schedules are disabled until enabled. App automation runs while the app or background monitoring is alive and connected; firmware must independently implement rain, motor, limit-switch and emergency-stop protection.

## Current boundaries

Remote access works through MQTT (your own broker); push notifications from outside the home network are not implemented. The LAN API authenticates changes with the rack's token but is not encrypted. Background monitoring can still be paused by aggressive vendor battery savers or Doze. LAN HTTP is unencrypted and restricted by address validation to private IPv4 addresses; do not expose it to the public internet. Use HTTPS with trusted certificates for other hosts.

The REST adapter is tested against an HTTP test server. A Robolectric test launches the actual Android activity and exercises the primary navigation; rendered screenshots are written under `app/build/outputs/ui-screenshots/`. Physical ESP32 operation and on-device GPU rendering still need phone validation.

## Design

The current design follows the supplied dark futuristic reference. See [Android Studio setup and design notes](docs/ANDROID_STUDIO.md). Earlier Garden Home concepts under docs are retained as design history; they are not the current interface.

## Auto and buzzer update

The Home Auto switch now changes the app mode. Rain-triggered phone commands require fresh, currently wet telemetry and confirmation; a previous wet latch cannot retract a currently dry rack. New schedules default to off.

Buzzer control requires **both the updated APK and merged ESP32 firmware 1.1.2**. The acknowledged device setting is shown in Controls, with a short test beep on enable. See [firmware update and calibration](docs/ESP32_FIRMWARE.md). Updated status exposes raw rain readings and the device's movement reason for diagnosing an unexpected retraction.

## House Lights

Home and Control open six ordinary single-color LEDs with individual power/brightness, plus a read-only automatic RGB indicator. Firmware **1.1.2** is merged from the uploaded working sketch and adds the app-compatible schema-2 lighting routes while preserving the original GPIOs, rain/stable-dry automation, STOP latch and legacy APIs. Configure Wi-Fi locally, upload the complete [sketch](firmware/SmartDryingRack/SmartDryingRack.ino), and use its Serial-printed current IP. RGB hardware remains disabled pending identification. The earlier external-PWM plan is superseded because GPIO21/22 are house outputs in this sketch. See [firmware/build instructions](docs/ESP32_FIRMWARE.md), [lighting API](docs/LIGHTING_API.md), and [source-aligned wiring](docs/LIGHTING_WIRING.md). Physical operation and the final circuit still require validation.
