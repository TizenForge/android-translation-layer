#include <unistd.h>

#include <cerrno>

#include <android/hardware_buffer.h>
#include <android/hardware_buffer_jni.h>

#include "backend.h"
#include "surface/hardware_buffer.h"

static HardwareBuffer *of(const AHardwareBuffer *buffer) { return reinterpret_cast<HardwareBuffer *>(const_cast<AHardwareBuffer *>(buffer)); }

EXPORT int AHardwareBuffer_isSupported(const AHardwareBuffer_Desc *desc)
{
	return desc && !desc->rfu0 && !desc->rfu1 && hardware_buffer_supported(int(desc->width), int(desc->height), int(desc->format), int(desc->layers), jlong(desc->usage));
}

EXPORT int AHardwareBuffer_allocate(const AHardwareBuffer_Desc *desc, AHardwareBuffer **out)
{
	if (!out || !AHardwareBuffer_isSupported(desc))
		return -EINVAL;
	*out = reinterpret_cast<AHardwareBuffer *>(new HardwareBuffer(int(desc->width), int(desc->height), int(desc->format), int(desc->layers), jlong(desc->usage)));
	return 0;
}

EXPORT void AHardwareBuffer_acquire(AHardwareBuffer *buffer) { of(buffer)->ref(); }
EXPORT void AHardwareBuffer_release(AHardwareBuffer *buffer) { of(buffer)->unref(); }

EXPORT void AHardwareBuffer_describe(const AHardwareBuffer *buffer, AHardwareBuffer_Desc *out)
{
	const HardwareBuffer *b = of(buffer);
	*out = {uint32_t(b->width), uint32_t(b->height), uint32_t(b->layers), uint32_t(b->format), uint64_t(b->usage), uint32_t(b->stride), 0, 0};
}

EXPORT int AHardwareBuffer_lockAndGetInfo(AHardwareBuffer *buffer, uint64_t usage, int32_t fence, const ARect *, void **address, int32_t *bytes_per_pixel, int32_t *bytes_per_stride)
{
	constexpr uint64_t cpu = AHARDWAREBUFFER_USAGE_CPU_READ_MASK | AHARDWAREBUFFER_USAGE_CPU_WRITE_MASK;
	if (fence >= 0)
		close(fence);
	HardwareBuffer *b = of(buffer);
	if (!b || !address || usage & ~cpu || !(usage & cpu) || b->layers != 1)
		return -EINVAL;
	*address = b->pixels.data();
	if (bytes_per_pixel)
		*bytes_per_pixel = int32_t(b->pixel);
	if (bytes_per_stride)
		*bytes_per_stride = int32_t(b->pixel * b->stride);
	return 0;
}

EXPORT int AHardwareBuffer_lock(AHardwareBuffer *buffer, uint64_t usage, int32_t fence, const ARect *rect, void **address) { return AHardwareBuffer_lockAndGetInfo(buffer, usage, fence, rect, address, nullptr, nullptr); }

EXPORT int AHardwareBuffer_lockPlanes(AHardwareBuffer *buffer, uint64_t usage, int32_t fence, const ARect *rect, AHardwareBuffer_Planes *planes)
{
	if (!planes)
		return -EINVAL;
	int32_t pixel = 0, row = 0;
	void *address = nullptr;
	int error = AHardwareBuffer_lockAndGetInfo(buffer, usage, fence, rect, &address, &pixel, &row);
	if (error)
		return error;
	planes->planeCount = 1;
	planes->planes[0] = {address, uint32_t(pixel), uint32_t(row)};
	return 0;
}

EXPORT int AHardwareBuffer_unlock(AHardwareBuffer *, int32_t *fence)
{
	if (fence)
		*fence = -1;
	return 0;
}

EXPORT int AHardwareBuffer_getId(const AHardwareBuffer *buffer, uint64_t *out)
{
	if (!buffer || !out)
		return -EINVAL;
	*out = uint64_t(uintptr_t(buffer));
	return 0;
}

// The pixels are in the memory of this process.
EXPORT int AHardwareBuffer_sendHandleToUnixSocket(const AHardwareBuffer *, int) { return -EINVAL; }
EXPORT int AHardwareBuffer_recvHandleFromUnixSocket(int, AHardwareBuffer **) { return -EINVAL; }

EXPORT AHardwareBuffer *AHardwareBuffer_fromHardwareBuffer(JNIEnv *env, jobject buffer) { return reinterpret_cast<AHardwareBuffer *>(hardware_buffer_of(env, buffer)); }
EXPORT jobject AHardwareBuffer_toHardwareBuffer(JNIEnv *env, AHardwareBuffer *buffer) { return new_java_hardware_buffer(env, sk_ref_sp(of(buffer))); }
