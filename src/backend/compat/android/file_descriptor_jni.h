#pragma once

#include <jni.h>

extern "C" {
jobject AFileDescriptor_create(JNIEnv *env);
int AFileDescriptor_getFd(JNIEnv *env, jobject descriptor);
void AFileDescriptor_setFd(JNIEnv *env, jobject descriptor, int fd);
}
