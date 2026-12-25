#!/usr/bin/env bash
# Records the results of a JUnit module in the Android emulator: record.sh <module>
# <module>/src holds JUnit 3 test classes. The emulator runs them once with "am instrument -r -w" and the result goes to <module>/expected.txt.
# tests/run compares the desktop build with this file.
# <module>/uinput.json makes an input device: the emulator gives it to its "uinput" command, the desktop build plays it from the "uinput" action of actions.txt.
# <module>/host-keyboard gives the run of the desktop build the host keyboard that logs (KEYBOARD=1 of tests/desktop/run.sh).
# Each recording starts a new emulator process, because an old one can lose media events. The process stays after the recording.
# API=<level> records the emulator of that API level in <module>/expected-<level>.txt. compare.py marks the tests with another result there.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
m=${1:?give the name of a module}
dir=$here/$m
out=$(mktemp -d)
trap 'rm -r "$out"' EXIT
name=junit-$m
runner=android.test.InstrumentationTestRunner
lock=${XDG_RUNTIME_DIR:-/tmp}/atltv
api=${API:-31}
expected=$dir/expected.txt emulock=$lock-emu.lock
[ "$api" = 31 ] || expected=$dir/expected-$api.txt emulock=$lock-emu-$api.lock
apk=$(nix build --no-link --print-out-paths --impure --expr "
  let
    flake = builtins.getFlake (toString $repo);
    pkgs = flake.inputs.nixpkgs.legacyPackages.x86_64-linux;
  in
  import $repo/tests/apk.nix { inherit pkgs; inherit (flake.lib.nix) sdk tools; } { name = \"$name\"; src = $dir/src; }")
emu=$(echo "$(nix build --no-link --print-out-paths --impure --expr "(builtins.getFlake (toString $repo)).lib.nix.emulatorFor \"$api\"")"/bin/atltv-emu*)
package=test.conf.${name//-/_}
(
  flock -w 600 9
  process="[q]emu-system.* -avd tv$api "
  # the adb server stays after the recording, so it must not inherit the lock
  "$emu" adb start-server >/dev/null 2>&1 9>&-
  "$emu" adb emu kill >/dev/null 2>&1 || true
  timeout 60 bash -c 'while pgrep -u "$UID" -f -- "$1" >/dev/null; do sleep 0.5; done' wait "$process" || { echo "the old emulator does not stop" >&2; exit 1; }
  setsid "$emu" start </dev/null >"$lock-emu-$api.log" 2>&1 9>&- &
  timeout 240 bash -c 'until [ "$("$1" adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 1; done' wait "$emu" || { echo "the emulator does not start, see $lock-emu-$api.log" >&2; exit 1; }
  # The network comes a few seconds after the boot, and the tests of the network need it.
  timeout 60 bash -c 'until "$1" adb shell dumpsys connectivity </dev/null | grep -q "Active default network: [0-9]"; do sleep 0.5; done' wait "$emu" || { echo "the emulator has no network" >&2; exit 1; }
  "$emu" adb push -q "$apk" /data/local/tmp/junit.apk
  "$emu" adb shell settings put global package_verifier_enable 0
  "$emu" adb shell settings put global verifier_verify_adb_installs 0
  "$emu" adb shell pm uninstall "$package" >/dev/null 2>&1 || true
  "$emu" adb shell pm install -r /data/local/tmp/junit.apk >/dev/null
  uinput=""
  if [ -f "$dir/uinput.json" ]; then
    "$emu" adb push -q "$dir/uinput.json" /data/local/tmp/junit-uinput.json
    "$emu" adb shell uinput /data/local/tmp/junit-uinput.json </dev/null >/dev/null 2>&1 &
    uinput=$!
  fi
  "$emu" adb shell am instrument -r -w "$package/$runner" </dev/null | tr -d '\r' > "$out/emu.txt"
  [ -z "$uinput" ] || wait "$uinput" || true
  "$emu" adb shell pm uninstall "$package" >/dev/null 2>&1 || true
) 9>"$emulock"
grep -q '^INSTRUMENTATION_CODE:' "$out/emu.txt" || { echo "the emulator run did not finish, its output:" >&2; cat "$out/emu.txt" >&2; exit 1; }
cp "$out/emu.txt" "$expected"
