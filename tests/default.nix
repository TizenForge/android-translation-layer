# The checks: one for each JUnit module, each CTS module and each real app, the shutdown check of the desktop build, and the checks of the framework sources.
# A check gets only the files that it uses, so a check without a change does not run again.
{ pkgs, nix }:
let
  inherit (pkgs) lib;
  apk = import ./apk.nix {
    inherit pkgs;
    inherit (nix) sdk tools;
  };
  inherit (nix) desktop;
  cts = import ./cts/apks.nix { inherit pkgs; };
  apps = import ./apps/apks.nix { inherit (pkgs) fetchurl; };
  # These APKs have only 32-bit ARM code.
  armOnly = [
    "kodi"
    "smarttube"
    "wholphin"
  ];
  jars = folder: "$(find ${folder} -name '*.jar' ! -name test_runner.jar | sort | paste -sd:)";
  api35 =
    (nix.androidPkgs.androidenv.composeAndroidPackages {
      platformVersions = [ "35" ];
      buildToolsVersions = [ ];
    }).androidsdk
    + "/libexec/android-sdk/platforms/android-35/data/api-versions.xml";
  folders =
    dir: lib.attrNames (lib.filterAttrs (_: type: type == "directory") (builtins.readDir dir));
  check =
    name: arguments: script:
    pkgs.runCommand name (
      {
        DESKTOP = desktop;
        nativeBuildInputs = [
          pkgs.iproute2
          pkgs.python3
          pkgs.unzip
          pkgs.util-linux
        ];
      }
      // arguments
    ) "export HOME=$TMPDIR XDG_RUNTIME_DIR=$TMPDIR\n${script}";
  junit =
    name:
    let
      dir = ./junit + "/${name}";
    in
    check "junit-${name}"
      (
        {
          INSTRUMENT = "android.test.InstrumentationTestRunner";
          apk = apk {
            name = "junit-${name}";
            src = dir + "/src";
          };
        }
        // lib.optionalAttrs (builtins.pathExists (dir + "/actions.txt")) {
          ACTIONS = dir + "/actions.txt";
        }
        // lib.optionalAttrs (builtins.pathExists (dir + "/uinput.json")) { UINPUT = dir + "/uinput.json"; }
        // lib.optionalAttrs (builtins.pathExists (dir + "/host-keyboard")) { KEYBOARD = "1"; }
      )
      ''
        unshare -rn bash ${./desktop/network.sh} bash ${./desktop/run.sh} $apk run 120 > log 2>&1 || true
        python3 -I ${./junit/compare.py} compare ${dir}/expected.txt run/log.txt | tee $out
      '';
  app =
    name:
    check "app-${name}" { } ''
      python3 -I ${./apps/start.py} ${./desktop/run.sh} ${apps.${name}} run 2>&1 | tee $out
    '';
  ctsModule =
    name:
    check "cts-${name}" { CTS_APKS = cts; } ''
      mkdir -p tests/cts tests/desktop
      cp ${./cts/run.py} tests/cts/run.py
      cp ${./desktop/run.sh} tests/desktop/run.sh
      cp -r ${./cts + "/${name}"} tests/cts/${name}
      patchShebangs tests
      # The tests mostly wait, so two processes share a core.
      CTS_JOBS=$((2 * NIX_BUILD_CORES)) CTS_OUT=$PWD/run python3 -I tests/cts/run.py desktop ${name} | tee $out
    '';
  checks =
    prefix: dir: make:
    lib.listToAttrs (map (name: lib.nameValuePair "${prefix}-${name}" (make name)) (folders dir));
in
{
  api-level = pkgs.runCommand "api-level" { nativeBuildInputs = [ pkgs.python3 ]; } ''
    python3 -I ${../devtools/gap.py} newer ${nix.framework}/lib/java/dex/android_translation_layer/framework.jar ${api35} | tee $out
  '';
  app-api = pkgs.runCommand "app-api" { nativeBuildInputs = [ pkgs.python3 ]; } ''
    python3 -I ${../devtools/gap.py} members ${api35} "${jars "${nix.framework}/lib/java/dex"}:${jars "${desktop}/art/lib/java/dex"}" \
      ${lib.concatStringsSep " " (lib.attrValues apps)} > gaps
    python3 -I ${./apps/gaps.py} ${./apps/gaps.txt} gaps | tee $out
  '';
  desktop-shutdown =
    check "desktop-shutdown"
      {
        apk = apk {
          name = "desktop-shutdown";
          src = ./desktop/shutdown;
        };
        DESTROY_LIMIT_MS = 500;
      }
      ''
        unshare -rn bash ${./desktop/network.sh} bash ${./desktop/run.sh} $apk run 30 > log 2>&1 || true
        grep -a -e 'blocked reader' -e 'network sockets' -e 'desktop: DestroyJavaVM' -e 'over the limit' run/log.txt | tee $out
        grep -q 'desktop: DestroyJavaVM returned 0 after' $out
        ! grep -q 'over the limit' $out || exit 1
      '';
  desktop-service-start =
    check "desktop-service-start"
      {
        apk = apk {
          name = "desktop-service-start";
          src = ./desktop/service-start;
        };
        DESTROY_LIMIT_MS = 500;
      }
      ''
        unshare -rn bash ${./desktop/network.sh} bash ${./desktop/run.sh} $apk run 30 > log 2>&1 || true
        grep -a -e 'service start:' -e 'seconds are over' -e 'desktop: DestroyJavaVM' run/log.txt | tee $out
        grep -q 'service start: player activity' $out
        grep -q 'desktop: DestroyJavaVM returned 0 after' $out
        ! grep -q 'seconds are over' $out || exit 1
      '';
  # The names of the fonts in fonts.xml against the files in /usr/share/fonts of Tizen 5.0 and Tizen 7.
  device-fonts = pkgs.runCommand "device-fonts" { nativeBuildInputs = [ pkgs.jdk17_headless ]; } ''
    cp ${../src/java/android/atl/AtlDeviceFonts.java} AtlDeviceFonts.java
    javac -d classes AtlDeviceFonts.java ${./device-fonts}/DeviceFontsTest.java
    java -cp classes DeviceFontsTest ${nix.tvFonts}/fonts.xml ${./device-fonts}/tizen-5.txt ${./device-fonts}/tizen-7.txt | tee $out
  '';
  aosp-list = pkgs.runCommand "aosp-list" { } ''
    ${pkgs.python3}/bin/python3 -I ${../devtools/aosp-list.py} ${nix.aosp.base} ${../src} | tee $out
  '';
}
// lib.listToAttrs (
  map (name: lib.nameValuePair "app-${name}" (app name)) (lib.attrNames (removeAttrs apps armOnly))
)
// checks "junit" ./junit junit
// checks "cts" ./cts ctsModule
