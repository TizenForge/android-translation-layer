#ifdef ATLTV_FFMPEG_DIR
extern "C" {
}
#endif
#include "media/retriever.h"

#ifdef ATLTV_FFMPEG_DIR

namespace retriever {

bool load_av(AvApi &av)
{
	void *avutil = dlopen(ATLTV_FFMPEG_DIR "/libavutil.so", RTLD_NOW);
	void *avcodec = dlopen(ATLTV_FFMPEG_DIR "/libavcodec.so", RTLD_NOW);
	void *avformat = dlopen(ATLTV_FFMPEG_DIR "/libavformat.so", RTLD_NOW);
	void *swscale = dlopen(ATLTV_FFMPEG_DIR "/libswscale.so", RTLD_NOW);
	if (!avutil || !avcodec || !avformat || !swscale)
		return false;
#define X(lib, name)                                                    \
	av.name = reinterpret_cast<decltype(av.name)>(dlsym(lib, #name)); \
	if (!av.name)                                                       \
		return false;
	AV_FUNCTIONS(X)
#undef X
	av.av_log_set_level(AV_LOG_ERROR);
	return true;
}

const AvApi *av_api()
{
	static AvApi av;
	static bool ok = load_av(av);
	return ok ? &av : nullptr;
}

int io_read(void *opaque, uint8_t *buf, int size)
{
	FdIo *io = static_cast<FdIo *>(opaque);
	int64_t left = io->length - io->pos;
	if (left <= 0)
		return AVERROR_EOF;
	ssize_t n = pread(io->fd, buf, std::min<int64_t>(size, left), io->offset + io->pos);
	if (n <= 0)
		return n == 0 ? AVERROR_EOF : AVERROR(errno);
	io->pos += n;
	return n;
}

int64_t io_seek(void *opaque, int64_t pos, int whence)
{
	FdIo *io = static_cast<FdIo *>(opaque);
	if (whence & AVSEEK_SIZE)
		return io->length;
	whence &= ~AVSEEK_FORCE;
	int64_t base = whence == SEEK_SET ? 0 : whence == SEEK_CUR ? io->pos : whence == SEEK_END ? io->length : -1;
	if (base < 0 || pos < -base || pos > INT64_MAX - base)
		return AVERROR(EINVAL);
	int64_t to = base + pos;
	io->pos = to;
	return to;
}

struct FfmpegSource : Source {
	const AvApi *av;
	AVFormatContext *fmt = nullptr;
	AVIOContext *avio = nullptr;
	FdIo io;
	AVCodecContext *codec = nullptr;
	int video = -1;
	std::vector<int64_t> sync;
	std::vector<int64_t> samples;
	int64_t thumbnail = AV_NOPTS_VALUE;

	explicit FfmpegSource(const AvApi *av) : av(av) {}
	~FfmpegSource() override
	{
		if (codec)
			av->avcodec_free_context(&codec);
		if (fmt)
			av->avformat_close_input(&fmt);
		if (avio) {
			av->av_freep(&avio->buffer);
			av->avio_context_free(&avio);
		}
		if (io.fd >= 0)
			close(io.fd);
	}

	// As MPEG4Extractor: the largest of the first 20 sync samples is the thumbnail.
	void index_stream(AVStream *st)
	{
		int count = av->avformat_index_get_entries_count(st);
		size_t best = 0;
		int scanned = 0;
		for (int i = 0; i < count; i++) {
			const AVIndexEntry *e = av->avformat_index_get_entry(st, i);
			if (!e || (e->flags & AVINDEX_DISCARD_FRAME))
				continue;
			samples.push_back(e->timestamp);
			if (!(e->flags & AVINDEX_KEYFRAME))
				continue;
			sync.push_back(e->timestamp);
			if (scanned++ < 20 && (scanned == 1 || (size_t)e->size > best)) {
				best = e->size;
				thumbnail = e->timestamp;
			}
		}
		std::sort(samples.begin(), samples.end());
		std::sort(sync.begin(), sync.end());
	}

	// The duration of the media, with the encoder delay, as the mdhd box of MP4 gives it.
	int64_t duration_us(AVStream *st)
	{
		if (st->duration == AV_NOPTS_VALUE)
			return -1;
		int64_t us = av->av_rescale_q(st->duration, st->time_base, AVRational{1, 1000000});
		AVCodecParameters *par = st->codecpar;
		if (par->codec_type == AVMEDIA_TYPE_AUDIO && par->initial_padding > 0 && par->sample_rate > 0)
			us += av->av_rescale(par->initial_padding, 1000000, par->sample_rate);
		return us;
	}

	bool load()
	{
		int64_t duration = -1;
		for (unsigned i = 0; i < fmt->nb_streams; i++) {
			AVStream *st = fmt->streams[i];
			enum AVMediaType type = st->codecpar->codec_type;
			if (st->disposition & AV_DISPOSITION_ATTACHED_PIC)
				continue;
			if (type == AVMEDIA_TYPE_AUDIO)
				info.audio = true;
			if (type == AVMEDIA_TYPE_VIDEO && video < 0)
				video = i;
			if (type == AVMEDIA_TYPE_AUDIO || type == AVMEDIA_TYPE_VIDEO)
				duration = std::max(duration, duration_us(st));
		}
		if (duration < 0 && fmt->duration != AV_NOPTS_VALUE)
			duration = av->av_rescale(fmt->duration, 1000000, AV_TIME_BASE);
		info.duration_ms = duration < 0 ? -1 : (duration + 500) / 1000;
		if (video >= 0) {
			AVStream *st = fmt->streams[video];
			info.video = true;
			info.width = st->codecpar->width;
			info.height = st->codecpar->height;
			const AVPacketSideData *side = av->av_packet_side_data_get(st->codecpar->coded_side_data, st->codecpar->nb_coded_side_data,
			                                                           AV_PKT_DATA_DISPLAYMATRIX);
			if (side && side->size >= 9 * sizeof(int32_t))
				info.rotation = clockwise_rotation(av->av_display_rotation_get(reinterpret_cast<const int32_t *>(side->data)));
			index_stream(st);
			info.frames = samples.empty() ? st->nb_frames : (int64_t)samples.size();
		}
		return info.video || info.audio;
	}

	bool open_codec()
	{
		if (codec)
			return true;
		AVCodecParameters *par = fmt->streams[video]->codecpar;
		const AVCodec *decoder = av->avcodec_find_decoder(par->codec_id);
		if (!decoder)
			return false;
		codec = av->avcodec_alloc_context3(decoder);
		if (!codec || av->avcodec_parameters_to_context(codec, par) < 0 || av->avcodec_open2(codec, decoder, nullptr) < 0) {
			av->avcodec_free_context(&codec);
			return false;
		}
		return true;
	}

	bool convert(AVFrame *frame, Frame &out)
	{
		int w = frame->width, h = frame->height;
		SwsContext *sws = av->sws_getContext(w, h, (AVPixelFormat)frame->format, w, h, AV_PIX_FMT_BGRA, SWS_BILINEAR, nullptr, nullptr, nullptr);
		if (!sws)
			return false;
		Frame converted;
		converted.width = w;
		converted.height = h;
		converted.argb.assign((size_t)w * h, 0);
		uint8_t *dst[4] = {reinterpret_cast<uint8_t *>(converted.argb.data()), nullptr, nullptr, nullptr};
		int stride[4] = {w * 4, 0, 0, 0};
		int rows = av->sws_scale(sws, frame->data, frame->linesize, 0, h, dst, stride);
		av->sws_freeContext(sws);
		if (rows != h)
			return false;
		out = std::move(converted);
		return true;
	}

	// Seeks as the option says and decodes the first frame at or after the wanted time.
	bool decode(int64_t target, int option, Frame &out)
	{
		if (video < 0 || !open_codec())
			return false;
		int64_t seek = target, want = option == option_closest ? target : AV_NOPTS_VALUE;
		if (!sync.empty()) {
			auto after = std::upper_bound(sync.begin(), sync.end(), target);
			int64_t prev = after == sync.begin() ? sync.front() : *(after - 1);
			auto from = std::lower_bound(sync.begin(), sync.end(), target);
			int64_t next = from == sync.end() ? sync.back() : *from;
			if (option == option_previous_sync)
				seek = prev;
			else if (option == option_next_sync)
				seek = next;
			else if (option == option_closest_sync)
				seek = target - prev <= next - target ? prev : next;
			else
				seek = prev;
			if (option != option_closest)
				want = seek;
		}
		if (av->av_seek_frame(fmt, video, seek, AVSEEK_FLAG_BACKWARD) < 0 &&
		    av->av_seek_frame(fmt, video, seek, AVSEEK_FLAG_BACKWARD | AVSEEK_FLAG_ANY) < 0)
			return false;
		av->avcodec_flush_buffers(codec);
		AVPacket *packet = av->av_packet_alloc();
		AVFrame *frame = av->av_frame_alloc();
		AVFrame *last = av->av_frame_alloc();
		bool found = false, have_last = false, draining = false;
		while (packet && frame && last) {
			int rc = av->avcodec_receive_frame(codec, frame);
			if (rc == 0) {
				int64_t ts = frame->best_effort_timestamp;
				if (want == AV_NOPTS_VALUE || ts == AV_NOPTS_VALUE || ts >= want) {
					found = convert(frame, out);
					break;
				}
				av->av_frame_unref(last);
				std::swap(last, frame);
				have_last = true;
				continue;
			}
			// Only a clean end of stream permits a request beyond the last frame.
			if (rc == AVERROR_EOF) {
				if (draining && have_last)
					found = convert(last, out);
				break;
			}
			if (rc != AVERROR(EAGAIN) || draining)
				break;
			rc = av->av_read_frame(fmt, packet);
			if (rc == AVERROR_EOF) {
				draining = true;
				if (av->avcodec_send_packet(codec, nullptr) < 0)
					break;
			} else if (rc < 0) {
				break;
			} else {
				if (packet->stream_index == video && av->avcodec_send_packet(codec, packet) < 0)
					break;
				av->av_packet_unref(packet);
			}
		}
		av->av_frame_free(&frame);
		av->av_frame_free(&last);
		av->av_packet_free(&packet);
		return found;
	}

	bool frame_at(int64_t time_us, int option, Frame &out) override
	{
		if (video < 0)
			return false;
		AVStream *st = fmt->streams[video];
		int64_t target = time_us >= 0 ? av->av_rescale_q(time_us, AVRational{1, 1000000}, st->time_base)
		                 : thumbnail != AV_NOPTS_VALUE ? thumbnail
		                                                : 0;
		return decode(target, option, out);
	}

	bool frame_at_index(int index, Frame &out) override
	{
		return index >= 0 && (size_t)index < samples.size() && decode(samples[index], option_closest, out);
	}

	std::vector<uint8_t> picture() override
	{
		for (unsigned i = 0; i < fmt->nb_streams; i++) {
			AVStream *st = fmt->streams[i];
			if ((st->disposition & AV_DISPOSITION_ATTACHED_PIC) && st->attached_pic.size > 0)
				return std::vector<uint8_t>(st->attached_pic.data, st->attached_pic.data + st->attached_pic.size);
		}
		return {};
	}
};

constexpr int avio_buffer_size = 64 * 1024;

Source *open_ffmpeg(const char *uri, int fd, int64_t offset, int64_t length)
{
	const AvApi *av = av_api();
	if (!av)
		return nullptr;
	auto s = std::make_unique<FfmpegSource>(av);
	s->fmt = av->avformat_alloc_context();
	if (!s->fmt)
		return nullptr;
	if (!uri) {
		struct stat st;
		if (fstat(fd, &st) != 0 || offset < 0 || length <= 0 || offset >= st.st_size)
			return nullptr;
		s->io.fd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
		if (s->io.fd < 0)
			return nullptr;
		s->io.offset = offset;
		s->io.length = std::min<int64_t>(length, st.st_size - offset);
		uint8_t *buffer = static_cast<uint8_t *>(av->av_malloc(avio_buffer_size));
		if (!buffer)
			return nullptr;
		s->avio = av->avio_alloc_context(buffer, avio_buffer_size, 0, &s->io, io_read, nullptr, io_seek);
		if (!s->avio) {
			av->av_freep(&buffer);
			return nullptr;
		}
		s->fmt->pb = s->avio;
	}
	if (av->avformat_open_input(&s->fmt, uri, nullptr, nullptr) < 0 || av->avformat_find_stream_info(s->fmt, nullptr) < 0 || !s->load())
		return nullptr;
	return s.release();
}

}

#endif
