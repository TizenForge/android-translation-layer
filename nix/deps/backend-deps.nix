# The inputs that the parts of the backend share: the sources, the tools and the libraries.
{
  flake,
  host,
  aosp,
  pkgs,
  desktop,
  ...
}:
let
  skiaConfig = host.runCommand "skia-config" { } ''
    mkdir -p $out/include/config
    file=$out/include/config/SkUserConfig.h
    cp ${aosp.skia}/android/include/config/SkUserConfig.h $file
    chmod u+w $file
    patch -s $file < ${
      builtins.path {
        name = "skia-config.patch";
        path = flake.outPath + "/src/backend/skia-config.patch";
      }
    }
  '';
in
rec {
  # The gnueabi triple of nixpkgs builds for soft float, which leaves out the FPU. softfp keeps that ABI.
  fpuFlags = pkgs.lib.optionals (!desktop) [
    "-mfloat-abi=softfp"
    "-mfpu=neon"
  ];
  # Skia expects the byte order that Android sets for RGB_565.
  libwebp = pkgs.libwebp.overrideAttrs (old: {
    env = (old.env or { }) // {
      NIX_CFLAGS_COMPILE = (old.env.NIX_CFLAGS_COMPILE or "") + " -DWEBP_SWAP_16BIT_CSP=1";
    };
  });
  harfbuzz = import ./harfbuzz.nix { inherit pkgs fpuFlags; };
  source =
    folder:
    builtins.path {
      name = baseNameOf folder;
      path = flake.outPath + "/src/backend${folder}";
    };
  compat = source "/compat";
  libraries = [
    pkgs.expat
    pkgs.freetype
    pkgs.giflib
    harfbuzz
    pkgs.icu68
    pkgs.libGL
    pkgs.libpng
    libwebp
    pkgs.vulkan-headers
    pkgs.zlib
  ];
  ninjaPaths = {
    inherit (aosp)
      jpeg
      minikin
      native
      skia
      syscore
      ;
    skia-config = skiaConfig;
    art = flake.inputs.art-standalone;
  };
  # "backend" is the folder for the path of this name. A part that gets only the folders that it uses is not built again for other changes.
  ninja =
    part: backend: paths:
    "python3 -I ${../tools/backend-ninja.py} ${part} ${if desktop then "x86_64" else "arm"} ${part} "
    + pkgs.lib.concatStringsSep " " (
      pkgs.lib.mapAttrsToList (name: path: "${name}=${path}") (
        ninjaPaths // { inherit backend; } // paths
      )
    );
  includeFlags = "-I${harfbuzz.dev}/include/harfbuzz -I${pkgs.freetype.dev}/include/freetype2";
}
