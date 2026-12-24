#include "media/ffmpeg.h"

#include <dlfcn.h>

#include "backend.h"

#ifndef ATLTV_FFMPEG_DIR
extern "C" {
#include <libavcodec/version.h>
#include <libavformat/version.h>
#include <libavutil/version.h>
}
#endif

namespace {

#ifdef ATLTV_FFMPEG_DIR

bool load(Ffmpeg &libraries)
{
	libraries.avutil = dlopen(ATLTV_FFMPEG_DIR "/libavutil.so", RTLD_NOW);
	libraries.avcodec = dlopen(ATLTV_FFMPEG_DIR "/libavcodec.so", RTLD_NOW);
	libraries.avformat = dlopen(ATLTV_FFMPEG_DIR "/libavformat.so", RTLD_NOW);
	if (libraries.avutil && libraries.avcodec && libraries.avformat)
		return true;
	LOG("media: no FFmpeg, %s", dlerror());
	return false;
}

#else

// The structures of FFmpeg can change in each version, so only the exact version of the headers is usable.
void *open_version(const char *file, const char *function, unsigned wanted)
{
	void *library = dlopen(file, RTLD_NOW);
	if (!library)
		return nullptr;
	auto version = reinterpret_cast<unsigned (*)()>(dlsym(library, function));
	unsigned found = version ? version() : 0;
	if (found == wanted)
		return library;
	LOG("media: %s of the TV has version %u.%u.%u", file, found >> 16, found >> 8 & 255, found & 255);
	dlclose(library);
	return nullptr;
}

#define TEXT_(x) #x
#define TEXT(x) TEXT_(x)
#define OPEN(name, NAME) open_version("lib" #name ".so." TEXT(NAME##_VERSION_MAJOR), #name "_version", NAME##_VERSION_INT)

bool load(Ffmpeg &libraries)
{
	libraries.avutil = OPEN(avutil, LIBAVUTIL);
	libraries.avcodec = libraries.avutil ? OPEN(avcodec, LIBAVCODEC) : nullptr;
	libraries.avformat = libraries.avcodec ? OPEN(avformat, LIBAVFORMAT) : nullptr;
	if (libraries.avformat)
		return true;
	void *own = dlopen("libatl_ffmpeg.so", RTLD_NOW);
	LOG("media: the private FFmpeg%s%s", own ? "" : " does not open: ", own ? "" : dlerror());
	libraries = {own, own, own};
	return own;
}

#endif

}

const Ffmpeg *ffmpeg()
{
	static Ffmpeg libraries;
	static bool ok = load(libraries);
	return ok ? &libraries : nullptr;
}
