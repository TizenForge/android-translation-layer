#include "media/time_stretch.h"

namespace media_impl __attribute__((visibility("hidden"))) {

void TimeStretch::process(std::vector<uint8_t> &pcm, double speed, double pitch)
{
	bool normal = speed == 1 && pitch == 1;
	if (normal && !stream)
		return;
	int frame_bytes = channels * 2;
	int frames = (int)(pcm.size() / frame_bytes);
	// AudioFlinger is silent outside the range of Sonic.
	if (double stretch = speed / pitch; stretch < 0.1 - 1e-4 || stretch > 6 + 1e-4) {
		pcm.assign((size_t)(frames / speed) * frame_bytes, 0);
		return;
	}
	if (!stream)
		stream.reset(sonicCreateStream(rate, channels));
	if (!stream)
		return;
	if (normal) {
		sonicFlushStream(stream.get());
	} else {
		// Sonic resets its resampler only when the rate is set. A new pitch without the reset ends the process.
		if (sonicGetRate(stream.get()) != (float)pitch)
			sonicSetRate(stream.get(), (float)pitch);
		sonicSetSpeed(stream.get(), (float)(speed / pitch));
		sonicWriteShortToStream(stream.get(), reinterpret_cast<short *>(pcm.data()), frames);
	}
	std::vector<uint8_t> out((size_t)sonicSamplesAvailable(stream.get()) * frame_bytes);
	sonicReadShortFromStream(stream.get(), reinterpret_cast<short *>(out.data()), (int)(out.size() / frame_bytes));
	if (normal) {
		out.insert(out.end(), pcm.begin(), pcm.end());
		stream.reset();
	}
	pcm.swap(out);
}

}
