// Refuses executable pages of a file, as the UEP of Tizen 4 and 5 does for an unsigned file in /opt.
// UEP=protect refuses only mprotect. UEP=all refuses mmap too. ld.so uses its own system calls, so glibc still loads its libraries.
#define _GNU_SOURCE
#include <errno.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <unistd.h>

static int is_file(uintptr_t from, uintptr_t to) {
    char line[512], path[256];
    unsigned long start, end;
    int found = 0;
    FILE *maps = fopen("/proc/self/maps", "re");
    while (maps && !found && fgets(line, sizeof line, maps))
        found = sscanf(line, "%lx-%lx %*s %*x %*x:%*x %*u %255s", &start, &end, path) == 3 && path[0] == '/' && start < to && end > from;
    if (maps)
        fclose(maps);
    return found;
}

static void *refuse(const char *call) {
    dprintf(2, "uep: refused %s\n", call);
    errno = EPERM;
    return MAP_FAILED;
}

void *mmap64(void *address, size_t size, int prot, int flags, int fd, off64_t offset) {
    const char *uep = getenv("UEP");
    if (uep && !strcmp(uep, "all") && (prot & PROT_EXEC) && !(flags & MAP_ANONYMOUS))
        return refuse("mmap");
    return (void *)syscall(SYS_mmap2, address, size, prot, flags, fd, (long)(offset >> 12));
}

void *mmap(void *address, size_t size, int prot, int flags, int fd, off_t offset) {
    return mmap64(address, size, prot, flags, fd, offset);
}

int mprotect(void *address, size_t size, int prot) {
    if (getenv("UEP") && (prot & PROT_EXEC) && is_file((uintptr_t)address, (uintptr_t)address + size)) {
        refuse("mprotect");
        return -1;
    }
    return syscall(SYS_mprotect, address, size, prot);
}
