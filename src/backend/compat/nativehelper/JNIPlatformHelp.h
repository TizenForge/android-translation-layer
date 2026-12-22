/* Copyright (C) 2007 The Android Open Source Project */
#pragma once

#include <nativehelper/JNIHelp.h>

struct NioBufferIds {
	jfieldID position, limit, shift, address;
	jmethodID has_array, array, array_offset;
};

static inline NioBufferIds load_nio_buffer_ids(JNIEnv *env)
{
	jclass cls = env->FindClass("java/nio/Buffer");
	NioBufferIds ids = {
		env->GetFieldID(cls, "position", "I"),
		env->GetFieldID(cls, "limit", "I"),
		env->GetFieldID(cls, "_elementSizeShift", "I"),
		env->GetFieldID(cls, "address", "J"),
		env->GetMethodID(cls, "hasArray", "()Z"),
		env->GetMethodID(cls, "array", "()Ljava/lang/Object;"),
		env->GetMethodID(cls, "arrayOffset", "()I"),
	};
	env->DeleteLocalRef(cls);
	return ids;
}

static inline const NioBufferIds &nio_buffer_ids(JNIEnv *env)
{
	static NioBufferIds ids = load_nio_buffer_ids(env);
	return ids;
}

static inline jlong jniGetNioBufferFields(JNIEnv *env, jobject buffer, jint *position, jint *limit, jint *elementSizeShift)
{
	const NioBufferIds &ids = nio_buffer_ids(env);
	*position = env->GetIntField(buffer, ids.position);
	*limit = env->GetIntField(buffer, ids.limit);
	*elementSizeShift = env->GetIntField(buffer, ids.shift);
	return env->GetLongField(buffer, ids.address);
}

// NIOAccess.getBaseArray of libcore.
static inline jarray jniGetNioBufferBaseArray(JNIEnv *env, jobject buffer)
{
	const NioBufferIds &ids = nio_buffer_ids(env);
	if (!env->CallBooleanMethod(buffer, ids.has_array))
		return nullptr;
	return static_cast<jarray>(env->CallObjectMethod(buffer, ids.array));
}

// NIOAccess.getBaseArrayOffset of libcore: the byte offset of the position in the array.
static inline jint jniGetNioBufferBaseArrayOffset(JNIEnv *env, jobject buffer)
{
	const NioBufferIds &ids = nio_buffer_ids(env);
	if (!env->CallBooleanMethod(buffer, ids.has_array))
		return 0;
	jint offset = env->CallIntMethod(buffer, ids.array_offset);
	return (offset + env->GetIntField(buffer, ids.position)) << env->GetIntField(buffer, ids.shift);
}

static inline jlong jniGetNioBufferPointer(JNIEnv *env, jobject buffer)
{
	jint position, limit, shift;
	jlong address = jniGetNioBufferFields(env, buffer, &position, &limit, &shift);
	return address ? address + ((jlong)position << shift) : 0;
}

int jniThrowErrnoException(JNIEnv *env, const char *function, int error);
