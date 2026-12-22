# The x86 build of the host library for the desktop build, without the module app. The flake builds the library of
# the TV with nativeApp of loader. The attribute checks has the tests of the crate.
{
  flake,
  host,
  ...
}:
let
  inherit (host) lib;
  inherit (flake.inputs) loader;
  platform = flake.inputs.platform;
  rustc-cross = loader.packages.x86_64-linux.rustc-cross;
  crate = lib.fileset.toSource {
    root = ../../src/host;
    fileset = lib.fileset.unions [
      ../../src/host/Cargo.toml
      ../../src/host/Cargo.lock
      ../../src/host/rustfmt.toml
      ../../src/host/build.rs
      ../../src/host/src
    ];
  };
  target = "x86_64-unknown-linux-gnu";
  # Cargo.lock gives the platform crates a git source, and a cargo patch puts the platform input in their place.
  patchConfig = (host.formats.toml { }).generate "config.toml" {
    patch."https://github.com/TizenForge/platform.git" = lib.genAttrs [
      "tizenforge-app"
      "tizenforge-gamepad"
      "tizenforge-media"
      "tizenforge-packages"
      "tizenforge-speech"
      "tizenforge-sys"
      "tizenforge-system"
      "tizenforge-webview"
      "tizenforge-window"
    ] (crate: { path = "${platform}/crates/${crate}"; });
  };
  cargo =
    {
      name,
      command,
      install,
    }:
    host.stdenv.mkDerivation {
      inherit name;
      src = crate;
      cargoDeps = rustc-cross.rustPlatform.importCargoLock {
        lockFile = ../../src/host/Cargo.lock;
        allowBuiltinFetchGit = true;
      };
      nativeBuildInputs = [
        rustc-cross
        rustc-cross.rustPlatform.cargoSetupHook
      ];
      postPatch = ''
        install -Dm644 ${patchConfig} .cargo/config.toml
      '';
      dontConfigure = true;
      buildPhase = ''
        runHook preBuild
        ${command}
        runHook postBuild
      '';
      installPhase = install;
    };
  library = cargo {
    name = "atl-host-desktop";
    command = "cargo build --offline --release --target ${target}";
    install = "install -Dm755 -t $out target/${target}/release/libatl_host.so";
  };
in
library
// {
  checks.test = cargo {
    name = "atl-host-test";
    command = "cargo test --offline --target ${target}";
    install = "touch $out";
  };
}
