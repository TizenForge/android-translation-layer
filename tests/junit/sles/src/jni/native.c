#include "iids.h"

typedef void *jobject;
typedef void **JNIEnv;
typedef unsigned int SLuint32;
typedef int SLint32;
typedef short SLint16;
typedef unsigned int SLboolean;
typedef SLint32 SLresult;

enum { new_string_utf = 167 };

struct SLInterfaceID_ {
	SLuint32 time_low;
	unsigned short time_mid, time_hi_and_version, clock_seq;
	unsigned char node[6];
};
typedef const struct SLInterfaceID_ *SLInterfaceID;

#define DECLARE(n) extern const SLInterfaceID SL_IID_##n;
IIDS(DECLARE)
#define ENTRY(n) &SL_IID_##n,
static const SLInterfaceID *const iids[] = {IIDS(ENTRY)};

struct SLObjectItf_;
typedef const struct SLObjectItf_ *const *SLObjectItf;
struct SLObjectItf_ {
	SLresult (*Realize)(SLObjectItf, SLboolean);
	void *Resume, *GetState;
	SLresult (*GetInterface)(SLObjectItf, SLInterfaceID, void *);
	void *RegisterCallback, *AbortAsyncOperation;
	void (*Destroy)(SLObjectItf);
};

typedef struct {
	void *pLocator, *pFormat;
} SLDataSource, SLDataSink;

struct SLEngineItf_;
typedef const struct SLEngineItf_ *const *SLEngineItf;
struct SLEngineItf_ {
	void *CreateLEDDevice, *CreateVibraDevice;
	SLresult (*CreateAudioPlayer)(SLEngineItf, SLObjectItf *, SLDataSource *, SLDataSink *, SLuint32, const SLInterfaceID *, const SLboolean *);
	void *CreateAudioRecorder, *CreateMidiPlayer, *CreateListener, *Create3DGroup;
	SLresult (*CreateOutputMix)(SLEngineItf, SLObjectItf *, SLuint32, const SLInterfaceID *, const SLboolean *);
};

struct SLPlayItf_;
typedef const struct SLPlayItf_ *const *SLPlayItf;
struct SLPlayItf_ {
	SLresult (*SetPlayState)(SLPlayItf, SLuint32);
	SLresult (*GetPlayState)(SLPlayItf, SLuint32 *);
	void *GetDuration;
	SLresult (*GetPosition)(SLPlayItf, SLuint32 *);
};

typedef struct {
	SLuint32 count, index;
} QueueState;
struct SLQueueItf_;
typedef const struct SLQueueItf_ *const *SLQueueItf;
typedef void (*QueueCallback)(SLQueueItf, void *);
struct SLQueueItf_ {
	SLresult (*Enqueue)(SLQueueItf, const void *, SLuint32);
	SLresult (*Clear)(SLQueueItf);
	SLresult (*GetState)(SLQueueItf, QueueState *);
	SLresult (*RegisterCallback)(SLQueueItf, QueueCallback, void *);
};

struct SLVolumeItf_;
typedef const struct SLVolumeItf_ *const *SLVolumeItf;
struct SLVolumeItf_ {
	SLresult (*SetVolumeLevel)(SLVolumeItf, SLint16);
	SLresult (*GetVolumeLevel)(SLVolumeItf, SLint16 *);
	SLresult (*GetMaxVolumeLevel)(SLVolumeItf, SLint16 *);
	SLresult (*SetMute)(SLVolumeItf, SLboolean);
	SLresult (*GetMute)(SLVolumeItf, SLboolean *);
	SLresult (*EnableStereoPosition)(SLVolumeItf, SLboolean);
	SLresult (*IsEnabledStereoPosition)(SLVolumeItf, SLboolean *);
	SLresult (*SetStereoPosition)(SLVolumeItf, SLint16);
	SLresult (*GetStereoPosition)(SLVolumeItf, SLint16 *);
};

struct SLConfigurationItf_;
typedef const struct SLConfigurationItf_ *const *SLConfigurationItf;
struct SLConfigurationItf_ {
	SLresult (*SetConfiguration)(SLConfigurationItf, const char *, const void *, SLuint32);
	SLresult (*GetConfiguration)(SLConfigurationItf, const char *, SLuint32 *, void *);
	SLresult (*AcquireJavaProxy)(SLConfigurationItf, SLuint32, jobject *);
	SLresult (*ReleaseJavaProxy)(SLConfigurationItf, SLuint32);
};

SLresult slCreateEngine(SLObjectItf *, SLuint32, const void *, SLuint32, const SLInterfaceID *, const SLboolean *);

typedef struct {
	SLuint32 locatorType, numBuffers;
} Locator;
typedef struct {
	SLuint32 locatorType;
	SLObjectItf outputMix;
} MixLocator;
typedef struct {
	SLuint32 formatType, numChannels, samplesPerSec, bitsPerSample, containerSize, channelMask, endianness, representation;
} Format;

enum { simple_queue = 0x800007BD, data_format_pcm = 2, little_endian = 2 };

#define FN(name) Java_test_junit_OpenSlTest_##name

