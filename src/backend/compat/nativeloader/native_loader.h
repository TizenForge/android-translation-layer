#pragma once

#include <jni.h>

/* The app libraries need the Bionic linker. The caller looks up their functions through NativeBridgeGetTrampoline. */
void *OpenNativeLibrary(JNIEnv *env, int32_t sdk, const char *path, jobject class_loader, const char *caller, jstring library_path, bool *needs_native_bridge, char **error);
void NativeLoaderFreeErrorMessage(char *message);
