#include "backend.h"

#include <sys/stat.h>

/* The memory is a memfd from SharedMemory. The kernel never purges it, so a pin finds nothing purged. */
EXPORT jboolean Java_android_os_MemoryFile_native_1pin(JNIEnv *, jclass, jobject, jboolean)
{
	return false;
}

EXPORT jint Java_android_os_MemoryFile_native_1get_1size(JNIEnv *env, jclass, jobject fd)
{
	struct stat st;
	if (!fd)
		return -1;
	jclass clazz = env->GetObjectClass(fd);
	int fd_int = env->GetIntField(fd, env->GetFieldID(clazz, "descriptor", "I"));
	if (fd_int < 0 || fstat(fd_int, &st) < 0)
		return -1;
	return jint(st.st_size);
}
