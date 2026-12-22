#pragma once

#include <jni.h>

#include <vector>

#include <SkImage.h>
#include <SkRefCnt.h>

#pragma GCC visibility push(hidden)

// The pixels are in the memory of the process: no part of the backend shares a buffer with the GPU.
struct HardwareBuffer : SkRefCnt {
	int width, height, format, layers;
	jlong usage;
	int stride;
	size_t pixel;
	std::vector<uint8_t> pixels;

	HardwareBuffer(int width, int height, int format, int layers, jlong usage);
	sk_sp<SkImage> image() const;
};

jobject new_java_hardware_buffer(JNIEnv *env, sk_sp<HardwareBuffer> buffer);
bool hardware_buffer_supported(int width, int height, int format, int layers, jlong usage);
HardwareBuffer *hardware_buffer_of(JNIEnv *env, jobject buffer);
void register_hardware_buffer(JNIEnv *env);

#pragma GCC visibility pop
