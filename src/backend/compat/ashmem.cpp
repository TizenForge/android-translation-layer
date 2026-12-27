#include <cutils/ashmem.h>

#include <errno.h>
#include <fcntl.h>
#include <linux/memfd.h>
#include <stdio.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#ifndef F_SEAL_FUTURE_WRITE
#define F_SEAL_FUTURE_WRITE 0x0010
#endif

// The kernel of the TV has no ashmem. Memory files give the same functions.
#pragma GCC visibility push(hidden)

int ashmem_valid(int fd) { return fcntl(fd, F_GET_SEALS) >= 0; }

int ashmem_create_region(const char *name, size_t size)
{
	int fd = int(syscall(SYS_memfd_create, name ? name : "ashmem", MFD_CLOEXEC | MFD_ALLOW_SEALING));
	if (fd >= 0 && ftruncate(fd, off_t(size)) < 0) {
		close(fd);
		return -1;
	}
	return fd;
}

// Linux before 5.1 has no F_SEAL_FUTURE_WRITE, and F_SEAL_WRITE fails while a writable mapping exists. A descriptor that is
// open only for reading refuses new writable mappings, and the old ones stay.
static int make_read_only(int fd)
{
	char path[32];
	snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);
	int copy = open(path, O_RDONLY | O_CLOEXEC);
	if (copy < 0)
		return -1;
	int flags = fcntl(fd, F_GETFD) & FD_CLOEXEC ? O_CLOEXEC : 0;
	int result = dup3(copy, fd, flags);
	int saved_errno = errno;
	close(copy);
	errno = saved_errno;
	return result < 0 ? -1 : 0;
}

int ashmem_set_prot_region(int fd, int prot)
{
	int seals = fcntl(fd, F_GET_SEALS);
	if (seals < 0)
		return -1;
	if (prot & PROT_WRITE) {
		if (!(seals & (F_SEAL_FUTURE_WRITE | F_SEAL_WRITE)) && (fcntl(fd, F_GETFL) & O_ACCMODE) == O_RDWR)
			return 0;
		errno = EINVAL;
		return -1;
	}
	if (!fcntl(fd, F_ADD_SEALS, F_SEAL_FUTURE_WRITE) || !fcntl(fd, F_ADD_SEALS, F_SEAL_WRITE))
		return 0;
	return make_read_only(fd);
}

int ashmem_pin_region(int, size_t, size_t) { return 0; }
int ashmem_unpin_region(int, size_t, size_t) { return 0; }

int ashmem_get_size_region(int fd)
{
	struct stat info;
	return ashmem_valid(fd) && !fstat(fd, &info) ? int(info.st_size) : -1;
}

#pragma GCC visibility pop
