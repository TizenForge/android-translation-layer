#pragma once

#include <chrono>
#include <condition_variable>
#include <mutex>
#include <thread>

#include <media/AudioSystem.h>
#include <utils/RefBase.h>

#include "backend.h"

namespace android {

// The track of libaudioclient for ToneGenerator: mono 16-bit samples from a callback to a PCM output of the host.
class AudioTrack : public RefBase {
public:
	enum { EVENT_MORE_DATA = 0, TRANSFER_CALLBACK = 1 };
	struct Buffer {
		size_t size;
		int16_t *i16;
	};
	using callback_t = void (*)(int event, void *user, void *info);

	explicit AudioTrack(const content::AttributionSourceState &) {}
	status_t set(audio_stream_type_t stream, uint32_t rate, int format, int channels, size_t frames, int flags, callback_t callback, void *user,
	             int notification, int shared, bool can_call_java, int session, int transfer, const void *offload,
	             const content::AttributionSourceState &source, const audio_attributes_t *attributes);
	void setCallerName(const char *) {}
	void setVolume(float volume) { mVolume = volume; }
	int getSessionId() const { return mSession; }
	status_t start();
	void stop();

protected:
	~AudioTrack() override;

private:
	using Clock = std::chrono::steady_clock;

	void run();

	AudioOut mOut;
	uint32_t mRate = 0;
	size_t mFrames = 0;
	callback_t mCallback = nullptr;
	void *mUser = nullptr;
	float mVolume = 1;
	int mSession = 0;
	std::mutex mMutex;
	std::condition_variable mChanged;
	bool mPlaying = false, mQuit = false;
	std::thread mThread;
};

}
