set -e
video=(-f lavfi -i testsrc2=size=1280x720:rate=24000/1001:duration=4)
chord=(-f lavfi -i "aevalsrc=0.2*sin(2*PI*262*t)|0.2*sin(2*PI*330*t):s=48000:d=4")
h264=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -g 24)
hdr=(-vf "format=yuv420p10le,setparams=color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc:range=tv" -pix_fmt yuv420p10le -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -color_range tv -g 24)
sound() {
  ffmpeg -nostdin -loglevel error "${video[@]}" "${chord[@]}" "${h264[@]}" -strict -2 "${@:2}" "$1.mkv"
}
sound dts -af "pan=5.1(side)|c0=c0|c1=c1|c2=c0|c3=c1|c4=c0|c5=c1" -c:a dca -b:a 768k
sound truehd -af "pan=5.1(side)|c0=c0|c1=c1|c2=c0|c3=c1|c4=c0|c5=c1" -c:a truehd
sound flac -c:a flac -sample_fmt s16
sound alac -c:a alac
sound vorbis -c:a libvorbis
sound opus -c:a libopus
sound aac -c:a aac
sound aac51 -af "pan=5.1|c0=c0|c1=c1|c2=c0|c3=c1|c4=c0|c5=c1" -c:a aac -b:a 384k
sound ac3 -c:a ac3
sound eac3 -c:a eac3
hevc=(-vf format=yuv420p -c:v libx265 -preset ultrafast -x265-params log-level=error -g 24)
ffmpeg -nostdin -loglevel error "${video[@]}" "${chord[@]}" "${hevc[@]}" -c:a aac hevc-aac.mkv
ffmpeg -nostdin -loglevel error "${video[@]}" "${chord[@]}" "${hevc[@]}" -c:a eac3 hevc-eac3.mkv
ffmpeg -nostdin -loglevel error -f lavfi -i testsrc2=size=1280x720:rate=25:duration=4 "${h264[@]}" pal.mkv
ffmpeg -nostdin -loglevel error "${video[@]}" "${hdr[@]}" -c:v libvpx-vp9 -profile:v 2 -b:v 2M -deadline realtime -cpu-used 8 hdr-vp9.webm
ffmpeg -nostdin -loglevel error "${video[@]}" "${hdr[@]}" -c:v libsvtav1 -preset 12 -b:v 2M -svtav1-params color-primaries=9:transfer-characteristics=16:matrix-coefficients=9 hdr-av1.mkv
ffmpeg -nostdin -loglevel error -f lavfi -i testsrc2=size=1920x1080:rate=60:duration=4 "${chord[@]}" -af "pan=5.1|c0=c0|c1=c1|c2=c0|c3=c1|c4=c0|c5=c1" -c:a aac -b:a 384k -c:v libvpx-vp9 -pix_fmt yuv420p -b:v 4M -deadline realtime -cpu-used 8 -g 60 vp9-aac.mkv
