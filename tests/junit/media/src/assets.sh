set -eu
enc="-c:v libx264 -pix_fmt yuv420p -g 5 -keyint_min 5 -sc_threshold 0 -bf 0 -threads 1"
ff() { ffmpeg -nostdin -loglevel error -y "$@"; }
ff -f lavfi -i "color=c=red:s=640x360:r=10:d=1" -f lavfi -i "color=c=blue:s=640x360:r=10:d=1" \
  -filter_complex "[0][1]concat=n=2:v=1" $enc two.mp4
ff -f lavfi -i "color=c=cyan:s=640x360:r=10:d=1" $enc one.mp4
ff -f lavfi -i "color=c=lime:s=320x240:r=10:d=1" $enc rot0.mp4
ff -display_rotation 90 -i rot0.mp4 -c copy rot.mp4
rm rot0.mp4
ff -f lavfi -i "color=c=magenta:s=64x48:d=1" -frames:v 1 cover.png
ff -f lavfi -i "color=c=yellow:s=320x240:r=10:d=1" -i cover.png -map 0 -map 1 -c:v:0 libx264 -pix_fmt:v:0 yuv420p -g 5 -bf 0 -threads 1 -c:v:1 png -disposition:v:1 attached_pic art.mp4
rm cover.png
ff -f lavfi -i "sine=frequency=440:sample_rate=44100:duration=1" -c:a aac audio.m4a
echo "this is not a media file" > bad.mp4
seg() { echo "-f lavfi -i color=c=$1:s=320x240:r=10:d=0.5"; }
in=""; for c in red lime blue white yellow cyan magenta black; do in="$in $(seg $c)"; done
ff $in -filter_complex "concat=n=8:v=1" $enc eight.mp4
ff $in -filter_complex "[5]noise=alls=40:allf=t[n];[0][1][2][3][4][n][6][7]concat=n=8:v=1" $enc eightn.mp4
