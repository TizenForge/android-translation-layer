{
  description = "Android Translation Layer: run Android TV apps on Tizen. Use the TV remote and media decoders";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-26.11";
    loader = {
      url = "git+https://github.com/TizenForge/loader.git";
      inputs.nixpkgs.follows = "nixpkgs";
    };
    platform = {
      url = "git+https://github.com/TizenForge/platform.git";
      inputs.nixpkgs.follows = "nixpkgs";
      inputs.loader.follows = "loader";
    };
    art-standalone = {
      url = "git+https://github.com/TizenForge/art-standalone.git?ref=tizen";
      flake = false;
    };
    apk-wrapper = {
      url = "git+https://github.com/TizenForge/apk-wrapper.git";
      inputs.nixpkgs.follows = "nixpkgs";
    };
    bionic-translation = {
      url = "git+https://github.com/TizenForge/bionic-translation.git?ref=tizen";
      flake = false;
    };
  };

  outputs =
    {
      self,
      nixpkgs,
      loader,
      platform,
      ...
    }:
    let
      system = "x86_64-linux";
      pkgs = nixpkgs.legacyPackages.${system};
      # ART takes an hour to build, so a change of these files must not build it again.
      withoutDocs =
        source:
        builtins.path {
          name = "source";
          path = source;
          filter =
            path: _:
            !(builtins.elem (pkgs.lib.removePrefix "${source}/" path) [
              ".github"
              "README.md"
              "docs"
              "icon.svg"
            ]);
        };
      nix = import ./nix {
        flake = self // {
          inputs =
            self.inputs
            // pkgs.lib.genAttrs [ "art-standalone" "bionic-translation" ] (
              name: withoutDocs self.inputs.${name}
            );
        };
        tvHost = atl.native;
        tvHost3 = atlTizen3.native;
      };
      atlRoot = "/opt/usr/apps/io.github.tizenforge.atl/shared/res";
      # Tizen 3 installs user packages under apps_rw, so its runtime and odex files use that path.
      atlRootTizen3 = "/opt/usr/home/owner/apps_rw/io.github.tizenforge.atl/shared/res";
      hostLibrary = "libatl_host.so";
      atlPackage =
        { symbols, tizen3 ? false }:
        let
          runtime = nix.runtime {
            data = if tizen3 then atlRootTizen3 else atlRoot;
            inherit symbols tizen3;
          };
          hostSource = if tizen3 then atlTizen3.native else atl.native;
          # run.sh compares it with the build-id on the TV and skips the install of the same build. The loader and platform
          # inputs make the .NET host and the package files, so a change of them also gives a new build-id.
          buildId = builtins.substring 0 16 (
            builtins.hashString "sha256" (
              builtins.unsafeDiscardStringContext "${runtime}:${hostSource}:${loader}:${platform}"
            )
          );
        in
        loader.lib.nativeApp {
          crate = ./src/host;
          inherit platform tizen3;
          id = "atl";
          name = "Android Translation Layer";
          packageId = "io.github.tizenforge.atl";
          service = true;
          license = ./LICENSE.txt;
          repository = "https://github.com/TizenForge/android-translation-layer";
          licenses.runtime = nix.licenses;
          extraFiles =
            [
              {
                source = runtime;
                target = "shared/res";
              }
              {
                source = "${hostSource}/${hostLibrary}";
                target = "shared/res/${hostLibrary}";
              }
            ]
            # An app loads the host with the loader next to it, so the two always come from one build.
            # Tizen 3 uses the native host and the TV glibc, so it has no libtfloader.so.
            ++ pkgs.lib.optional (!tizen3) {
              source = "${loader.packages.${system}.loader}/libtfloader.so";
              target = "shared/res/libtfloader.so";
            }
            ++ [
              {
                source = pkgs.writeText "build-id" buildId;
                target = "shared/res/build-id";
              }
            ];
        }
        // { inherit buildId; };
      atl = atlPackage { symbols = false; };
      atlTizen3 = atlPackage {
        symbols = false;
        tizen3 = true;
      };
      ffmpegTests = import ./tests/ffmpeg.nix { inherit pkgs nix; };
      wrap =
        app:
        import ./nix/tv/wrap.nix (
          nix
          // {
            inherit app atlRoot hostLibrary;
            inherit (loader.lib) nativeApp;
          }
        );
      wrapTizen3 =
        app:
        import ./nix/tv/wrap.nix (
          nix
          // {
            inherit app hostLibrary;
            atlRoot = atlRootTizen3;
            tizen3 = true;
            aot = nix.aotTizen3;
            inherit (loader.lib) nativeApp;
          }
        );
      script = name: path: description: {
        type = "app";
        program = "${pkgs.writeShellScript name ''exec ${self}/${path} "$@"''}";
        meta.description = description;
      };
    in
    {
      lib = {
        inherit nix wrap wrapTizen3;
        wrapApk = import ./nix/tv/wrap-apk.nix {
          host = pkgs;
          inherit wrap;
        };
        wrapApkTizen3 = import ./nix/tv/wrap-apk.nix {
          host = pkgs;
          wrap = wrapTizen3;
        };
        fdroid = import ./nix/tv/fdroid.nix { inherit (pkgs) fetchurl; };
      };
      packages.${system} = {
        # The TPK is io.github.tizenforge.atl.tpk in the output, and buildId is the content of shared/res/build-id.
        default = atl;
        # The runtime for Tizen 3: glibc 2.20, lazy binding, the native host and apps_rw paths.
        atl-tizen3 = atlTizen3;
        # It has the symbols of the release at the same commit, because the strip does not move the code.
        inherit (atlPackage { symbols = true; }) debug;
        inherit (nix)
          framework
          profman
          backend
          desktop
          emulator
          ;
        art = nix.tv.art-standalone;
        cts = import ./tests/cts/apks.nix { inherit pkgs; };
        aosp = pkgs.linkFarm "aosp" nix.aosp;
      };
      checks.${system} =
        import ./tests { inherit pkgs nix; }
        // import ./tests/uep.nix { inherit pkgs nix; }
        // import ./tests/tizen3.nix { inherit pkgs; }
        // { inherit (ffmpegTests) ffmpeg; }
        // import ./tests/wrapper.nix {
          inherit pkgs loader;
          apkWrapper = self.inputs.apk-wrapper;
        }
        // pkgs.lib.mapAttrs' (name: pkgs.lib.nameValuePair "host-${name}") atl.checks
        // {
          host-test = nix.desktopParts.atlHost.checks.test;
          host-tests = atl.checks.tests.overrideAttrs {
            ATL_TEST_FFMPEG = "${nix.ffmpeg}/lib/libatl_ffmpeg.so";
            ATL_TEST_PACKETS = ffmpegTests.packets;
          };
        };
      apps.${system} = atl.apps // {
        desktop = script "desktop" "tests/desktop/run.sh" "Run an APK in the x86 desktop build";
        test = script "test" "tests/run" "Run the headless tests on the PC";
        tv = script "tv" "devtools/tv/run.sh" "Run an app, an APK or a JUnit module on the TV";
      };
    };
}
