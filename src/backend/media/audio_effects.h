#pragma once

#include <dlfcn.h>
#include <elf.h>
#include <link.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "backend.h"

namespace media_impl __attribute__((visibility("hidden"))) {

// The effects of android.media.audiofx: EffectModule sends the settings of each effect, and a PCM track runs the enabled effects of its session.
struct EffectConfig {
	int session = 0;
	uint64_t version = 0;
	std::vector<float> values;
};

struct Biquad {
	double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
	double x1 = 0, x2 = 0, y1 = 0, y2 = 0;

	double run(double x)
	{
		double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
		x2 = x1;
		x1 = x;
		y2 = y1;
		y1 = y;
		return y;
	}
};

constexpr double effect_pi = 3.14159265358979323846;

struct Envelope {
	double attack = 0, release = 0, value = 0;

	double run(double x)
	{
		double k = x > value ? attack : release;
		value = k * value + (1 - k) * x;
		return value;
	}
};

struct MbcBand {
	Biquad filter;
	Envelope env;
	double ratio = 1, threshold = 0, knee = 0, gate = -90, expander = 1, pre_gain = 0, post_gain = 0;
};

struct DpChannel {
	double input_gain = 1;
	std::vector<Biquad> pre, post;
	std::vector<MbcBand> mbc;
	bool limiter = false;
	int link = 0;
	double ratio = 1, threshold = 0, post_gain = 1;
	Envelope env;
};

// The adaptive compressor of the AOSP loudness enhancer (le_fx::AdaptiveDynamicRangeCompression), on samples in the 16-bit range.
struct LoudnessCompressor {
	float state = 0, gain = 1, alpha_attack = 0, alpha_release = 0, slope = 1.0f / 7 - 1, knee = 0;

	void init(float target_gain, float rate)
	{
		static const float gains[] = {1, 2, 3, 4, 5}, knees[] = {-8, -8, -8.5f, -9, -10};
		float db = knees[4];
		if (target_gain <= gains[0])
			db = knees[0];
		for (int i = 0; i < 4; i++)
			if (target_gain > gains[i] && target_gain <= gains[i + 1])
				db = knees[i] + (knees[i + 1] - knees[i]) * (target_gain - gains[i]) / (gains[i + 1] - gains[i]);
		knee = 0.1151292546497023f * db + 10.397177190355384f;
		alpha_attack = std::exp(-1.0f / (0.001f * rate));
		alpha_release = std::exp(-1.0f / (0.015f * rate));
	}

	static float fast_log(float value)
	{
		int x;
		memcpy(&x, &value, sizeof(x));
		int log2 = ((x >> 23) & 255) - 128;
		x &= ~(255 << 23);
		x += 127 << 23;
		memcpy(&value, &x, sizeof(x));
		value = ((-1.0f / 3) * value + 2) * value - 2.0f / 3;
		return (value + log2) * 0.6931471805599453f;
	}

	static float exp5(float x)
	{
		float x2 = x * x, x3 = x2 * x, x4 = x2 * x2, x5 = x3 * x2;
		return 1.0f + x + 0.5f * x2 + 0.16666667f * x3 + 0.041666668f * x4 + 0.008333334f * x5;
	}

	void compress(float *samples, int count)
	{
		float peak = 0.032767f;
		for (int i = 0; i < count; i++)
			peak = std::max(peak, std::fabs(samples[i]));
		float cv = std::max(fast_log(peak) - knee, 0.0f) * slope;
		float previous = state;
		state = cv <= state ? alpha_attack * state + (1.0f - alpha_attack) * cv : alpha_release * state + (1.0f - alpha_release) * cv;
		gain *= exp5(state - previous);
		for (int i = 0; i < count; i++)
			samples[i] = std::clamp(samples[i] * gain, -32767.0f, 32767.0f);
	}
};

struct EffectState {
	uint64_t version = 0;
	int rate = 0, channels = 0, kind = 0;
	std::vector<std::vector<Biquad>> eq;
	std::vector<DpChannel> dp;
	float gain = 1;
	LoudnessCompressor loudness;
};

struct TrackEffects {
	std::mutex mutex;
	std::map<int, EffectState> states;
	size_t logged = 0;
};

extern std::mutex &effects_mutex;
extern std::map<int, std::shared_ptr<const EffectConfig>> &effects;
extern uint64_t effects_version;
void apply_effects(TrackEffects &fx, int session, int rate, int16_t *pcm, int frames, int channels);

}
