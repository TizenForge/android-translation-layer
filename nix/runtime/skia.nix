# The Skia and libjpeg-turbo of Android 12 as static libraries. Clang compiles them, because Android 12 was built with Clang and
# the pixels of GCC differ.
{
  host,
  pkgs,
  desktop,
  deps,
  ...
}:
let
  clang =
    if desktop then
      pkgs.clangStdenv.cc
    else
      pkgs.buildPackages.wrapCCWith {
        cc = pkgs.buildPackages.llvmPackages.clang-unwrapped;
        bintools = pkgs.stdenv.cc.bintools;
        libc = pkgs.stdenv.cc.libc;
        useCcForLibs = true;
        gccForLibs = pkgs.stdenv.cc.cc;
      };
  backend = host.linkFarm "backend-compat" { inherit (deps) compat; };
in
(pkgs.overrideCC pkgs.stdenv clang).mkDerivation {
  pname = "skia-android";
  version = "12";
  dontUnpack = true;
  nativeBuildInputs = [
    host.nasm
    host.ninja
    host.python3
  ];
  buildInputs = deps.libraries;
  env.NIX_CFLAGS_COMPILE = deps.includeFlags;
  dontConfigure = true;
  buildPhase = ''
    runHook preBuild
    ${deps.ninja "jpeg" backend { }}
    ${deps.ninja "skia" backend { }}
    ninja -C jpeg -j$NIX_BUILD_CORES
    ninja -C skia -j$NIX_BUILD_CORES
    runHook postBuild
  '';
  installPhase = ''
    install -Dm644 -t $out/lib jpeg/libjpeg.a skia/libskia.a
  '';
  dontStrip = true;
}