static SLObjectItf engine_object, mix_object, player_object;
static SLEngineItf engine;
static SLPlayItf play;
static SLQueueItf queue;
static SLVolumeItf volume;
static SLConfigurationItf configuration;
static int callbacks;
static short pcm[4][24000 * 2];

static void on_buffer(SLQueueItf q, void *context) { __atomic_add_fetch(&callbacks, 1, __ATOMIC_SEQ_CST); }

static SLresult create_player(SLObjectItf *out, Locator *locator, Format *format, int with_volume, int with_sink)
{
	MixLocator mix = {4, mix_object};
	SLDataSource source = {locator, format};
	SLDataSink sink = {with_sink ? &mix : 0, 0};
	SLInterfaceID ids[2] = {SL_IID_ANDROIDSIMPLEBUFFERQUEUE, SL_IID_VOLUME};
	SLboolean required[2] = {1, 1};
	return (*engine)->CreateAudioPlayer(engine, out, &source, &sink, with_volume ? 2 : 1, ids, required);
}

static Format stereo16(void) { return (Format){data_format_pcm, 2, 48000000, 16, 16, 3, little_endian, 0}; }

jobject FN(iid)(JNIEnv *env, jobject cls, int i)
{
	static const char hex[] = "0123456789abcdef";
	const unsigned char *bytes = (const unsigned char *)*iids[i];
	char text[33];
	for (int b = 0; b < 16; b++) {
		text[2 * b] = hex[bytes[b] >> 4];
		text[2 * b + 1] = hex[bytes[b] & 15];
	}
	text[32] = 0;
	return ((jobject (*)(JNIEnv *, const char *))(*env)[new_string_utf])(env, text);
}

int FN(createEngine)(JNIEnv *env, jobject cls)
{
	SLresult r = slCreateEngine(&engine_object, 0, 0, 0, 0, 0);
	if (!r)
		r = (*engine_object)->Realize(engine_object, 0);
	if (!r)
		r = (*engine_object)->GetInterface(engine_object, SL_IID_ENGINE, &engine);
	if (!r)
		r = (*engine)->CreateOutputMix(engine, &mix_object, 0, 0, 0);
	return r ? r : (*mix_object)->Realize(mix_object, 0);
}

void FN(destroyPlayer)(JNIEnv *env, jobject cls)
{
	if (player_object)
		(*player_object)->Destroy(player_object);
	player_object = 0;
}

void FN(destroyEngine)(JNIEnv *env, jobject cls)
{
	(*mix_object)->Destroy(mix_object);
	(*engine_object)->Destroy(engine_object);
}

int FN(format)(JNIEnv *env, jobject cls, int type, int channels, int rate, int bits, int container, int mask, int endian, int representation)
{
	Locator locator = {simple_queue, 2};
	Format format = {type, channels, rate * 1000u, bits, container, mask, endian, representation};
	SLObjectItf object = 0;
	SLresult r = create_player(&object, &locator, &format, 0, 1);
	if (r)
		return r;
	r = (*object)->Realize(object, 0);
	(*object)->Destroy(object);
	return r ? 100 + r : 0;
}

int FN(locator)(JNIEnv *env, jobject cls, int type, int buffers)
{
	Locator locator = {type, buffers};
	Format format = stereo16();
	SLObjectItf object = 0;
	SLresult r = create_player(&object, &locator, &format, 0, 1);
	if (!r)
		(*object)->Destroy(object);
	return r;
}

int FN(playerWithout)(JNIEnv *env, jobject cls, int part)
{
	Locator locator = {simple_queue, 2};
	Format format = stereo16();
	SLDataSource source = {&locator, &format};
	SLObjectItf object = 0;
	SLresult r;
	if (part == 0)
		r = (*engine)->CreateAudioPlayer(engine, &object, 0, 0, 0, 0, 0);
	else if (part == 1)
		r = create_player(&object, 0, &format, 0, 1);
	else if (part == 2)
		r = create_player(&object, &locator, 0, 0, 1);
	else if (part == 3)
		r = (*engine)->CreateAudioPlayer(engine, &object, &source, 0, 0, 0, 0);
	else
		r = create_player(&object, &locator, &format, 0, 0);
	if (!r && object)
		(*object)->Destroy(object);
	return r;
}

int FN(createPlayer)(JNIEnv *env, jobject cls, unsigned char with_volume)
{
	Locator locator = {simple_queue, 8};
	Format format = stereo16();
	callbacks = 0;
	SLresult r = create_player(&player_object, &locator, &format, with_volume, 1);
	if (!r)
		r = (*player_object)->Realize(player_object, 0);
	if (!r)
		r = (*player_object)->GetInterface(player_object, SL_IID_PLAY, &play);
	if (!r)
		r = (*player_object)->GetInterface(player_object, SL_IID_ANDROIDSIMPLEBUFFERQUEUE, &queue);
	if (!r)
		r = (*queue)->RegisterCallback(queue, on_buffer, 0);
	return r ? r : (*player_object)->GetInterface(player_object, SL_IID_VOLUME, &volume);
}

