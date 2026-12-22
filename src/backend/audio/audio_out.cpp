#include <algorithm>
#include <chrono>
#include <cstdlib>
#include <mutex>

#include "backend.h"

// Stereo weights for each position bit of an output channel mask, from front left (bit 2) to side right (bit 12).
void stereo_weights(int bit, int index, float &left, float &right)
{
	constexpr float m3 = 0.70710678f;
	static const float weights[11][2] = {{1, 0}, {0, 1}, {m3, m3}, {m3, m3}, {m3, 0}, {0, m3}, {1, 0}, {0, 1}, {0.5f, 0.5f}, {m3, 0}, {0, m3}};
	if (bit >= 2 && bit <= 12) {
		left = weights[bit - 2][0];
		right = weights[bit - 2][1];
	} else {
		left = index % 2 == 0 ? 1 : 0;
		right = 1 - left;
	}
}

void log_pcm_level(const void *pcm, size_t bytes)
{
	static auto &mutex = *new std::mutex;
	static int peak = 0;
	static size_t total = 0;
	static auto since = std::chrono::steady_clock::now();
	std::lock_guard lock(mutex);
	auto *samples = static_cast<const int16_t *>(pcm);
	for (size_t i = 0; i < bytes / 2; i++)
		peak = std::max(peak, std::abs(int(samples[i])));
	total += bytes;
	auto now = std::chrono::steady_clock::now();
	if (now - since < std::chrono::seconds(5))
		return;
	LOG("audio: PCM peak %d of 32767 in %zu bytes%s", peak, total, audio_muted() ? ", muted after the check" : "");
	peak = 0;
	total = 0;
	since = now;
}

bool audio_out_open(AudioOut &o, int rate, int channels)
{
	o.handle = atltv_audio_out_open(rate, channels);
	return o.handle != nullptr;
}

void audio_out_close(AudioOut &o)
{
	atltv_audio_out_close(o.handle);
	o.handle = nullptr;
}

void audio_out_play(AudioOut &o, bool play)
{
	if (o.handle && atltv_audio_out_play(o.handle, play) != 0 && play)
		LOG("media: audio_out prepare failed");
}
