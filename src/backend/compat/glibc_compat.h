#ifndef GLIBC_COMPAT_H
#define GLIBC_COMPAT_H

// The TV build uses the glibc 2.24 headers, which lack these declarations of later versions.
#include <features.h>

#if defined(__GLIBC__) && !__GLIBC_PREREQ(2, 30)
#include <sys/syscall.h>
#include <sys/types.h>
#include <unistd.h>
static inline pid_t gettid(void) { return (pid_t)syscall(SYS_gettid); }
#endif

#if defined(__GLIBC__) && !__GLIBC_PREREQ(2, 38)
#include <string.h>
static inline size_t strlcpy(char *dst, const char *src, size_t size)
{
	size_t length = strlen(src);
	if (size > 0) {
		size_t n = length < size - 1 ? length : size - 1;
		memcpy(dst, src, n);
		dst[n] = 0;
	}
	return length;
}
#endif

#if defined(__GLIBC__) && !__GLIBC_PREREQ(2, 27)
#define F_ADD_SEALS 1033
#define F_GET_SEALS 1034
#define F_SEAL_SEAL 0x0001
#define F_SEAL_SHRINK 0x0002
#define F_SEAL_GROW 0x0004
#define F_SEAL_WRITE 0x0008
#endif

#endif
