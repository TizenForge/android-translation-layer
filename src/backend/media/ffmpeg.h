#pragma once

// The handles of dlopen. The private FFmpeg is one library, so it has the same handle in each field.
struct Ffmpeg {
	void *avutil;
	void *avcodec;
	void *avformat;
};

// Gives the FFmpeg of the TV if it has the version of the headers, or else the private FFmpeg of ATL. NULL if none opens.
const Ffmpeg *ffmpeg();
