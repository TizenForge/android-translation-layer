#!/usr/bin/env bash
# Runs an APK with the Skia backend in the x86 desktop build: run.sh <apk> <out dir> [seconds]
# The files split_*.apk next to the APK are its splits.
# DESKTOP=<folder> has the parts of the desktop build (default: the Nix package "desktop"). ACTIONS=<file> adds actions.
# When ACTIONS names a FIFO, the run does each line "<action> <a> <b> [text]" as it arrives.
# KEYBOARD=1 gives the backend a host keyboard that logs its calls. The actions tcommit, tpre, tdel, tkey and tpanel send its events.
# "tpanel <shown> <top>" opens the panel with its top at the given window pixel.
# The action "voice <on>" simulates a change of the Voice Guide setting with 1 or 0.
# The action "memory <warning>" simulates the memory state of the TV: 0 for normal, 1 for the soft warning or 2 for the hard warning.
# The action "notice <event>" ends the newest notification popup: the index of the pressed button, -1 for a dismissal or -2 for a timeout.
# INSTRUMENT=<class> runs the instrumentation of the APK in place of the main activity.
# INSTRUMENT=<package>/<class> runs the instrumentation of <out dir>/_installed_apks_/<package>.apk in the process of the APK.
# INSTRUMENT_ARGS="key=value;key=value" gives its arguments.
# The apps that the APK installs are in <out dir>/installed. The file "refuse" in that folder answers each question of the installer with no.
# ATLTV_APPS=<file> lists the simulated TV apps, one line "<id><TAB><label><TAB><icon><TAB><1 for a system app>" for each (default: an empty file that a test can write).
# DESTROY_LIMIT_MS=<ms> makes the desktop build end the VM with DestroyJavaVM, as the host does, and log when it takes longer.
set -euo pipefail
apk=$(realpath "$1")
out=$(realpath -m "$2")
seconds=${3:-20}
repo=$(cd "$(dirname "$0")/../.." && pwd)
desktop=$(realpath "${DESKTOP:-$(nix build --no-link --print-out-paths "$repo#desktop")}")
part() { realpath "$desktop/$1"; }
backend=$(part backend) framework=$(part framework)/lib/java/dex/android_translation_layer
bionic=$(part bionic) mesa=$(part mesa) fonts=$(part fonts) certs=$(part certs) installer=$(part installer) art=$(part art)
mkdir -p "$out/installed" "$out/data/cache" "$out/atl/etc/security" "$out/frames"
ln -sfn "$certs" "$out/atl/etc/security/cacerts"
rm -rf "$out/atl/usr/share/zoneinfo"
mkdir -p "$out/atl/usr/share/zoneinfo"
ln -s "$backend"/share/atltv/tzdata/etc/tz/{tzdata,tz_version} "$out/atl/usr/share/zoneinfo"
rm -f "$out"/frames/*.ppm
actions=${ACTIONS:-}
[ -n "${ATLTV_APPS:-}" ] || { export ATLTV_APPS=$out/apps.tsv; : > "$ATLTV_APPS"; }
classpath=$framework/framework.jar
if [ -n "${INSTRUMENT:-}" ]; then
  export ART_OPTIONS="${ART_OPTIONS:+$ART_OPTIONS }-Datltv.instrument=$INSTRUMENT${INSTRUMENT_ARGS:+ -Datltv.extras=$INSTRUMENT_ARGS}"
  classpath=$framework/framework.jar:$framework/test_runner.jar
fi
rm -rf "$out/lib"
mkdir -p "$out/lib"
app=$apk
for part in "$apk" "$(dirname "$apk")"/split_*.apk; do
  [ -f "$part" ] || continue
  unzip -q -j -o "$part" 'lib/x86_64/*' -d "$out/lib" 2>/dev/null || true
  [ "$part" = "$apk" ] || app=$app:$part
done
case ${INSTRUMENT:-} in
*/*) unzip -q -j -o "$out/_installed_apks_/${INSTRUMENT%%/*}.apk" 'lib/x86_64/*' -d "$out/lib" 2>/dev/null || true ;;
esac
cd "$out"
EGL_PLATFORM=surfaceless __EGL_VENDOR_LIBRARY_FILENAMES=$mesa/share/glvnd/egl_vendor.d/50_mesa.json \
  LD_LIBRARY_PATH=$bionic/lib:$backend/lib XDG_DATA_DIRS=$bionic/share:$backend/share BIONIC_LD_LIBRARY_PATH=$out/lib ANDROID_TZDATA_ROOT=$backend/share/atltv/tzdata ACTIONS=$actions FONT_DIR=$fonts DUMP_DIR=$out/frames ANDROID_APP_DATA_DIR=$out/data \
  ATLTV_INSTALLER=${ATLTV_INSTALLER:-$installer/bin/apk-install} ATLTV_INSTALLED=${ATLTV_INSTALLED:-$out/installed} \
  timeout -k 10 $((seconds + 30)) "$backend/bin/atltv-desktop" \
  "$classpath" "$app" "$out/data" "$backend/lib:$out/lib:$art/lib/art" "$seconds" 2>&1 | tee "$out/log.txt" || true
