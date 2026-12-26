# Runs the demuxer and the software audio player of the backend for the TV through qemu, with the private FFmpeg and with
# libraries that stand in for the FFmpeg of a TV. The desktop build of the same code gives the expected results.
{ pkgs, nix }:
let
  inherit (pkgs) lib;
  inherit (nix) tv ffmpeg;
  source = lib.fileset.toSource {
    root = ../.;
    fileset = lib.fileset.unions [
      ../src/backend/backend.h
      ../src/backend/host.h
      ../src/backend/media/ffmpeg.h
      ../src/backend/media/ffmpeg.cpp
      ../src/backend/media/android_media_AvDemuxer.cpp
      ../src/backend/media/android_media_SoftAudioPlayer.cpp
      ./ffmpeg/harness.cpp
    ];
  };
  harness =
    stdenv: flags:
    stdenv.mkDerivation {
      name = "ffmpeg-harness";
      dontUnpack = true;
      buildPhase = ''
        cd ${source}
        $CXX -std=gnu++20 -O1 -Isrc/backend -I${nix.flake.inputs.art-standalone}/libnativehelper/include/nativehelper ${flags} \
          tests/ffmpeg/harness.cpp src/backend/media/*.cpp -o $NIX_BUILD_TOP/harness -ldl
      '';
      installPhase = "install -D $NIX_BUILD_TOP/harness $out/bin/harness";
    };
  arm = harness tv.stdenv "-mfloat-abi=softfp -mfpu=neon -idirafter ${ffmpeg.headers}/include";
  desktop = harness pkgs.stdenv "-I${pkgs.ffmpeg-headless.dev}/include '-DATLTV_FFMPEG_DIR=\"${pkgs.ffmpeg-headless.lib}/lib\"'";
  clips = pkgs.runCommand "ffmpeg-clips" { nativeBuildInputs = [ pkgs.ffmpeg-headless ]; } ''
    mkdir $out && cd $out
    bash ${./ffmpeg/clips.sh}
  '';
  # A folder for each clip, with the output of the harness.
  results =
    name: command:
    pkgs.runCommand "ffmpeg-${name}" { nativeBuildInputs = [ pkgs.qemu-user ]; } ''
      for clip in ${clips}/*.*; do
        folder=$out/$(basename $clip)
        mkdir -p $folder
        ${command}/bin/harness $clip $folder > $folder/log
      done
    '';
  own = results "private" "qemu-arm -E LD_LIBRARY_PATH=${ffmpeg}/lib ${arm}";
  reference = results "desktop" desktop;
in
{
  # The packets and the PCM for the test of src/host/src/software.rs.
  packets = pkgs.runCommand "ffmpeg-packets" { } ''
    mkdir $out
    cp ${own}/all.mkv/1.packets $out/vorbis
    cp ${own}/all.mkv/2.packets $out/flac
    cp ${own}/plain.mp4/2.packets $out/alac
    for name in vorbis flac alac; do cp ${clips}/pcm/$name $out/$name.pcm; done
  '';
  ffmpeg =
    pkgs.runCommand "ffmpeg"
      {
        nativeBuildInputs = [
          pkgs.python3
          pkgs.qemu-user
          tv.stdenv.cc
        ];
      }
      ''
        python3 -I ${./ffmpeg/compare.py} ${reference} ${own} | tee result

        # Libraries with the file names of Tizen 7. Only their version functions work.
        tv_libraries() {
          mkdir $1
          {
            sed '1,/global:/d;/local:/,$d' ${../nix/runtime/ffmpeg.map} | tr -d ' \n' | tr ';' '\n' | grep -v _version | sed 's/.*/void &(void) { __builtin_trap(); }/'
            echo "unsigned avutil_version(void) { return $2; }"
            echo "unsigned avcodec_version(void) { return $3; }"
            echo "unsigned avformat_version(void) { return $4; }"
          } > $1/stub.c
          for name in avutil.so.56 avcodec.so.58 avformat.so.58; do
            ${tv.stdenv.cc.targetPrefix}cc -shared -fPIC $1/stub.c -Wl,-soname,lib$name -o $1/lib$name
          done
        }
        run() {
          name=$1; shift
          mkdir $name.out
          qemu-arm "$@" ${arm}/bin/harness ${clips}/all.mkv $name.out > $name.log 2> $name.err || { echo "$name ends with $?"; cat $name.err $name.log; return 1; }
        }

        # FFmpeg 4.3.1 of Tizen 6.5. Its functions are also in the global scope, as for a library that the TV loads.
        tv_libraries old '56<<16|51<<8|100' '58<<16|91<<8|100' '58<<16|45<<8|100'
        run old -E LD_LIBRARY_PATH=$PWD/old:${ffmpeg}/lib -E LD_PRELOAD=libavutil.so.56:libavcodec.so.58:libavformat.so.58
        grep -q 'libavutil.so.56 of the TV has version 56.51.100' old.err
        grep -q 'the private FFmpeg' old.err
        cmp old.log ${own}/all.mkv/log

        # One wrong library is enough for the private FFmpeg.
        tv_libraries mixed '56<<16|70<<8|100' '58<<16|134<<8|100' '58<<16|45<<8|100'
        run mixed -E LD_LIBRARY_PATH=$PWD/mixed:${ffmpeg}/lib
        cmp mixed.log ${own}/all.mkv/log

        # The version of Tizen 7: the TV has the first place, and the private FFmpeg stays closed.
        mkdir same
        for name in avutil.so.56 avcodec.so.58 avformat.so.58; do ln -s ${ffmpeg}/lib/libatl_ffmpeg.so same/lib$name; done
        tv_libraries trap 0 0 0
        mv trap/libavutil.so.56 trap/libatl_ffmpeg.so
        run same -E LD_LIBRARY_PATH=$PWD/same:$PWD/trap
        ! grep -q 'the private FFmpeg' same.err || exit 1
        cmp same.log ${own}/all.mkv/log

        echo "only the version of Tizen 7 has the place before the private FFmpeg" >> result
        cp result $out
      '';
}
