#pragma once

#include "surface/surface.h"

/* A producer of one BufferQueue. The C++ code of Android 12 holds it with sp<> and asks for its size with query(). */
struct ANativeWindow : SkRefCnt {
	sk_sp<surface::BufferQueue> queue;
	int width = 0, height = 0, format = 0;
	int data_space = 0;
	int transform = 0;
	bool locked = false;
	ANativeWindow_Buffer buffer{};
	std::vector<uint8_t> pixels;

	void incStrong(const void *) const { ref(); }
	void decStrong(const void *) const { unref(); }
	int query(const ANativeWindow *, int what, int *value) const;
};
