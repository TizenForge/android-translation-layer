#pragma once

#include <cstdint>
#include <memory>
#include <vector>

#include "sonic.h"

namespace media_impl __attribute__((visibility("hidden"))) {

struct SonicDelete {
	void operator()(sonicStream stream) const { sonicDestroyStream(stream); }
};

// The time stretcher and the resampler of AudioFlinger: the pitch changes the sample rate, and Sonic does the rest of the speed.
class TimeStretch {
public:
	TimeStretch(int rate, int channels) : rate(rate), channels(channels) {}
	void process(std::vector<uint8_t> &pcm, double speed, double pitch);
	void clear() { stream.reset(); }

private:
	int rate, channels;
	std::unique_ptr<sonicStreamStruct, SonicDelete> stream;
};

}
