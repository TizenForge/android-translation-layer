#include <android/file_descriptor_jni.h>
#include <nativehelper/JNIHelp.h>

#include "backend.h"

EXPORT jobject AFileDescriptor_create(JNIEnv *env) { return jniCreateFileDescriptor(env, -1); }

EXPORT int AFileDescriptor_getFd(JNIEnv *env, jobject descriptor) { return descriptor ? jniGetFDFromFileDescriptor(env, descriptor) : -1; }

EXPORT void AFileDescriptor_setFd(JNIEnv *env, jobject descriptor, int fd) { jniSetFileDescriptorOfFD(env, descriptor, fd); }
