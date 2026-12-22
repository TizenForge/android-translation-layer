#include "media/retriever.h"
#include "host.h"
#include "backend.h"

namespace {

constexpr int sound_bad_value = -22;
// AOSP Sound keeps at most 1 MiB of decoded 16-bit PCM of a sound.
constexpr int64_t sound_max_pcm = 1 << 20;

// The play time of one pass: full_us is the length of the file, duration_us the part that AOSP keeps.
struct SoundLength {
	int64_t duration_us = -1;
	int64_t full_us = -1;
};

SoundLength cut_length(int64_t full_us, int64_t rate, int64_t channels)
{
	SoundLength length;
	length.full_us = full_us;
	length.duration_us = full_us;
	if (full_us >= 0 && rate > 0 && channels > 0)
		length.duration_us = std::min(full_us, sound_max_pcm * 1000000 / (rate * channels * 2));
	return length;
}

uint32_t le32(const uint8_t *p) { return p[0] | p[1] << 8 | p[2] << 16 | uint32_t(p[3]) << 24; }

SoundLength wav_length(const std::vector<uint8_t> &d, int64_t total)
{
	if (d.size() < 12 || memcmp(d.data(), "RIFF", 4) || memcmp(d.data() + 8, "WAVE", 4))
		return {};
	uint32_t byte_rate = 0, rate = 0, channels = 0;
	for (uint64_t at = 12; at + 8 <= d.size();) {
		uint64_t size = le32(&d[at + 4]);
		if (!memcmp(&d[at], "fmt ", 4) && size >= 16 && at + 24 <= d.size()) {
			channels = d[at + 10] | d[at + 11] << 8;
			rate = le32(&d[at + 12]);
			byte_rate = le32(&d[at + 16]);
		}
		if (!memcmp(&d[at], "data", 4)) {
			uint64_t bytes = std::min<uint64_t>(size, uint64_t(total) - at - 8);
			if (!byte_rate || !bytes)
				return {};
			return cut_length(int64_t(bytes * 1000000 / byte_rate), rate, channels);
		}
		at += 8 + size + (size & 1);
	}
	return {};
}

SoundLength ogg_length(const std::vector<uint8_t> &head, const std::vector<uint8_t> &tail)
{
	if (head.size() < 28 || memcmp(head.data(), "OggS", 4))
		return {};
	size_t packet = 27 + head[26];
	uint32_t rate = 0, channels = 0;
	int64_t skip = 0;
	if (packet + 16 <= head.size() && !memcmp(&head[packet], "\x01vorbis", 7)) {
		channels = head[packet + 11];
		rate = le32(&head[packet + 12]);
	} else if (packet + 12 <= head.size() && !memcmp(&head[packet], "OpusHead", 8)) {
		channels = head[packet + 9];
		rate = 48000;
		skip = head[packet + 10] | head[packet + 11] << 8;
	}
	if (!rate || tail.size() < 14)
		return {};
	for (size_t at = tail.size() - 14 + 1; at-- > 0;) {
		if (!memcmp(&tail[at], "OggS", 4)) {
			int64_t granule = int64_t(le32(&tail[at + 6])) | int64_t(le32(&tail[at + 10])) << 32;
			return granule > skip ? cut_length((granule - skip) * 1000000 / rate, rate, channels) : SoundLength{};
		}
	}
	return {};
}

SoundLength mp3_length(const std::vector<uint8_t> &d, int64_t total)
{
	constexpr int bitrates[2][15] = {{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320},
	                                    {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160}};
	constexpr int rates[3] = {44100, 48000, 32000};
	uint64_t at = 0;
	if (d.size() >= 10 && !memcmp(d.data(), "ID3", 3))
		at = 10 + ((d[6] & 0x7f) << 21 | (d[7] & 0x7f) << 14 | (d[8] & 0x7f) << 7 | (d[9] & 0x7f));
	if (at + 4 > d.size() || d[at] != 0xff || (d[at + 1] & 0xe0) != 0xe0)
		return {};
	int version = (d[at + 1] >> 3) & 3, layer = (d[at + 1] >> 1) & 3, index = d[at + 2] >> 4, rate_index = (d[at + 2] >> 2) & 3;
	if (version == 1 || layer != 1 || index == 0 || index == 15 || rate_index == 3)
		return {};
	int rate = rates[rate_index] >> (version == 3 ? 0 : version == 2 ? 1 : 2);
	int channels = (d[at + 3] >> 6) == 3 ? 1 : 2;
	return cut_length((total - int64_t(at)) * 8000 / bitrates[version == 3 ? 0 : 1][index], rate, channels);
}

bool read_at(int fd, int64_t offset, int64_t length, std::vector<uint8_t> &out)
{
	out.resize(std::max<int64_t>(length, 0));
	int64_t done = 0;
	while (done < length) {
		ssize_t n = pread(fd, out.data() + done, length - done, offset + done);
		if (n <= 0)
			return false;
		done += n;
	}
	return true;
}

SoundLength header_length(int fd, int64_t offset, int64_t length)
{
	constexpr int64_t head_bytes = 256 << 10, tail_bytes = 64 << 10;
	std::vector<uint8_t> head, tail;
	if (length <= 0 || !read_at(fd, offset, std::min(length, head_bytes), head))
		return {};
	int64_t tail_size = std::min(length, tail_bytes);
	if (!read_at(fd, offset + length - tail_size, tail_size, tail))
		return {};
	SoundLength found = wav_length(head, length);
	if (found.duration_us < 0)
		found = ogg_length(head, tail);
	if (found.duration_us < 0)
		found = mp3_length(head, length);
	return found;
}

#ifdef ATLTV_FFMPEG_DIR
// As AOSP Sound::doLoad, the desktop build decodes the sound to 16-bit PCM, keeps at most 1 MiB, and fails on a decode error.
// A read error ends the input and keeps the PCM decoded so far.
SoundLength decoded_length(const retriever::AvApi *av, int fd, int64_t offset, int64_t length)
{
	SoundLength result;
	retriever::FdIo range;
	range.fd = fd;
	range.offset = offset;
	range.length = length;
	constexpr int io_size = 65536;
	AVPacket *packet = av->av_packet_alloc();
	AVFrame *frame = av->av_frame_alloc();
	auto *io_buffer = packet && frame ? static_cast<uint8_t *>(av->av_malloc(io_size)) : nullptr;
	AVIOContext *io = io_buffer ? av->avio_alloc_context(io_buffer, io_size, 0, &range, retriever::io_read, nullptr, retriever::io_seek) : nullptr;
	if (!io)
		av->av_freep(&io_buffer);
	AVFormatContext *format = io ? av->avformat_alloc_context() : nullptr;
	AVCodecContext *codec_context = nullptr;
	if (format) {
		format->pb = io;
		if (av->avformat_open_input(&format, nullptr, nullptr, nullptr) == 0) {
			int index = -1;
			if (av->avformat_find_stream_info(format, nullptr) >= 0) {
				for (unsigned i = 0; i < format->nb_streams && index < 0; i++)
					if (format->streams[i]->codecpar->codec_type == AVMEDIA_TYPE_AUDIO)
						index = int(i);
			}
			const AVCodec *codec = index >= 0 ? av->avcodec_find_decoder(format->streams[index]->codecpar->codec_id) : nullptr;
			if (codec && (codec_context = av->avcodec_alloc_context3(codec)) &&
			    av->avcodec_parameters_to_context(codec_context, format->streams[index]->codecpar) >= 0 && av->avcodec_open2(codec_context, codec, nullptr) == 0) {
				int64_t bytes = 0, rate = 0, channels = 0;
				bool failed = false;
				auto drain = [&] {
					int rc;
					while ((rc = av->avcodec_receive_frame(codec_context, frame)) == 0) {
						rate = frame->sample_rate;
						channels = frame->ch_layout.nb_channels;
						bytes += int64_t(frame->nb_samples) * channels * 2;
						av->av_frame_unref(frame);
					}
					if (rc != AVERROR(EAGAIN) && rc != AVERROR_EOF)
						failed = true;
				};
				while (!failed && bytes < sound_max_pcm && av->av_read_frame(format, packet) >= 0) {
					if (packet->stream_index == index) {
						if (av->avcodec_send_packet(codec_context, packet) < 0)
							failed = true;
						else
							drain();
					}
					av->av_packet_unref(packet);
				}
				if (!failed && bytes < sound_max_pcm && av->avcodec_send_packet(codec_context, nullptr) == 0)
					drain();
				if (!failed && bytes > 0 && rate > 0 && channels > 0) {
					result.full_us = bytes * 1000000 / (rate * channels * 2);
					result.duration_us = std::min(bytes, sound_max_pcm) * 1000000 / (rate * channels * 2);
				}
			}
			av->avformat_close_input(&format);
		}
	}
	if (codec_context)
		av->avcodec_free_context(&codec_context);
	if (io) {
		av->av_freep(&io->buffer);
		av->avio_context_free(&io);
	}
	if (packet)
		av->av_packet_free(&packet);
	if (frame)
		av->av_frame_free(&frame);
	return result;
}
#endif

bool copy_range(int fd, int64_t offset, int64_t length, const std::string &path)
{
	FILE *out = fopen(path.c_str(), "wb");
	if (!out)
		return false;
	std::vector<char> buffer(65536);
	int64_t done = 0;
	while (done < length) {
		ssize_t n = pread(fd, buffer.data(), std::min<int64_t>(buffer.size(), length - done), offset + done);
		if (n <= 0 || fwrite(buffer.data(), 1, n, out) != size_t(n))
			break;
		done += n;
	}
	return fclose(out) == 0 && done == length;
}

// The play time of a stream in sound time. Without the TV library it gives the end of the stream. With it, the
// watcher thread uses it to cut a long sound and to end a loop early (Tizen has no call for these).
struct SoundStream {
	int sound_id = 0;
	int start_loop = 0;
	SoundLength length;
	int64_t end_us = -1;
	double rate = 1;
	float volume = 1;
	bool paused = false;
	int64_t played_us = 0;
	int64_t since_us = 0;
	unsigned tizen_id = 0;
	bool tizen_live = false;
	int64_t tizen_until = -1;
	bool watched = false;
	bool finished = false;

