# The license files of the third-party parts of the runtime, for res/licenses of the TV package.
{
  host,
  tv,
  aosp,
  flake,
  ffmpeg,
  ...
}:
let
  inherit (host) lib;
  # The packages of the shared libraries that runtime.nix copies, and the sources that the backend links statically.
  packages =
    with tv;
    [
      boringssl-android
      brotli
      bzip2
      elfutils
      expat
      freetype
      giflib
      harfbuzz
      icu68
      libbsd
      libmd
      libpng
      libunwind
      libwebp
      lz4
      sonic
      sqlite
      vixl
      xz
      zlib
      stdenv.cc.cc
    ]
    ++ [ ffmpeg ];
  repos = lib.filterAttrs (_: lib.isDerivation) aosp;
  source = lib.concatLines (
    map (p: "${p.pname or p.name} ${p.version or ""}: ${p.meta.homepage or p.src.url or ""}") packages
  );
in
host.runCommand "android-runtime-licenses" { } ''
  mkdir -p $out/libraries $out/aosp
  pattern='^[^/]*/(licen[cs]e|copying|notice|copyright|unlicense)[^/]*$'
  extract() {
    mkdir -p $out/libraries/$1
    if [ -d "$2" ]; then
      find "$2" -maxdepth 1 -type f -regextype egrep -iregex '.*/(licen[cs]e|copying|notice|copyright|unlicense)[^/]*' \
        -exec cp {} $out/libraries/$1/ \;
    else
      tar -tf "$2" | grep -iE "$pattern" | tar -xf "$2" -C $out/libraries/$1 --strip-components=1 -T - || true
    fi
  }
  ${lib.concatMapStrings (p: ''
    extract ${p.pname or p.name} ${p.src}
  '') packages}
  # SQLite is in the public domain and has no license file.
  echo "SQLite is in the public domain: https://sqlite.org/copyright.html" > $out/libraries/sqlite/PUBLIC-DOMAIN.txt
  for dir in $out/libraries/*; do
    [ -n "$(ls -A $dir)" ] || { echo "no license file for $dir" >&2; exit 1; }
  done
  ${lib.concatStrings (
    lib.mapAttrsToList (name: repo: ''
      for file in ${repo}/NOTICE ${repo}/LICENSE ${repo}/OFL.txt; do
        [ -f $file ] && cp $file $out/aosp/${name}-$(basename $file)
      done
    '') repos
  )}
  cp ${aosp.noto-fonts}/other/NOTICE $out/aosp/noto-fonts-NOTICE
  cp ${aosp.noto-fonts}/emoji-compat/LICENSE_OFL $out/aosp/noto-emoji-compat-LICENSE_OFL
  cp ${aosp.noto-fonts}/emoji-compat/LICENSE_UNICODE $out/aosp/noto-emoji-compat-LICENSE_UNICODE
  cp ${host.spdx-license-list-data.text}/text/Apache-2.0.txt $out/aosp/Apache-2.0.txt
  find ${flake.inputs.art-standalone} -type f \( -name NOTICE -o -name LICENSE -o -name COPYING -o -name LICENSE.txt \) \
    -not -path '*/build/tools/*' | sort | while read -r file; do
    printf '==> %s <==\n' "''${file#${flake.inputs.art-standalone}/}"
    cat "$file"
    echo
  done > $out/art-standalone-NOTICE.txt
  cp ${flake.inputs.bionic-translation}/linker/NOTICE $out/bionic-translation-linker-NOTICE.txt
  cat > $out/SOURCE.txt <<'EOF'
  The runtime in shared/res has these third-party parts:

  ART, libcore, Conscrypt and the other parts of art-standalone (https://github.com/TizenForge/art-standalone).
  art-standalone-NOTICE.txt has their notices.
  bionic-translation (https://github.com/TizenForge/bionic-translation). Each file keeps the license in its header.
  The repositories of Android 12 (android-12.0.0_r34) in the folder aosp, including the fonts.
  A repository without a file there has the Apache License 2.0 (aosp/Apache-2.0.txt) in its file headers.
  libOpenSLES (https://gitlab.com/android_translation_layer/libopensles-standalone), Apache License 2.0.
  FFmpeg in libatl_ffmpeg.so, GNU Lesser General Public License 2.1 or later (libraries/atl-ffmpeg). The files ffmpeg.nix and
  tv-ffmpeg-packet.patch in nix/runtime of ATL have its build and its change.
  The CA certificates of Mozilla NSS, Mozilla Public License 2.0 (cacerts-MPL-2.0.txt).
  The font Lexend Deca, SIL Open Font License 1.1 (LexendDeca-OFL.txt).
  The time zone data of IANA, in the public domain.
  The libraries in the folder libraries:
  ${source}
  EOF
  cp ${host.lexend.src}/OFL.txt $out/LexendDeca-OFL.txt
  cp ${host.spdx-license-list-data.text}/text/MPL-2.0.txt $out/cacerts-MPL-2.0.txt
''
