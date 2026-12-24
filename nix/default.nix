# The packages of the runtime. Each file gets this set, so that each package set of nixpkgs is made only once.
# "host" builds for x86_64 (the tools and the desktop build), "tv" builds for the ARM TV. tvHost is the host library
# of the TV, which the flake builds with nativeApp of loader.
{ flake, tvHost }:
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
    ffmpeg = call ./runtime/ffmpeg.nix { };
    # The tools of the apk-wrapper crate: apk-wrap, apk-signers, apk-icon and apk-install.
    apkWrapper = flake.inputs.apk-wrapper.packages.x86_64-linux.default;
    certs = call ./runtime/certs.nix { };
    licenses = call ./runtime/licenses.nix { };
    desktop = call ./desktop/desktop.nix { };
    profman = call ./runtime/profman.nix { };
    aot = { artRoot, symbols ? false }: call ./runtime/aot.nix { inherit artRoot symbols; };
    runtime = { data, symbols ? false }: call ./runtime/runtime.nix { inherit data symbols; };
    emulator = call ./tv/tv-emulator.nix { };
    emulatorFor = api: call ./tv/tv-emulator.nix { inherit api; };
  };
in
scope
