# ART, ATL and the backend for the folder "data" on the TV, with the files of dex2oat.
# "symbols" keeps the symbols of the native libraries and of the compiled Java code.
{
  host,
  tv,
  backend,
  framework,
  tvFonts,
  aot,
  profman,
  ffmpeg,
  certs,
  data,
  symbols,
  flake,
  aosp,
  tizen3 ? false,
  ...
}:
let
  inherit (host) lib;
  art = tv.art-standalone;
  atl = "${framework}/lib/java/dex/android_translation_layer";
  fonts = tvFonts;
  aot' = aot {
    artRoot = "${data}/art";
    inherit symbols;
  };
  frameworkLocation = "${data}/atl/framework.jar";
  # framework-profile.txt comes from devtools/framework-profile.sh. A text profile, unlike a binary one, stays valid
  # after a change of framework.jar.
  frameworkProfile = host.runCommand "atltv-framework-profile" { } ''
    ${profman}/bin/profman --create-profile-from=${./framework-profile.txt} --apk=${atl}/framework.jar \
      --dex-location=${frameworkLocation} --reference-profile-file=$out
  '';
  frameworkOdex = aot'.odex {
    name = "framework";
    file = "${atl}/framework.jar";
    location = frameworkLocation;
    filter = "speed-profile";
    profile = frameworkProfile;
    strict = true;
  };
  deviceOptions = host.writeText "dex2oat-options" (
    host.lib.concatLines (aot'.deviceOptions frameworkLocation)
  );
  closure = host.closureInfo {
    rootPaths = [
      backend
      art
    ];
  };
  backendLibs = [
    "libharfbuzz.so.0"
    "libsqlite3.so"
    "libpng16.so.16"
    "libfreetype.so.6"
    "libbz2.so.1"
    "libbrotlidec.so.1"
    "libbrotlicommon.so.1"
    "libwebp.so.7"
    "libwebpdemux.so.2"
    "libwebpmux.so.3"
    "libsharpyuv.so.0"
  ];
  icudata = import ./icudata.nix { inherit host tv aosp; };
  artLibs = [
    "libatomic.so.1"
    "libbsd.so.0"
    "libc_bio.so.0"
    "libdl_bio.so.0"
    "libelf.so.0"
    "libexpat.so.1"
    "libgcc_s.so.1"
    "libicui18n.so.68"
    "libicuuc.so.68"
    "liblz4.so.1"
    "liblzma.so.5"
    "libmd.so.0"
    "libpthread_bio.so.0"
    "libstdc++.so.6"
    "libstdc++_bio.so.0"
    "libunwind.so.8"
    "libvixl.so.8"
    "libz.so.1"
  ];
in
host.runCommand "android-runtime"
  {
    nativeBuildInputs = [
      host.python3
      host.patchelf
      host.binutils
    ];
  }
  ''
  out_atl=$out/atl
  mkdir -p $out_atl/lib $out_atl/fonts $out_atl/etc/security/cacerts $out/art/lib/java/dex
  # The TV host always gives the Samsung keyboard, so the TV package has no leanback-ime.apk.
  cp ${atl}/framework.jar ${atl}/framework-res.apk ${atl}/tizen-app.apk $out_atl/
  cp ${certs}/* $out_atl/etc/security/cacerts/
  cp -P ${fonts}/* $out_atl/fonts/
  cp ${backend}/lib/libtranslation_layer_main.so ${ffmpeg}/lib/libatl_ffmpeg.so $out_atl/lib/
  mkdir -p $out_atl/share
  cp -r ${backend}/share/atltv $out_atl/share/
  install -Dm644 -t $out_atl/usr/share/zoneinfo ${backend}/share/atltv/tzdata/etc/tz/{tzdata,tz_version}
  find_lib() {
    for dir in $(cat ${closure}/store-paths); do
      if [ -e "$dir/lib/$1" ] && { [ "$2" = any ] || [ "$(od -An -tx1 -j18 -N1 "$(realpath "$dir/lib/$1")" | tr -d ' ')" = 28 ]; }; then
        cp -L "$dir/lib/$1" "$3/$1"
        return
      fi
    done
    echo "missing $1" >&2
    exit 1
  }
  for name in ${toString backendLibs}; do find_lib $name any $out_atl/lib; done
  cp -r ${art}/lib/art $out/art/lib/
  cp -r ${art}/lib/java/dex/art $out/art/lib/java/dex/
  chmod u+w $out/art/lib/java/dex/art
  cp -f ${aot'.jars}/* $out/art/lib/java/dex/art/
  mkdir -p $out/art/lib/java/dex/art/oat $out_atl/oat
  cp -r ${aot'.boot}/arm $out/art/lib/java/dex/art/oat/
  mkdir $out_atl/oat/arm
  cp ${frameworkOdex}/arm/* $out_atl/oat/arm/
  echo ${aot'.stamp framework} > $out_atl/odex-stamp
  for name in ${toString artLibs}; do find_lib $name arm $out/art/lib; done
  cp ${icudata}/lib/* $out/art/lib/
  chmod -R u+w $out
  mkdir $out/art/bin
  cp ${art}/bin/dex2oat $out/art/bin/
  cp ${deviceOptions} $out/art/dex2oat-options
  # libopenjdk links libcrypto but uses none of its symbols. TLS goes through libjavacrypto of Conscrypt.
  patchelf --remove-needed libcrypto.so.3 $out/art/lib/java/dex/art/natives/libopenjdk.so
  ${lib.optionalString tizen3 ''
    # The TV glibc loads these libraries directly, so each one finds its dependencies next to itself and across the
    # runtime folders with relative search paths. The build disables BIND_NOW for glibc 2.20.
    set_rpath() {
      local dir=$1 rpath=$2 file
      for file in "$dir"/*; do
        [ -f "$file" ] && [ ! -L "$file" ] || continue
        [ "$(od -An -tx1 -j0 -N4 "$file" | tr -d ' \n')" = 7f454c46 ] || continue
        patchelf --set-rpath "$rpath" "$file"
      done
    }
    chmod u+w $out/art/bin/dex2oat
    set_rpath $out_atl/lib '$ORIGIN:$ORIGIN/../../art/lib/art:$ORIGIN/../../art/lib/java/dex/art/natives:$ORIGIN/../../art/lib:$ORIGIN/../..'
    set_rpath $out/art/lib '$ORIGIN:$ORIGIN/art:$ORIGIN/java/dex/art/natives:$ORIGIN/../../atl/lib:$ORIGIN/../..'
    set_rpath $out/art/lib/art '$ORIGIN:$ORIGIN/..:$ORIGIN/../java/dex/art/natives:$ORIGIN/../../../atl/lib:$ORIGIN/../../..'
    set_rpath $out/art/lib/java/dex/art/natives '$ORIGIN:$ORIGIN/../../../..:$ORIGIN/../../../../art:$ORIGIN/../../../../../../atl/lib:$ORIGIN/../../../../../..'
    set_rpath $out/art/bin '$ORIGIN/../lib/art:$ORIGIN/../lib/java/dex/art/natives:$ORIGIN/../lib:$ORIGIN/../../atl/lib:$ORIGIN/..'
  ''}
  for dir in $(cat ${closure}/store-paths); do
    if [ -d $dir/share/bionic_translation ]; then
      mkdir -p $out_atl/share/bionic_translation
      cp -r --no-preserve=mode $dir/share/bionic_translation/. $out_atl/share/bionic_translation/
    fi
  done
  ${host.lib.optionalString (!symbols) ''
    find $out -type f \( -name "*.so" -o -name "*.so.*" -o -name dex2oat \) -exec ${host.llvm}/bin/llvm-strip --strip-unneeded {} +
  ''}
  ${lib.optionalString tizen3 ''
    python3 -I ${./check-tizen3-elf.py} ${host.binutils}/bin/readelf $out
  ''}
  ${flake.inputs.loader.lib.glibcCheck}/bin/tv-glibc-check ${tv.glibc.version} $out
''
