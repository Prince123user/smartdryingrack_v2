#!/usr/bin/env bash
set -euo pipefail
repo_root=$(cd "$(dirname "$0")/../.." && pwd)
json_src=${ARDUINOJSON_SRC:-/workspace/.cloud-tools/arduino/user/libraries/ArduinoJson/src}
if [ ! -f "$json_src/ArduinoJson.hpp" ]; then
  echo 'Set ARDUINOJSON_SRC to the installed ArduinoJson 7.4.2 src directory.' >&2
  exit 1
fi
test_dir=$(mktemp -d /tmp/rack-host-tests.XXXXXX)
trap 'rm -rf "$test_dir"' EXIT
cd "$repo_root"
for polarity in 0 1; do
for test_name in firmware_test zone_matrix_test rain_pwm_test rgb_status_test buzzer_mode_test buzzer_failure_test contract_export_test buzzer_sound_settings_test mdns_test ble_test security_test mqtt_ota_test motion_safety_test; do
  g++ -std=c++17 -DHOUSE_LIGHT_ACTIVE_LOW="$polarity" -Ifirmware/tests/stubs -I"$json_src" "firmware/tests/$test_name.cpp" -o "$test_dir/$test_name"
  "$test_dir/$test_name"
done
done
# Optional hardware variants.
g++ -std=c++17 -DLIMIT_SWITCHES_ENABLED=1 -Ifirmware/tests/stubs -I"$json_src" firmware/tests/limit_switch_test.cpp -o "$test_dir/limit_switch_test"
"$test_dir/limit_switch_test"
g++ -std=c++17 -DRAIN_POWER_PIN=15 -Ifirmware/tests/stubs -I"$json_src" firmware/tests/safety_test.cpp -o "$test_dir/safety_test"
"$test_dir/safety_test"