int FN(enqueue)(JNIEnv *env, jobject cls, int buffer, int frames) { return (*queue)->Enqueue(queue, buffer < 0 ? 0 : pcm[buffer], frames * 4); }
int FN(clear)(JNIEnv *env, jobject cls) { return (*queue)->Clear(queue); }
int FN(registerCallback)(JNIEnv *env, jobject cls) { return (*queue)->RegisterCallback(queue, on_buffer, 0); }
int FN(callbacks)(JNIEnv *env, jobject cls) { return __atomic_load_n(&callbacks, __ATOMIC_SEQ_CST); }
int FN(queueStateWithoutResult)(JNIEnv *env, jobject cls) { return (*queue)->GetState(queue, 0); }

int FN(queueState)(JNIEnv *env, jobject cls, unsigned char index)
{
	QueueState state = {99, 99};
	SLresult r = (*queue)->GetState(queue, &state);
	return r ? -(int)r : (int)(index ? state.index : state.count);
}

int FN(setState)(JNIEnv *env, jobject cls, int state) { return (*play)->SetPlayState(play, state); }

int FN(getState)(JNIEnv *env, jobject cls)
{
	SLuint32 state = 0;
	SLresult r = (*play)->GetPlayState(play, &state);
	return r ? -(int)r : (int)state;
}

int FN(position)(JNIEnv *env, jobject cls)
{
	SLuint32 ms = 0;
	SLresult r = (*play)->GetPosition(play, &ms);
	return r ? -(int)r : (int)ms;
}

int FN(setLevel)(JNIEnv *env, jobject cls, int level) { return (*volume)->SetVolumeLevel(volume, (SLint16)level); }
int FN(setMute)(JNIEnv *env, jobject cls, int mute) { return (*volume)->SetMute(volume, mute); }
int FN(setPan)(JNIEnv *env, jobject cls, int pan) { return (*volume)->SetStereoPosition(volume, (SLint16)pan); }
int FN(enablePan)(JNIEnv *env, jobject cls, int enabled) { return (*volume)->EnableStereoPosition(volume, enabled); }
int FN(levelWithoutResult)(JNIEnv *env, jobject cls) { return (*volume)->GetVolumeLevel(volume, 0); }

#define GETTER(name, method, type) \
	int FN(name)(JNIEnv *env, jobject cls) \
	{ \
		type value = 99; \
		SLresult r = (*volume)->method(volume, &value); \
		return r ? 1000 + (int)r : (int)value; \
	}

GETTER(level, GetVolumeLevel, SLint16)
GETTER(maxLevel, GetMaxVolumeLevel, SLint16)
GETTER(mute, GetMute, SLboolean)
GETTER(pan, GetStereoPosition, SLint16)
GETTER(panEnabled, IsEnabledStereoPosition, SLboolean)

static const char *const keys[] = {"androidPlaybackStreamType", "androidPerformanceMode", "unknown"};

int FN(createConfiguredPlayer)(JNIEnv *env, jobject cls, unsigned char with_configuration)
{
	Locator locator = {simple_queue, 2};
	Format format = stereo16();
	MixLocator mix = {4, mix_object};
	SLDataSource source = {&locator, &format};
	SLDataSink sink = {&mix, 0};
	SLInterfaceID ids[2] = {SL_IID_ANDROIDSIMPLEBUFFERQUEUE, SL_IID_ANDROIDCONFIGURATION};
	SLboolean required[2] = {1, 1};
	SLresult r = (*engine)->CreateAudioPlayer(engine, &player_object, &source, &sink, with_configuration ? 2 : 1, ids, required);
	return r ? r : (*player_object)->GetInterface(player_object, SL_IID_ANDROIDCONFIGURATION, &configuration);
}

int FN(realizePlayer)(JNIEnv *env, jobject cls) { return (*player_object)->Realize(player_object, 0); }
int FN(setConfiguration)(JNIEnv *env, jobject cls, int key, int value, int size) { return (*configuration)->SetConfiguration(configuration, keys[key], &value, size); }
int FN(configurationSize)(JNIEnv *env, jobject cls, int key)
{
	SLuint32 size = 0;
	SLresult r = (*configuration)->GetConfiguration(configuration, keys[key], &size, 0);
	return r ? 1000 + r : size;
}

int FN(configuration)(JNIEnv *env, jobject cls, int key, int size)
{
	SLuint32 value = 99, room = size;
	SLresult r = (*configuration)->GetConfiguration(configuration, keys[key], &room, &value);
	return r ? 1000 + r : value;
}

jobject FN(acquireProxy)(JNIEnv *env, jobject cls)
{
	jobject proxy = 0;
	return (*configuration)->AcquireJavaProxy(configuration, 1, &proxy) ? 0 : proxy;
}

int FN(acquireProxyResult)(JNIEnv *env, jobject cls, int type)
{
	jobject proxy = 0;
	return (*configuration)->AcquireJavaProxy(configuration, type, &proxy);
}

int FN(releaseProxy)(JNIEnv *env, jobject cls, int type) { return (*configuration)->ReleaseJavaProxy(configuration, type); }
