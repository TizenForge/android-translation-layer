#include "backend.h"
#include <dlfcn.h>
#include <jni.h>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <algorithm>
#include <vector>

// The TV has FFmpeg 4.4 and the desktop build has a newer FFmpeg, so this file uses no FFmpeg header.
// It reads only the start of AVCodec, AVCodecParameters, AVPacket and AVFrame, which is the same in both.
namespace {

struct AvCodecHead {
	const char *name;
	const char *long_name;
	int type;
	int id;
};

struct AvParametersHead {
	int codec_type;
	int codec_id;
	uint32_t codec_tag;
	uint8_t *extradata;
	int extradata_size;
};

struct AvPacketHead {
	void *buf;
	int64_t pts;
	int64_t dts;
	uint8_t *data;
	int size;
};

struct AvFrameHead {
	uint8_t *data[8];
	int linesize[8];
	uint8_t **extended_data;
	int width, height;
	int nb_samples;
	int format;
};

struct ChannelLayoutHead {
	int order;
	int nb_channels;
	uint64_t mask;
	void *opaque;
};

struct Av {
	void *(*find_decoder_by_name)(const char *);
	void *(*alloc_context3)(const void *);
	void (*free_context)(void **);
	void *(*parameters_alloc)();
	void (*parameters_free)(void **);
	int (*parameters_to_context)(void *, const void *);
	int (*open2)(void *, const void *, void **);
	int (*send_packet)(void *, const void *);
	int (*receive_frame)(void *, void *);
	void (*flush_buffers)(void *);
	void *(*packet_alloc)();
	void (*packet_free)(void **);
	void *(*frame_alloc)();
	void (*frame_free)(void **);
	void (*frame_unref)(void *);
	void *(*malloc)(size_t);
	int (*opt_get_int)(void *, const char *, int, int64_t *);
	int (*opt_get)(void *, const char *, int, uint8_t **);
	void (*free)(void *);
	int (*layout_from_string)(ChannelLayoutHead *, const char *);
	void (*layout_uninit)(ChannelLayoutHead *);
};

template <typename F> void bind(void *lib, const char *name, F &out)
{
	out = lib ? reinterpret_cast<F>(dlsym(lib, name)) : nullptr;
}

const Av *load()
{
#ifdef ATLTV_FFMPEG_DIR
	void *avutil = dlopen(ATLTV_FFMPEG_DIR "/libavutil.so", RTLD_NOW);
	void *avcodec = dlopen(ATLTV_FFMPEG_DIR "/libavcodec.so", RTLD_NOW);
#else
	void *avutil = dlopen("libavutil.so.56", RTLD_NOW);
	void *avcodec = dlopen("libavcodec.so.58", RTLD_NOW);
#endif
	if (!avutil || !avcodec) {
		LOG("media: no software audio decoder, %s", dlerror());
		return nullptr;
	}
	static Av av;
	bind(avcodec, "avcodec_find_decoder_by_name", av.find_decoder_by_name);
	bind(avcodec, "avcodec_alloc_context3", av.alloc_context3);
	bind(avcodec, "avcodec_free_context", av.free_context);
	bind(avcodec, "avcodec_parameters_alloc", av.parameters_alloc);
	bind(avcodec, "avcodec_parameters_free", av.parameters_free);
	bind(avcodec, "avcodec_parameters_to_context", av.parameters_to_context);
	bind(avcodec, "avcodec_open2", av.open2);
	bind(avcodec, "avcodec_send_packet", av.send_packet);
	bind(avcodec, "avcodec_receive_frame", av.receive_frame);
	bind(avcodec, "avcodec_flush_buffers", av.flush_buffers);
	bind(avcodec, "av_packet_alloc", av.packet_alloc);
	bind(avcodec, "av_packet_free", av.packet_free);
	bind(avutil, "av_frame_alloc", av.frame_alloc);
	bind(avutil, "av_frame_free", av.frame_free);
	bind(avutil, "av_frame_unref", av.frame_unref);
	bind(avutil, "av_malloc", av.malloc);
	bind(avutil, "av_opt_get_int", av.opt_get_int);
	bind(avutil, "av_opt_get", av.opt_get);
	bind(avutil, "av_free", av.free);
	bind(avutil, "av_channel_layout_from_string", av.layout_from_string);
	bind(avutil, "av_channel_layout_uninit", av.layout_uninit);
	void **all = reinterpret_cast<void **>(&av);
	for (size_t i = 0; i < offsetof(Av, layout_from_string) / sizeof(void *); i++) {
		if (!all[i]) {
			LOG("media: no software audio decoder, symbol %zu is missing", i);
			return nullptr;
		}
	}
	return &av;
}

const Av *av()
{
	static const Av *api = load();
	return api;
}

struct Decoder {
	void *context = nullptr;
	void *packet = nullptr;
	void *frame = nullptr;
	int rate = 0;
	int channels = 0;
	std::vector<jshort> pcm;
};

void destroy(Decoder *d)
{
	const Av *a = av();
	if (d->frame)
		a->frame_free(&d->frame);
	if (d->packet)
		a->packet_free(&d->packet);
	if (d->context)
		a->free_context(&d->context);
	delete d;
}

int channel_count(const Av *a, void *context)
{
	int64_t value = 0;
	if (a->opt_get_int(context, "ac", 0, &value) == 0 && value > 0)
		return (int)value;
	uint8_t *text = nullptr;
	if (!a->layout_from_string || a->opt_get(context, "ch_layout", 0, &text) != 0 || !text)
		return 0;
	ChannelLayoutHead layout = {};
	int count = a->layout_from_string(&layout, reinterpret_cast<const char *>(text)) == 0 ? layout.nb_channels : 0;
	if (a->layout_uninit)
		a->layout_uninit(&layout);
	a->free(text);
	return count;
}

float sample(const AvFrameHead *f, int format, int channels, int channel, int i)
{
	enum { u8, s16, s32, flt, dbl, u8p, s16p, s32p, fltp, dblp };
	bool planar = format >= u8p;
	const uint8_t *base = planar ? f->extended_data[channel] : f->extended_data[0];
	int index = planar ? i : i * channels + channel;
	switch (planar ? format - u8p : format) {
	case u8:
		return (base[index] - 128) / 128.0f;
	case s16:
		return reinterpret_cast<const int16_t *>(base)[index] / 32768.0f;
	case s32:
		return reinterpret_cast<const int32_t *>(base)[index] / 2147483648.0f;
	case flt:
		return reinterpret_cast<const float *>(base)[index];
	case dbl:
		return (float)reinterpret_cast<const double *>(base)[index];
	}
	return 0;
}

jshort clip(float v)
{
	return (jshort)std::clamp(v * 32767.0f, -32768.0f, 32767.0f);
}

// The TV output has two channels. 5.1 mixes the centre and the surround channels into the front pair.
void append(Decoder *d, const AvFrameHead *f)
{
	int in = d->channels, out = std::min(in, 2);
	for (int i = 0; i < f->nb_samples; i++) {
		if (in >= 6) {
			float c = 0.7071f * sample(f, f->format, in, 2, i);
			float l = sample(f, f->format, in, 0, i) + c + 0.7071f * sample(f, f->format, in, 4, i);
			float r = sample(f, f->format, in, 1, i) + c + 0.7071f * sample(f, f->format, in, 5, i);
			d->pcm.push_back(clip(l * 0.4142f));
			d->pcm.push_back(clip(r * 0.4142f));
			continue;
		}
		for (int c = 0; c < out; c++)
			d->pcm.push_back(clip(sample(f, f->format, in, c, i)));
	}
}

Decoder *handle(jlong h) { return reinterpret_cast<Decoder *>(h); }

}

