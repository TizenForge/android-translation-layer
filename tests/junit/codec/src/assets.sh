ffmpeg -loglevel error -f lavfi -i sine=frequency=440:sample_rate=44100:duration=1 -ac 2 -c:a aac -b:a 128k -f adts clip.aac
ffmpeg -nostdin -loglevel error -f lavfi -i testsrc=size=320x240:rate=30:duration=1 -c:v libx264 -pix_fmt yuv420p -bf 3 -x264-params b-pyramid=normal:b-adapt=0:threads=1 reordered.mp4
