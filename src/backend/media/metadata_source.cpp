#include "media/retriever.h"

namespace retriever {

// The metadata extractor of the TV in the host library.
struct TizenSource : Source {
	atltv_metadata *metadata;
	double fps;

	// Source::mutex serializes requests on one retriever. Limit the total RGB
	// retained by idle retrievers to a little over one 1080p frame.
	static constexpr size_t budget = 8 * 1024 * 1024;
	inline static std::atomic<size_t> retained{0};
	Frame last;
	size_t last_size = 0;
	int64_t last_time = 0;
	int last_option = 0;

	void forget_frame()
	{
		if (last_size) {
			last = {};
			retained.fetch_sub(last_size, std::memory_order_relaxed);
			last_size = 0;
		}
	}

	TizenSource(atltv_metadata *metadata, const atltv_metadata_info &i) : metadata(metadata), fps(i.fps)
	{
		info.duration_ms = i.duration_ms;
		info.width = i.width;
		info.height = i.height;
		info.rotation = i.rotation;
		info.video = i.video;
		info.audio = i.audio;
		info.frames = i.frames;
	}
	~TizenSource() override
	{
		forget_frame();
		atltv_metadata_close(metadata);
	}

	bool frame_at(int64_t time_us, int option, Frame &out) override
	{
		if (last_size && time_us == last_time && option == last_option) {
			out = last;
			return true;
		}
		forget_frame();
		const uint8_t *rgb = nullptr;
		size_t size = 0;
		atltv_metadata_data *data = atltv_metadata_frame(metadata, time_us, option == option_closest, &rgb, &size);
		if (!data)
			return false;
		out.width = info.width;
		out.height = info.height;
		out.owner = std::shared_ptr<void>(data, [](void *d) { atltv_metadata_data_free(static_cast<atltv_metadata_data *>(d)); });
		out.rgb = rgb;
		// Share only the immutable extractor allocation. Each JNI call still
		// makes its own pixels and Bitmap, even if another call changes time.
		if (size && size <= budget) {
			auto used = retained.load(std::memory_order_relaxed);
			while (used <= budget - size) {
				if (retained.compare_exchange_weak(used, used + size, std::memory_order_relaxed)) {
					last = out;
					last_size = size;
					last_time = time_us;
					last_option = option;
					break;
				}
			}
		}
		return true;
	}

	bool frame_at_index(int index, Frame &out) override
	{
		return fps > 0 && frame_at(std::llround(index * 1000000.0 / fps), option_closest, out);
	}

	std::vector<uint8_t> picture() override
	{
		const uint8_t *bytes = nullptr;
		size_t size = 0;
		atltv_metadata_data *data = atltv_metadata_artwork(metadata, &bytes, &size);
		if (!data)
			return {};
		std::vector<uint8_t> out(bytes, bytes + size);
		atltv_metadata_data_free(data);
		return out;
	}
};

Source *open_tizen(const char *uri, int fd, int64_t offset, int64_t length)
{
	atltv_metadata_info info{};
	atltv_metadata *metadata = nullptr;
	if (uri) {
		if (!strncmp(uri, "file://", 7))
			uri += 7;
		if (!strstr(uri, "://"))
			metadata = atltv_metadata_open_path(uri, &info);
	} else if (std::string path = fd_path(fd, offset, length); !path.empty()) {
		metadata = atltv_metadata_open_path(path.c_str(), &info);
	} else {
		metadata = atltv_metadata_open_fd(fd, offset, length, &info);
	}
	return metadata ? new TizenSource(metadata, info) : nullptr;
}

}