EXPORT jlong Java_android_media_SoftAudioPlayer_native_1open(JNIEnv *env, jclass, jstring name, jbyteArray extradata)
{
	const Av *a = av();
	if (!a)
		return 0;
	const char *text = env->GetStringUTFChars(name, nullptr);
	const void *codec = a->find_decoder_by_name(text);
	if (!codec) {
		LOG("media: no software decoder %s", text);
		env->ReleaseStringUTFChars(name, text);
		return 0;
	}
	auto *d = new Decoder;
	d->context = a->alloc_context3(codec);
	void *parameters = a->parameters_alloc();
	auto *p = static_cast<AvParametersHead *>(parameters);
	p->codec_type = static_cast<const AvCodecHead *>(codec)->type;
	p->codec_id = static_cast<const AvCodecHead *>(codec)->id;
	if (extradata) {
		jsize size = env->GetArrayLength(extradata);
		constexpr int padding = 64;
		p->extradata = static_cast<uint8_t *>(a->malloc(size + padding));
		memset(p->extradata, 0, size + padding);
		env->GetByteArrayRegion(extradata, 0, size, reinterpret_cast<jbyte *>(p->extradata));
		p->extradata_size = size;
	}
	int rc = a->parameters_to_context(d->context, parameters);
	a->parameters_free(&parameters);
	if (rc == 0)
		rc = a->open2(d->context, codec, nullptr);
	d->packet = a->packet_alloc();
	d->frame = a->frame_alloc();
	LOG("media: software decoder %s: %d", text, rc);
	env->ReleaseStringUTFChars(name, text);
	if (rc != 0 || !d->packet || !d->frame) {
		destroy(d);
		return 0;
	}
	return reinterpret_cast<jlong>(d);
}

EXPORT jshortArray Java_android_media_SoftAudioPlayer_native_1decode(JNIEnv *env, jclass, jlong h, jobject buffer, jint size)
{
	const Av *a = av();
	Decoder *d = handle(h);
	auto *packet = static_cast<AvPacketHead *>(d->packet);
	packet->data = buffer ? static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer)) : nullptr;
	packet->size = buffer ? size : 0;
	int rc = a->send_packet(d->context, buffer ? d->packet : nullptr);
	packet->data = nullptr;
	packet->size = 0;
	if (rc < 0 && buffer)
		LOG("media: software decode -> %d", rc);
	d->pcm.clear();
	while (a->receive_frame(d->context, d->frame) == 0) {
		auto *f = static_cast<AvFrameHead *>(d->frame);
		if (!d->channels) {
			int64_t rate = 0;
			a->opt_get_int(d->context, "ar", 0, &rate);
			d->rate = (int)rate;
			d->channels = channel_count(a, d->context);
			LOG("media: software audio %d Hz, %d channels, format %d", d->rate, d->channels, f->format);
		}
		if (d->channels > 0 && f->format >= 0 && f->format <= 9)
			append(d, f);
		a->frame_unref(d->frame);
	}
	jshortArray out = env->NewShortArray((jsize)d->pcm.size());
	env->SetShortArrayRegion(out, 0, (jsize)d->pcm.size(), d->pcm.data());
	return out;
}

EXPORT jint Java_android_media_SoftAudioPlayer_native_1rate(JNIEnv *, jclass, jlong h) { return handle(h)->rate; }

EXPORT jint Java_android_media_SoftAudioPlayer_native_1channels(JNIEnv *, jclass, jlong h) { return std::min(handle(h)->channels, 2); }

EXPORT void Java_android_media_SoftAudioPlayer_native_1flush(JNIEnv *, jclass, jlong h) { av()->flush_buffers(handle(h)->context); }

EXPORT void Java_android_media_SoftAudioPlayer_native_1close(JNIEnv *, jclass, jlong h) { destroy(handle(h)); }
