#pragma once

#include <cinttypes>
#include <cstdio>
#include <cstring>
#include <string_view>

namespace android::meminfo {

struct SysMemInfo {
	static constexpr const char *kMemFree = "MemFree:";
	static constexpr const char *kMemCached = "Cached:";

	bool ReadMemInfo(size_t count, const std::string_view *tags, uint64_t *out)
	{
		FILE *file = fopen("/proc/meminfo", "re");
		if (!file)
			return false;
		char line[256];
		while (fgets(line, sizeof(line), file)) {
			for (size_t i = 0; i < count; i++)
				if (!strncmp(line, tags[i].data(), tags[i].size()))
					sscanf(line + tags[i].size(), "%" SCNu64, &out[i]);
		}
		fclose(file);
		return true;
	}
};

}