	int64_t played(int64_t now) const { return played_us + (paused ? 0 : int64_t((now - since_us) * rate)); }
	void mark(int64_t now)
	{
		played_us = played(now);
		since_us = now;
	}
	void set_loop(int64_t now, int loop)
	{
		int64_t pass = length.duration_us > 0 ? played(now) / length.duration_us + 1 : 1;
		end_us = loop < 0 ? -1 : (pass + loop) * std::max<int64_t>(length.duration_us, 0);
	}
	// The API 31 emulator ends a loop early after setLoop, but never makes a playing stream longer.
	bool shorten_loop(int64_t now, int loop)
	{
		int64_t old_end = end_us;
		set_loop(now, loop);
		if (end_us < 0 || (old_end >= 0 && end_us >= old_end)) {
			end_us = old_end;
			return false;
		}
		return true;
	}
	bool ended(int64_t now) const { return end_us >= 0 && played(now) >= end_us; }
	bool cut() const { return length.duration_us >= 0 && length.full_us > length.duration_us; }
};

struct SoundPoolNative {
	atltv_sound_pool *pool = nullptr;
	std::mutex mutex;
	std::map<int, SoundLength> sounds;
	std::map<int, SoundStream> streams;
	int next_stream = 0;
	std::condition_variable wake;
	std::thread watcher;
	bool watching = false;
	bool quit = false;
};

std::string sound_tag(int sound_id) { return std::to_string(sound_id); }

// Starts the Tizen stream at a pass boundary. Tizen plays a count of passes (0 is endless) and cannot cut a pass,
// so a cut sound plays one pass at a time.
bool tizen_start(SoundPoolNative *sp, SoundStream &s, int64_t now)
{
	int64_t played = s.played(now), pass = s.length.duration_us;
	unsigned passes = 0;
	s.tizen_until = -1;
	if (s.cut()) {
		passes = 1;
		s.tizen_until = (played / pass + 1) * pass;
		s.watched = true;
	} else if (s.end_us >= 0 && pass > 0) {
		passes = unsigned(std::max<int64_t>((s.end_us - played + pass - 1) / pass, 1));
	} else if (pass <= 0) {
		passes = s.start_loop < 0 ? 0 : unsigned(s.start_loop) + 1;
	}
	unsigned id = 0;
	int rc = atltv_sound_pool_play(sp->pool, sound_tag(s.sound_id).c_str(), passes, s.volume * app_volume_gain(), &id);
	LOG("soundpool: play sound %d, %u passes, volume %.2f: %d, stream %u", s.sound_id, passes, s.volume, rc, id);
	s.tizen_id = id;
	s.tizen_live = rc == 0;
	if (s.tizen_live && s.paused)
		atltv_sound_pool_pause(sp->pool, id);
	return s.tizen_live;
}

void tizen_end(SoundPoolNative *sp, SoundStream &s)
{
	if (s.tizen_live)
		atltv_sound_pool_stop(sp->pool, s.tizen_id);
	s.tizen_live = false;
}

void watch_sound_streams(SoundPoolNative *sp)
{
	std::unique_lock lock(sp->mutex);
	while (!sp->quit) {
		int64_t now = now_us(), next = -1;
		bool any = false;
		for (auto &[id, s] : sp->streams) {
			if (!s.watched || s.finished)
				continue;
			if (s.ended(now)) {
				tizen_end(sp, s);
				s.finished = true;
				s.watched = false;
				continue;
			}
			if (s.tizen_until >= 0 && s.played(now) >= s.tizen_until) {
				tizen_end(sp, s);
				if (!tizen_start(sp, s, now)) {
					s.finished = true;
					s.watched = false;
					continue;
				}
			}
			any = true;
			if (s.paused)
				continue;
			int64_t target = s.end_us;
			if (s.tizen_until >= 0)
				target = target < 0 ? s.tizen_until : std::min(target, s.tizen_until);
			if (target >= 0) {
				int64_t left = int64_t((target - s.played(now)) / s.rate);
				next = next < 0 ? left : std::min(next, left);
			}
		}
		if (!any)
			break;
		if (next < 0)
			sp->wake.wait(lock);
		else
			sp->wake.wait_for(lock, std::chrono::microseconds(next + 1000));
	}
	sp->watching = false;
}

void watch_streams(SoundPoolNative *sp)
{
	if (sp->watching) {
		sp->wake.notify_all();
		return;
	}
	if (sp->watcher.joinable())
		sp->watcher.join();
	sp->watching = true;
	sp->watcher = std::thread(watch_sound_streams, sp);
}

SoundStream *find_stream(SoundPoolNative *sp, int id)
{
	auto it = sp->streams.find(id);
	return it == sp->streams.end() ? nullptr : &it->second;
}

}

