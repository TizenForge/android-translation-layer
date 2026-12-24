#ifdef ATLTV_FFMPEG_DIR
extern "C" {
}
#endif
#include <utility>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <mutex>
#include <thread>
#include <vector>

#include "backend.h"
#include "media/audio_effects.h"
#include "media/time_stretch.h"

using namespace media_impl;

namespace {

struct ClockTrack {
	int rate = 48000;
	int channels = 2;
	bool playing = false;
	bool pcm = false;
	// The clock of the shared player, which a track that plays no PCM follows.
	atltv_player_clock *player = nullptr;
	double speed = 1, pitch = 1;
	int64_t wall_frames = 0;
	int64_t pcm_frames = 0;
	int underruns = 0;
	bool waits = false;
	std::chrono::steady_clock::time_point since{};
};

struct Track {
	ClockTrack clock;
	AudioOut out;
	unsigned mask = 0;
	std::mutex out_mutex;
	std::condition_variable wake;
	bool writer = false;
	bool writing = false;
	int flushes = 0;
	bool released = false;
	std::atomic<int> refs{1};
	std::deque<uint8_t> queue;
	bool out_failed = false;
	bool independent = false;
	float left = 1, right = 1;
	TrackEffects fx;
};

int64_t frames_since(const ClockTrack &t)
{
	return (int64_t)(std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - t.since).count() * t.speed * t.rate / 1000000);
}

// A PCM track can wait for the start of the hardware player, and its position then stops. Call with out_mutex held.
bool waits_for_player(ClockTrack &t)
{
	if (t.waits && !atltv_player_sound_waits()) {
		t.waits = false;
		t.since = std::chrono::steady_clock::now();
	}
	return t.waits;
}

// A PCM track plays its frames from the first write at its rate and stops when it has no frames, as the output of AudioFlinger does.
// Call with out_mutex held, except for a track on the player clock.
int64_t played_frames(Track &track)
{
	ClockTrack &t = track.clock;
	if (int64_t frames; !t.pcm && atltv_player_clock_played(t.player, &frames))
		return frames;
	if (!t.playing || waits_for_player(t))
		return t.wall_frames;
	return t.wall_frames + std::clamp<int64_t>(frames_since(t), 0, std::max<int64_t>(t.pcm_frames - t.wall_frames, 0));
}

// The track plays silence and its position stops for this time. Call with out_mutex held.
void hold(Track &track, int ms)
{
	ClockTrack &t = track.clock;
	if (!t.playing || waits_for_player(t))
		return;
	t.wall_frames = played_frames(track);
	t.since = std::chrono::steady_clock::now() + std::chrono::milliseconds(ms);
	size_t bytes = (size_t)((double)t.rate * ms / 1000 * t.speed) * std::min(t.channels, 2) * 2;
	track.queue.insert(track.queue.begin(), bytes, 0);
	LOG("media: the sound waits %d ms for the picture", ms);
}

// Call before new frames are added to a PCM track: after an underrun, the output starts again with the new frames.
void restart_if_drained(ClockTrack &t)
{
	if (t.playing && !waits_for_player(t) && frames_since(t) >= t.pcm_frames - t.wall_frames) {
		if (t.pcm_frames > t.wall_frames)
			t.underruns++;
		t.wall_frames = t.pcm_frames;
		t.since = std::chrono::steady_clock::now();
	}
}

struct TrackFields {
	jfieldID channels, written, buffer_size, handle, session;
};

TrackFields track_fields(JNIEnv *env)
{
	jclass cls = find_class(env, "android/media/AudioTrack");
	static TrackFields f = {env->GetFieldID(cls, "channels", "I"), env->GetFieldID(cls, "playbackHeadPosition", "I"), env->GetFieldID(cls, "bufferSizeInBytes", "I"),
		env->GetFieldID(cls, "pcm_handle", "J"), env->GetFieldID(cls, "sessionId", "I")};
	return f;
}

std::mutex tracks_mutex;

void track_unref(Track *track)
{
	if (track && --track->refs == 0) {
		audio_out_close(track->out);
		atltv_player_clock_free(track->clock.player);
		delete track;
	}
}

// A native call holds a reference, so a release on another thread cannot free the track while the call uses it.
class TrackRef {
public:
	TrackRef(JNIEnv *env, jobject self)
	{
		std::lock_guard lock(tracks_mutex);
		track = ptr<Track>(env->GetLongField(self, track_fields(env).handle));
		if (track)
			track->refs++;
	}
	~TrackRef() { track_unref(track); }
	TrackRef(const TrackRef &) = delete;
	TrackRef &operator=(const TrackRef &) = delete;
	Track *get() const { return track; }

private:
	Track *track = nullptr;
};

