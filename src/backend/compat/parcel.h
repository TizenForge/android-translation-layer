#pragma once

#include <jni.h>

#include <SkRefCnt.h>

#include <cstdint>
#include <vector>

#pragma GCC visibility push(hidden)

void parcel_write_ref(JNIEnv *env, jobject parcel, sk_sp<SkRefCnt> ref);
sk_sp<SkRefCnt> parcel_read_ref(JNIEnv *env, jobject parcel);
void parcel_write_ints(JNIEnv *env, jobject parcel, const std::vector<int32_t> &values);
std::vector<int32_t> parcel_read_ints(JNIEnv *env, jobject parcel);

#pragma GCC visibility pop
