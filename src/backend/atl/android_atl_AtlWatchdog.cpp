#include <sys/timerfd.h>
#include <unistd.h>

#include "backend.h"
#include "backend_state.h"

namespace {

constexpr int64_t limit_us = 200000;

const int timer = timerfd_create(CLOCK_MONOTONIC, TFD_CLOEXEC);
std::atomic<int64_t> busy_since{0};

void set_timer(int64_t at_us)
{
	itimerspec time = {};
	time.it_value = {time_t(at_us / 1000000), long(at_us % 1000000 * 1000)};
	timerfd_settime(timer, TFD_TIMER_ABSTIME, &time, nullptr);
}

}

void watchdog_busy()
{
	int64_t now = now_us();
	busy_since = now;
	set_timer(now + limit_us);
}

void watchdog_idle()
{
	int64_t since = busy_since.exchange(0);
	if (!since)
		return;
	set_timer(0);
	if (int64_t busy = now_us() - since; busy >= limit_us)
		LOG("main thread: busy for %d ms", int(busy / 1000));
}

EXPORT jint Java_android_atl_AtlWatchdog_native_1wait(JNIEnv *, jclass)
{
	uint64_t count;
	while (read(timer, &count, sizeof(count)) == sizeof(count)) {
		int64_t since = busy_since;
		if (!since)
			continue;
		int64_t busy = now_us() - since;
		int64_t next = limit_us;
		while (next <= busy)
			next *= 2;
		set_timer(since + next);
		// The main thread can become idle or start new work between the two calls, and then its own timer must stay.
		if (int64_t current = busy_since; current != since) {
			set_timer(current ? current + limit_us : 0);
			continue;
		}
		return int(busy / 1000);
	}
	return 0;
}
