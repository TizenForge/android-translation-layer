#ifdef ATLTV_FFMPEG_DIR
extern "C" {
}
#endif
#include "media/retriever.h"
#ifdef __ARM_NEON
#include <arm_neon.h>
#endif

namespace retriever {

int64_t clockwise_rotation(double counterclockwise)
{
	int64_t angle = -std::llround(counterclockwise) % 360;
	return angle < 0 ? angle + 360 : angle;
}

bool swaps_size(int64_t angle) { return angle == 90 || angle == 270; }

void write_rotated(const Frame &f, int64_t angle, uint32_t *dst)
{
	size_t w = f.width, h = f.height;
	if (angle == 0) {
		const size_t count = w * h;
		if (!f.rgb) {
			std::copy_n(f.argb.data(), count, dst);
			return;
		}
		size_t i = 0;
#if defined(__ARM_NEON) && defined(__ARMEL__)
		// The extractor gives packed RGB. Android's ARGB ints store B, G, R, A on little-endian ARM.
		const auto alpha = vdupq_n_u8(255);
		for (; i + 16 <= count; i += 16) {
			const auto rgb = vld3q_u8(f.rgb + 3 * i);
			uint8x16x4_t bgra = {{rgb.val[2], rgb.val[1], rgb.val[0], alpha}};
			vst4q_u8(reinterpret_cast<uint8_t *>(dst + i), bgra);
		}
#endif
		for (; i < count; ++i)
			dst[i] = f.pixel(i);
		return;
	}
	for (size_t i = 0; i < h; ++i)
		for (size_t j = 0; j < w; ++j) {
			uint32_t c = f.pixel(i * w + j);
			if (angle == 90)
				dst[j * h + h - 1 - i] = c;
			else if (angle == 180)
				dst[(h - 1 - i) * w + w - 1 - j] = c;
			else if (angle == 270)
				dst[(w - 1 - j) * h + i] = c;
			else
				dst[i * w + j] = c;
		}
}

// The data source of a FileDescriptor: the real path when it covers the whole file.
std::string fd_path(int fd, int64_t offset, int64_t length)
{
	struct stat st;
	if (offset != 0 || fstat(fd, &st) != 0 || length < st.st_size)
		return {};
	char link[64], path[4096];
	snprintf(link, sizeof link, "/proc/self/fd/%d", fd);
	ssize_t n = readlink(link, path, sizeof path - 1);
	if (n <= 0)
		return {};
	path[n] = 0;
	return path[0] == '/' ? path : "";
}

}
