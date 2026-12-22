# The renderer of Android 12 (hwui and minikin) with the changes of src/backend/hwui as a static library.
{
  host,
  aosp,
  pkgs,
  deps,
  ...
}:
let
  sources = host.runCommand "hwui-source" { } ''
    sh ${../tools/hwui-tree.sh} ${aosp.base}/libs/hwui ${aosp.minikin}/libs/minikin ${deps.source "/hwui"} $out
  '';
  tree = host.runCommand "android-core-source" { } ''
    sh ${../tools/core-tree.sh} ${aosp.base} ${aosp.native} ${aosp.syscore} ${aosp.icu} ${aosp.sqlite} ${aosp.connectivity} ${deps.source "/core.patch"} $out
  '';
  backend = host.linkFarm "backend-hwui" { inherit (deps) compat; };
in
pkgs.stdenv.mkDerivation {
  pname = "hwui";
  version = "12";
  dontUnpack = true;
  nativeBuildInputs = [
    host.ninja
    host.python3
  ];
  buildInputs = deps.libraries ++ [ pkgs.art-standalone ];
  env.NIX_CFLAGS_COMPILE = deps.includeFlags;
  dontConfigure = true;
  buildPhase = ''
    runHook preBuild
    ${deps.ninja "hwui" backend {
      hwui = sources;
      inherit tree;
    }}
    ninja -C hwui -j$NIX_BUILD_CORES
    runHook postBuild
  '';
  installPhase = ''
    install -Dm644 -t $out/lib hwui/libhwui.a
  '';
  dontStrip = true;
  passthru = { inherit sources tree; };
}
