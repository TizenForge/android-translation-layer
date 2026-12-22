#include <dlfcn.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <cstring>

#include <nativebridge/native_bridge.h>
#include <nativeloader/native_loader.h>

#include "backend.h"

template <typename T> static T *linker_function(const char *name) { return reinterpret_cast<T *>(dlsym(RTLD_DEFAULT, name)); }

static const char *linker_error()
{
	static auto bionic_dlerror = linker_function<const char *()>("bionic_dlerror");
	const char *error = bionic_dlerror ? bionic_dlerror() : nullptr;
	return error ? error : "no error text";
}

void *OpenNativeLibrary(JNIEnv *, int32_t, const char *path, jobject, const char *, jstring, bool *needs_native_bridge, char **error)
{
	static auto bionic_dlopen = linker_function<void *(const char *, int)>("bionic_dlopen");
	*needs_native_bridge = true;
	void *library = bionic_dlopen ? bionic_dlopen(path, RTLD_LAZY) : nullptr;
	if (library)
		LOG("native activity: %s", path);
	else
		*error = strdup(bionic_dlopen ? linker_error() : "no bionic_dlopen");
	return library;
}

void NativeLoaderFreeErrorMessage(char *message) { free(message); }

void *NativeBridgeGetTrampoline(void *handle, const char *name, const char *, uint32_t)
{
	static auto bionic_dlsym = linker_function<void *(void *, const char *)>("bionic_dlsym");
	return bionic_dlsym ? bionic_dlsym(handle, name) : nullptr;
}

const char *NativeBridgeGetError() { return linker_error(); }

// As on Android, exit() on any thread ends the process, also while the main thread waits in a glue callback for the app thread.
EXPORT void bionic_exit(int status)
{
	LOG("NativeActivity: exit(%d) on thread %d", status, int(syscall(SYS_gettid)));
	native_exit_called = true;
	exit(status);
}
