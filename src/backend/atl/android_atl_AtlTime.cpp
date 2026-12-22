#include <errno.h>
#include <sys/timerfd.h>
#include <time.h>
#include <unistd.h>

#include "backend.h"

// The C library of the TV does not name this flag of the kernel.
#ifndef TFD_TIMER_CANCEL_ON_SET
#define TFD_TIMER_CANCEL_ON_SET (1 << 1)
#endif

static bool wait_for_minute(int fd)
{
	itimerspec next = {};
	next.it_value.tv_sec = (time(nullptr) / 60 + 1) * 60;
	return timerfd_settime(fd, TFD_TIMER_ABSTIME | TFD_TIMER_CANCEL_ON_SET, &next, nullptr) == 0;
}

EXPORT jint Java_android_atl_AtlTime_native_1open(JNIEnv *, jclass)
{
	int fd = timerfd_create(CLOCK_REALTIME, TFD_NONBLOCK | TFD_CLOEXEC);
	if (fd >= 0 && !wait_for_minute(fd)) {
		close(fd);
		return -1;
	}
	return fd;
}

EXPORT jboolean Java_android_atl_AtlTime_native_1next(JNIEnv *, jclass, jint fd)
{
	uint64_t count;
	bool changed = read(fd, &count, sizeof(count)) < 0 && errno == ECANCELED;
	wait_for_minute(fd);
	return changed;
}
