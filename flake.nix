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
      };
      atlRoot = "/opt/usr/apps/io.github.tizenforge.atl/shared/res";
      hostLibrary = "libatl_host.so";
      atlPackage =
        { symbols }:
        let
          runtime = nix.runtime {
            data = atlRoot;
            inherit symbols;
          };
          # run.sh compares it with the build-id on the TV and skips the install of the same build. The loader and platform
          # inputs make the .NET host and the package files, so a change of them also gives a new build-id.
          buildId = builtins.substring 0 16 (
            builtins.hashString "sha256" (
              builtins.unsafeDiscardStringContext "${runtime}:${atl.native}:${loader}:${platform}"
            )
          );
        in
        loader.lib.nativeApp {
          crate = ./src/host;
          inherit platform;
          id = "atl";
          name = "Android Translation Layer";
          packageId = "io.github.tizenforge.atl";
          service = true;
          license = ./LICENSE.txt;
          repository = "https://github.com/TizenForge/android-translation-layer";
          licenses.runtime = nix.licenses;
          extraFiles = [
            {
              source = runtime;
              target = "shared/res";
            }
            {
              source = "${atl.native}/${hostLibrary}";
              target = "shared/res/${hostLibrary}";
            }
            # An app loads the host with the loader next to it, so the two always come from one build.
            {
              source = "${loader.packages.${system}.loader}/libtfloader.so";
              target = "shared/res/libtfloader.so";
            }
            {
              source = pkgs.writeText "build-id" buildId;
              target = "shared/res/build-id";
            }
          ];
        }
        // { inherit buildId; };
      atl = atlPackage { symbols = false; };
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
      script = name: path: description: {
        type = "app";
        program = "${pkgs.writeShellScript name ''exec ${self}/${path} "$@"''}";
        meta.description = description;
      };
    in
    {
      lib = {
        inherit nix wrap;
        wrapApk = import ./nix/tv/wrap-apk.nix {
          host = pkgs;
          inherit wrap;
        };
        fdroid = import ./nix/tv/fdroid.nix { inherit (pkgs) fetchurl; };
      };
      packages.${system} = {
        # The TPK is io.github.tizenforge.atl.tpk in the output, and buildId is the content of shared/res/build-id.
        default = atl;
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