void apply_gain(std::vector<uint8_t> &pcm, int channels, float left, float right)
{
	if (channels == 1)
		left = right = (left + right) / 2;
	if (left >= 1.f && right >= 1.f)
		return;
	auto *samples = reinterpret_cast<int16_t *>(pcm.data());
	for (size_t i = 0; i + 1 < pcm.size() / 2; i += 2) {
		samples[i] = (int16_t)(samples[i] * left);
		samples[i + 1] = (int16_t)(samples[i + 1] * right);
	}
	if (pcm.size() / 2 % 2)
		samples[pcm.size() / 2 - 1] = (int16_t)(samples[pcm.size() / 2 - 1] * left);
}

// As the Android mixer, a new gain starts with a ramp, because a step makes a click.
void ramp_gain(std::vector<uint8_t> &pcm, int channels, const float (&from)[2], const float (&to)[2])
{
	auto *samples = reinterpret_cast<int16_t *>(pcm.data());
	size_t frames = pcm.size() / 2 / channels;
	for (size_t i = 0; i < frames; i++) {
		float t = (float)(i + 1) / (float)frames;
		float gain[2] = {from[0] + (to[0] - from[0]) * t, from[1] + (to[1] - from[1]) * t};
		if (channels == 1)
			gain[0] = (gain[0] + gain[1]) / 2;
		for (int c = 0; c < channels; c++)
			samples[i * channels + c] = (int16_t)(samples[i * channels + c] * gain[c]);
	}
}

// The track buffer goes to audio_out on a thread of the track, as AudioFlinger reads it, so write and play never wait for the output.
// A write to a paused audio_out waits for the next play, so release unprepares the output to end it.
void track_writer(Track *track)
{
	std::vector<uint8_t> chunk;
	std::unique_lock lock(track->out_mutex);
	int channels = std::min(track->clock.channels, 2);
	TimeStretch stretch(track->clock.rate, channels);
	int stretch_flushes = track->flushes;
	float gain[2] = {-1.f, -1.f};
	for (;;) {
		track->wake.wait(lock, [track] { return track->released || (track->clock.playing && track->out.prepared() && !track->queue.empty()); });
		if (track->released)
			break;
		if (waits_for_player(track->clock)) {
			track->wake.wait_for(lock, std::chrono::milliseconds(5));
			continue;
		}
		double speed = track->clock.speed, pitch = track->clock.pitch;
		size_t chunk_bytes = (size_t)std::max(track->clock.rate / 50 * speed, 1.0) * channels * 2;
		size_t bytes = std::min(track->queue.size(), chunk_bytes);
		chunk.assign(track->queue.begin(), track->queue.begin() + (long)bytes);
		track->queue.erase(track->queue.begin(), track->queue.begin() + (long)bytes);
		track->writing = true;
		int flushes = track->flushes;
		float left = track->left, right = track->right;
		lock.unlock();
		if (std::exchange(stretch_flushes, flushes) != flushes)
			stretch.clear();
		stretch.process(chunk, speed, pitch);
		// The gain comes last, so a volume change does not wait for the buffer.
		float app_gain = app_volume_gain();
		float next[2] = {left * app_gain, right * app_gain};
		if (gain[0] < 0 || (gain[0] == next[0] && gain[1] == next[1]))
			apply_gain(chunk, channels, next[0], next[1]);
		else
			ramp_gain(chunk, channels, gain, next);
		if (!chunk.empty())
			std::copy(next, next + 2, gain);
		int rc = chunk.empty() ? 0 : atltv_audio_out_write(track->out.handle, chunk.data(), (unsigned)chunk.size());
		lock.lock();
		track->writing = false;
		// A flush during the write cannot drop the part that the write gives to the output after the flush.
		if (track->flushes != flushes && track->out.prepared())
			atltv_audio_out_flush(track->out.handle);
		if (rc < 0) {
			track->out_failed = true;
			track->queue.clear();
		}
	}
	lock.unlock();
	track_unref(track);
}

Track *take_track(JNIEnv *env, jobject self)
{
	std::lock_guard lock(tracks_mutex);
	jfieldID field = track_fields(env).handle;
	auto *track = ptr<Track>(env->GetLongField(self, field));
	env->SetLongField(self, field, 0);
	return track;
}

