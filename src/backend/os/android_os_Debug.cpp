/* Copyright (C) 2007 The Android Open Source Project */
#include <malloc.h>
#include <unistd.h>

#include <algorithm>
#include <cinttypes>
#include <cstdio>
#include <cstring>
#include <string>
#include <string_view>

#include "backend.h"

namespace {

enum Heap {
	HEAP_UNKNOWN,
	HEAP_DALVIK,
	HEAP_NATIVE,

	HEAP_DALVIK_OTHER,
	HEAP_STACK,
	HEAP_CURSOR,
	HEAP_ASHMEM,
	HEAP_GL_DEV,
	HEAP_UNKNOWN_DEV,
	HEAP_SO,
	HEAP_JAR,
	HEAP_APK,
	HEAP_TTF,
	HEAP_DEX,
	HEAP_OAT,
	HEAP_ART,
	HEAP_UNKNOWN_MAP,
	HEAP_GRAPHICS,
	HEAP_GL,
	HEAP_OTHER_MEMTRACK,

	HEAP_DALVIK_NORMAL,
	HEAP_DALVIK_LARGE,
	HEAP_DALVIK_ZYGOTE,
	HEAP_DALVIK_NON_MOVING,

	HEAP_DALVIK_OTHER_LINEARALLOC,
	HEAP_DALVIK_OTHER_ACCOUNTING,
	HEAP_DALVIK_OTHER_ZYGOTE_CODE_CACHE,
	HEAP_DALVIK_OTHER_APP_CODE_CACHE,
	HEAP_DALVIK_OTHER_COMPILER_METADATA,
	HEAP_DALVIK_OTHER_INDIRECT_REFERENCE_TABLE,

	HEAP_DEX_BOOT_VDEX,
	HEAP_DEX_APP_DEX,
	HEAP_DEX_APP_VDEX,

	HEAP_ART_APP,
	HEAP_ART_BOOT,

	NUM_HEAP,
	NUM_EXCLUSIVE_HEAP = HEAP_OTHER_MEMTRACK + 1,
	NUM_CORE_HEAP = HEAP_NATIVE + 1
};

struct Range {
	std::string_view prefix;
	Heap heap;
	Heap sub = HEAP_UNKNOWN;
};

constexpr Range ranges[] = {
	{"[heap]", HEAP_NATIVE},
	{"[anon:libc_malloc]", HEAP_NATIVE},
	{"[stack", HEAP_STACK},
	{"/dev/ashmem/CursorWindow", HEAP_CURSOR},
	{"/dev/ashmem", HEAP_ASHMEM},
	{"/dev/mali", HEAP_GL_DEV},
	{"/dev/", HEAP_UNKNOWN_DEV},
	{"/memfd:jit-cache", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_APP_CODE_CACHE},
	{"[anon:dalvik-LinearAlloc", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_LINEARALLOC},
	{"[anon:dalvik-alloc space", HEAP_DALVIK, HEAP_DALVIK_NORMAL},
	{"[anon:dalvik-main space", HEAP_DALVIK, HEAP_DALVIK_NORMAL},
	{"[anon:dalvik-large object space", HEAP_DALVIK, HEAP_DALVIK_LARGE},
	{"[anon:dalvik-free list large object space", HEAP_DALVIK, HEAP_DALVIK_LARGE},
	{"[anon:dalvik-non moving space", HEAP_DALVIK, HEAP_DALVIK_NON_MOVING},
	{"[anon:dalvik-zygote space", HEAP_DALVIK, HEAP_DALVIK_ZYGOTE},
	{"[anon:dalvik-indirect ref", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_INDIRECT_REFERENCE_TABLE},
	{"[anon:dalvik-jit-code-cache", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_APP_CODE_CACHE},
	{"[anon:dalvik-data-code-cache", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_APP_CODE_CACHE},
	{"[anon:dalvik-CompilerMetadata", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_COMPILER_METADATA},
	{"[anon:dalvik-", HEAP_DALVIK_OTHER, HEAP_DALVIK_OTHER_ACCOUNTING},
	{"[anon:", HEAP_UNKNOWN},
};

struct Usage {
	int pss, swappable_pss, rss, private_dirty, shared_dirty, private_clean, shared_clean, swap, swap_pss;

