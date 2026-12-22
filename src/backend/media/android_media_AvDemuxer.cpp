#include "backend.h"

#include <dlfcn.h>
#include <jni.h>

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/display.h>
#include <libavutil/mastering_display_metadata.h>
}

#ifndef ATLTV_FFMPEG_DIR
// The values come from av_packet_alloc and avformat_new_stream in the libraries of the S90C.
static_assert(sizeof(AVPacket) == 0x50 && offsetof(AVStream, side_data) == 0xa0 && offsetof(AVStream, codecpar) == 0xb8);
static_assert(sizeof(AVCodecParameters) == 0x88);
#endif

namespace {

#define DEMUX_FUNCTIONS(X)                 \
	X(avformat, avformat_version)            \
	X(avformat, avformat_alloc_context)      \
	X(avformat, avformat_open_input)         \
	X(avformat, avformat_find_stream_info)   \
	X(avformat, avformat_close_input)        \
	X(avformat, av_read_frame)               \
	X(avformat, av_seek_frame)               \
	X(avformat, avio_alloc_context)          \
	X(avformat, avio_context_free)           \
	X(avcodec, av_packet_alloc)              \
	X(avcodec, av_packet_free)               \
	X(avcodec, av_packet_unref)              \
	X(avutil, av_malloc)                     \
	X(avutil, av_freep)                      \
	X(avutil, av_dict_get)                   \
	X(avutil, av_display_rotation_get)       \
	X(avutil, av_log_set_level)              \
	X(avutil, av_rescale_q)

struct Api {
#define X(lib, name) decltype(&::name) name;
	DEMUX_FUNCTIONS(X)
#undef X
};

#define TEXT_(x) #x
#define TEXT(x) TEXT_(x)

// The structures of FFmpeg change with the major version, so only the version of the headers is usable.
bool load(Api &av)
{
#ifdef ATLTV_FFMPEG_DIR
	void *avutil = dlopen(ATLTV_FFMPEG_DIR "/libavutil.so", RTLD_NOW);
	void *avcodec = dlopen(ATLTV_FFMPEG_DIR "/libavcodec.so", RTLD_NOW);
	void *avformat = dlopen(ATLTV_FFMPEG_DIR "/libavformat.so", RTLD_NOW);
#else
	void *avutil = dlopen("libavutil.so." TEXT(LIBAVUTIL_VERSION_MAJOR), RTLD_NOW);
	void *avcodec = dlopen("libavcodec.so." TEXT(LIBAVCODEC_VERSION_MAJOR), RTLD_NOW);
	void *avformat = dlopen("libavformat.so." TEXT(LIBAVFORMAT_VERSION_MAJOR), RTLD_NOW);
#endif
	if (!avutil || !avcodec || !avformat) {
		LOG("media: no FFmpeg demuxer, %s", dlerror());
		return false;
	}
#define X(lib, name)                                                    \
	av.name = reinterpret_cast<decltype(av.name)>(dlsym(lib, #name));     \
	if (!av.name) {                                                       \
		LOG("media: no FFmpeg demuxer, " #name " is absent");               \
		return false;                                                       \
	}
	DEMUX_FUNCTIONS(X)
#undef X
	if (av.avformat_version() >> 16 != LIBAVFORMAT_VERSION_MAJOR)
		return false;
	av.av_log_set_level(AV_LOG_ERROR);
	return true;
}

const Api *api()
{
	static Api av;
	static bool ok = load(av);
	return ok ? &av : nullptr;
}

const int SEEK_PREVIOUS = 0;
const int SEEK_NEXT = 1;
const int SEEK_CLOSEST = 2;
const int IO_SIZE = 64 << 10;
const AVRational MICROSECONDS = {1, 1000000};

typedef std::vector<uint8_t> Bytes;

struct Track {
	AVStream *stream = nullptr;
	const char *mime = nullptr;
	std::vector<Bytes> csd;
	int nal_length = 0;
	bool adts = false;
	int pcm_bytes = 0;
	int pcm_encoding = 0;
	bool big_endian = false;
	bool selected = false;
	bool wait_for_sync = false;
	int64_t next_us = 0;
	int64_t last_dts = AV_NOPTS_VALUE;
	int64_t skip_until = AV_NOPTS_VALUE;
};

struct Demuxer {
	const Api *av;
	JNIEnv *env = nullptr;
	jobject source = nullptr;
	jmethodID read = nullptr;
	jbyteArray buffer = nullptr;
	int64_t length = -1;
	int64_t position = 0;
	bool io_failed = false;
	AVFormatContext *format = nullptr;
	AVIOContext *io = nullptr;
	AVPacket *packet = nullptr;
	std::vector<Track> tracks;
	std::vector<int> track_of_stream;
	int64_t start_us = 0;
	bool started = false;
	bool ended = false;

	int current = -1;
	int64_t time_us = 0;
	bool sync = false;
	Bytes sample;
};

int io_read(void *opaque, uint8_t *data, int size)
{
	Demuxer *d = static_cast<Demuxer *>(opaque);
	size = std::min(size, IO_SIZE);
	if (d->length >= 0)
		size = std::min<int64_t>(size, d->length - d->position);
	if (size <= 0)
		return AVERROR_EOF;
	jint n = d->env->CallIntMethod(d->source, d->read, (jlong)d->position, d->buffer, 0, (jint)size);
	if (d->env->ExceptionCheck()) {
		d->env->ExceptionClear();
		n = -2;
	}
	if (n == 0 || n == -1)
		return AVERROR_EOF;
	if (n < 0 || n > size) {
		d->io_failed = true;
		return AVERROR(EIO);
	}
	d->env->GetByteArrayRegion(d->buffer, 0, n, reinterpret_cast<jbyte *>(data));
	d->position += n;
	return n;
}

int64_t io_seek(void *opaque, int64_t to, int whence)
{
	Demuxer *d = static_cast<Demuxer *>(opaque);
	if (whence & AVSEEK_SIZE)
		return d->length >= 0 ? d->length : AVERROR(ENOSYS);
	whence &= ~AVSEEK_FORCE;
	if (whence == SEEK_CUR)
		to += d->position;
	else if (whence == SEEK_END && d->length >= 0)
		to += d->length;
	else if (whence != SEEK_SET)
		return AVERROR(EINVAL);
	if (to < 0)
		return AVERROR(EINVAL);
	return d->position = to;
}

void append_nal(Bytes &out, const uint8_t *data, size_t size)
{
	static const uint8_t start[] = {0, 0, 0, 1};
	out.insert(out.end(), start, start + 4);
	out.insert(out.end(), data, data + size);
}

struct Reader {
	const uint8_t *data;
	size_t size;
	size_t at;
	bool ok = true;

	Reader(const uint8_t *data, size_t size, size_t at) : data(data), size(size), at(at) {}

	int u8()
	{
		if (at >= size) {
			ok = false;
			return 0;
		}
		return data[at++];
	}
	int u16()
	{
		int high = u8();
		return high << 8 | u8();
	}
	void nal(Bytes &out)
	{
		size_t n = u16();
		if (!ok || size - at < n) {
			ok = false;
			return;
		}
		append_nal(out, data + at, n);
		at += n;
	}
};

// Calls f(data, size) for each unit between the start codes.
template <typename F>
void each_nal(const uint8_t *data, size_t size, F f)
{
	size_t begin = 0;
	bool open = false;
	for (size_t i = 0; i + 3 <= size;) {
		if (data[i] || data[i + 1] || data[i + 2] != 1) {
			i++;
			continue;
		}
		size_t end = i;
		while (end > begin && !data[end - 1])
			end--;
		if (open && end > begin)
			f(data + begin, end - begin);
		i += 3;
		begin = i;
		open = true;
	}
	if (open && size > begin)
		f(data + begin, size - begin);
}

void avc_config(Track &t, const uint8_t *data, size_t size)
{
	Bytes sps, pps;
	if (size >= 7 && data[0] == 1) {
		Reader r(data, size, 4);
		t.nal_length = (r.u8() & 3) + 1;
		for (int n = r.u8() & 0x1f; n > 0 && r.ok; n--)
			r.nal(sps);
		for (int n = r.u8(); n > 0 && r.ok; n--)
			r.nal(pps);
	} else {
		each_nal(data, size, [&](const uint8_t *nal, size_t n) {
			int type = nal[0] & 0x1f;
			if (type == 7)
				append_nal(sps, nal, n);
			else if (type == 8)
				append_nal(pps, nal, n);
		});
	}
	if (!sps.empty() && !pps.empty())
		t.csd = {sps, pps};
}

void hevc_config(Track &t, const uint8_t *data, size_t size)
{
	Bytes sets;
	if (size >= 23 && data[0] == 1) {
		Reader r(data, size, 21);
		t.nal_length = (r.u8() & 3) + 1;
		for (int arrays = r.u8(); arrays > 0 && r.ok; arrays--) {
			r.u8();
			for (int n = r.u16(); n > 0 && r.ok; n--)
				r.nal(sets);
		}
	} else {
		each_nal(data, size, [&](const uint8_t *nal, size_t n) {
			int type = nal[0] >> 1 & 0x3f;
			if (type >= 32 && type <= 34)
				append_nal(sets, nal, n);
		});
	}
	if (!sets.empty())
		t.csd = {sets};
}

// Splits the three headers, with Xiph lacing or with sizes of 16 bits. MediaCodec gets the first and the last one.
void vorbis_config(Track &t, const uint8_t *data, size_t size)
{
	size_t first = 0, second = 0, at = 0;
	if (size > 2 && data[0] == 2) {
		at = 1;
		for (size_t *n : {&first, &second}) {
			while (at < size && data[at] == 255) {
				*n += 255;
				at++;
			}
			if (at >= size)
				return;
			*n += data[at++];
		}
		if (size - at < first || size - at - first < second)
			return;
		t.csd = {Bytes(data + at, data + at + first), Bytes(data + at + first + second, data + size)};
	} else if (size > 6 && data[0] == 0) {
		first = data[0] << 8 | data[1];
		if (size < first + 4)
			return;
		second = data[first + 2] << 8 | data[first + 3];
		size_t third = 2 + first + 2 + second;
		if (size < third + 2)
			return;
		t.csd = {Bytes(data + 2, data + 2 + first), Bytes(data + third + 2, data + size)};
	}
}

Bytes nanoseconds(int64_t value)
{
	const uint8_t *p = reinterpret_cast<const uint8_t *>(&value);
	return Bytes(p, p + sizeof(value));
}

void opus_config(Track &t, const uint8_t *data, size_t size)
{
	if (size < 19)
		return;
	int64_t skip = data[10] | data[11] << 8;
	int64_t roll = 80000000;
	t.csd = {Bytes(data, data + size), nanoseconds(skip * 1000000000 / 48000), nanoseconds(roll)};
}

void flac_config(Track &t, const uint8_t *data, size_t size)
{
	if (size < 34)
		return;
	if (size >= 42 && !memcmp(data, "fLaC", 4)) {
		t.csd = {Bytes(data, data + size)};
		return;
	}
	static const uint8_t head[] = {'f', 'L', 'a', 'C', 0x80, 0, 0, 34};
	Bytes out(head, head + sizeof(head));
	out.insert(out.end(), data, data + 34);
	t.csd = {out};
}

void pcm(Track &t, int bytes, int encoding, bool big_endian = false)
{
	t.mime = "audio/raw";
	t.pcm_bytes = bytes;
	t.pcm_encoding = encoding;
	t.big_endian = big_endian;
}

// Sets the MIME type and the codec data that MediaExtractor of Android gives for the codec.
bool describe(Track &t)
{
	const int ENCODING_16 = 2, ENCODING_FLOAT = 4;
	const AVCodecParameters *par = t.stream->codecpar;
	const uint8_t *data = par->extradata;
	size_t size = data ? par->extradata_size : 0;
	bool whole = false;
	switch (par->codec_id) {
	case AV_CODEC_ID_H264:
		t.mime = "video/avc";
		avc_config(t, data, size);
		break;
	case AV_CODEC_ID_HEVC:
		t.mime = "video/hevc";
		hevc_config(t, data, size);
		break;
	case AV_CODEC_ID_VP8:
		t.mime = "video/x-vnd.on2.vp8";
		break;
	case AV_CODEC_ID_VP9:
		t.mime = "video/x-vnd.on2.vp9";
		break;
	case AV_CODEC_ID_AV1:
		t.mime = "video/av01";
		whole = true;
		break;
	case AV_CODEC_ID_MPEG4:
		t.mime = "video/mp4v-es";
		whole = true;
		break;
	case AV_CODEC_ID_H263:
		t.mime = "video/3gpp";
		break;
	case AV_CODEC_ID_MPEG1VIDEO:
	case AV_CODEC_ID_MPEG2VIDEO:
		t.mime = "video/mpeg2";
		whole = true;
		break;
	case AV_CODEC_ID_AAC:
		t.mime = "audio/mp4a-latm";
		whole = true;
		t.adts = size == 0;
		break;
	case AV_CODEC_ID_MP3:
		t.mime = "audio/mpeg";
		break;
	case AV_CODEC_ID_MP2:
		t.mime = "audio/mpeg-L2";
		break;
	case AV_CODEC_ID_AC3:
		t.mime = "audio/ac3";
		break;
	case AV_CODEC_ID_EAC3:
		t.mime = "audio/eac3";
		break;
#if LIBAVCODEC_VERSION_MAJOR >= 61
	case AV_CODEC_ID_AC4:
		t.mime = "audio/ac4";
		break;
#endif
	case AV_CODEC_ID_DTS:
		t.mime = "audio/vnd.dts";
		break;
	case AV_CODEC_ID_TRUEHD:
		t.mime = "audio/true-hd";
		break;
	case AV_CODEC_ID_AMR_NB:
		t.mime = "audio/3gpp";
		break;
	case AV_CODEC_ID_AMR_WB:
		t.mime = "audio/amr-wb";
		break;
	case AV_CODEC_ID_VORBIS:
		t.mime = "audio/vorbis";
		vorbis_config(t, data, size);
		break;
	case AV_CODEC_ID_OPUS:
		t.mime = "audio/opus";
		opus_config(t, data, size);
		break;
	case AV_CODEC_ID_FLAC:
		t.mime = "audio/flac";
		flac_config(t, data, size);
		break;
	case AV_CODEC_ID_ALAC:
		t.mime = "audio/alac";
		if (size >= 36)
			t.csd = {Bytes(data + 12, data + size)};
		break;
	case AV_CODEC_ID_PCM_ALAW:
		t.mime = "audio/g711-alaw";
		break;
	case AV_CODEC_ID_PCM_MULAW:
		t.mime = "audio/g711-mlaw";
		break;
	case AV_CODEC_ID_PCM_U8:
		pcm(t, 1, ENCODING_16);
		break;
	case AV_CODEC_ID_PCM_S16LE:
		pcm(t, 2, ENCODING_16);
		break;
	case AV_CODEC_ID_PCM_S16BE:
		pcm(t, 2, ENCODING_16, true);
		break;
	case AV_CODEC_ID_PCM_S24LE:
		pcm(t, 3, ENCODING_16);
		break;
	case AV_CODEC_ID_PCM_S32LE:
		pcm(t, 4, ENCODING_16);
		break;
	case AV_CODEC_ID_PCM_F32LE:
		pcm(t, 4, ENCODING_FLOAT);
		break;
	case AV_CODEC_ID_MOV_TEXT:
		t.mime = "text/3gpp-tt";
		break;
	default:
		LOG("media: no MIME type for codec %d", (int)par->codec_id);
		return false;
	}
	if (whole && size)
		t.csd = {Bytes(data, data + size)};
	return true;
}

size_t adts_header(const uint8_t *data, size_t size)
{
	if (size < 9 || data[0] != 0xff || (data[1] & 0xf6) != 0xf0)
		return 0;
	return data[1] & 1 ? 7 : 9;
}

// Copies the packet with start codes in place of the lengths, without an ADTS header, and with PCM of 16 bits.
void take_sample(Demuxer *d, Track &t)
{
	const uint8_t *data = d->packet->data;
	size_t size = d->packet->size;
	Bytes &out = d->sample;
	out.clear();
	if (t.nal_length) {
		for (size_t at = 0; at + t.nal_length <= size;) {
			size_t n = 0;
			for (int i = 0; i < t.nal_length; i++)
				n = n << 8 | data[at + i];
			at += t.nal_length;
			n = std::min(n, size - at);
			append_nal(out, data + at, n);
			at += n;
		}
	} else if (t.pcm_bytes == 1) {
		for (size_t i = 0; i < size; i++) {
			out.push_back(0);
			out.push_back(data[i] ^ 0x80);
		}
	} else if (t.pcm_bytes > 2 && t.pcm_encoding == 2) {
		for (size_t i = t.pcm_bytes; i <= size; i += t.pcm_bytes)
			out.insert(out.end(), data + i - 2, data + i);
	} else {
		size_t skip = t.adts ? adts_header(data, size) : 0;
		out.assign(data + skip, data + size);
	}
}

int64_t to_us(Demuxer *d, const Track &t, int64_t ts)
{
	return d->av->av_rescale_q(ts, t.stream->time_base, MICROSECONDS) - d->start_us;
}

// Reads the next packet of a selected track into the current sample.
bool next_sample(Demuxer *d)
{
	d->current = -1;
	d->started = true;
	while (!d->ended) {
		d->av->av_packet_unref(d->packet);
		if (d->av->av_read_frame(d->format, d->packet) < 0) {
			d->ended = true;
			break;
		}
		size_t stream = d->packet->stream_index;
		int index = stream < d->track_of_stream.size() ? d->track_of_stream[stream] : -1;
		if (index < 0)
			continue;
		Track &t = d->tracks[index];
		bool sync = d->packet->flags & AV_PKT_FLAG_KEY;
		if (!t.selected || d->packet->size <= 0)
			continue;
		if (t.wait_for_sync && !sync)
			continue;
		t.wait_for_sync = false;
		int64_t dts = d->packet->dts;
		if (t.skip_until != AV_NOPTS_VALUE) {
			if (dts != AV_NOPTS_VALUE && dts <= t.skip_until)
				continue;
			t.skip_until = AV_NOPTS_VALUE;
		}
		t.last_dts = dts;
		int64_t pts = d->packet->pts != AV_NOPTS_VALUE ? d->packet->pts : dts;
		d->time_us = pts != AV_NOPTS_VALUE ? to_us(d, t, pts) : t.next_us;
		t.next_us = d->time_us + d->av->av_rescale_q(d->packet->duration, t.stream->time_base, MICROSECONDS);
		d->sync = sync;
		take_sample(d, t);
		d->current = index;
		return true;
	}
	return false;
}

void prepare(Demuxer *d)
{
	if (!d->started)
		next_sample(d);
}

bool seek_file(Demuxer *d, const Track &t, int64_t us, int flags)
{
	int64_t ts = d->av->av_rescale_q(us + d->start_us, MICROSECONDS, t.stream->time_base);
	if (d->av->av_seek_frame(d->format, t.stream->index, ts, flags) < 0)
		return false;
	d->ended = false;
	for (Track &track : d->tracks) {
		track.wait_for_sync = track.stream->codecpar->codec_type == AVMEDIA_TYPE_VIDEO;
		track.skip_until = track.last_dts = AV_NOPTS_VALUE;
		track.next_us = us;
	}
	return true;
}

// Reads the first sample of the track after a seek. The caller seeks again afterwards when it uses the result.
bool probe_seek(Demuxer *d, int index, int64_t us, int flags, int64_t &found)
{
	if (!seek_file(d, d->tracks[index], us, flags))
		return false;
	while (next_sample(d)) {
		if (d->current == index) {
			found = d->time_us;
			return true;
		}
	}
	return false;
}

void seek(Demuxer *d, int64_t us, int mode)
{
	int index = -1;
	for (size_t i = 0; i < d->tracks.size(); i++) {
		if (!d->tracks[i].selected)
			continue;
		bool video = d->tracks[i].stream->codecpar->codec_type == AVMEDIA_TYPE_VIDEO;
		if (index < 0 || video) {
			index = i;
			if (video)
				break;
		}
	}
	if (index < 0)
		return;
	us = std::max<int64_t>(us, 0);
	const Track &t = d->tracks[index];
	int64_t before = 0, after = 0;
	int64_t target = us;
	bool has_before = probe_seek(d, index, target, AVSEEK_FLAG_BACKWARD, before);
	// The index has decoding times, so the first sample can have a later presentation time than the target.
	for (int i = 0; i < 3 && mode != SEEK_NEXT && has_before && before > us && target > 0; i++) {
		target = std::max<int64_t>(target - 500000 * (i + 1), 0);
		has_before = probe_seek(d, index, target, AVSEEK_FLAG_BACKWARD, before);
	}
	if (mode != SEEK_PREVIOUS && !(has_before && before >= us)) {
		bool has_after = probe_seek(d, index, us, 0, after);
		if (has_after && (mode == SEEK_NEXT || !has_before || after - us < us - before)) {
			seek_file(d, t, us, 0);
			next_sample(d);
			return;
		}
		if (mode == SEEK_NEXT) {
			d->ended = true;
			d->current = -1;
			return;
		}
	}
	if (!seek_file(d, t, target, AVSEEK_FLAG_BACKWARD) && !seek_file(d, t, 0, AVSEEK_FLAG_BACKWARD))
		return;
	next_sample(d);
}

void close_demuxer(JNIEnv *env, Demuxer *d)
{
	d->env = env;
	if (d->packet)
		d->av->av_packet_free(&d->packet);
	if (d->format)
		d->av->avformat_close_input(&d->format);
	if (d->io) {
		d->av->av_freep(&d->io->buffer);
		d->av->avio_context_free(&d->io);
	}
	if (d->source)
		env->DeleteGlobalRef(d->source);
	if (d->buffer)
		env->DeleteGlobalRef(d->buffer);
	delete d;
}

int channel_count(const AVCodecParameters *par)
{
#if LIBAVCODEC_VERSION_MAJOR >= 60
	return par->ch_layout.nb_channels;
#else
	return par->channels;
#endif
}

// The side data of a stream, or null if it is absent or shorter than T.
template <typename T>
const T *side_data(const AVStream *st, AVPacketSideDataType type, size_t size = sizeof(T))
{
#if LIBAVCODEC_VERSION_MAJOR >= 61
	const AVPacketSideData *side = st->codecpar->coded_side_data;
	int count = st->codecpar->nb_coded_side_data;
#else
	const AVPacketSideData *side = st->side_data;
	int count = st->nb_side_data;
#endif
	for (int i = 0; i < count; i++) {
		if (side[i].type == type && (size_t)side[i].size >= size)
			return reinterpret_cast<const T *>(side[i].data);
	}
	return nullptr;
}

// The static metadata of HDR10 as in MediaFormat.KEY_HDR_STATIC_INFO: a zero byte and 12 little-endian numbers of 16 bits.
Bytes hdr_static_info(const AVStream *st)
{
	const auto *display = side_data<AVMasteringDisplayMetadata>(st, AV_PKT_DATA_MASTERING_DISPLAY_METADATA);
	const auto *light = side_data<AVContentLightMetadata>(st, AV_PKT_DATA_CONTENT_LIGHT_LEVEL);
	if (!display && !light)
		return {};
	Bytes info = {0};
	auto add = [&](double value) {
		uint16_t number = value > 0 ? (uint16_t)std::min(value + 0.5, 65535.0) : 0;
		info.push_back(number & 0xff);
		info.push_back(number >> 8);
	};
	bool primaries = display && display->has_primaries, luminance = display && display->has_luminance;
	for (int i = 0; i < 4; i++) {
		const AVRational *point = !primaries ? nullptr : i < 3 ? display->display_primaries[i] : display->white_point;
		add(point ? av_q2d(point[0]) * 50000 : 0);
		add(point ? av_q2d(point[1]) * 50000 : 0);
	}
	add(luminance ? av_q2d(display->max_luminance) : 0);
	add(luminance ? av_q2d(display->min_luminance) * 10000 : 0);
	add(light ? light->MaxCLL : 0);
	add(light ? light->MaxFALL : 0);
	return info;
}

// AAC in a transport stream has its configuration only in the ADTS header of each frame.
void find_adts_config(Demuxer *d)
{
	bool missing = false;
	for (const Track &t : d->tracks)
		missing |= t.adts;
	if (!missing)
		return;
	for (int i = 0; i < 2000 && missing; i++) {
		d->av->av_packet_unref(d->packet);
		if (d->av->av_read_frame(d->format, d->packet) < 0)
			break;
		size_t stream = d->packet->stream_index;
		int index = stream < d->track_of_stream.size() ? d->track_of_stream[stream] : -1;
		const uint8_t *p = d->packet->data;
		if (index >= 0 && d->tracks[index].adts && d->tracks[index].csd.empty() && adts_header(p, d->packet->size)) {
			int object = (p[2] >> 6) + 1, rate = p[2] >> 2 & 15, channels = (p[2] & 1) << 2 | p[3] >> 6;
			d->tracks[index].csd = {{(uint8_t)(object << 3 | rate >> 1), (uint8_t)(rate << 7 | channels << 3)}};
		}
		missing = false;
		for (const Track &t : d->tracks)
			missing |= t.adts && t.csd.empty();
	}
	d->av->av_packet_unref(d->packet);
	int64_t start = d->format->start_time != AV_NOPTS_VALUE ? d->format->start_time : 0;
	d->av->av_seek_frame(d->format, -1, start, AVSEEK_FLAG_BACKWARD);
}

bool open_demuxer(Demuxer *d)
{
	const Api *av = d->av;
	d->format = av->avformat_alloc_context();
	uint8_t *buffer = static_cast<uint8_t *>(av->av_malloc(IO_SIZE));
	if (!d->format || !buffer)
		return false;
	d->io = av->avio_alloc_context(buffer, IO_SIZE, 0, d, io_read, nullptr, io_seek);
	d->packet = av->av_packet_alloc();
	if (!d->io || !d->packet)
		return false;
	d->format->pb = d->io;
	if (av->avformat_open_input(&d->format, "", nullptr, nullptr) < 0 || d->io_failed)
		return false;
	if (av->avformat_find_stream_info(d->format, nullptr) < 0)
		return false;
	const char *name = d->format->iformat->name;
	if (!strncmp(name, "mpeg", 4) && d->format->start_time != AV_NOPTS_VALUE)
		d->start_us = d->format->start_time;
	for (unsigned i = 0; i < d->format->nb_streams; i++) {
		AVStream *st = d->format->streams[i];
		Track t;
		t.stream = st;
		bool usable = !(st->disposition & AV_DISPOSITION_ATTACHED_PIC) && describe(t);
		d->track_of_stream.push_back(usable ? d->tracks.size() : -1);
		if (usable)
			d->tracks.push_back(t);
		else
			st->discard = AVDISCARD_ALL;
	}
	find_adts_config(d);
	return !d->tracks.empty();
}

Demuxer *enter(JNIEnv *env, jlong handle)
{
	Demuxer *d = reinterpret_cast<Demuxer *>(handle);
	d->env = env;
	return d;
}

}

EXPORT jlong Java_android_media_AvDemuxer_native_1open(JNIEnv *env, jclass, jobject source, jlong length)
{
	const Api *av = api();
	if (!av)
		return 0;
	Demuxer *d = new Demuxer();
	d->av = av;
	d->env = env;
	d->length = length;
	jclass type = env->GetObjectClass(source);
	d->read = env->GetMethodID(type, "readSome", "(J[BII)I");
	env->DeleteLocalRef(type);
	jbyteArray buffer = env->NewByteArray(IO_SIZE);
	d->source = env->NewGlobalRef(source);
	d->buffer = static_cast<jbyteArray>(env->NewGlobalRef(buffer));
	env->DeleteLocalRef(buffer);
	if (!open_demuxer(d)) {
		close_demuxer(env, d);
		return 0;
	}
	return reinterpret_cast<jlong>(d);
}

EXPORT jint Java_android_media_AvDemuxer_native_1count(JNIEnv *, jclass, jlong handle)
{
	return reinterpret_cast<Demuxer *>(handle)->tracks.size();
}

EXPORT jstring Java_android_media_AvDemuxer_native_1mime(JNIEnv *env, jclass, jlong handle, jint index)
{
	return env->NewStringUTF(reinterpret_cast<Demuxer *>(handle)->tracks[index].mime);
}

EXPORT jstring Java_android_media_AvDemuxer_native_1language(JNIEnv *env, jclass, jlong handle, jint index)
{
	Demuxer *d = reinterpret_cast<Demuxer *>(handle);
	const AVDictionaryEntry *e = d->av->av_dict_get(d->tracks[index].stream->metadata, "language", nullptr, 0);
	return e && strlen(e->value) == 3 ? env->NewStringUTF(e->value) : nullptr;
}

static jbyteArray byte_array(JNIEnv *env, const Bytes &bytes)
{
	jbyteArray out = env->NewByteArray(bytes.size());
	env->SetByteArrayRegion(out, 0, bytes.size(), reinterpret_cast<const jbyte *>(bytes.data()));
	return out;
}

EXPORT jbyteArray Java_android_media_AvDemuxer_native_1csd(JNIEnv *env, jclass, jlong handle, jint index, jint number)
{
	const Track &t = reinterpret_cast<Demuxer *>(handle)->tracks[index];
	if ((size_t)number >= t.csd.size())
		return nullptr;
	return byte_array(env, t.csd[number]);
}

EXPORT jbyteArray Java_android_media_AvDemuxer_native_1hdr_1static_1info(JNIEnv *env, jclass, jlong handle, jint index)
{
	Bytes info = hdr_static_info(reinterpret_cast<Demuxer *>(handle)->tracks[index].stream);
	return info.empty() ? nullptr : byte_array(env, info);
}

// The order is the order of the INFO constants in AvDemuxer.java.
EXPORT jlongArray Java_android_media_AvDemuxer_native_1info(JNIEnv *env, jclass, jlong handle, jint index)
{
	Demuxer *d = reinterpret_cast<Demuxer *>(handle);
	const Track &t = d->tracks[index];
	const AVStream *st = t.stream;
	const AVCodecParameters *par = st->codecpar;
	int64_t duration = -1;
	if (st->duration != AV_NOPTS_VALUE && st->duration > 0)
		duration = d->av->av_rescale_q(st->duration, st->time_base, MICROSECONDS);
	else if (d->format->duration != AV_NOPTS_VALUE)
		duration = d->format->duration;
	int64_t rotation = 0;
	if (const int32_t *matrix = side_data<int32_t>(st, AV_PKT_DATA_DISPLAYMATRIX, 9 * sizeof(int32_t))) {
		double angle = d->av->av_display_rotation_get(matrix);
		if (angle == angle)
			rotation = ((int)(angle > 0 ? -angle - 0.5 : -angle + 0.5) % 360 + 360) % 360;
	}
	AVRational rate = st->avg_frame_rate;
	AVRational sar = st->sample_aspect_ratio.num ? st->sample_aspect_ratio : par->sample_aspect_ratio;
	jlong info[] = {
		duration,
		par->codec_type == AVMEDIA_TYPE_VIDEO ? par->width : 0,
		par->codec_type == AVMEDIA_TYPE_VIDEO ? par->height : 0,
		par->codec_type == AVMEDIA_TYPE_AUDIO ? par->sample_rate : 0,
		par->codec_type == AVMEDIA_TYPE_AUDIO ? channel_count(par) : 0,
		rotation,
		rate.num > 0 && rate.den > 0 ? (rate.num + rate.den / 2) / rate.den : 0,
		par->bit_rate,
		t.pcm_encoding,
		t.big_endian,
		sar.num,
		sar.den,
		par->color_range,
		par->color_primaries,
		par->color_trc,
		st->id,
		par->profile,
	};
	const int count = sizeof(info) / sizeof(*info);
	jlongArray out = env->NewLongArray(count);
	env->SetLongArrayRegion(out, 0, count, info);
	return out;
}

EXPORT void Java_android_media_AvDemuxer_native_1select(JNIEnv *env, jclass, jlong handle, jint index, jboolean selected)
{
	Demuxer *d = enter(env, handle);
	Track &t = d->tracks[index];
	if (t.selected == (bool)selected)
		return;
	t.selected = selected;
	if (!d->started)
		return;
	if (!selected) {
		if (d->current == index)
			next_sample(d);
		return;
	}
	// A track that is selected late starts at its beginning, and the other tracks stay where they are.
	std::vector<int64_t> last;
	for (const Track &track : d->tracks)
		last.push_back(track.last_dts);
	if (d->current >= 0 && last[d->current] != AV_NOPTS_VALUE)
		last[d->current]--;
	if (!seek_file(d, t, 0, AVSEEK_FLAG_BACKWARD))
		return;
	for (size_t i = 0; i < last.size(); i++) {
		if ((int)i != index && last[i] != AV_NOPTS_VALUE) {
			d->tracks[i].skip_until = last[i];
			d->tracks[i].wait_for_sync = false;
		}
	}
	next_sample(d);
}

EXPORT void Java_android_media_AvDemuxer_native_1seek(JNIEnv *env, jclass, jlong handle, jlong us, jint mode)
{
	seek(enter(env, handle), us, mode);
}

EXPORT jboolean Java_android_media_AvDemuxer_native_1advance(JNIEnv *env, jclass, jlong handle)
{
	Demuxer *d = enter(env, handle);
	prepare(d);
	return d->current >= 0 && next_sample(d);
}

// Gives the track, the time, the size and the sync flag of the current sample.
EXPORT jint Java_android_media_AvDemuxer_native_1sample(JNIEnv *env, jclass, jlong handle, jlongArray out)
{
	Demuxer *d = enter(env, handle);
	prepare(d);
	if (d->current < 0)
		return -1;
	jlong values[] = {d->time_us, (jlong)d->sample.size(), d->sync};
	env->SetLongArrayRegion(out, 0, 3, values);
	return d->current;
}

EXPORT void Java_android_media_AvDemuxer_native_1copy(JNIEnv *env, jclass, jlong handle, jobject direct, jbyteArray array, jint offset)
{
	const Bytes &sample = reinterpret_cast<Demuxer *>(handle)->sample;
	if (direct)
		memcpy(static_cast<uint8_t *>(env->GetDirectBufferAddress(direct)) + offset, sample.data(), sample.size());
	else
		env->SetByteArrayRegion(array, offset, sample.size(), reinterpret_cast<const jbyte *>(sample.data()));
}

EXPORT void Java_android_media_AvDemuxer_native_1close(JNIEnv *env, jclass, jlong handle)
{
	close_demuxer(env, reinterpret_cast<Demuxer *>(handle));
}