// audio_out takes at most two channels, so more channels go down to stereo, as the Android mixer does.
std::vector<uint8_t> stereo_pcm(const Track &track, const uint8_t *data, int frames)
{
	int channels = track.clock.channels;
	std::vector<float> left(channels), right(channels);
	unsigned mask = track.mask >= 4 && __builtin_popcount(track.mask) == channels ? track.mask : 0;
	for (int i = 0, bit = 0; i < channels; i++, bit++) {
		while (mask && !(mask >> bit & 1))
			bit++;
		stereo_weights(mask ? bit : 0, i, left[i], right[i]);
	}
	std::vector<uint8_t> out((size_t)frames * 4);
	auto *in = reinterpret_cast<const int16_t *>(data);
	auto *pcm = reinterpret_cast<int16_t *>(out.data());
	for (int f = 0; f < frames; f++) {
		float l = 0, r = 0;
		for (int c = 0; c < channels; c++) {
			l += in[f * channels + c] * left[c];
			r += in[f * channels + c] * right[c];
		}
		pcm[f * 2] = (int16_t)std::clamp(l, -32768.f, 32767.f);
		pcm[f * 2 + 1] = (int16_t)std::clamp(r, -32768.f, 32767.f);
	}
	return out;
}

std::vector<uint8_t> out_pcm(JNIEnv *env, Track &track, jarray data, jint offset_bytes, jint frames, int session)
{
	auto *bytes = static_cast<uint8_t *>(env->GetPrimitiveArrayCritical(data, nullptr));
	std::vector<uint8_t> pcm;
	if (track.clock.channels > 2)
		pcm = stereo_pcm(track, bytes + offset_bytes, frames);
	else
		pcm.assign(bytes + offset_bytes, bytes + offset_bytes + (size_t)frames * track.clock.channels * 2);
	env->ReleasePrimitiveArrayCritical(data, bytes, JNI_ABORT);
	log_pcm_level(pcm.data(), pcm.size());
	apply_effects(track.fx, session, track.clock.rate, reinterpret_cast<int16_t *>(pcm.data()), frames, std::min(track.clock.channels, 2));
	if (audio_muted())
		memset(pcm.data(), 0, pcm.size());
	return pcm;
}

constexpr jint audio_track_error = -1;

int out_frame_bytes(const Track &track) { return std::min(track.clock.channels, 2) * 2; }

jint track_write(JNIEnv *env, jobject self, jarray data, jint offset_bytes, jint frames, float gain)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return 0;
	AudioOut &audio_out = track->out;
	int frame_bytes = out_frame_bytes(*track);
	int session = env->GetIntField(self, track_fields(env).session);
	if (audio_out.handle && frames > 0) {
		std::lock_guard lock(track->out_mutex);
		if (track->released || track->out_failed || (track->clock.playing && !audio_out.prepared()))
			return audio_track_error;
		int64_t capacity = std::max(env->GetIntField(self, track_fields(env).buffer_size) / (track->clock.channels * 2), track->clock.rate / 4);
		jint accepted = (jint)std::clamp<int64_t>(capacity - (int64_t)track->queue.size() / frame_bytes, 0, frames);
		if (accepted > 0) {
			std::vector<uint8_t> pcm = out_pcm(env, *track, data, offset_bytes, accepted, session);
			restart_if_drained(track->clock);
			if (int ms = atltv_player_take_sound_hold())
				hold(*track, ms);
			track->queue.insert(track->queue.end(), pcm.begin(), pcm.end());
			track->clock.pcm_frames += accepted;
			track->wake.notify_all();
		}
		return accepted;
	}
	TrackFields f = track_fields(env);
	int channels = std::max(env->GetIntField(self, f.channels), 1);
	int64_t capacity = std::max(env->GetIntField(self, f.buffer_size) / (channels * 2), track->clock.rate / 4);
	if (track->clock.pcm) {
		std::lock_guard lock(track->out_mutex);
		ClockTrack &t = track->clock;
		jint accepted = (jint)std::clamp<int64_t>(capacity - (t.pcm_frames - played_frames(*track)), 0, frames);
		restart_if_drained(t);
		t.pcm_frames += accepted;
		return accepted;
	}
	int64_t pending = env->GetIntField(self, f.written) - played_frames(*track);
	jint accepted = (jint)std::clamp<int64_t>(capacity - pending, 0, frames);
	if (accepted > 0)
		atltv_player_clock_written(track->clock.player, (int64_t)accepted * channels * 2, (int64_t)track->clock.rate * channels * 2, gain * app_volume_gain());
	return accepted;
}

}

