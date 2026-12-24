# Makes the clips of the check ffmpeg. The codecs are the ones of the private FFmpeg.
set -eu
ff() { ffmpeg -nostdin -loglevel error -y "$@"; }
picture="testsrc2=s=320x180:r=25:d=2"
sound="aevalsrc=0.4*sin(2*PI*440*t)|0.3*sin(2*PI*660*t):s=48000:d=2"
avc="-c:v libx264 -pix_fmt yuv420p -g 25 -bf 2 -threads 1"
exact="-fflags +bitexact -flags:v +bitexact -flags:a +bitexact"
ff -f lavfi -i $picture -f lavfi -i "$sound" -map 0:v -map 1:a -map 1:a -map 1:a -map 1:a $avc -c:a:0 libvorbis -c:a:1 flac -c:a:2 libopus -c:a:3 eac3 $exact all.mkv
ff -f lavfi -i $picture -c:v libvpx-vp9 -b:v 300k -threads 1 -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -color_range tv $exact vp9.webm
ff -f lavfi -i $picture -f lavfi -i "$sound" -map 0:v -map 1:a -map 1:a -map 1:a $avc -c:a:0 aac -c:a:1 ac3 -c:a:2 libmp3lame $exact avc.ts
ff -f lavfi -i $picture -c:v libx265 -pix_fmt yuv420p -x265-params log-level=error:keyint=25:pools=none:frame-threads=1 $exact hevc.ts
ff -f lavfi -i "$sound" -c:a libvorbis $exact vorbis.ogg
ff -f lavfi -i "$sound" -c:a libopus $exact opus.ogg
ff -f lavfi -i "$sound" -c:a flac $exact sound.flac
ff -f lavfi -i "$sound" -c:a libmp3lame $exact sound.mp3
ff -f lavfi -i "$sound" -c:a pcm_s24le $exact sound.wav
ff -f lavfi -i $picture -f lavfi -i "$sound" -map 0:v -map 1:a -map 1:a $avc -c:a:0 aac -c:a:1 alac $exact plain.mp4
ff -display_rotation 90 -i plain.mp4 -map 0:v -c copy $exact avc.mp4
mkdir pcm
ff -i all.mkv -map 0:a:0 -f s32le pcm/vorbis
ff -i all.mkv -map 0:a:1 -f s32le pcm/flac
ff -i plain.mp4 -map 0:a:1 -f s32le pcm/alac
