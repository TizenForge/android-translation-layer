#pragma once

#include <cstdint>
#include <string>

#include <binder/IBinder.h>
#include <utils/Errors.h>
#include <utils/StrongPointer.h>

// The types of the Android audio system that ToneGenerator uses.
enum audio_stream_type_t : int32_t { AUDIO_STREAM_DEFAULT = -1, AUDIO_STREAM_VOICE_CALL = 0, AUDIO_STREAM_DTMF = 8 };
struct audio_attributes_t {};
enum { AUDIO_SESSION_ALLOCATE = 0, AUDIO_FORMAT_PCM_16_BIT = 1, AUDIO_CHANNEL_OUT_MONO = 1, AUDIO_OUTPUT_FLAG_FAST = 4 };

namespace android {

namespace content {
struct AttributionSourceState {
	std::string packageName;
	sp<IBinder> token;
};
}

class AudioSystem {
public:
	static status_t getOutputSamplingRate(uint32_t *rate, audio_stream_type_t stream);
	static float linearToLog(int volume);
	// All streams of the TV are one stream.
	static audio_attributes_t streamTypeToAttributes(audio_stream_type_t) { return {}; }
};

}
