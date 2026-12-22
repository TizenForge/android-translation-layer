#ifdef ATLTV_FFMPEG_DIR
extern "C" {
}
#endif
#include "media/retriever.h"

namespace retriever {

std::mutex sources_mutex;

std::map<jlong, std::shared_ptr<Source>> sources;

jlong last_source = 0;

// A close on one thread must not free a source that a frame call on another thread uses.
std::shared_ptr<Source> source_of(jlong id)
{
	std::lock_guard lock(sources_mutex);
	auto it = sources.find(id);
	return it == sources.end() ? nullptr : it->second;
}

jlong add_source(Source *s)
{
	if (!s)
		return 0;
	std::lock_guard lock(sources_mutex);
	sources[++last_source] = std::shared_ptr<Source>(s);
	return last_source;
}

std::shared_ptr<Source> remove_source(jlong id)
{
	std::lock_guard lock(sources_mutex);
	auto it = sources.find(id);
	if (it == sources.end())
		return nullptr;
	std::shared_ptr<Source> s = it->second;
	sources.erase(it);
	return s;
}

Source *opened(Source *s, const char *backend)
{
	if (s)
		LOG("media: retriever %s: video %d, audio %d, %lldx%lld, rotation %lld, %lld ms, %lld frames", backend, s->info.video, s->info.audio,
		    (long long)s->info.width, (long long)s->info.height, (long long)s->info.rotation, (long long)s->info.duration_ms,
		    (long long)s->info.frames);
	return s;
}

Source *open_source(const char *uri, int fd, int64_t offset, int64_t length)
{
	if (Source *s = opened(open_tizen(uri, fd, offset, length), "metadata_extractor"))
		return s;
#ifdef ATLTV_FFMPEG_DIR
	if (Source *s = opened(open_ffmpeg(uri, fd, offset, length), "ffmpeg"))
		return s;
#endif
	LOG("media: retriever: no backend opened the source (tizen library %s)", atltv_metadata_available() ? "loaded" : "missing");
	return nullptr;
}

}

EXPORT jlong Java_android_media_MediaMetadataRetriever_native_1open(JNIEnv *env, jclass, jstring juri, jint fd, jlong offset, jlong length)
{
	std::string uri;
	if (juri) {
		const char *chars = env->GetStringUTFChars(juri, nullptr);
		uri = chars;
		env->ReleaseStringUTFChars(juri, chars);
	}
	return retriever::add_source(retriever::open_source(juri ? uri.c_str() : nullptr, fd, offset, length));
}

EXPORT jlongArray Java_android_media_MediaMetadataRetriever_native_1info(JNIEnv *env, jclass, jlong h)
{
	std::shared_ptr<retriever::Source> s = retriever::source_of(h);
	if (!s)
		return nullptr;
	const retriever::Info &info = s->info;
	jlong values[] = {info.duration_ms, info.width, info.height, info.rotation, info.video, info.audio, info.frames};
	jlongArray array = env->NewLongArray(7);
	if (array)
		env->SetLongArrayRegion(array, 0, 7, values);
	return array;
}

EXPORT jintArray Java_android_media_MediaMetadataRetriever_native_1frame(JNIEnv *env, jclass, jlong h, jlong time_us, jint option, jint index,
                                                                         jintArray size)
{
	std::shared_ptr<retriever::Source> s = retriever::source_of(h);
	if (!s)
		return nullptr;
	retriever::Frame frame;
	{
		std::lock_guard lock(s->mutex);
		if (!(index >= 0 ? s->frame_at_index(index, frame) : s->frame_at(time_us, option, frame)))
			return nullptr;
	}
	int64_t angle = s->info.rotation;
	jint dims[] = {retriever::swaps_size(angle) ? frame.height : frame.width, retriever::swaps_size(angle) ? frame.width : frame.height};
	jsize count = (jsize)frame.width * frame.height;
	jintArray pixels = env->NewIntArray(count);
	if (!pixels) {
		env->ExceptionClear();
		LOG("media: retriever cannot allocate %dx%d pixels", frame.width, frame.height);
		return nullptr;
	}
	void *dst = env->GetPrimitiveArrayCritical(pixels, nullptr);
	if (!dst)
		return nullptr;
	retriever::write_rotated(frame, angle, static_cast<uint32_t *>(dst));
	env->ReleasePrimitiveArrayCritical(pixels, dst, 0);
	env->SetIntArrayRegion(size, 0, 2, dims);
	return pixels;
}

EXPORT jbyteArray Java_android_media_MediaMetadataRetriever_native_1picture(JNIEnv *env, jclass, jlong h)
{
	std::shared_ptr<retriever::Source> s = retriever::source_of(h);
	if (!s)
		return nullptr;
	std::vector<uint8_t> bytes;
	{
		std::lock_guard lock(s->mutex);
		bytes = s->picture();
	}
	if (bytes.empty())
		return nullptr;
	jbyteArray array = env->NewByteArray(bytes.size());
	if (!array) {
		env->ExceptionClear();
		return nullptr;
	}
	env->SetByteArrayRegion(array, 0, bytes.size(), reinterpret_cast<const jbyte *>(bytes.data()));
	return array;
}

EXPORT void Java_android_media_MediaMetadataRetriever_native_1close(JNIEnv *, jclass, jlong h)
{
	retriever::remove_source(h);
}
