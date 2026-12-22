#pragma once

#include <dlfcn.h>
#include <elf.h>
#include <link.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "backend.h"

#ifdef ATLTV_FFMPEG_DIR
extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/display.h>
#include <libswscale/swscale.h>
}
#endif

namespace retriever {

enum Option { option_previous_sync, option_next_sync, option_closest_sync, option_closest };

// ARGB pixels, or packed RGB888 pixels that the owner frees.
struct Frame {
	int width = 0;
	int height = 0;
	std::vector<uint32_t> argb;
	const uint8_t *rgb = nullptr;
	std::shared_ptr<void> owner;

	uint32_t pixel(size_t i) const
	{
		return rgb ? 0xff000000u | rgb[3 * i] << 16 | rgb[3 * i + 1] << 8 | rgb[3 * i + 2] : argb[i];
	}
};

struct Info {
	int64_t duration_ms = -1;
	int64_t width = 0;
	int64_t height = 0;
	int64_t rotation = 0;
	bool video = false;
	bool audio = false;
	int64_t frames = 0;
};

struct Source {
	Info info;
	std::mutex mutex;
	virtual ~Source() {}
	virtual bool frame_at(int64_t time_us, int option, Frame &out) = 0;
	virtual bool frame_at_index(int index, Frame &out) = 0;
	virtual std::vector<uint8_t> picture() = 0;
};

int64_t clockwise_rotation(double counterclockwise);
bool swaps_size(int64_t angle);
void write_rotated(const Frame &f, int64_t angle, uint32_t *dst);
std::string fd_path(int fd, int64_t offset, int64_t length);
Source *open_tizen(const char *uri, int fd, int64_t offset, int64_t length);

#ifdef ATLTV_FFMPEG_DIR

#define AV_FUNCTIONS(X)                     \
	X(avformat, avformat_alloc_context)     \
	X(avformat, avformat_open_input)        \
	X(avformat, avformat_find_stream_info)  \
	X(avformat, avformat_close_input)       \
	X(avformat, av_read_frame)              \
	X(avformat, av_seek_frame)              \
	X(avformat, avio_alloc_context)         \
	X(avformat, avio_context_free)          \
	X(avformat, avformat_index_get_entries_count) \
	X(avformat, avformat_index_get_entry)   \
	X(avcodec, avcodec_find_decoder)        \
	X(avcodec, avcodec_alloc_context3)      \
	X(avcodec, avcodec_free_context)        \
	X(avcodec, avcodec_parameters_to_context) \
	X(avcodec, avcodec_open2)               \
	X(avcodec, avcodec_send_packet)         \
	X(avcodec, avcodec_receive_frame)       \
	X(avcodec, avcodec_flush_buffers)       \
	X(avcodec, av_packet_alloc)             \
	X(avcodec, av_packet_free)              \
	X(avcodec, av_packet_unref)             \
	X(avcodec, av_packet_side_data_get)     \
	X(avutil, av_frame_alloc)               \
	X(avutil, av_frame_free)                \
	X(avutil, av_frame_unref)               \
	X(avutil, av_malloc)                    \
	X(avutil, av_freep)                     \
	X(avutil, av_display_rotation_get)      \
	X(avutil, av_log_set_level)             \
	X(avutil, av_rescale)                   \
	X(avutil, av_rescale_q)                 \
	X(swscale, sws_getContext)              \
	X(swscale, sws_scale)                   \
	X(swscale, sws_freeContext)

struct AvApi {
#define X(lib, name) decltype(&::name) name;
	AV_FUNCTIONS(X)
#undef X
};

struct FdIo {
	int fd = -1;
	int64_t offset = 0;
	int64_t length = 0;
	int64_t pos = 0;
};

const AvApi *av_api();
int io_read(void *opaque, uint8_t *buf, int size);
int64_t io_seek(void *opaque, int64_t pos, int whence);
Source *open_ffmpeg(const char *uri, int fd, int64_t offset, int64_t length);

#endif

}
