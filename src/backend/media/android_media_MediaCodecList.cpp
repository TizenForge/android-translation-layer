#include <strings.h>

#include <algorithm>
#include <map>
#include <string>
#include <vector>

#include "backend.h"

namespace {

std::vector<atltv_video_decoder> tv_decoders()
{
	// The S90C has fewer than 20 codecs in all decoders.
	std::vector<atltv_video_decoder> out(64);
	out.resize(std::min(out.size(), atltv_video_decoders(out.data(), out.size())));
	return out;
}

const std::vector<std::string> *tv_video_limits(const std::string &codec)
{
	static const auto &limits = *[] {
		static const std::map<std::string, std::vector<std::string>> aliases = {
			{"h264", {"H264", "AVC"}}, {"hevc", {"HEVC", "H265"}}, {"vp9", {"VP9"}}, {"av1", {"AV1"}},
		};
		auto *out = new std::map<std::string, std::vector<std::string>>;
		for (const auto &d : tv_decoders())
			for (const auto &[codec, names] : aliases)
				for (const auto &n : names)
					if (strcasecmp(d.name, n.c_str()) == 0 && d.width > 0 && d.height > 0 && d.fps > 0) {
						auto &points = (*out)[codec];
						points.push_back("performance-point-" + std::to_string(d.width) + "x" + std::to_string(d.height) + "-range");
						points.push_back(std::to_string(d.fps));
					}
		return out;
	}();
	auto it = limits.find(codec);
	return it == limits.end() ? nullptr : &it->second;
}

}

// The media_codecs.xml limits of each TV decoder. The fake player of the desktop build decodes nothing and publishes no video limits, as the emulator decoders.
// The video limits come from the TV decoder list when it has the codec. The audio limits come from the Samsung TV media specification (2022 and 2023 models), which lists
// 8 to 48 kHz for all codecs and 5.1 channels at most. The AC-3 frame header has only 32, 44.1 and 48 kHz, and E-AC-3 adds 16, 22.05 and 24 kHz.
EXPORT jobjectArray Java_android_media_MediaCodecList_native_1getCodecLimits(JNIEnv *env, jclass, jstring name)
{
	static const auto &video = *new std::map<std::string, std::vector<const char *>>{
		{"h264", {"performance-point-3840x2160-range", "30", "performance-point-1920x1080-range", "60"}},
		{"hevc", {"performance-point-3840x2160-range", "60"}},
		{"vp9", {"performance-point-3840x2160-range", "60"}},
	};
	static const auto &audio = *new std::map<std::string, std::vector<const char *>>{
		{"aac", {"sample-rate-ranges", "8000,11025,12000,16000,22050,24000,32000,44100,48000", "max-channel-count", "6"}},
		{"mp3", {"sample-rate-ranges", "8000,11025,12000,16000,22050,24000,32000,44100,48000", "max-channel-count", "2"}},
		{"ac3", {"sample-rate-ranges", "32000,44100,48000", "max-channel-count", "6"}},
		{"eac3", {"sample-rate-ranges", "16000,22050,24000,32000,44100,48000", "max-channel-count", "6"}},
		{"opus", {"sample-rate-ranges", "8000,11025,12000,16000,22050,24000,32000,44100,48000", "max-channel-count", "6"}},
		{"dts", {"sample-rate-ranges", "8000,11025,12000,16000,22050,24000,32000,44100,48000,88200,96000,176400,192000", "max-channel-count", "8"}},
		{"dts.hd", {"sample-rate-ranges", "8000,11025,12000,16000,22050,24000,32000,44100,48000,88200,96000,176400,192000", "max-channel-count", "8"}},
		{"truehd", {"sample-rate-ranges", "44100,48000,88200,96000,176400,192000", "max-channel-count", "8"}},
		{"flac", {"sample-rate-ranges", "8000-192000", "max-channel-count", "8"}},
		{"alac", {"sample-rate-ranges", "8000-192000", "max-channel-count", "8"}},
		{"vorbis", {"sample-rate-ranges", "8000-192000", "max-channel-count", "8"}},
	};
	bool real = atltv_media_tv_player();
	const char *chars = env->GetStringUTFChars(name, nullptr);
	std::vector<std::string> limits;
	if (auto it = audio.find(chars); it != audio.end())
		limits.assign(it->second.begin(), it->second.end());
	else if (const auto *tv = real ? tv_video_limits(chars) : nullptr)
		limits = *tv;
	else if (auto it = video.find(chars); real && it != video.end())
		limits.assign(it->second.begin(), it->second.end());
	env->ReleaseStringUTFChars(name, chars);
	jobjectArray out = env->NewObjectArray(limits.size(), env->FindClass("java/lang/String"), nullptr);
	for (size_t i = 0; i < limits.size(); i++) {
		jstring value = env->NewStringUTF(limits[i].c_str());
		env->SetObjectArrayElement(out, i, value);
		env->DeleteLocalRef(value);
	}
	return out;
}

EXPORT jboolean Java_android_media_MediaCodecList_native_1hasSoftwareCodec(JNIEnv *env, jclass, jstring name)
{
	const char *chars = env->GetStringUTFChars(name, nullptr);
	bool found = atltv_software_codec(chars);
	env->ReleaseStringUTFChars(name, chars);
	return found;
}

EXPORT jboolean Java_android_media_MediaCodecList_native_1hasCodec(JNIEnv *env, jclass, jstring name)
{
	const char *chars = env->GetStringUTFChars(name, nullptr);
	bool found = atltv_has_codec(chars);
	env->ReleaseStringUTFChars(name, chars);
	return found;
}

// The HDR profiles of the decoders follow the panel: 1 for HDR10 and 2 for HDR10+.
EXPORT jint Java_android_media_MediaCodecList_native_1getHdrSupport(JNIEnv *, jclass)
{
	return (display_hdr() ? 1 : 0) | (display_hdr10_plus() ? 2 : 0);
}
