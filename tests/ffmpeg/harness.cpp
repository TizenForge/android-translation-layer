// Runs the JNI code of AvDemuxer and SoftAudioPlayer without ART: harness <clip> <output folder>.
// It prints each track and each sample. The folder gets the PCM of each audio track, and the packets for the test of the host.
#include <jni.h>

#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

void log_time() {}

namespace {

typedef std::vector<uint8_t> Bytes;

struct Object {
	Bytes bytes;
	std::string text;
};

Object *object(jobject o) { return reinterpret_cast<Object *>(o); }
template <typename T> T make(Bytes bytes, std::string text = "") { return reinterpret_cast<T>(new Object{std::move(bytes), std::move(text)}); }
template <typename T, typename E> T make_array(JNIEnv *, jsize n) { return make<T>(Bytes(n * sizeof(E))); }
template <typename T, typename E> void set_region(JNIEnv *, T array, jsize start, jsize n, const E *in)
{
	memcpy(object(array)->bytes.data() + start * sizeof(E), in, n * sizeof(E));
}

FILE *clip;

jint read_some(JNIEnv *, jobject, jmethodID, va_list args)
{
	jlong position = va_arg(args, jlong);
	Object *buffer = object(va_arg(args, jobject));
	jint offset = va_arg(args, jint), size = va_arg(args, jint);
	fseek(clip, position, SEEK_SET);
	size_t n = fread(buffer->bytes.data() + offset, 1, size, clip);
	return n ? n : -1;
}

JNINativeInterface functions()
{
	JNINativeInterface f = {};
	f.GetObjectClass = [](JNIEnv *, jobject) { return jclass(); };
	f.GetMethodID = [](JNIEnv *, jclass, const char *, const char *) { return jmethodID(); };
	f.NewGlobalRef = [](JNIEnv *, jobject o) { return o; };
	f.DeleteGlobalRef = [](JNIEnv *, jobject) {};
	f.DeleteLocalRef = [](JNIEnv *, jobject) {};
	f.CallIntMethodV = read_some;
	f.ExceptionCheck = [](JNIEnv *) { return jboolean(); };
	f.NewStringUTF = [](JNIEnv *, const char *text) { return make<jstring>({}, text); };
	f.GetStringUTFChars = [](JNIEnv *, jstring s, jboolean *) { return object(s)->text.c_str(); };
	f.ReleaseStringUTFChars = [](JNIEnv *, jstring, const char *) {};
	f.GetArrayLength = [](JNIEnv *, jarray a) { return jsize(object(a)->bytes.size()); };
	f.NewByteArray = make_array<jbyteArray, jbyte>;
	f.NewShortArray = make_array<jshortArray, jshort>;
	f.NewLongArray = make_array<jlongArray, jlong>;
	f.SetByteArrayRegion = set_region<jbyteArray, jbyte>;
	f.SetShortArrayRegion = set_region<jshortArray, jshort>;
	f.SetLongArrayRegion = set_region<jlongArray, jlong>;
	f.GetByteArrayRegion = [](JNIEnv *, jbyteArray a, jsize start, jsize n, jbyte *out) { memcpy(out, object(a)->bytes.data() + start, n); };
	f.GetDirectBufferAddress = [](JNIEnv *, jobject o) -> void * { return object(o)->bytes.data(); };
	return f;
}

uint32_t sum(const Bytes &bytes)
{
	uint32_t hash = 2166136261u;
	for (uint8_t byte : bytes)
		hash = (hash ^ byte) * 16777619u;
	return hash;
}

// As SoftAudioPlayer.extradata.
Bytes extradata(const std::string &mime, const std::vector<Bytes> &csd)
{
	if (csd.empty())
		return {};
	Bytes out;
	if (mime == "audio/vorbis") {
		const Bytes comment = {3, 'v', 'o', 'r', 'b', 'i', 's', 0, 0, 0, 0, 0, 0, 0, 0, 1};
		out = {2, (uint8_t)csd[0].size(), (uint8_t)comment.size()};
		out.insert(out.end(), csd[0].begin(), csd[0].end());
		out.insert(out.end(), comment.begin(), comment.end());
		out.insert(out.end(), csd[1].begin(), csd[1].end());
		return out;
	}
	if (mime == "audio/alac")
		out = {0, 0, 0, (uint8_t)(12 + csd[0].size()), 'a', 'l', 'a', 'c', 0, 0, 0, 0};
	out.insert(out.end(), csd[0].begin(), csd[0].end());
	return out;
}

const struct {
	const char *mime, *decoder;
} DECODERS[] = {
	{"audio/mp4a-latm", "aac"}, {"audio/mpeg", "mp3float"}, {"audio/ac3", "ac3"}, {"audio/eac3", "eac3"},
	{"audio/opus", "opus"}, {"audio/flac", "flac"}, {"audio/vorbis", "vorbis"}, {"audio/alac", "alac"},
};

struct Track {
	std::string mime;
	jlong decoder = 0;
	FILE *pcm = nullptr, *packets = nullptr;
	Bytes stream;
};

void write_packet(FILE *out, const Bytes &bytes)
{
	uint32_t size = bytes.size();
	fwrite(&size, 4, 1, out);
	fwrite(bytes.data(), 1, size, out);
}

}

