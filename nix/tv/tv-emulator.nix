# The Android TV emulator: "atltv-emu create|start|adb". API 31 is Android 12, the reference. Another API level gives a second reference.
{
  host,
  androidPkgs,
  api ? "31",
  ...
}:
let
  pkgs = host;
  sdk =
    (androidPkgs.androidenv.composeAndroidPackages {
      platformVersions = [ api ];
      buildToolsVersions = [ ];
      includeEmulator = true;
      includeSystemImages = true;
      systemImageTypes = [ "android-tv" ];
      abiVersions = [ "x86" ];
    }).androidsdk;
  port = if api == "31" then "5580" else "5584";
in
pkgs.writeShellApplication {
  name = if api == "31" then "atltv-emu" else "atltv-emu-${api}";
  runtimeInputs = [
    sdk
    pkgs.coreutils
    pkgs.gnugrep
  ];
  text = ''
    export ANDROID_SDK_ROOT=${sdk}/libexec/android-sdk
    export ANDROID_HOME=$ANDROID_SDK_ROOT
    home=''${ATLTV_EMU_HOME:-$HOME/.local/share/atltv/emu}
    export ANDROID_USER_HOME=$home
    export ANDROID_AVD_HOME=$home/avd
    mkdir -p "$ANDROID_AVD_HOME"
    avd=tv${api}
    case ''${1:-} in
      create)
        echo no | avdmanager create avd --force -n "$avd" -k "system-images;android-${api};android-tv;x86" -d tv_1080p
        cat >> "$ANDROID_AVD_HOME/$avd.avd/config.ini" <<EOF
    hw.lcd.width=1920
    hw.lcd.height=1080
    hw.lcd.density=320
    hw.ramSize=2048
    hw.audioInput=no
    hw.audioOutput=no
    hw.keyboard=yes
    EOF
        ;;
      start)
        shift
        exec emulator -avd "$avd" -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -port ${port} "$@"
        ;;
      adb)
        shift
        exec adb -s emulator-${port} "$@"
        ;;
      *)
        echo "usage: $(basename "$0") create|start|adb <args>" >&2
        exit 2
        ;;
    esac
  '';
}
