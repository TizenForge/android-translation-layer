#include <GLES2/gl2.h>

#include "backend_state.h"

std::vector<int64_t> capture_at;
std::vector<int64_t> capture_after_start_ms;

namespace {

std::atomic<int64_t> media_started_us{0};

}

// atltv.capture_from=playback: the capture times count from the media start. The file tells the host to start the key replay.
void on_media_started()
{
	int64_t expected = 0;
	if (!media_started_us.compare_exchange_strong(expected, now_us()))
		return;
	if (FILE *file = fopen((std::string(app_data_dir()) + "media-started").c_str(), "w"))
		fclose(file);
}

void arm_captures_after_start()
{
	if (capture_after_start_ms.empty() || !media_started_us.load())
		return;
	backend.start_us = media_started_us.load();
	for (int64_t ms : capture_after_start_ms)
		capture_at.push_back(backend.start_us + ms * 1000);
	capture_after_start_ms.clear();
}

// atltv.capture=<ms>,<ms>,... writes the window with its alpha at these times after the start to capture-<ms>.ppm (PAM) in the data folder.
void write_capture(int width, int height)
{
	if (capture_at.empty() || now_us() < capture_at.front())
		return;
	std::vector<uint8_t> pixels(size_t(width) * height * 4);
	glBindFramebuffer(GL_FRAMEBUFFER, 0);
	glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels.data());
	backend.gr->resetContext();
	std::string path = backend.data_dir + "capture-" + std::to_string((capture_at.front() - backend.start_us) / 1000) + ".ppm";
	capture_at.erase(capture_at.begin());
	FILE *file = fopen(path.c_str(), "wb");
	if (!file)
		return;
	fprintf(file, "P7\nWIDTH %d\nHEIGHT %d\nDEPTH 4\nMAXVAL 255\nTUPLTYPE RGB_ALPHA\nENDHDR\n", width, height);
	for (int y = height - 1; y >= 0; y--)
		fwrite(&pixels[size_t(y) * width * 4], 4, width, file);
	fclose(file);
	LOG("capture: %s", path.c_str());
}