EXPORT jlong Java_android_media_SoundPool_nativeCreate(JNIEnv *, jclass)
{
	auto *sp = new SoundPoolNative;
	sp->pool = atltv_sound_pool_open();
	LOG("soundpool: create %d", sp->pool != nullptr);
	return handle(sp);
}

EXPORT jint Java_android_media_SoundPool_nativeLoad(JNIEnv *env, jclass, jlong pool, jint sound_id, jobject fd_object, jlong offset, jlong length)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	int fd = int_field(env, fd_object, "descriptor");
	SoundLength found = header_length(fd, offset, length);
	int rc = found.duration_us >= 0 ? 0 : sound_bad_value;
	if (sp->pool) {
		std::string dir = std::string(app_data_dir()) + "cache";
		mkdir(dir.c_str(), 0700);
		std::string path = dir + "/soundpool-" + std::to_string(pool) + "-" + std::to_string(sound_id);
		rc = copy_range(fd, offset, length, path) ? atltv_sound_pool_load(sp->pool, path.c_str(), sound_tag(sound_id).c_str()) : sound_bad_value;
		unlink(path.c_str());
		LOG("soundpool: load sound %d, %lld bytes, %lld of %lld ms: %d", sound_id, (long long)length, (long long)(found.duration_us / 1000),
		    (long long)(found.full_us / 1000), rc);
	} else {
#ifdef ATLTV_FFMPEG_DIR
		if (const retriever::AvApi *av = retriever::av_api()) {
			found = decoded_length(av, fd, offset, length);
			rc = found.duration_us > 0 ? 0 : sound_bad_value;
		}
#endif
	}
	if (rc == 0) {
		std::lock_guard lock(sp->mutex);
		sp->sounds[sound_id] = found;
	}
	return rc;
}