	void add(const Usage &other)
	{
		pss += other.pss;
		swappable_pss += other.swappable_pss;
		rss += other.rss;
		private_dirty += other.private_dirty;
		shared_dirty += other.shared_dirty;
		private_clean += other.private_clean;
		shared_clean += other.shared_clean;
		swap += other.swap;
		swap_pss += other.swap_pss;
	}
};

struct Field {
	const char *smaps;
	const char *java;
	int Usage::*value;
};

// The order is the order of MemoryInfo.otherStats.
constexpr Field fields[] = {
	{"Pss:", "Pss", &Usage::pss},
	{nullptr, "SwappablePss", &Usage::swappable_pss},
	{"Rss:", "Rss", &Usage::rss},
	{"Private_Dirty:", "PrivateDirty", &Usage::private_dirty},
	{"Shared_Dirty:", "SharedDirty", &Usage::shared_dirty},
	{"Private_Clean:", "PrivateClean", &Usage::private_clean},
	{"Shared_Clean:", "SharedClean", &Usage::shared_clean},
	{"Swap:", "SwappedOut", &Usage::swap},
	{"SwapPss:", "SwappedOutPss", &Usage::swap_pss},
};
constexpr const char *core_heaps[NUM_CORE_HEAP] = {"other", "dalvik", "native"};

Range heap_of(std::string_view name)
{
	constexpr std::string_view deleted = " (deleted)";
	if (name.ends_with(deleted))
		name.remove_suffix(deleted.size());
	bool boot = name.find("/boot") != name.npos || name.find("/framework.") != name.npos;
	if (name.ends_with(".so") || name.find(".so.") != name.npos)
		return {"", HEAP_SO};
	if (name.ends_with(".jar"))
		return {"", HEAP_JAR};
	if (name.ends_with(".apk"))
		return {"", HEAP_APK};
	if (name.ends_with(".ttf"))
		return {"", HEAP_TTF};
	if (name.ends_with(".odex") || name.find(".dex") != name.npos)
		return {"", HEAP_DEX, HEAP_DEX_APP_DEX};
	if (name.ends_with(".vdex"))
		return {"", HEAP_DEX, boot ? HEAP_DEX_BOOT_VDEX : HEAP_DEX_APP_VDEX};
	if (name.ends_with(".oat"))
		return {"", HEAP_OAT};
	if (name.ends_with(".art") || name.ends_with(".art]"))
		return {"", HEAP_ART, boot ? HEAP_ART_BOOT : HEAP_ART_APP};
	for (const Range &range : ranges)
		if (name.starts_with(range.prefix))
			return range;
	return {"", name.empty() ? HEAP_UNKNOWN : HEAP_UNKNOWN_MAP};
}

bool is_swappable(Heap heap)
{
	return heap >= HEAP_SO && heap <= HEAP_ART;
}

void read_usage(const char *line, Usage &usage)
{
	for (const Field &field : fields)
		if (field.smaps && !strncmp(line, field.smaps, strlen(field.smaps)))
			sscanf(line + strlen(field.smaps), "%d", &(usage.*field.value));
}

bool load_maps(int pid, Usage (&heaps)[NUM_HEAP])
{
	FILE *file = fopen(("/proc/" + std::to_string(pid) + "/smaps").c_str(), "re");
	if (!file)
		return false;
	Range range{"", HEAP_UNKNOWN};
	Usage usage{};
	uint64_t previous_end = 0;
	auto finish = [&] {
		int shared = usage.shared_clean + usage.shared_dirty;
		if (is_swappable(range.heap) && usage.pss > 0)
			usage.swappable_pss = usage.private_clean + (shared ? int64_t(usage.pss - usage.private_clean - usage.private_dirty) * usage.shared_clean / shared : 0);
		heaps[range.heap].add(usage);
		if (range.sub != HEAP_UNKNOWN)
			heaps[range.sub].add(usage);
		usage = {};
	};
	char *line = nullptr;
	size_t size = 0;
	while (getline(&line, &size, file) > 0) {
		uint64_t start, end;
		int name = 0;
		if (sscanf(line, "%" SCNx64 "-%" SCNx64 " %*s %*s %*s %*s %n", &start, &end, &name) != 2 || !name) {
			read_usage(line, usage);
			continue;
		}
		finish();
		line[strcspn(line, "\n")] = 0;
		bool bss = !line[name] && start == previous_end && range.heap == HEAP_SO;
		range = bss ? Range{"", HEAP_SO} : heap_of(line + name);
		previous_end = end;
	}
	finish();
	free(line);
	fclose(file);
	return true;
}

bool read_rollup(int pid, Usage &usage)
{
	FILE *file = fopen(("/proc/" + std::to_string(pid) + "/smaps_rollup").c_str(), "re");
	if (!file)
		return false;
	char line[256];
	while (fgets(line, sizeof(line), file))
		read_usage(line, usage);
	fclose(file);
	return true;
}

} // namespace

