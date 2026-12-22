#include <atomic>
#include <cmath>
#include <cstring>
#include <vector>

#include <media/AudioTrack.h>

namespace android {

status_t AudioSystem::getOutputSamplingRate(uint32_t *rate, audio_stream_type_t)
{
	int device = atltv_audio_out_sample_rate();
	*rate = device > 0 && device <= 48000 ? device : 48000;
	return NO_ERROR;
}

// 100 steps of 0.5 dB.
float AudioSystem::linearToLog(int volume) { return volume ? std::exp(float(100 - volume) * -0.5f * 2.302585093f / 20.0f) : 0; }

status_t AudioTrack::set(audio_stream_type_t, uint32_t, int, int, size_t frames, int, callback_t callback, void *user, int, int, bool, int, int,
                         const void *, const content::AttributionSourceState &, const audio_attributes_t *)
{
	// The IDs have the form of AudioManager.newAudioSessionId and start above the range of AAudio.
	static std::atomic<int> sessions{1 << 24};
	mSession = (sessions.fetch_add(1) << 3) | 1;
	AudioSystem::getOutputSamplingRate(&mRate, AUDIO_STREAM_DEFAULT);
	mFrames = frames;
	mCallback = callback;
	mUser = user;
	// Without a device the thread still keeps the time of the tone.
	audio_out_open(mOut, (int)mRate, 1);
	return NO_ERROR;
}

status_t AudioTrack::start()
{
	std::lock_guard lock(mMutex);
	mPlaying = true;
	if (!mThread.joinable())
		mThread = std::thread([this] { run(); });
	mChanged.notify_all();
	return NO_ERROR;
}

void AudioTrack::stop()
{
	std::lock_guard lock(mMutex);
	mPlaying = false;
	mChanged.notify_all();
}

AudioTrack::~AudioTrack()
{
	{
		std::lock_guard lock(mMutex);
		mQuit = true;
		mPlaying = false;
		mChanged.notify_all();
	}
	if (mOut.prepared())
		atltv_audio_out_unprepare(mOut.handle); // This ends a blocked write.
	if (mThread.joinable())
		mThread.join();
	if (mOut.handle)
		audio_out_close(mOut);
}

void AudioTrack::run()
{
	std::vector<int16_t> pcm(mFrames);
	auto end = Clock::now(); // The time at which the written samples end.
	const auto chunk = std::chrono::microseconds(mFrames * 1000000 / mRate);
	bool prepared = false;
	std::unique_lock lock(mMutex);
	while (!mQuit) {
		if (!mPlaying) {
			if (!prepared) {
				mChanged.wait(lock, [this] { return mQuit || mPlaying; });
			} else if (!mChanged.wait_until(lock, end + 2 * chunk, [this] { return mQuit || mPlaying; })) {
				audio_out_play(mOut, false);
				if (mOut.prepared())
					atltv_audio_out_flush(mOut.handle);
				prepared = false;
			}
			continue;
		}
		lock.unlock();
		if (!prepared) {
			audio_out_play(mOut, true);
			prepared = true;
			end = Clock::now();
		}
		Buffer buffer{mFrames * sizeof(int16_t), pcm.data()};
		mCallback(EVENT_MORE_DATA, mUser, &buffer);
		if (buffer.size > 0) {
			float gain = mVolume * app_volume_gain();
			for (int16_t &sample : pcm)
				sample = (int16_t)(sample * gain);
			log_pcm_level(pcm.data(), buffer.size);
			if (audio_muted())
				std::fill(pcm.begin(), pcm.end(), 0);
			end = std::max(end, Clock::now() - chunk) + chunk;
			if (!mOut.prepared() || atltv_audio_out_write(mOut.handle, pcm.data(), (unsigned)buffer.size) <= 0)
				std::this_thread::sleep_until(end);
		}
		lock.lock();
	}
}

}
