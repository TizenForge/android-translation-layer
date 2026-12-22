#pragma once

#include <cstdint>

#include <unistd.h>

namespace android {

class IPCThreadState {
public:
	static constexpr int32_t kUnsetWorkSource = -1;
	static IPCThreadState *self()
	{
		static thread_local IPCThreadState state;
		return &state;
	}
	int32_t getStrictModePolicy() const { return mPolicy; }
	void setStrictModePolicy(int32_t policy) { mPolicy = policy; }
	void flushCommands() {}
	pid_t getCallingPid() const { return getpid(); }
	uid_t getCallingUid() const { return getuid(); }

private:
	int32_t mPolicy = 0;
};

}
