# The backend, libtranslation_layer_main.so: the C++ code of Android 12 and the code for the TV. With "desktop", it is the x86 build that desktop.c starts.
{
  flake,
  host,
  aosp,
  framework,
  pkgs,
  desktop,
  deps,
  skia,
  hwui,
  atlHost,
  ffmpeg,
  tizen3 ? false,
  ...
}:
let
  inherit (pkgs) lib;
  src = deps.source "";
  opensles = builtins.fetchGit {
    url = "https://gitlab.com/android_translation_layer/libopensles-standalone.git";
    rev = "c6982620c7dadeb90220b23c575b25eeffda765f";
    allRefs = true;
  };
  art = pkgs.art-standalone;
  rpath = lib.concatMapStringsSep " " (p: "-Wl,-rpath,${lib.getLib p}/lib") (
    deps.libraries ++ [ pkgs.sqlite ]
  );
in
pkgs.stdenv.mkDerivation {
  pname = "atltv-backend";
  version = "0";
  inherit src;
  nativeBuildInputs = [
    host.ninja
    host.python3
  ];
  buildInputs = deps.libraries ++ [
    art
    pkgs.sqlite
  ];
  env = {
    NIX_CFLAGS_COMPILE = deps.includeFlags;
    BACKEND_FLAGS = if desktop then "-I${pkgs.ffmpeg-headless.dev}/include -DATLTV_FFMPEG_DIR='\"${pkgs.ffmpeg-headless.lib}/lib\"'"
      # The backend opens the libraries of the TV with dlopen.
      else "-idirafter ${ffmpeg.headers}/include${lib.optionalString tizen3 " -DATL_TV_EGL_FIRST"}";
  };
  dontConfigure = true;
  buildPhase = ''
    runHook preBuild
    mkdir generated
    python3 -I ${../tools/gllazy.py} ${pkgs.libGL.dev}/include ${aosp.native}/opengl/libs/libEGL.map.txt generated/gl_lazy.cpp
    python3 -I ${../tools/jnistubs.py} ${framework.headers} generated/stubs.c
    python3 -I ${../tools/ndkstubs.py} ${aosp.base} ${aosp.native} ${aosp.av} generated/ndkstubs.c
    ${deps.ninja "core" src {
      hwui = hwui.sources;
      inherit (hwui) tree;
      inherit opensles;
      inherit (aosp) av;
      sonic = pkgs.sonic.src;
      generated = "$PWD/generated";
    }}
    ninja -C core -k 0 -j$NIX_BUILD_CORES
    flags="-O2 -fPIC -ffunction-sections -fdata-sections -D_GNU_SOURCE ${toString deps.fpuFlags} -I. -Icompat"
    cflags="-w -std=gnu11 ${lib.optionalString (!desktop) "-include compat/glibc_compat.h"} '-D__INTRODUCED_IN(level)=' -fvisibility=hidden -I${flake.inputs.art-standalone}/libnativehelper/include/nativehelper -I${flake.inputs.art-standalone}/libnativehelper/include -I${aosp.syscore}/libsync/include -I${pkgs.sonic.src}"
    for file in generated/*.c ${pkgs.sonic.src}/sonic.c; do
      eval "$CC $flags $cflags -c $file -o generated/$(basename $file).o"
    done
    # The apps call the functions of libsync.
    eval "$CC $flags $cflags -fvisibility=default -c ${aosp.syscore}/libsync/sync.c -o generated/sync.c.o"
    ${lib.optionalString (!desktop) ''
      $CC $flags -c renderscript/rsCpuIntrinsics_neon_Blur.S -o renderscript/blur.o
    ''}
    # On Tizen 3, glibc finds libEGL of the TV before this library, so the EGL functions of ATL need -Bsymbolic.
    $CXX -shared -o libtranslation_layer_main.so \
      -Wl,--whole-archive core/libcore.a -Wl,--no-whole-archive generated/*.c.o ${
        lib.optionalString (!desktop) "renderscript/blur.o"
      } \
      ${hwui}/lib/libhwui.a ${skia}/lib/libskia.a ${skia}/lib/libjpeg.a -L${atlHost} -l:libatl_host.so ${
        lib.optionalString desktop "-Wl,-rpath,${atlHost}"
      } \
      -Wl,--no-undefined -Wl,--gc-sections ${lib.optionalString tizen3 "-Wl,-z,lazy -Wl,-Bsymbolic "}-Wl,--version-script=${./backend.map} -Wl,-soname,libtranslation_layer_main.so ${rpath} -L${art}/lib/art -Wl,-rpath,${art}/lib/art \
      -lharfbuzz -lfreetype -lpng -lwebp -lwebpdemux -lwebpmux -lz -lexpat -licuuc -licui18n -lsqlite3 -l:libgif.a -lziparchive -lbase -lcutils -llog -lEGL -lGLESv2 -ldl -lresolv${lib.optionalString (!desktop) " -lpthread -lrt"}
    ${lib.optionalString desktop ''
      $CXX $flags -w -fpermissive -I${flake.inputs.art-standalone}/libnativehelper/include/nativehelper desktop.c -o atltv-desktop \
        -L. -ltranslation_layer_main -L${atlHost} -l:libatl_host.so -L${art}/lib/art -lart -lEGL -lGLESv2 -Wl,-rpath,$out/lib:${atlHost}:${art}/lib/art -Wl,--allow-shlib-undefined
    ''}
    runHook postBuild
  '';
  installPhase = ''
    runHook preInstall
    install -Dm755 libtranslation_layer_main.so $out/lib/libtranslation_layer_main.so
    for name in libandroid.so.0 libmediandk.so.0 libOpenSLES.so.0; do ln -s libtranslation_layer_main.so $out/lib/$name; done
    install -Dm644 ${./bionic.cfg} $out/share/bionic_translation/cfg.d/atltv.cfg
    keyboards=${aosp.base}/data/keyboards
    install -Dm644 -t $out/share/atltv/usr/keylayout $keyboards/*.kl keylayout/*.kl
    install -Dm644 -t $out/share/atltv/usr/keychars $keyboards/*.kcm
    install -Dm644 -t $out/share/atltv/usr/idc $keyboards/*.idc
    zones=${aosp.timezone}/output_data
    install -Dm644 -t $out/share/atltv/tzdata/etc/tz $zones/iana/tzdata $zones/android/{telephonylookup.xml,tzlookup.xml} $zones/version/tz_version
    install -Dm644 -t $out/share/atltv/tzdata/etc/icu $zones/icu_overlay/icu_tzdata.dat
    ${lib.optionalString desktop "install -Dm755 atltv-desktop $out/bin/atltv-desktop"}
    runHook postInstall
  '';
  passthru = { inherit framework hwui skia atlHost; };
}