extern "C" {
jlong Java_android_media_AvDemuxer_native_1open(JNIEnv *, jclass, jobject, jlong);
jint Java_android_media_AvDemuxer_native_1count(JNIEnv *, jclass, jlong);
jstring Java_android_media_AvDemuxer_native_1mime(JNIEnv *, jclass, jlong, jint);
jbyteArray Java_android_media_AvDemuxer_native_1csd(JNIEnv *, jclass, jlong, jint, jint);
jbyteArray Java_android_media_AvDemuxer_native_1hdr_1static_1info(JNIEnv *, jclass, jlong, jint);
jlongArray Java_android_media_AvDemuxer_native_1info(JNIEnv *, jclass, jlong, jint);
void Java_android_media_AvDemuxer_native_1select(JNIEnv *, jclass, jlong, jint, jboolean);
void Java_android_media_AvDemuxer_native_1seek(JNIEnv *, jclass, jlong, jlong, jint);
jboolean Java_android_media_AvDemuxer_native_1advance(JNIEnv *, jclass, jlong);
jint Java_android_media_AvDemuxer_native_1sample(JNIEnv *, jclass, jlong, jlongArray);
void Java_android_media_AvDemuxer_native_1copy(JNIEnv *, jclass, jlong, jobject, jbyteArray, jint);
void Java_android_media_AvDemuxer_native_1close(JNIEnv *, jclass, jlong);
jlong Java_android_media_SoftAudioPlayer_native_1open(JNIEnv *, jclass, jstring, jbyteArray);
jshortArray Java_android_media_SoftAudioPlayer_native_1decode(JNIEnv *, jclass, jlong, jobject, jint);
jint Java_android_media_SoftAudioPlayer_native_1rate(JNIEnv *, jclass, jlong);
jint Java_android_media_SoftAudioPlayer_native_1channels(JNIEnv *, jclass, jlong);
void Java_android_media_SoftAudioPlayer_native_1close(JNIEnv *, jclass, jlong);
}

static void print_sample(const jlong *values, int track, const Bytes &data)
{
	printf("sample %d %lld %lld %08x\n", track, (long long)values[0], (long long)values[2], sum(data));
}

