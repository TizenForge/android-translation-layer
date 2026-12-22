#include <SLES/OpenSLES.h>
#include <SLES/OpenSLES_Android.h>
#include <SLES/OpenSLES_AndroidConfiguration.h>

#include <algorithm>
#include <cmath>
#include <condition_variable>
#include <deque>

#include "backend.h"

/* OpenSL ES for apps that play PCM through an Android simple buffer queue (RetroArch, VLC). The engine, the output mix and the
   players are enough for that path. The PCM goes to capi-media-audio-io. */

namespace {

#define SL_IIDS(X) \
	X(3DCOMMIT, 0x3564ad80, 0xdd0f, 0x11db, 0x9e19, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(3DDOPPLER, 0xb45c9a80, 0xddd2, 0x11db, 0xb028, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(3DGROUPING, 0xebe844e0, 0xddd2, 0x11db, 0xb510, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(3DLOCATION, 0x2b878020, 0xddd3, 0x11db, 0x8a01, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(3DMACROSCOPIC, 0x5089aec0, 0xddd3, 0x11db, 0x9ad3, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(3DSOURCE, 0x70bc7b00, 0xddd3, 0x11db, 0xa873, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(AUDIODECODERCAPABILITIES, 0x3fe5a3a0, 0xfcc6, 0x11db, 0x94ac, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(AUDIOENCODER, 0xd7d5af7a, 0x351c, 0x41a6, 0x94ec, 0x1a, 0xc9, 0x5c, 0x71, 0x82, 0x2c) \
	X(AUDIOENCODERCAPABILITIES, 0x0f52a340, 0xfcd1, 0x11db, 0xa993, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(AUDIOIODEVICECAPABILITIES, 0xb2564dc0, 0xddd3, 0x11db, 0xbd62, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(BASSBOOST, 0x0634f220, 0xddd4, 0x11db, 0xa0fc, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(BUFFERQUEUE, 0x2bc99cc0, 0xddd4, 0x11db, 0x8d99, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(DEVICEVOLUME, 0xe1634760, 0xf3e2, 0x11db, 0x9ca9, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(DYNAMICINTERFACEMANAGEMENT, 0x63936540, 0xf775, 0x11db, 0x9cc4, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(DYNAMICSOURCE, 0xc55cc100, 0x038b, 0x11dc, 0xbb45, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(EFFECTSEND, 0x56e7d200, 0xddd4, 0x11db, 0xaefb, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ENGINE, 0x8d97c260, 0xddd4, 0x11db, 0x958f, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ENGINECAPABILITIES, 0x8320d0a0, 0xddd5, 0x11db, 0xa1b1, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ENVIRONMENTALREVERB, 0xc2e5d5f0, 0x94bd, 0x4763, 0x9cac, 0x4e, 0x23, 0x4d, 0x06, 0x83, 0x9e) \
	X(EQUALIZER, 0x0bed4300, 0xddd6, 0x11db, 0x8f34, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(LED, 0x2cc1cd80, 0xddd6, 0x11db, 0x807e, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(METADATAEXTRACTION, 0xaa5b1f80, 0xddd6, 0x11db, 0xac8e, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(METADATATRAVERSAL, 0xc43662c0, 0xddd6, 0x11db, 0xa7ab, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(MIDIMESSAGE, 0xddf4a820, 0xddd6, 0x11db, 0xb174, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(MIDIMUTESOLO, 0x039eaf80, 0xddd7, 0x11db, 0x9a02, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(MIDITEMPO, 0x1f347400, 0xddd7, 0x11db, 0xa7ce, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(MIDITIME, 0x3da51de0, 0xddd7, 0x11db, 0xaf70, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(MUTESOLO, 0x5a28ebe0, 0xddd7, 0x11db, 0x8220, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(NULL, 0xec7178ec, 0xe5e1, 0x4432, 0xa3f4, 0x46, 0x57, 0xe6, 0x79, 0x52, 0x10) \
	X(OBJECT, 0x79216360, 0xddd7, 0x11db, 0xac16, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(OUTPUTMIX, 0x97750f60, 0xddd7, 0x11db, 0x92b1, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(PITCH, 0xc7e8ee00, 0xddd7, 0x11db, 0xa42c, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(PLAY, 0xef0bd9c0, 0xddd7, 0x11db, 0xbf49, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(PLAYBACKRATE, 0x2e3b2a40, 0xddda, 0x11db, 0xa349, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(PREFETCHSTATUS, 0x2a41ee80, 0xddd8, 0x11db, 0xa41f, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(PRESETREVERB, 0x47382d60, 0xddd8, 0x11db, 0xbf3a, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(RATEPITCH, 0x61b62e60, 0xddda, 0x11db, 0x9eb8, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(RECORD, 0xc5657aa0, 0xdddb, 0x11db, 0x82f7, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(SEEK, 0xd43135a0, 0xdddc, 0x11db, 0xb458, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(THREADSYNC, 0xf6ac6b40, 0xdddc, 0x11db, 0xa62e, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(VIBRA, 0x169a8d60, 0xdddd, 0x11db, 0x923d, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(VIRTUALIZER, 0x37cc2c00, 0xdddd, 0x11db, 0x8577, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(VISUALIZATION, 0xe46b26a0, 0xdddd, 0x11db, 0x8afd, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(VOLUME, 0x09e8ede0, 0xddde, 0x11db, 0xb4f6, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDEFFECT, 0xae12da60, 0x99ac, 0x11df, 0xb456, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDEFFECTCAPABILITIES, 0x6a4f6d60, 0xb5e6, 0x11df, 0xbb3b, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDEFFECTSEND, 0x7be462c0, 0xbc43, 0x11df, 0x8670, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDCONFIGURATION, 0x89f6a7e0, 0xbeac, 0x11df, 0x8b5c, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDSIMPLEBUFFERQUEUE, 0x198e4940, 0xc5d7, 0x11df, 0xa2a6, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDBUFFERQUEUESOURCE, 0x7fc1a460, 0xeec1, 0x11df, 0xa306, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDACOUSTICECHOCANCELLATION, 0x7b491460, 0x8d4d, 0x11e0, 0xbd61, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDAUTOMATICGAINCONTROL, 0x0a8abfe0, 0x654c, 0x11e0, 0xba26, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b) \
	X(ANDROIDNOISESUPPRESSION, 0x58b4b260, 0x8e06, 0x11e0, 0xaa8e, 0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b)

enum {
#define IID_INDEX(name, ...) iid_##name,
	SL_IIDS(IID_INDEX)
};

#define IID_GUID(name, time_low, time_mid, time_hi, clock_seq, ...) {time_low, time_mid, time_hi, clock_seq, {__VA_ARGS__}},
const SLInterfaceID_ iid_table[] = {SL_IIDS(IID_GUID)};

bool same_id(SLInterfaceID a, SLInterfaceID b) { return a == b || (a && b && memcmp(a, b, sizeof(*a)) == 0); }

template <typename Vtable, typename Owner> struct Interface {
	const Vtable *vtable;
	Owner *owner;
};

template <typename Owner, typename Self> Owner *owner_of(Self self) { return reinterpret_cast<const Interface<void, Owner> *>(self)->owner; }

struct Object;
using Lookup = void *(*)(Object *, SLInterfaceID);

struct Object {
	Interface<SLObjectItf_, Object> object;
	Lookup lookup;
	void (*destroy)(Object *);
	SLuint32 state = SL_OBJECT_STATE_UNREALIZED;
};

SLresult object_realize(SLObjectItf self, SLboolean)
{
	owner_of<Object>(self)->state = SL_OBJECT_STATE_REALIZED;
	return SL_RESULT_SUCCESS;
}

SLresult object_resume(SLObjectItf, SLboolean) { return SL_RESULT_SUCCESS; }

SLresult object_get_state(SLObjectItf self, SLuint32 *state)
{
	*state = owner_of<Object>(self)->state;
	return SL_RESULT_SUCCESS;
}

SLresult object_get_interface(SLObjectItf self, const SLInterfaceID iid, void *out)
{
	Object *object = owner_of<Object>(self);
	void *itf = same_id(iid, SL_IID_OBJECT) ? &object->object : object->lookup(object, iid);
	if (!itf)
		return SL_RESULT_FEATURE_UNSUPPORTED;
	*static_cast<void **>(out) = itf;
	return SL_RESULT_SUCCESS;
}

SLresult object_register_callback(SLObjectItf, slObjectCallback, void *) { return SL_RESULT_SUCCESS; }
void object_abort(SLObjectItf) {}
void object_destroy(SLObjectItf self)
{
	Object *object = owner_of<Object>(self);
	object->destroy(object);
}
SLresult object_set_priority(SLObjectItf, SLint32, SLboolean) { return SL_RESULT_SUCCESS; }
SLresult object_get_priority(SLObjectItf, SLint32 *priority, SLboolean *preemptable)
{
	*priority = 0;
	*preemptable = SL_BOOLEAN_FALSE;
	return SL_RESULT_SUCCESS;
}
SLresult object_set_loss_of_control(SLObjectItf, SLint16, SLInterfaceID *, SLboolean) { return SL_RESULT_SUCCESS; }

const SLObjectItf_ object_vtable = [] {
	SLObjectItf_ v{};
	v.Realize = object_realize;
	v.Resume = object_resume;
	v.GetState = object_get_state;
	v.GetInterface = object_get_interface;
	v.RegisterCallback = object_register_callback;
	v.AbortAsyncOperation = object_abort;
	v.Destroy = object_destroy;
	v.SetPriority = object_set_priority;
	v.GetPriority = object_get_priority;
	v.SetLossOfControlInterfaces = object_set_loss_of_control;
	return v;
}();

template <typename T> T *make_object(Lookup lookup)
{
	T *object = new T;
	object->object = {&object_vtable, object};
	object->lookup = lookup;
	object->destroy = [](Object *o) { delete static_cast<T *>(o); };
	return object;
}

bool interfaces_supported(SLuint32 count, const SLInterfaceID *ids, const SLboolean *required, std::initializer_list<SLInterfaceID> supported)
{
	for (SLuint32 i = 0; i < count; i++) {
		bool found = false;
		for (SLInterfaceID id : supported)
			found = found || same_id(ids[i], id);
		if (!found && required && required[i])
			return false;
	}
	return true;
}

constexpr SLuint32 pcm_ex = 0x4;
constexpr SLuint32 pcm_signed = 1, pcm_unsigned = 2, pcm_float = 3;
constexpr SLuint32 indexed_mask = 0x80000000, positional_bits = 0x3ffff;

struct PcmEx {
	SLuint32 formatType, numChannels, sampleRate, bitsPerSample, containerSize, channelMask, endianness, representation;
};

constexpr SLuint32 java_proxy_routing = 1;

// The header of libopensles-standalone has only the first two functions.
struct Configuration_ {
	SLresult (*SetConfiguration)(SLAndroidConfigurationItf, const SLchar *key, const void *value, SLuint32 size);
	SLresult (*GetConfiguration)(SLAndroidConfigurationItf, const SLchar *key, SLuint32 *size, void *value);
	SLresult (*AcquireJavaProxy)(SLAndroidConfigurationItf, SLuint32 type, jobject *proxy);
	SLresult (*ReleaseJavaProxy)(SLAndroidConfigurationItf, SLuint32 type);
};

struct Volume {
	SLmillibel level = 0;
	bool mute = false, stereo_position_enabled = false;
	SLpermille stereo_position = 0;
};

struct Player : Object {
	Interface<SLPlayItf_, Player> play;
	Interface<SLAndroidSimpleBufferQueueItf_, Player> queue;
	Interface<SLVolumeItf_, Player> volume_itf;
	Interface<Configuration_, Player> configuration;
	bool has_volume = false, has_configuration = false;
	SLint32 stream_type = SL_ANDROID_STREAM_MEDIA;
	SLuint32 performance_mode = 1; // SL_ANDROID_PERFORMANCE_LATENCY
	jobject routing_proxy = nullptr;
	int rate = 0, channels = 0, sample_bytes = 2;
	SLuint32 representation = pcm_signed;
	std::vector<float> left_weights, right_weights;
	SLuint32 max_buffers = 0;
	AudioOut out;
	std::mutex mutex;
	std::condition_variable wake;
	std::deque<std::pair<const void *, SLuint32>> buffers;
	SLuint32 played_buffers = 0;
	SLuint32 consumed = 0;
	int chunk_frames = 0;
	int64_t played_frames = 0, clock_frames = 0;
	bool clock_running = false;
	std::chrono::steady_clock::time_point clock_since;
	SLuint32 play_state = SL_PLAYSTATE_STOPPED;
	Volume volume;
	slAndroidSimpleBufferQueueCallback callback = nullptr;
	void *context = nullptr;
	bool quit = false, delete_on_exit = false;
	std::thread thread;

	~Player()
	{
		{
			// A write blocks while the output is paused, so the output stops before the join, as AOSP stops its AudioTrack.
			std::lock_guard lock(mutex);
			quit = true;
			if (out.prepared()) {
				atltv_audio_out_unprepare(out.handle);
			}
		}
		wake.notify_all();
		if (thread.joinable())
			thread.join();
		audio_out_close(out);
	}

	float sample(const uint8_t *p) const
	{
		switch (sample_bytes) {
		case 1:
			return (float)((int)p[0] - 128) * 256;
		case 2:
			return (float)(int16_t)(p[0] | p[1] << 8);
		case 3:
			return (float)((int32_t)((uint32_t)p[0] << 8 | (uint32_t)p[1] << 16 | (uint32_t)p[2] << 24) >> 16);
		default:
			if (representation == pcm_float) {
				float f;
				memcpy(&f, p, sizeof(f));
				return std::isnan(f) ? 0.f : f * 32768;
			}
			return (float)((int32_t)((uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24) >> 16);
		}
	}

	void gains(const Volume &v, float &left, float &right) const
	{
		left = right = v.mute ? 0.f : std::pow(10.f, v.level / 2000.f) * app_volume_gain();
		if (!v.stereo_position_enabled)
			return;
		if (channels == 1) {
			double theta = (1000 + v.stereo_position) * M_PI_4 / 1000.0;
			left *= (float)std::cos(theta);
			right *= (float)std::sin(theta);
		} else if (v.stereo_position > 0) {
			left *= (1000 - v.stereo_position) / 1000.f;
		} else {
			right *= (1000 + v.stereo_position) / 1000.f;
		}
	}

	void stereo(const uint8_t *data, int frames, float left_gain, float right_gain, std::vector<uint8_t> &out_pcm) const
	{
		out_pcm.resize((size_t)frames * 4);
		auto *pcm = reinterpret_cast<int16_t *>(out_pcm.data());
		int frame_bytes = channels * sample_bytes;
		for (int f = 0; f < frames; f++) {
			float l = 0, r = 0;
			for (int c = 0; c < channels; c++) {
				float s = sample(data + (size_t)f * frame_bytes + c * sample_bytes);
				l += s * left_weights[c];
				r += s * right_weights[c];
			}
			pcm[f * 2] = (int16_t)std::clamp(l * left_gain, -32768.f, 32767.f);
			pcm[f * 2 + 1] = (int16_t)std::clamp(r * right_gain, -32768.f, 32767.f);
		}
	}

	// As the AudioTrack pull callback of AOSP, a chunk leaves the queue under the lock, and a stop does not give it back.
	int64_t clock_position(std::chrono::steady_clock::time_point now) const
	{
		if (!clock_running)
			return clock_frames;
		return clock_frames + std::chrono::duration_cast<std::chrono::microseconds>(now - clock_since).count() * rate / 1000000;
	}

	int64_t position_frames() const { return std::min(clock_position(std::chrono::steady_clock::now()), played_frames); }

	void set_clock(bool running)
	{
		auto now = std::chrono::steady_clock::now();
		clock_frames = std::min(clock_position(now), played_frames);
		clock_since = now;
		clock_running = running;
	}

	void run()
	{
		std::vector<uint8_t> pcm;
		std::unique_lock lock(mutex);
		for (;;) {
			// AOSP stops the AudioTrack when the queue runs empty, and its position starts again at 0.
			if (play_state == SL_PLAYSTATE_PLAYING && buffers.empty() && played_frames) {
				played_frames = clock_frames = 0;
				clock_since = std::chrono::steady_clock::now();
			}
			wake.wait(lock, [this] { return quit || (play_state == SL_PLAYSTATE_PLAYING && !buffers.empty()); });
			if (quit)
				return;
			auto [data, size] = buffers.front();
			int frame_bytes = channels * sample_bytes;
			int rest = (int)((size - consumed) / frame_bytes);
			int frames = std::min(rest, chunk_frames);
			float left_gain, right_gain;
			gains(volume, left_gain, right_gain);
			stereo(static_cast<const uint8_t *>(data) + consumed, frames, left_gain, right_gain, pcm);
			consumed += frames * frame_bytes;
			if (clock_running && clock_position(std::chrono::steady_clock::now()) > played_frames)
				set_clock(true);
			played_frames += frames;
			slAndroidSimpleBufferQueueCallback cb = nullptr;
			void *ctx = nullptr;
			if (frames == rest) {
				buffers.pop_front();
				consumed = 0;
				played_buffers++;
				cb = callback;
				ctx = context;
			}
			bool ready = out.handle && out.prepared();
			lock.unlock();
			if (cb) {
				cb(reinterpret_cast<SLAndroidSimpleBufferQueueItf>(&queue), ctx);
				lock.lock();
				bool destroyed = delete_on_exit;
				lock.unlock();
				if (destroyed) {
					delete this;
					return;
				}
			}
			log_pcm_level(pcm.data(), pcm.size());
			if (audio_muted())
				std::fill(pcm.begin(), pcm.end(), 0);
			if (!ready || atltv_audio_out_write(out.handle, pcm.data(), pcm.size()) <= 0)
				std::this_thread::sleep_for(std::chrono::microseconds((int64_t)frames * 1000000 / rate));
			lock.lock();
		}
	}
};

void release_proxy(Player *p);

void player_destroy(Object *object)
{
	auto *p = static_cast<Player *>(object);
	release_proxy(p);
	if (p->thread.get_id() == std::this_thread::get_id()) {
		std::lock_guard lock(p->mutex);
		p->quit = true;
		p->delete_on_exit = true;
		p->thread.detach();
		return;
	}
	delete p;
}

SLresult play_set_state(SLPlayItf self, SLuint32 state)
{
	if (state != SL_PLAYSTATE_STOPPED && state != SL_PLAYSTATE_PAUSED && state != SL_PLAYSTATE_PLAYING)
		return SL_RESULT_PARAMETER_INVALID;
	Player *p = owner_of<Player>(self);
	{
		std::lock_guard lock(p->mutex);
		if ((state == SL_PLAYSTATE_PLAYING) != (p->play_state == SL_PLAYSTATE_PLAYING))
			p->set_clock(state == SL_PLAYSTATE_PLAYING);
		p->play_state = state;
		if (state == SL_PLAYSTATE_STOPPED) {
			p->played_frames = 0;
			p->clock_frames = 0;
		}
		audio_out_play(p->out, state == SL_PLAYSTATE_PLAYING);
	}
	p->wake.notify_all();
	return SL_RESULT_SUCCESS;
}

SLresult play_get_state(SLPlayItf self, SLuint32 *state)
{
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	*state = p->play_state;
	return SL_RESULT_SUCCESS;
}

SLresult play_get_duration(SLPlayItf, SLmillisecond *duration)
{
	*duration = SL_TIME_UNKNOWN;
	return SL_RESULT_SUCCESS;
}

SLresult play_get_position(SLPlayItf self, SLmillisecond *position)
{
	if (!position)
		return SL_RESULT_PARAMETER_INVALID;
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	*position = (SLmillisecond)(p->position_frames() * 1000 / p->rate);
	return SL_RESULT_SUCCESS;
}

SLresult play_register_callback(SLPlayItf, slPlayCallback, void *) { return SL_RESULT_SUCCESS; }
SLresult play_set_mask(SLPlayItf, SLuint32) { return SL_RESULT_SUCCESS; }
SLresult play_get_mask(SLPlayItf, SLuint32 *mask)
{
	*mask = 0;
	return SL_RESULT_SUCCESS;
}
SLresult play_set_marker(SLPlayItf, SLmillisecond) { return SL_RESULT_SUCCESS; }
SLresult play_clear_marker(SLPlayItf) { return SL_RESULT_SUCCESS; }
SLresult play_get_marker(SLPlayItf, SLmillisecond *) { return SL_RESULT_PRECONDITIONS_VIOLATED; }
SLresult play_set_period(SLPlayItf, SLmillisecond) { return SL_RESULT_SUCCESS; }
SLresult play_get_period(SLPlayItf, SLmillisecond *period)
{
	*period = 1000;
	return SL_RESULT_SUCCESS;
}

const SLPlayItf_ play_vtable = [] {
	SLPlayItf_ v{};
	v.SetPlayState = play_set_state;
	v.GetPlayState = play_get_state;
	v.GetDuration = play_get_duration;
	v.GetPosition = play_get_position;
	v.RegisterCallback = play_register_callback;
	v.SetCallbackEventsMask = play_set_mask;
	v.GetCallbackEventsMask = play_get_mask;
	v.SetMarkerPosition = play_set_marker;
	v.ClearMarkerPosition = play_clear_marker;
	v.GetMarkerPosition = play_get_marker;
	v.SetPositionUpdatePeriod = play_set_period;
	v.GetPositionUpdatePeriod = play_get_period;
	return v;
}();

SLresult queue_enqueue(SLAndroidSimpleBufferQueueItf self, const void *buffer, SLuint32 size)
{
	if (!buffer || !size)
		return SL_RESULT_PARAMETER_INVALID;
	Player *p = owner_of<Player>(self);
	{
		std::lock_guard lock(p->mutex);
		if (p->buffers.size() >= p->max_buffers)
			return SL_RESULT_BUFFER_INSUFFICIENT;
		p->buffers.emplace_back(buffer, size);
	}
	p->wake.notify_all();
	return SL_RESULT_SUCCESS;
}

SLresult queue_clear(SLAndroidSimpleBufferQueueItf self)
{
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	p->buffers.clear();
	p->played_buffers = 0;
	p->consumed = 0;
	if (p->out.prepared())
		atltv_audio_out_flush(p->out.handle);
	return SL_RESULT_SUCCESS;
}

SLresult queue_get_state(SLAndroidSimpleBufferQueueItf self, SLAndroidSimpleBufferQueueState *state)
{
	if (!state)
		return SL_RESULT_PARAMETER_INVALID;
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	state->count = (SLuint32)p->buffers.size();
	state->index = p->played_buffers;
	return SL_RESULT_SUCCESS;
}

SLresult queue_register_callback(SLAndroidSimpleBufferQueueItf self, slAndroidSimpleBufferQueueCallback callback, void *context)
{
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	if (p->play_state != SL_PLAYSTATE_STOPPED)
		return SL_RESULT_PRECONDITIONS_VIOLATED;
	p->callback = callback;
	p->context = context;
	return SL_RESULT_SUCCESS;
}

const SLAndroidSimpleBufferQueueItf_ queue_vtable = [] {
	SLAndroidSimpleBufferQueueItf_ v{};
	v.Enqueue = queue_enqueue;
	v.Clear = queue_clear;
	v.GetState = queue_get_state;
	v.RegisterCallback = queue_register_callback;
	return v;
}();

Volume &locked_volume(SLVolumeItf self, std::unique_lock<std::mutex> &lock)
{
	Player *p = owner_of<Player>(self);
	lock = std::unique_lock(p->mutex);
	return p->volume;
}

SLresult volume_set_level(SLVolumeItf self, SLmillibel level)
{
	if (level > 0)
		return SL_RESULT_PARAMETER_INVALID;
	std::unique_lock<std::mutex> lock;
	locked_volume(self, lock).level = level;
	return SL_RESULT_SUCCESS;
}

SLresult volume_get_level(SLVolumeItf self, SLmillibel *level)
{
	if (!level)
		return SL_RESULT_PARAMETER_INVALID;
	std::unique_lock<std::mutex> lock;
	*level = locked_volume(self, lock).level;
	return SL_RESULT_SUCCESS;
}

SLresult volume_get_max_level(SLVolumeItf, SLmillibel *level)
{
	if (!level)
		return SL_RESULT_PARAMETER_INVALID;
	*level = 0;
	return SL_RESULT_SUCCESS;
}

SLresult volume_set_mute(SLVolumeItf self, SLboolean mute)
{
	std::unique_lock<std::mutex> lock;
	locked_volume(self, lock).mute = mute != SL_BOOLEAN_FALSE;
	return SL_RESULT_SUCCESS;
}

SLresult volume_get_mute(SLVolumeItf self, SLboolean *mute)
{
	if (!mute)
		return SL_RESULT_PARAMETER_INVALID;
	std::unique_lock<std::mutex> lock;
	*mute = locked_volume(self, lock).mute;
	return SL_RESULT_SUCCESS;
}

SLresult volume_enable_stereo_position(SLVolumeItf self, SLboolean enable)
{
	std::unique_lock<std::mutex> lock;
	locked_volume(self, lock).stereo_position_enabled = enable != SL_BOOLEAN_FALSE;
	return SL_RESULT_SUCCESS;
}

SLresult volume_is_enabled_stereo_position(SLVolumeItf self, SLboolean *enable)
{
	if (!enable)
		return SL_RESULT_PARAMETER_INVALID;
	std::unique_lock<std::mutex> lock;
	*enable = locked_volume(self, lock).stereo_position_enabled;
	return SL_RESULT_SUCCESS;
}

SLresult volume_set_stereo_position(SLVolumeItf self, SLpermille position)
{
	if (position < -1000 || position > 1000)
		return SL_RESULT_PARAMETER_INVALID;
	std::unique_lock<std::mutex> lock;
	locked_volume(self, lock).stereo_position = position;
	return SL_RESULT_SUCCESS;
}

SLresult volume_get_stereo_position(SLVolumeItf self, SLpermille *position)
{
	if (!position)
		return SL_RESULT_PARAMETER_INVALID;
	std::unique_lock<std::mutex> lock;
	*position = locked_volume(self, lock).stereo_position;
	return SL_RESULT_SUCCESS;
}

const SLVolumeItf_ volume_vtable = [] {
	SLVolumeItf_ v{};
	v.SetVolumeLevel = volume_set_level;
	v.GetVolumeLevel = volume_get_level;
	v.GetMaxVolumeLevel = volume_get_max_level;
	v.SetMute = volume_set_mute;
	v.GetMute = volume_get_mute;
	v.EnableStereoPosition = volume_enable_stereo_position;
	v.IsEnabledStereoPosition = volume_is_enabled_stereo_position;
	v.SetStereoPosition = volume_set_stereo_position;
	v.GetStereoPosition = volume_get_stereo_position;
	return v;
}();

bool same_key(const SLchar *a, const SLchar *b) { return strcmp(reinterpret_cast<const char *>(a), reinterpret_cast<const char *>(b)) == 0; }

const SLchar *const key_performance_mode = reinterpret_cast<const SLchar *>("androidPerformanceMode");

SLresult configuration_set(SLAndroidConfigurationItf self, const SLchar *key, const void *value, SLuint32 size)
{
	if (!key || !value || !size)
		return SL_RESULT_PARAMETER_INVALID;
	bool stream = same_key(key, SL_ANDROID_KEY_STREAM_TYPE);
	if (!stream && !same_key(key, key_performance_mode))
		return SL_RESULT_PARAMETER_INVALID;
	if (size < sizeof(SLuint32))
		return SL_RESULT_BUFFER_INSUFFICIENT;
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	SLuint32 number;
	memcpy(&number, value, sizeof(number));
	if (p->state != SL_OBJECT_STATE_UNREALIZED)
		return SL_RESULT_PRECONDITIONS_VIOLATED;
	if (number > (stream ? (SLuint32)SL_ANDROID_STREAM_NOTIFICATION : 3u))
		return SL_RESULT_PARAMETER_INVALID;
	if (stream)
		p->stream_type = (SLint32)number;
	else
		p->performance_mode = number;
	return SL_RESULT_SUCCESS;
}

SLresult configuration_get(SLAndroidConfigurationItf self, const SLchar *key, SLuint32 *size, void *value)
{
	if (!key || !size)
		return SL_RESULT_PARAMETER_INVALID;
	bool stream = same_key(key, SL_ANDROID_KEY_STREAM_TYPE);
	if (!stream && !same_key(key, key_performance_mode))
		return SL_RESULT_PARAMETER_INVALID;
	SLuint32 room = *size;
	*size = sizeof(SLuint32);
	if (!value)
		return SL_RESULT_SUCCESS;
	if (room < sizeof(SLuint32))
		return SL_RESULT_BUFFER_INSUFFICIENT;
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	SLuint32 number = stream ? (SLuint32)p->stream_type : p->performance_mode;
	memcpy(value, &number, sizeof(number));
	return SL_RESULT_SUCCESS;
}

SLresult configuration_acquire_proxy(SLAndroidConfigurationItf self, SLuint32 type, jobject *proxy)
{
	if (!self || !proxy || type != java_proxy_routing)
		return SL_RESULT_PARAMETER_INVALID;
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	if (p->routing_proxy)
		return SL_RESULT_PRECONDITIONS_VIOLATED;
	JNIEnv *env = jni();
	jclass cls = find_class(env, "android/media/AudioTrackRoutingProxy");
	jobject local = cls ? env->NewObject(cls, env->GetMethodID(cls, "<init>", "()V")) : nullptr;
	if (env->ExceptionCheck() || !local) {
		check(env, "AudioTrackRoutingProxy");
		return SL_RESULT_INTERNAL_ERROR;
	}
	*proxy = p->routing_proxy = env->NewGlobalRef(local);
	env->DeleteLocalRef(local);
	return SL_RESULT_SUCCESS;
}

void release_proxy(Player *p)
{
	if (!p->routing_proxy)
		return;
	JNIEnv *env = jni();
	jclass cls = env->GetObjectClass(p->routing_proxy);
	env->CallVoidMethod(p->routing_proxy, env->GetMethodID(cls, "native_release", "()V"));
	check(env, "AudioTrackRoutingProxy.native_release");
	env->DeleteLocalRef(cls);
	env->DeleteGlobalRef(p->routing_proxy);
	p->routing_proxy = nullptr;
}

SLresult configuration_release_proxy(SLAndroidConfigurationItf self, SLuint32 type)
{
	if (!self || type != java_proxy_routing)
		return SL_RESULT_PARAMETER_INVALID;
	Player *p = owner_of<Player>(self);
	std::lock_guard lock(p->mutex);
	if (!p->routing_proxy)
		return SL_RESULT_PARAMETER_INVALID;
	release_proxy(p);
	return SL_RESULT_SUCCESS;
}

const Configuration_ configuration_vtable = {configuration_set, configuration_get, configuration_acquire_proxy, configuration_release_proxy};

void *player_lookup(Object *object, SLInterfaceID iid)
{
	auto *p = static_cast<Player *>(object);
	if (same_id(iid, SL_IID_PLAY))
		return &p->play;
	if (same_id(iid, SL_IID_ANDROIDSIMPLEBUFFERQUEUE) || same_id(iid, SL_IID_BUFFERQUEUE))
		return &p->queue;
	if (p->has_volume && same_id(iid, SL_IID_VOLUME))
		return &p->volume_itf;
	if (p->has_configuration && same_id(iid, SL_IID_ANDROIDCONFIGURATION))
		return &p->configuration;
	return nullptr;
}

bool requested(SLuint32 count, const SLInterfaceID *ids, SLInterfaceID iid)
{
	for (SLuint32 i = 0; i < count; i++)
		if (same_id(ids[i], iid))
			return true;
	return false;
}

bool symmetric_mask(SLuint32 mask)
{
	static const SLuint32 pairs[][2] = {
		{SL_SPEAKER_FRONT_LEFT, SL_SPEAKER_FRONT_RIGHT},
		{SL_SPEAKER_BACK_LEFT, SL_SPEAKER_BACK_RIGHT},
		{SL_SPEAKER_FRONT_LEFT_OF_CENTER, SL_SPEAKER_FRONT_RIGHT_OF_CENTER},
		{SL_SPEAKER_SIDE_LEFT, SL_SPEAKER_SIDE_RIGHT},
		{SL_SPEAKER_TOP_FRONT_LEFT, SL_SPEAKER_TOP_FRONT_RIGHT},
		{SL_SPEAKER_TOP_BACK_LEFT, SL_SPEAKER_TOP_BACK_RIGHT},
	};
	if (!(mask & SL_SPEAKER_FRONT_LEFT))
		return false;
	for (const auto &pair : pairs)
		if (!(mask & pair[0]) != !(mask & pair[1]))
			return false;
	return true;
}

SLresult check_format(const PcmEx *f)
{
	if (!f || (f->formatType != SL_DATAFORMAT_PCM && f->formatType != pcm_ex))
		return SL_RESULT_CONTENT_UNSUPPORTED;
	SLuint32 channels = f->numChannels, bits = f->bitsPerSample, container = f->containerSize, mask = f->channelMask;
	if (!channels || !f->sampleRate || !bits)
		return SL_RESULT_PARAMETER_INVALID;
	if (channels > 8 || f->sampleRate < SL_SAMPLINGRATE_8 || f->sampleRate > SL_SAMPLINGRATE_192)
		return SL_RESULT_CONTENT_UNSUPPORTED;
	if ((container != 8 && container != 16 && container != 24 && container != 32) || container < bits)
		return SL_RESULT_PARAMETER_INVALID;
	if (f->endianness != SL_BYTEORDER_LITTLEENDIAN && f->endianness != SL_BYTEORDER_BIGENDIAN)
		return SL_RESULT_PARAMETER_INVALID;
	if (f->formatType == pcm_ex) {
		SLuint32 r = f->representation;
		bool valid = (r == pcm_signed && (bits == 16 || bits == 24 || bits == 32)) || (r == pcm_unsigned && bits == 8) || (r == pcm_float && bits == 32);
		if (!valid)
			return SL_RESULT_PARAMETER_INVALID;
	}
	if (mask & indexed_mask) {
		if ((SLuint32)__builtin_popcount(mask & ~indexed_mask) != channels)
			return SL_RESULT_PARAMETER_INVALID;
	} else if (mask) {
		if ((mask & ~positional_bits) || (SLuint32)__builtin_popcount(mask) != channels)
			return SL_RESULT_PARAMETER_INVALID;
		if (channels >= 2 && !symmetric_mask(mask))
			return SL_RESULT_CONTENT_UNSUPPORTED;
	}
	if ((bits != 8 && bits != 16 && bits != 24 && bits != 32) || container != bits || f->endianness != SL_BYTEORDER_LITTLEENDIAN)
		return SL_RESULT_CONTENT_UNSUPPORTED;
	return SL_RESULT_SUCCESS;
}

void set_weights(Player *p, SLuint32 mask)
{
	static const SLuint32 default_masks[] = {0x7, 0x33, 0x37, 0x3f, 0x13f, 0x63f};
	p->left_weights.assign(p->channels, 1.f);
	p->right_weights.assign(p->channels, 1.f);
	if (p->channels == 1)
		return;
	if (p->channels <= 2)
		mask = 0;
	else if (!mask || (mask & indexed_mask))
		mask = default_masks[p->channels - 3];
	for (int i = 0, bit = 0; i < p->channels; i++, bit++) {
		while (mask && !(mask >> bit & 1))
			bit++;
		stereo_weights(mask ? bit + 2 : 0, i, p->left_weights[i], p->right_weights[i]);
	}
}

SLresult engine_create_audio_player(SLEngineItf, SLObjectItf *out, SLDataSource *source, SLDataSink *sink, SLuint32 count, const SLInterfaceID *ids, const SLboolean *required)
{
	if (!source)
		return SL_RESULT_PARAMETER_INVALID;
	auto *locator = static_cast<SLDataLocator_AndroidSimpleBufferQueue *>(source->pLocator);
	auto *format = static_cast<PcmEx *>(source->pFormat);
	if (!locator || (locator->locatorType != SL_DATALOCATOR_ANDROIDSIMPLEBUFFERQUEUE && locator->locatorType != SL_DATALOCATOR_BUFFERQUEUE))
		return SL_RESULT_CONTENT_UNSUPPORTED;
	if (!locator->numBuffers)
		return SL_RESULT_PARAMETER_INVALID;
	if (SLresult result = check_format(format))
		return result;
	if (!sink)
		return SL_RESULT_PARAMETER_INVALID;
	if (!sink->pLocator)
		return SL_RESULT_CONTENT_UNSUPPORTED;
	if (!interfaces_supported(count, ids, required, {SL_IID_PLAY, SL_IID_ANDROIDSIMPLEBUFFERQUEUE, SL_IID_BUFFERQUEUE, SL_IID_VOLUME, SL_IID_ANDROIDCONFIGURATION}))
		return SL_RESULT_FEATURE_UNSUPPORTED;
	Player *p = make_object<Player>(player_lookup);
	p->destroy = player_destroy;
	p->play = {&play_vtable, p};
	p->queue = {&queue_vtable, p};
	p->volume_itf = {&volume_vtable, p};
	p->has_volume = requested(count, ids, SL_IID_VOLUME);
	p->configuration = {&configuration_vtable, p};
	p->has_configuration = requested(count, ids, SL_IID_ANDROIDCONFIGURATION);
	p->rate = (int)(format->sampleRate / 1000);
	p->channels = (int)format->numChannels;
	p->sample_bytes = (int)format->bitsPerSample / 8;
	p->representation = format->formatType == pcm_ex ? format->representation : format->bitsPerSample == 8 ? pcm_unsigned : pcm_signed;
	set_weights(p, format->channelMask);
	p->max_buffers = locator->numBuffers;
	p->chunk_frames = std::max(p->rate / 50, 1);
	bool opened = audio_out_open(p->out, p->rate, 2);
	LOG("OpenSL ES: player %d Hz, %d channels, %d bits, %u buffers, audio_out %s", p->rate, p->channels, p->sample_bytes * 8, p->max_buffers, opened ? "open" : "failed");
	p->thread = std::thread(&Player::run, p);
	*out = reinterpret_cast<SLObjectItf>(&p->object);
	return SL_RESULT_SUCCESS;
}

SLresult engine_create_output_mix(SLEngineItf, SLObjectItf *out, SLuint32 count, const SLInterfaceID *ids, const SLboolean *required)
{
	if (!interfaces_supported(count, ids, required, {}))
		return SL_RESULT_FEATURE_UNSUPPORTED;
	Object *mix = make_object<Object>([](Object *, SLInterfaceID) -> void * { return nullptr; });
	*out = reinterpret_cast<SLObjectItf>(&mix->object);
	return SL_RESULT_SUCCESS;
}

SLresult engine_create_audio_recorder(SLEngineItf, SLObjectItf *, SLDataSource *, SLDataSink *, SLuint32, const SLInterfaceID *, const SLboolean *) { return SL_RESULT_FEATURE_UNSUPPORTED; }

struct Engine : Object {
	Interface<SLEngineItf_, Engine> engine;
};

const SLEngineItf_ engine_vtable = [] {
	SLEngineItf_ v{};
	v.CreateAudioPlayer = engine_create_audio_player;
	v.CreateAudioRecorder = engine_create_audio_recorder;
	v.CreateOutputMix = engine_create_output_mix;
	return v;
}();

}

#define IID_EXPORT(name, ...) extern "C" JNIEXPORT const SLInterfaceID SL_IID_##name = &iid_table[iid_##name];
SL_IIDS(IID_EXPORT)

EXPORT SLresult slCreateEngine(SLObjectItf *out, SLuint32, const SLEngineOption *, SLuint32 count, const SLInterfaceID *ids, const SLboolean *required)
{
	if (!interfaces_supported(count, ids, required, {SL_IID_ENGINE}))
		return SL_RESULT_FEATURE_UNSUPPORTED;
	Engine *engine = make_object<Engine>([](Object *object, SLInterfaceID iid) -> void * {
		return same_id(iid, SL_IID_ENGINE) ? &static_cast<Engine *>(object)->engine : nullptr;
	});
	engine->engine = {&engine_vtable, engine};
	*out = reinterpret_cast<SLObjectItf>(&engine->object);
	return SL_RESULT_SUCCESS;
}
