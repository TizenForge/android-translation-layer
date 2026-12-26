{ flake, glibcVersion ? "2.24" }:
final: prev:
let
  inherit (final) lib;
  tizen3 = glibcVersion == "2.20";
  # glibc 2.24 has no 64-bit time_t.
  disableYear2038 =
    package:
    if final.stdenv.hostPlatform.isAarch32 then
      package.overrideAttrs (old: {
        configureFlags = (old.configureFlags or [ ]) ++ [ "--disable-year2038" ];
      })
    else
      package;
in
{
  # glibc 2.20 crashes when BIND_NOW binds a library whose relocation tables are not adjacent, so the Tizen 3 profile
  # builds every library for lazy binding.
  stdenv =
    if prev.stdenv.hostPlatform.isAarch32 && tizen3 then
      prev.withDefaultHardeningFlags (builtins.filter (flag: flag != "bindnow") prev.stdenv.cc.defaultHardeningFlags) prev.stdenv
    else
      prev.stdenv;

  glibc =
    if final.stdenv.hostPlatform.isAarch32 then
      final.callPackage ./glibc.nix {
        inherit glibcVersion;
        plain = import flake.inputs.nixpkgs {
          localSystem = final.stdenv.buildPlatform;
          crossSystem = final.stdenv.hostPlatform;
        };
      }
    else
      prev.glibc;

  # The cross linker for the TV resolves the dependencies of shared libraries against the glibc 2.24 stubs.
  # -rpath-link affects only the link, so programs that the build runs through qemu still load the real glibc.
  bintools =
    if final.stdenv.targetPlatform.isAarch32 && !final.stdenv.hostPlatform.isAarch32 then
      prev.bintools.overrideAttrs (old: {
        postFixup = old.postFixup + ''
          echo "-rpath-link ${prev.bintools.libc.stubs}" >> $out/nix-support/libc-ldflags
        '';
      })
    else
      prev.bintools;

  boringssl-android = final.callPackage ./boringssl.nix { };

  # The ICU of Android 12 with its data: CLDR 38 and the additions of Android.
  icu68 =
    (final.callPackage "${flake.inputs.nixpkgs}/pkgs/development/libraries/icu/make-icu.nix" { } {
      version = "68.2";
      hash = "sha256-x5GT3uOQeiGZuClqk7UsXLdDMsJvPRZyaUh2gNR51iU=";
    }).overrideAttrs
      {
        postPatch = "cp ${(import ./aosp.nix { pkgs = final.buildPackages; }).icu-data}/icu4c/source/stubdata/icudt68l.dat data/in/";
      };

  vixl = prev.vixl.overrideAttrs (old: {
    mesonFlags =
      (old.mesonFlags or [ ])
      ++ final.lib.optionals final.stdenv.hostPlatform.isAarch32 [ "-Dtarget=aarch32" ];
  });

  bionic-translation = prev.bionic-translation.overrideAttrs (old: {
    version = "0-unstable-2026-09-27";
    src = flake.inputs.bionic-translation;
    patches = [ ];
  });

  # PAM pulls in systemd, which needs a newer glibc than 2.24.
  libcap = if final.stdenv.hostPlatform.isAarch32 then prev.libcap.override { usePam = false; } else prev.libcap;
  # debuginfod pulls in libmicrohttpd and gnutls, whose kernel TLS needs a newer glibc than 2.24.
  # srcfiles.cxx marks its unused parameters, but gcc still reports them with the glibc 2.24 headers.
  elfutils =
    if final.stdenv.hostPlatform.isAarch32 then
      (prev.elfutils.override { enableDebuginfod = false; }).overrideAttrs (old: {
        env = (old.env or { }) // {
          NIX_CFLAGS_COMPILE = toString (old.env.NIX_CFLAGS_COMPILE or "") + " -Wno-error=unused-parameter";
        };
      })
    else
      prev.elfutils;

  coreutils = disableYear2038 prev.coreutils;
  util-linuxMinimal = disableYear2038 prev.util-linuxMinimal;
  # util-linux and libselinux need a newer glibc than 2.20, and the TV gives its own glib.
  glib =
    if final.stdenv.hostPlatform.isAarch32 && tizen3 then
      (prev.glib.override {
        libselinux = null;
        util-linuxMinimal = null;
        withIntrospection = false;
      }).overrideAttrs
        (old: {
          mesonFlags = old.mesonFlags ++ [
            "-Dlibmount=disabled"
            "-Dselinux=disabled"
          ];
        })
    else
      prev.glib;
  sqlite =
    if final.stdenv.hostPlatform.isAarch32 && tizen3 then
      prev.sqlite.overrideAttrs (old: {
        env = (old.env or { }) // {
          NIX_LDFLAGS = toString (old.env.NIX_LDFLAGS or "") + " -z lazy";
        };
      })
    else
      prev.sqlite;
  # The bindings need a Python for the TV, which needs util-linux.
  harfbuzz = if final.stdenv.hostPlatform.isAarch32 && tizen3 then prev.harfbuzz.override { withIntrospection = false; } else prev.harfbuzz;

  art-standalone = (prev.art-standalone.override { icu = final.icu68; }).overrideAttrs (old: {
    version = "0-unstable-2026-12-12";
    src = flake.inputs.art-standalone;
    patches = final.lib.optionals final.stdenv.hostPlatform.isAarch32 [ ./art-arm.patch ];
    nativeBuildInputs = old.nativeBuildInputs ++ [ final.buildPackages.stripJavaArchivesHook ];
    buildInputs = old.buildInputs ++ final.lib.optionals final.stdenv.hostPlatform.isAarch32 [ final.vixl ];
    # With glibc 2.24, dlopen, pthread_create and clock_gettime are not in libc, and the ART makefiles do not link their libraries.
    env =
      (old.env or { })
      // final.lib.optionalAttrs final.stdenv.hostPlatform.isAarch32 {
        NIX_LDFLAGS =
          toString (old.env.NIX_LDFLAGS or "") + " -ldl -lpthread -lrt" + final.lib.optionalString tizen3 " -z lazy";
        # The TV runs dex2oat, so it needs the start code of glibc 2.24. The compiler wrapper puts the folder of glibc
        # before NIX_CFLAGS_COMPILE.
        NIX_CFLAGS_COMPILE_BEFORE = "-B${final.glibc.start}";
      };
    makeFlags =
      old.makeFlags
      ++ [ "BORINGSSL=${final.boringssl-android}" ]
      ++ final.lib.optionals final.stdenv.hostPlatform.isAarch32 [
        "C_INCLUDE_PATH=${final.vixl}/include"
        "-k"
      ];
    meta = old.meta // {
      platforms = old.meta.platforms ++ [ "armv7l-linux" ];
    };
  });
}
