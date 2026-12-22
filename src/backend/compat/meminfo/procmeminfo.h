#pragma once

#include <cinttypes>
#include <cstdio>
#include <string>

namespace android::meminfo {

class ProcMemInfo {
public:
	explicit ProcMemInfo(int pid) : pid(pid) {}

	bool SmapsOrRollupPss(uint64_t *pss) const
	{
		std::string folder = "/proc/" + std::to_string(pid);
		return sum(folder + "/smaps_rollup", pss) || sum(folder + "/smaps", pss);
	}

private:
	static bool sum(const std::string &path, uint64_t *pss)
	{
		FILE *file = fopen(path.c_str(), "re");
		if (!file)
			return false;
		*pss = 0;
		char line[4096];
		uint64_t value;
		while (fgets(line, sizeof(line), file))
			if (sscanf(line, "Pss: %" SCNu64, &value) == 1)
				*pss += value;
		fclose(file);
		return true;
	}

	int pid;
};

}