EXPORT void Java_android_media_SoundPool_nativeUnload(JNIEnv *, jclass, jlong pool, jint sound_id)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	sp->sounds.erase(sound_id);
	if (sp->pool)
		atltv_sound_pool_unload(sp->pool, sound_tag(sound_id).c_str());
}

EXPORT jint Java_android_media_SoundPool_nativePlay(JNIEnv *, jclass, jlong pool, jint sound_id, jfloat volume, jint loop, jfloat rate)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	auto known = sp->sounds.find(sound_id);
	if (known == sp->sounds.end())
		return -1;
	SoundStream s;
	s.sound_id = sound_id;
	s.start_loop = loop;
	s.length = known->second;
	s.volume = std::clamp(volume, 0.f, 1.f);
	s.since_us = now_us();
	s.set_loop(s.since_us, loop);
	if (!sp->pool)
		s.rate = rate;
	else if (!tizen_start(sp, s, s.since_us))
		return -1;
	int id = sp->next_stream++;
	sp->streams[id] = s;
	if (s.watched)
		watch_streams(sp);
	return id;
}

EXPORT void Java_android_media_SoundPool_nativeSetLoop(JNIEnv *, jclass, jlong pool, jint id, jint loop)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s || s->finished)
		return;
	if (!s->shorten_loop(now_us(), loop) || !sp->pool)
		return;
	if (s->length.duration_us <= 0) {
		LOG("soundpool: stream %d keeps its loop count, the sound length is not known", id);
		return;
	}
	s->watched = true;
	watch_streams(sp);
}