// With an audio MediaCodec, the sound comes from the hardware player, and the AudioTrack only gives ExoPlayer the clock of that player.
// Without one (VLC decodes the audio itself), the PCM goes to audio_out.
EXPORT void Java_android_media_AudioTrack_native_1constructor(JNIEnv *env, jobject self, jint, jint rate, jint channel_mask, jint, jint, jint)
{
	int channels = std::max(__builtin_popcount((unsigned)channel_mask), 1);
	TrackFields f = track_fields(env);
	env->SetIntField(self, f.channels, channels);
	track_unref(take_track(env, self));
	auto *track = new Track;
	ClockTrack &clock = track->clock;
	clock.rate = rate > 0 ? rate : 48000;
	clock.channels = channels;
	clock.player = atltv_player_clock_new(clock.rate);
	clock.pcm = !clock.player;
	track->mask = (unsigned)channel_mask;
	if (clock.pcm)
		audio_out_open(track->out, clock.rate, std::min(channels, 2));
	env->SetLongField(self, f.handle, handle(track));
	LOG("media: audio track %d Hz, channel mask 0x%x, %s", rate, channel_mask, clock.pcm ? "PCM" : "player clock");
}

// AOSP gives DEFAULT_OUTPUT_SAMPLE_RATE when AudioSystem does not know the rate.
EXPORT jint Java_android_media_AudioTrack_native_1get_1output_1sample_1rate(JNIEnv *, jclass, jint)
{
	int rate = atltv_audio_out_sample_rate();
	return rate > 0 ? rate : 44100;
}

EXPORT void Java_android_media_AudioTrack_native_1set_1volume(JNIEnv *env, jobject self, jfloat left, jfloat right)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return;
	std::lock_guard lock(track->out_mutex);
	track->left = left;
	track->right = right;
}

EXPORT void Java_android_media_AudioTrack_native_1play(JNIEnv *env, jobject self)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return;
	const bool drives_player = !track->independent;
	if (drives_player && track->clock.pcm)
		atltv_player_play(true);
	{
		std::lock_guard lock(track->out_mutex);
		ClockTrack &t = track->clock;
		if (!t.playing) {
			t.playing = true;
			t.since = std::chrono::steady_clock::now();
			t.waits = t.pcm && drives_player && atltv_player_sound_waits();
		}
		// As AudioTrack::start, the position starts at 0 at the first play and at the first play after a stop or a flush.
		if (!t.pcm)
			atltv_player_clock_start(t.player);
		AudioOut &out = track->out;
		audio_out_play(out, true);
		if (out.handle)
			track->out_failed = !out.prepared();
		if (out.prepared() && !track->writer && !track->released) {
			track->writer = true;
			track->refs++;
			std::thread(track_writer, track).detach();
		}
		track->wake.notify_all();
	}
	if (drives_player && !track->clock.pcm)
		atltv_player_play(true);
}

EXPORT void Java_android_media_AudioTrack_native_1pause(JNIEnv *env, jobject self)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return;
	{
		std::lock_guard lock(track->out_mutex);
		if (track->clock.playing) {
			track->clock.wall_frames = played_frames(*track);
			track->clock.playing = false;
		}
		audio_out_play(track->out, false);
	}
	if (!track->independent)
		atltv_player_play(false);
}

// The software MediaPlayer plays its own PCM next to a hardware player, so its track neither follows nor drives that player.
EXPORT void Java_android_media_AudioTrack_native_1atlIndependent(JNIEnv *env, jobject self)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return;
	std::lock_guard lock(track->out_mutex);
	track->independent = true;
	if (!track->clock.pcm) {
		track->clock.pcm = true;
		audio_out_open(track->out, track->clock.rate, std::min(track->clock.channels, 2));
	}
}

EXPORT jint Java_android_media_AudioTrack_native_1write___3BIIF(JNIEnv *env, jobject self, jbyteArray data, jint offset, jint frames, jfloat gain)
{
	return track_write(env, self, data, offset, frames, gain);
}

EXPORT jint Java_android_media_AudioTrack_native_1write___3SIIF(JNIEnv *env, jobject self, jshortArray data, jint offset, jint frames, jfloat gain)
{
	return track_write(env, self, data, offset * 2, frames, gain);
}

