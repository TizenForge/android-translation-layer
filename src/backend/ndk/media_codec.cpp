#include "backend.h"
#include "ndk/media_format.h"

/* The NDK MediaCodec of libmediandk, for apps that decode in native code (VLC). An AMediaCodec is an atltv_ndk_codec of
   the Rust crate, and the exports stay here because the link hides the symbols of the crate. */

struct AMediaCodecBufferInfo {
	int32_t offset, size;
	int64_t presentationTimeUs;
	uint32_t flags;
};

constexpr uint32_t ndk_flag_end_of_stream = 4;

EXPORT atltv_ndk_codec *AMediaCodec_createCodecByName(const char *name)
{
	return atltv_ndk_codec_new(name);
}

EXPORT int AMediaCodec_configure(atltv_ndk_codec *codec, AMediaFormat *format, void *, void *, uint32_t)
{
	auto get = [&](const char *key, int32_t fallback) {
		AMediaFormat_getInt32(format, key, &fallback);
		return fallback;
	};
	atltv_ndk_codec_configure(codec, get("width", 1920), get("height", 1080), get("frame-rate", 30));
	return 0;
}

EXPORT int AMediaCodec_start(atltv_ndk_codec *codec)
{
	atltv_ndk_codec_start(codec);
	return 0;
}

EXPORT int AMediaCodec_stop(atltv_ndk_codec *codec)
{
	atltv_ndk_codec_stop(codec);
	return 0;
}

EXPORT int AMediaCodec_setOutputSurface(atltv_ndk_codec *, void *) { return 0; }

EXPORT int AMediaCodec_delete(atltv_ndk_codec *codec)
{
	atltv_ndk_codec_delete(codec);
	return 0;
}

EXPORT ssize_t AMediaCodec_dequeueInputBuffer(atltv_ndk_codec *codec, int64_t timeout_us) { return atltv_ndk_codec_dequeue_input(codec, timeout_us); }

EXPORT uint8_t *AMediaCodec_getInputBuffer(atltv_ndk_codec *codec, size_t, size_t *size) { return atltv_ndk_codec_input(codec, size); }

EXPORT int AMediaCodec_queueInputBuffer(atltv_ndk_codec *codec, size_t, long offset, size_t size, uint64_t pts_us, uint32_t flags)
{
	atltv_ndk_codec_queue_input(codec, (size_t)offset, size, (int64_t)pts_us, flags);
	return 0;
}

EXPORT ssize_t AMediaCodec_dequeueOutputBuffer(atltv_ndk_codec *codec, AMediaCodecBufferInfo *info, int64_t timeout_us)
{
	int64_t pts_us = 0;
	bool eos = false;
	long index = atltv_ndk_codec_dequeue_output(codec, &pts_us, &eos, timeout_us);
	if (index >= 0)
		*info = {0, eos ? 0 : 1, pts_us, eos ? ndk_flag_end_of_stream : 0};
	return index;
}

EXPORT AMediaFormat *AMediaCodec_getOutputFormat(atltv_ndk_codec *codec)
{
	int width = 0, height = 0;
	atltv_ndk_codec_size(codec, &width, &height);
	auto format = AMediaFormat_new();
	AMediaFormat_setInt32(format, "width", width);
	AMediaFormat_setInt32(format, "height", height);
	AMediaFormat_setInt32(format, "stride", width);
	AMediaFormat_setInt32(format, "slice-height", height);
	AMediaFormat_setInt32(format, "color-format", 0x7f000789);
	AMediaFormat_setString(format, "mime", "video/raw");
	return format;
}

EXPORT uint8_t *AMediaCodec_getOutputBuffer(atltv_ndk_codec *codec, size_t, size_t *size)
{
	return atltv_ndk_codec_output(codec, size);
}

EXPORT int AMediaCodec_releaseOutputBuffer(atltv_ndk_codec *codec, size_t index, bool render)
{
	atltv_ndk_codec_release_output(codec, index, render, 0);
	return 0;
}

EXPORT int AMediaCodec_releaseOutputBufferAtTime(atltv_ndk_codec *codec, size_t index, int64_t time_ns)
{
	atltv_ndk_codec_release_output(codec, index, true, time_ns);
	return 0;
}

EXPORT int AMediaCodec_flush(atltv_ndk_codec *codec)
{
	atltv_ndk_codec_flush(codec);
	return 0;
}
