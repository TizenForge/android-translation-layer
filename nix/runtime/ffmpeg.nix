# The private FFmpeg for a TV whose FFmpeg has another version. It is the version of Tizen 7 with the AVPacket of the TV,
# so the backend uses both through the same headers. One library with few public names cannot mix with the FFmpeg of the TV.
{
  host,
  tv,
  tizen3 ? false,
  ...
}:
let
  inherit (host) lib;
  source = host.ffmpeg_4-headless;
  enable = kind: names: map (name: "--enable-${kind}=${name}") names;
  demuxers = [
    "aac"
    "ac3"
    "aiff"
    "amr"
    "avi"
    "eac3"
    "flac"
    "flv"
    "matroska"
    "mov"
    "mp3"
    "mpegps"
    "mpegts"
    "ogg"
    "wav"
  ];
  parsers = [
    "aac"
    "aac_latm"
    "ac3"
    "av1"
    "flac"
    "h263"
    "h264"
    "hevc"
    "mpeg4video"
    "mpegaudio"
    "mpegvideo"
    "opus"
    "vorbis"
    "vp8"
    "vp9"
  ];
  # The names of SoftAudioPlayer.java and of AudioDecoder of platform. DTS and TrueHD are absent by decision of the owner.
  # Only the video decoders read the picture size, the pixel aspect ratio and the colors of a transport stream.
  decoders = [
    "h264"
    "hevc"
    "aac"
    "ac3"
    "alac"
    "amrnb"
    "amrwb"
    "eac3"
    "flac"
    "mp3float"
    "opus"
    "vorbis"
  ];
in
tv.stdenv.mkDerivation {
  pname = "atl-ffmpeg";
  inherit (source) version src patches;
  postPatch = "patch -s libavcodec/packet.h < ${./tv-ffmpeg-packet.patch}";
  nativeBuildInputs = [ host.perl ];
  depsBuildBuild = [ host.stdenv.cc ];
  configurePlatforms = [ ];
  dontDisableStatic = true;
  dontAddStaticConfigureFlags = true;
  configureFlags = [
    "--enable-cross-compile"
    "--target-os=linux"
    "--arch=arm"
    "--cpu=armv7-a"
    "--cross-prefix=${tv.stdenv.cc.targetPrefix}"
    "--host-cc=cc"
    "--extra-cflags=-mfloat-abi=softfp"
    "--extra-cflags=-mfpu=neon"
    "--extra-cflags=-ffunction-sections"
    "--extra-cflags=-fdata-sections"
    "--enable-neon"
    "--enable-pic"
    "--enable-small"
    "--disable-everything"
    "--disable-autodetect"
    "--enable-pthreads"
    "--disable-iconv"
    "--disable-debug"
    "--disable-doc"
    "--disable-programs"
    "--disable-network"
    "--disable-avdevice"
    "--disable-avfilter"
    "--disable-swscale"
    "--enable-swresample"
    "--enable-bsf=extract_extradata"
  ]
  ++ enable "demuxer" demuxers
  ++ enable "parser" parsers
  ++ enable "decoder" decoders;
  enableParallelBuilding = true;
  postBuild = ''
    names=$(sed '1,/global:/d;/local:/,$d' ${./ffmpeg.map} | tr -d '\n' | tr ';' ' ')
    $CC -shared -o libatl_ffmpeg.so ${lib.optionalString tizen3 "-Wl,-z,lazy -Wl,-rpath,'$ORIGIN' "}-Wl,-soname,libatl_ffmpeg.so -Wl,--version-script=${./ffmpeg.map} -Wl,-Bsymbolic -Wl,--gc-sections \
      -Wl,--no-undefined $(printf ' -Wl,--require-defined=%s' $names) \
      libavformat/libavformat.a libavcodec/libavcodec.a libswresample/libswresample.a libavutil/libavutil.a -lm -lpthread
  '';
  installPhase = ''
    runHook preInstall
    install -Dm755 -t $out/lib libatl_ffmpeg.so
    runHook postInstall
  '';
  postFixup = lib.optionalString (!tizen3) "${host.patchelf}/bin/patchelf --remove-rpath $out/lib/libatl_ffmpeg.so";
  # The headers of the FFmpeg of Tizen 7 and of this library.
  passthru.headers = host.runCommand "tv-ffmpeg-headers" { } ''
    mkdir $out
    cp -r --no-preserve=mode ${source.dev}/include $out/
    patch -s $out/include/libavcodec/packet.h < ${./tv-ffmpeg-packet.patch}
  '';
  meta = {
    homepage = "https://ffmpeg.org";
    license = lib.licenses.lgpl21Plus;
  };
}
