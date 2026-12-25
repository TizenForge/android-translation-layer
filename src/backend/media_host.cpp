#include "backend.h"
#include "hwui/host.h"

/* The media functions of struct atltv_backend. */

void media_log(const char *line) { LOG("%s", line); }

const char *media_data_dir() { return app_data_dir(); }

void media_surface(uint32_t *surface, int *width, int *height)
{
	atltv_host *host = backend_host();
	*surface = host->video_surface;
	*width = host->width;
	*height = host->height;
}

void media_composite() { atl::request_composite(); }

void media_started() { on_media_started(); }

bool media_muted() { return audio_muted(); }
