# The packages of the runtime. Each file gets this set, so that each package set of nixpkgs is made only once.
# "host" builds for x86_64 (the tools and the desktop build), "tv" builds for the ARM TV. tvHost is the host library
# of the TV, which the flake builds with nativeApp of loader. "tv3" is the Tizen 3 profile with glibc 2.20; tvHost3 is
# its host library.
{ flake, tvHost, tvHost3 ? tvHost }:
let
  call = file: args: import file (scope // args);
  target =
    desktop:
    let
      args = {
        inherit desktop;
        pkgs = if desktop then scope.host else scope.tv;
      };
      deps = call ./deps/backend-deps.nix args;
      skia = call ./runtime/skia.nix (args // { inherit deps; });
      hwui = call ./runtime/hwui.nix (args // { inherit deps; });
      atlHost = if desktop then call ./runtime/atl-host.nix args else tvHost;
    in
    {
      inherit skia hwui atlHost;
      backend = call ./runtime/backend.nix (
        args
        // {
          inherit
            deps
            skia
            hwui
            atlHost
            ;
        }
      );
    };
  scope = {
    inherit flake;
    host = import ./deps/pkgs.nix {
      inherit flake;
      cross = false;
    };
    tv = import ./deps/pkgs.nix { inherit flake; };
    tv3 = import ./deps/pkgs.nix {
      inherit flake;
      glibcVersion = "2.20";
    };
    androidPkgs = import scope.host.path {
      system = "x86_64-linux";
      config = {
        allowUnfree = true;
        android_sdk.accept_license = true;
      };
    };
    aosp = import ./deps/aosp.nix { pkgs = scope.host; };
    sdk = call ./deps/android-sdk.nix { };
    tools = call ./deps/android-tools.nix { };
    aospJava = call ./deps/aosp-java.nix { };
    leanbackIme = call ./runtime/leanback-ime.nix { };
    tizenApp = call ./runtime/tizen-app.nix { };
    framework = call ./runtime/framework.nix { };
    fonts = call ./runtime/fonts.nix { tvFonts = false; };
    tvFonts = call ./runtime/fonts.nix { tvFonts = true; };
    desktopParts = target true;
    tvParts = target false;
    backend = scope.tvParts.backend;
    tv3Deps = call ./deps/backend-deps.nix {
      desktop = false;
      pkgs = scope.tv3;
    };
    tv3Skia = call ./runtime/skia.nix (
      {
        desktop = false;
        pkgs = scope.tv3;
      }
      // { deps = scope.tv3Deps; }
    );
    tv3Hwui = call ./runtime/hwui.nix (
      {
        desktop = false;
        pkgs = scope.tv3;
      }
      // { deps = scope.tv3Deps; }
    );
    backend3 = call ./runtime/backend.nix {
      desktop = false;
      pkgs = scope.tv3;
      deps = scope.tv3Deps;
      skia = scope.tv3Skia;
      hwui = scope.tv3Hwui;
      atlHost = tvHost3;
      tizen3 = true;
    };
    ffmpeg = call ./runtime/ffmpeg.nix { };
    ffmpeg3 = call ./runtime/ffmpeg.nix {
      pkgs = scope.tv3;
      tizen3 = true;
    };
    # The tools of the apk-wrapper crate: apk-wrap, apk-signers, apk-icon and apk-install.
    apkWrapper = flake.inputs.apk-wrapper.packages.x86_64-linux.default;
    certs = call ./runtime/certs.nix { };
    licenses = call ./runtime/licenses.nix { };
    desktop = call ./desktop/desktop.nix { };
    profman = call ./runtime/profman.nix { };
    aot = { artRoot, symbols ? false }: call ./runtime/aot.nix { inherit artRoot symbols; };
    aotTizen3 = { artRoot, symbols ? false }: call ./runtime/aot.nix {
      inherit artRoot symbols;
      tv = scope.tv3;
      tizen3 = true;
    };
    runtime =
      { data, symbols ? false, tizen3 ? false }:
      call ./runtime/runtime.nix (
        if tizen3 then
          {
            inherit data symbols tizen3;
            tv = scope.tv3;
            backend = scope.backend3;
            ffmpeg = scope.ffmpeg3;
            aot = scope.aotTizen3;
          }
        else
          { inherit data symbols tizen3; }
      );
    emulator = call ./tv/tv-emulator.nix { };
    emulatorFor = api: call ./tv/tv-emulator.nix { inherit api; };
  };
in
scope