// The player cannot change the pitch.
EXPORT jboolean Java_android_media_AudioTrack_native_1set_1playback_1params(JNIEnv *env, jobject self, jfloat speed, jfloat pitch)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return JNI_FALSE;
	ClockTrack &t = track->clock;
	if (int set = t.pcm ? -1 : atltv_player_clock_set_speed(t.player, speed, pitch); set >= 0)
		return set ? JNI_TRUE : JNI_FALSE;
	std::lock_guard lock(track->out_mutex);
	if (t.playing) {
		t.wall_frames = played_frames(*track);
		t.since = std::chrono::steady_clock::now();
	}
	t.speed = speed;
	t.pitch = pitch;
	return JNI_TRUE;
}

EXPORT void Java_android_media_AudioTrack_native_1flush(JNIEnv *env, jobject self, jboolean discard)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return;
	std::lock_guard lock(track->out_mutex);
	ClockTrack &t = track->clock;
	if (!t.pcm)
		atltv_player_clock_flush(t.player);
	int64_t played = t.pcm ? played_frames(*track) : 0;
	t.wall_frames = 0;
	t.since = std::chrono::steady_clock::now();
	t.pcm_frames = discard ? 0 : std::max<int64_t>(t.pcm_frames - played, 0);
	if (discard) {
		track->queue.clear();
		track->flushes++;
	}
	if (discard && track->out.handle)
		atltv_audio_out_flush(track->out.handle);
}

EXPORT void Java_android_media_AudioTrack_native_1release(JNIEnv *env, jobject self)
{
	Track *track = take_track(env, self);
	if (!track)
		return;
	{
		// A running write ends when the output stops; the last reference closes the output and frees the track.
		std::lock_guard lock(track->out_mutex);
		track->released = true;
		track->queue.clear();
		track->wake.notify_all();
		if (track->writing && track->out.prepared()) {
			atltv_audio_out_unprepare(track->out.handle);
		}
	}
	track_unref(track);
}

EXPORT jint Java_android_media_AudioTrack_native_1getPlaybackHeadPosition(JNIEnv *env, jobject self)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	int64_t written = env->GetIntField(self, track_fields(env).written);
	if (!track)
		return (jint)written;
	std::lock_guard lock(track->out_mutex);
	return (jint)(written - std::min(played_frames(*track), written));
}

EXPORT jint Java_android_media_AudioTrack_native_1getUnderrunCount(JNIEnv *env, jobject self)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track)
		return 0;
	std::lock_guard lock(track->out_mutex);
	return track->clock.underruns;
}

// A test hook: it runs the effects of the session of the track on the PCM, as a write to audio_out does.
EXPORT jint Java_android_media_AudioTrack_native_1apply_1effects(JNIEnv *env, jobject self, jshortArray data, jint frames)
{
	TrackRef ref(env, self);
	Track *track = ref.get();
	if (!track || !data)
		return -1;
	int channels = track->clock.channels;
	frames = std::clamp<jint>(frames, 0, env->GetArrayLength(data) / channels);
	jshort *pcm = env->GetShortArrayElements(data, nullptr);
	apply_effects(track->fx, env->GetIntField(self, track_fields(env).session), track->clock.rate, pcm, frames, channels);
	env->ReleaseShortArrayElements(data, pcm, 0);
	return frames;
}

// A test hook: it gives the PCM at the speed and the pitch, as the output thread does.
EXPORT jshortArray Java_android_media_AudioTrack_native_1stretch(JNIEnv *env, jclass, jshortArray data, jint rate, jint channels, jfloat speed, jfloat pitch)
{
	jsize samples = env->GetArrayLength(data);
	std::vector<uint8_t> out;
	TimeStretch stretch(rate, channels);
	for (jsize start = 0, step = std::max((jsize)(rate / 50 * speed), 1) * channels; start < samples; start += step) {
		jsize count = std::min(step, samples - start);
		std::vector<uint8_t> chunk((size_t)count * 2);
		env->GetShortArrayRegion(data, start, count, reinterpret_cast<jshort *>(chunk.data()));
		stretch.process(chunk, speed, pitch);
		out.insert(out.end(), chunk.begin(), chunk.end());
	}
	jshortArray result = env->NewShortArray((jsize)(out.size() / 2));
	env->SetShortArrayRegion(result, 0, (jsize)(out.size() / 2), reinterpret_cast<jshort *>(out.data()));
	return result;
}