EXPORT void Java_android_media_SoundPool_nativeSetRate(JNIEnv *, jclass, jlong pool, jint id, jfloat rate)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s)
		return;
	if (sp->pool) {
		LOG("soundpool: stream %d keeps rate 1, Tizen has no rate", id);
		return;
	}
	s->mark(now_us());
	s->rate = rate;
}

EXPORT void Java_android_media_SoundPool_nativePause(JNIEnv *, jclass, jlong pool, jint id)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s || s->paused)
		return;
	s->mark(now_us());
	s->paused = true;
	if (s->tizen_live)
		atltv_sound_pool_pause(sp->pool, s->tizen_id);
}

EXPORT void Java_android_media_SoundPool_nativeResume(JNIEnv *, jclass, jlong pool, jint id)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s || !s->paused)
		return;
	s->paused = false;
	s->since_us = now_us();
	if (s->tizen_live)
		atltv_sound_pool_resume(sp->pool, s->tizen_id);
	sp->wake.notify_all();
}

EXPORT void Java_android_media_SoundPool_nativeStop(JNIEnv *, jclass, jlong pool, jint id)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s)
		return;
	if (sp->pool)
		tizen_end(sp, *s);
	sp->streams.erase(id);
}

EXPORT void Java_android_media_SoundPool_nativeSetVolume(JNIEnv *, jclass, jlong pool, jint id, jfloat volume)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s)
		return;
	s->volume = std::clamp(volume, 0.f, 1.f);
	if (s->tizen_live)
		atltv_sound_pool_set_volume(sp->pool, s->tizen_id, s->volume * app_volume_gain());
}

EXPORT jboolean Java_android_media_SoundPool_nativeIsActive(JNIEnv *, jclass, jlong pool, jint id)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	std::lock_guard lock(sp->mutex);
	SoundStream *s = find_stream(sp, id);
	if (!s)
		return false;
	bool active;
	if (!sp->pool) {
		active = !s->ended(now_us());
	} else if (s->watched || s->finished) {
		active = !s->finished;
	} else {
		active = atltv_sound_pool_active(sp->pool, s->tizen_id);
	}
	if (!active)
		sp->streams.erase(id);
	return active;
}

EXPORT void Java_android_media_SoundPool_nativeRelease(JNIEnv *, jclass, jlong pool)
{
	auto *sp = ptr<SoundPoolNative>(pool);
	{
		std::lock_guard lock(sp->mutex);
		sp->quit = true;
		sp->wake.notify_all();
	}
	if (sp->watcher.joinable())
		sp->watcher.join();
	atltv_sound_pool_close(sp->pool);
	delete sp;
}