EXPORT jlong Java_android_os_Debug_getNativeHeapSize(JNIEnv *, jclass)
{
	struct mallinfo info = mallinfo();
	return info.arena + info.hblkhd;
}

EXPORT jlong Java_android_os_Debug_getNativeHeapAllocatedSize(JNIEnv *, jclass)
{
	struct mallinfo info = mallinfo();
	return info.uordblks + info.hblkhd;
}

EXPORT jlong Java_android_os_Debug_getNativeHeapFreeSize(JNIEnv *, jclass)
{
	return mallinfo().fordblks;
}

EXPORT jboolean Java_android_os_Debug_getMemoryInfo__ILandroid_os_Debug_00024MemoryInfo_2(JNIEnv *env, jclass, jint pid, jobject info)
{
	Usage heaps[NUM_HEAP]{};
	if (!load_maps(pid, heaps))
		return false;
	for (int i = NUM_CORE_HEAP; i < NUM_EXCLUSIVE_HEAP; i++)
		heaps[HEAP_UNKNOWN].add(heaps[i]);

	if (pid == getpid() && !heaps[HEAP_DALVIK].pss) {
		// A kernel without CONFIG_ANON_VMA_NAME does not name the Java heap, so its size comes from the runtime.
		jclass runtime_type = env->FindClass("java/lang/Runtime");
		jobject runtime = env->CallStaticObjectMethod(runtime_type, env->GetStaticMethodID(runtime_type, "getRuntime", "()Ljava/lang/Runtime;"));
		jlong used = env->CallLongMethod(runtime, env->GetMethodID(runtime_type, "totalMemory", "()J")) -
		             env->CallLongMethod(runtime, env->GetMethodID(runtime_type, "freeMemory", "()J"));
		Usage &unknown = heaps[HEAP_UNKNOWN];
		int size = std::min({int(used / 1024), unknown.pss, unknown.rss, unknown.private_dirty});
		for (int Usage::*value : {&Usage::pss, &Usage::rss, &Usage::private_dirty}) {
			heaps[HEAP_DALVIK].*value += size;
			unknown.*value -= size;
		}
	}

	jclass type = env->GetObjectClass(info);
	bool swap_pss = false;
	for (int i = 0; i < NUM_CORE_HEAP; i++) {
		for (const Field &field : fields)
			env->SetIntField(info, env->GetFieldID(type, (std::string(core_heaps[i]) + field.java).c_str(), "I"), heaps[i].*field.value);
		swap_pss |= heaps[i].swap_pss > 0;
	}
	env->SetBooleanField(info, env->GetFieldID(type, "hasSwappedOutPss", "Z"), swap_pss);

	jintArray array = (jintArray)env->GetObjectField(info, env->GetFieldID(type, "otherStats", "[I"));
	jint index = 0;
	for (int i = NUM_CORE_HEAP; i < NUM_HEAP; i++)
		for (const Field &field : fields)
			env->SetIntArrayRegion(array, index++, 1, &(heaps[i].*field.value));
	return true;
}

EXPORT void Java_android_os_Debug_getMemoryInfo__Landroid_os_Debug_00024MemoryInfo_2(JNIEnv *env, jclass clazz, jobject info)
{
	Java_android_os_Debug_getMemoryInfo__ILandroid_os_Debug_00024MemoryInfo_2(env, clazz, getpid(), info);
}

EXPORT jlong Java_android_os_Debug_getPss__I_3J_3J(JNIEnv *env, jclass, jint pid, jlongArray out, jlongArray)
{
	Usage usage{};
	if (!read_rollup(pid, usage))
		return 0;
	if (out) {
		jlong values[] = {usage.private_clean + usage.private_dirty, usage.swap_pss, usage.rss};
		env->SetLongArrayRegion(out, 0, std::min(env->GetArrayLength(out), 3), values);
	}
	return usage.pss + usage.swap_pss;
}

EXPORT jlong Java_android_os_Debug_getPss__(JNIEnv *env, jclass clazz)
{
	return Java_android_os_Debug_getPss__I_3J_3J(env, clazz, getpid(), nullptr, nullptr);
}