int main(int argc, char **argv)
{
	if (argc != 3 || !(clip = fopen(argv[1], "rb")))
		return 2;
	const JNINativeInterface table = functions();
	JNIEnv environment = {&table};
	JNIEnv *env = &environment;
	std::string folder = argv[2];
	fseek(clip, 0, SEEK_END);
	jobject source = make<jobject>({});
	jlong demuxer = Java_android_media_AvDemuxer_native_1open(env, nullptr, source, ftell(clip));
	if (!demuxer) {
		puts("no demuxer");
		return 1;
	}
	std::vector<Track> tracks(Java_android_media_AvDemuxer_native_1count(env, nullptr, demuxer));
	for (size_t i = 0; i < tracks.size(); i++) {
		Track &t = tracks[i];
		t.mime = object(Java_android_media_AvDemuxer_native_1mime(env, nullptr, demuxer, i))->text;
		std::vector<Bytes> csd;
		while (jbyteArray data = Java_android_media_AvDemuxer_native_1csd(env, nullptr, demuxer, i, csd.size()))
			csd.push_back(object(data)->bytes);
		printf("track %zu mime=%s csd=", i, t.mime.c_str());
		for (const Bytes &data : csd)
			printf("%zu:%08x,", data.size(), sum(data));
		const Bytes &bytes = object(Java_android_media_AvDemuxer_native_1info(env, nullptr, demuxer, i))->bytes;
		static const char *const names[] = {"duration", "width", "height", "rate", "channels", "rotation", "fps", "bitrate", "pcm",
		                                    "big-endian", "sar-width", "sar-height", "range", "primaries", "transfer", "id", "profile"};
		for (size_t n = 0; n < bytes.size() / 8; n++) {
			jlong value;
			memcpy(&value, bytes.data() + n * 8, 8);
			printf(" %s=%lld", names[n], (long long)value);
		}
		jbyteArray hdr = Java_android_media_AvDemuxer_native_1hdr_1static_1info(env, nullptr, demuxer, i);
		printf(" hdr=%08x\n", hdr ? sum(object(hdr)->bytes) : 0);
		Java_android_media_AvDemuxer_native_1select(env, nullptr, demuxer, i, true);
		for (auto &decoder : DECODERS) {
			if (t.mime != decoder.mime)
				continue;
			Bytes data = extradata(t.mime, csd);
			t.decoder = Java_android_media_SoftAudioPlayer_native_1open(env, nullptr, make<jstring>({}, decoder.decoder),
			                                                            data.empty() ? nullptr : make<jbyteArray>(data));
			printf("decoder %s %s\n", decoder.decoder, t.decoder ? "opens" : "is absent");
			if (t.decoder)
				t.pcm = fopen((folder + "/" + std::to_string(i) + ".s16").c_str(), "wb");
			t.packets = fopen((folder + "/" + std::to_string(i) + ".packets").c_str(), "wb");
			write_packet(t.packets, data);
		}
	}

	jlongArray info = env->NewLongArray(3);
	const auto *values = reinterpret_cast<const jlong *>(object(info)->bytes.data());
	auto current = [&](Bytes &data) {
		int track = Java_android_media_AvDemuxer_native_1sample(env, nullptr, demuxer, info);
		data.assign(track < 0 ? 0 : values[1], 0);
		if (track >= 0) {
			jobject buffer = make<jobject>(data);
			Java_android_media_AvDemuxer_native_1copy(env, nullptr, demuxer, buffer, nullptr, 0);
			data = object(buffer)->bytes;
		}
		return track;
	};
	auto decode = [&](Track &t, jobject buffer, size_t size) {
		const Bytes &pcm = object(Java_android_media_SoftAudioPlayer_native_1decode(env, nullptr, t.decoder, buffer, size))->bytes;
		fwrite(pcm.data(), 1, pcm.size(), t.pcm);
	};
	Bytes data;
	for (int track; (track = current(data)) >= 0;) {
		print_sample(values, track, data);
		Track &t = tracks[track];
		t.stream.insert(t.stream.end(), data.begin(), data.end());
		if (t.packets)
			write_packet(t.packets, data);
		if (t.decoder) {
			size_t size = data.size();
			data.resize(size + 64);
			decode(t, make<jobject>(data), size);
		}
		if (!Java_android_media_AvDemuxer_native_1advance(env, nullptr, demuxer))
			break;
	}
	for (size_t i = 0; i < tracks.size(); i++) {
		Track &t = tracks[i];
		printf("stream %zu %zu bytes %08x\n", i, t.stream.size(), sum(t.stream));
		if (t.decoder) {
			decode(t, nullptr, 0);
			printf("sound %zu %d Hz %d channels\n", i, Java_android_media_SoftAudioPlayer_native_1rate(env, nullptr, t.decoder),
			       Java_android_media_SoftAudioPlayer_native_1channels(env, nullptr, t.decoder));
			Java_android_media_SoftAudioPlayer_native_1close(env, nullptr, t.decoder);
			fclose(t.pcm);
		}
		if (t.packets)
			fclose(t.packets);
	}
	for (int mode = 0; mode < 3; mode++) {
		Java_android_media_AvDemuxer_native_1seek(env, nullptr, demuxer, 1100000, mode);
		int track = current(data);
		printf("seek %d: ", mode);
		print_sample(values, track, data);
	}
	Java_android_media_AvDemuxer_native_1close(env, nullptr, demuxer);
}
