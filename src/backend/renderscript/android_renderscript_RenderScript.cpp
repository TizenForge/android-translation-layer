/* android.renderscript on the CPU: the parts of libRS, libRSDriver and libRSCpuRef (Android 12) that
   RenderScript, Element, Type, Allocation and ScriptIntrinsicBlur reach through their natives. The blur
   kernels are the code of rsCpuIntrinsicBlur.cpp, with the SSSE3 kernels of rsCpuIntrinsics_x86.cpp on x86
   and rsCpuIntrinsics_neon_Blur.S on ARM, as libRSCpuRef builds them for each architecture. */

#include "GraphicsJNI.h"

#undef LOG
#include "backend.h"

#include "core/SkColorSpace.h"

#include <algorithm>
#include <cmath>
#include <condition_variable>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <mutex>
#include <string>
#include <vector>

#if defined(__x86_64__) || defined(__i386__)
#define ARCH_X86_HAVE_SSSE3
#include <x86intrin.h>
#elif defined(__arm__)
#define ARCH_ARM_USE_INTRINSICS
#endif

namespace {

enum {
	RS_TYPE_NONE = 0,
	RS_TYPE_FLOAT_16,
	RS_TYPE_FLOAT_32,
	RS_TYPE_FLOAT_64,
	RS_TYPE_SIGNED_8,
	RS_TYPE_SIGNED_16,
	RS_TYPE_SIGNED_32,
	RS_TYPE_SIGNED_64,
	RS_TYPE_UNSIGNED_8,
	RS_TYPE_UNSIGNED_16,
	RS_TYPE_UNSIGNED_32,
	RS_TYPE_UNSIGNED_64,
	RS_TYPE_BOOLEAN,
	RS_TYPE_UNSIGNED_5_6_5,
	RS_TYPE_UNSIGNED_5_5_5_1,
	RS_TYPE_UNSIGNED_4_4_4_4,
	RS_TYPE_MATRIX_4X4,
	RS_TYPE_MATRIX_3X3,
	RS_TYPE_MATRIX_2X2,
	RS_TYPE_ELEMENT = 1000,
	RS_TYPE_FONT = 1010,
};

enum { RS_MESSAGE_TO_CLIENT_NONE = 0, RS_MESSAGE_TO_CLIENT_ERROR = 3, RS_MESSAGE_TO_CLIENT_USER = 4 };
enum { RS_ERROR_BAD_SCRIPT = 2, RS_ERROR_BAD_VALUE = 3 };
enum { RS_ALLOCATION_MIPMAP_FULL = 1 };
enum { RS_SCRIPT_INTRINSIC_ID_BLUR = 5 };
constexpr size_t kMinimumRSAlignment = 16;

struct Context;

struct Obj {
	Context *rsc;
	int user = 1;
	int sys = 0;
	explicit Obj(Context *rsc) : rsc(rsc) {}
	virtual ~Obj() {}
	void inc_sys() { sys++; }
	void dec_sys();
	void dec_user();
	void check_delete();
};

struct Element;
struct Type;
struct Allocation;

struct Message {
	int type;
	uint32_t sub_id;
	std::vector<uint8_t> data;
};

struct Context {
	int sdk;
	std::mutex lock;
	std::condition_variable wake;
	std::deque<Message> to_client;
	bool client_shutdown = false;
	std::vector<Element *> elements;
	std::vector<Type *> types;

	void send(int type, uint32_t sub_id, const void *data, size_t size)
	{
		std::lock_guard<std::mutex> guard(lock);
		Message m{type, sub_id, std::vector<uint8_t>((const uint8_t *)data, (const uint8_t *)data + size)};
		to_client.push_back(std::move(m));
		wake.notify_all();
	}

	void set_error(int error, const char *msg) { send(RS_MESSAGE_TO_CLIENT_ERROR, error, msg, strlen(msg) + 1); }
};

/* rsComponent.cpp Component::set and rsElement.cpp Element::compute. */
struct Element : Obj {
	int type = RS_TYPE_NONE;
	int kind = 0;
	bool normalized = false;
	int vector_size = 1;
	size_t bits = 0;
	size_t bits_unpadded = 0;
	struct Field {
		Element *e;
		std::string name;
		uint32_t array_size;
	};
	std::vector<Field> fields;

	using Obj::Obj;
	~Element() override
	{
		auto &cache = rsc->elements;
		cache.erase(std::remove(cache.begin(), cache.end(), this), cache.end());
		for (auto &f : fields)
			f.e->dec_sys();
	}

	size_t size_bytes() const { return (bits + 7) >> 3; }

	void set(int dt, int dk, bool norm, int vec)
	{
		type = dt;
		kind = dk;
		normalized = norm;
		vector_size = vec;
		size_t type_bits = 0;
		switch (type) {
		case RS_TYPE_NONE:
			return;
		case RS_TYPE_UNSIGNED_5_6_5:
			vector_size = 3;
			bits = bits_unpadded = 16;
			normalized = true;
			return;
		case RS_TYPE_UNSIGNED_5_5_5_1:
		case RS_TYPE_UNSIGNED_4_4_4_4:
			vector_size = 4;
			bits = bits_unpadded = 16;
			normalized = true;
			return;
		case RS_TYPE_MATRIX_4X4: type_bits = 16 * 32; break;
		case RS_TYPE_MATRIX_3X3: type_bits = 9 * 32; break;
		case RS_TYPE_MATRIX_2X2: type_bits = 4 * 32; break;
		case RS_TYPE_FLOAT_16: type_bits = 16; break;
		case RS_TYPE_FLOAT_32: type_bits = 32; break;
		case RS_TYPE_FLOAT_64: type_bits = 64; break;
		case RS_TYPE_SIGNED_8: type_bits = 8; break;
		case RS_TYPE_SIGNED_16: type_bits = 16; break;
		case RS_TYPE_SIGNED_32: type_bits = 32; break;
		case RS_TYPE_SIGNED_64: type_bits = 64; break;
		case RS_TYPE_UNSIGNED_8: type_bits = 8; break;
		case RS_TYPE_UNSIGNED_16: type_bits = 16; break;
		case RS_TYPE_UNSIGNED_32: type_bits = 32; break;
		case RS_TYPE_UNSIGNED_64: type_bits = 64; break;
		case RS_TYPE_BOOLEAN: type_bits = 8; break;
		default:
			if (type >= RS_TYPE_ELEMENT && type <= RS_TYPE_FONT) {
				bits = bits_unpadded = sizeof(void *) == 8 ? 256 : 32;
				return;
			}
			return;
		}
		int pow2 = 1;
		while (pow2 < vector_size)
			pow2 <<= 1;
		bits_unpadded = type_bits * vector_size;
		bits = type_bits * pow2;
	}

	void compute_fields()
	{
		bits = bits_unpadded = 0;
		for (auto &f : fields) {
			bits += f.e->bits * f.array_size;
			bits_unpadded += f.e->bits_unpadded * f.array_size;
		}
	}
};

/* rsType.cpp Type::compute. */
struct Type : Obj {
	Element *element;
	uint32_t dim_x, dim_y, dim_z;
	bool lod;
	bool faces;
	uint32_t yuv;
	uint32_t lod_count = 1;

	Type(Context *rsc, Element *e, uint32_t x, uint32_t y, uint32_t z, bool mips, bool faces, uint32_t yuv) : Obj(rsc), element(e), dim_x(x), dim_y(y), dim_z(z), lod(mips), faces(faces), yuv(yuv)
	{
		element->inc_sys();
		if (lod) {
			auto high_bit = [](uint32_t v) {
				int bit = 0;
				while (v > 1) {
					v >>= 1;
					bit++;
				}
				return (uint32_t)bit;
			};
			lod_count = std::max(std::max(high_bit(dim_x) + 1, high_bit(dim_y) + 1), high_bit(dim_z) + 1);
		} else {
			lod_count = yuv ? 3 : 1;
		}
	}
	~Type() override
	{
		auto &cache = rsc->types;
		cache.erase(std::remove(cache.begin(), cache.end(), this), cache.end());
		element->dec_sys();
	}
};

/* rsdAllocation.cpp AllocationBuildPointerTable, without the YUV layout. */
struct Allocation : Obj {
	Type *type;
	uint32_t usage;
	uint8_t *memory = nullptr;
	size_t size = 0;
	struct Lod {
		uint32_t dim_x, dim_y, dim_z;
		size_t stride;
		size_t offset;
	};
	std::vector<Lod> lods;
	size_t face_offset = 0;
	// The pixels of an ATL Bitmap are not shared memory, so a bitmap-backed allocation copies them in before
	// a read and out after a write.
	jweak bitmap = nullptr;

	Allocation(Context *rsc, Type *t, uint32_t usage, size_t required_stride) : Obj(rsc), type(t), usage(usage)
	{
		type->inc_sys();
		size_t esize = type->element->size_bytes();
		uint32_t tx = type->dim_x, ty = type->dim_y, tz = type->dim_z;
		size_t o = 0;
		for (uint32_t lod = 0; lod < type->lod_count; lod++) {
			size_t stride = tx * esize;
			stride = required_stride && lod == 0 ? required_stride : (stride + kMinimumRSAlignment - 1) & ~(kMinimumRSAlignment - 1);
			lods.push_back({tx, ty, tz, stride, o});
			o += stride * std::max(ty, 1u) * std::max(tz, 1u);
			if (tx > 1)
				tx >>= 1;
			if (ty > 1)
				ty >>= 1;
			if (tz > 1)
				tz >>= 1;
		}
		face_offset = o;
		size = type->faces ? o * 6 : o;
		memory = (uint8_t *)aligned_alloc(kMinimumRSAlignment, (std::max(size, (size_t)1) + kMinimumRSAlignment - 1) & ~(kMinimumRSAlignment - 1));
		if (memory)
			memset(memory, 0, size);
	}

	~Allocation() override
	{
		free(memory);
		if (bitmap)
			jni()->DeleteWeakGlobalRef(bitmap);
		type->dec_sys();
	}

	size_t esize() const { return type->element->size_bytes(); }

	uint8_t *ptr(uint32_t x, uint32_t y, uint32_t z, uint32_t lod, uint32_t face)
	{
		const Lod &l = lods[lod];
		return memory + face * face_offset + l.offset + (size_t)z * l.dim_y * l.stride + (size_t)y * l.stride + x * esize();
	}
};

/* rsCpuIntrinsicBlur.cpp. */
struct Blur : Obj {
	Element *element;
	float mFp[104];
	uint16_t mIp[104];
	float mRadius = 5;
	int mIradius = 0;
	Allocation *mAlloc = nullptr;
	void *mScratch = nullptr;
	size_t mScratchSize = 0;

	Blur(Context *rsc, Element *e) : Obj(rsc), element(e)
	{
		element->inc_sys();
		ComputeGaussianWeights();
	}
	~Blur() override
	{
		free(mScratch);
		if (mAlloc)
			mAlloc->dec_sys();
		element->dec_sys();
	}

	void ComputeGaussianWeights()
	{
		memset(mFp, 0, sizeof(mFp));
		memset(mIp, 0, sizeof(mIp));
		float e = 2.718281828459045f;
		float pi = 3.1415926535897932f;
		float sigma = 0.4f * mRadius + 0.6f;
		float coeff1 = 1.0f / (sqrtf(2.0f * pi) * sigma);
		float coeff2 = -1.0f / (2.0f * sigma * sigma);
		float normalizeFactor = 0.0f;
		float floatR = 0.0f;
		int r;
		mIradius = (float)ceil(mRadius) + 0.5f;
		for (r = -mIradius; r <= mIradius; r++) {
			floatR = (float)r;
			mFp[r + mIradius] = coeff1 * powf(e, floatR * floatR * coeff2);
			normalizeFactor += mFp[r + mIradius];
		}
		normalizeFactor = 1.0f / normalizeFactor;
		for (r = -mIradius; r <= mIradius; r++) {
			mFp[r + mIradius] *= normalizeFactor;
			mIp[r + mIradius] = (uint16_t)(mFp[r + mIradius] * 65536.0f + 0.5f);
		}
	}
};

void Obj::check_delete()
{
	if (!user && !sys)
		delete this;
}
void Obj::dec_sys()
{
	sys--;
	check_delete();
}
void Obj::dec_user()
{
	user--;
	check_delete();
}

/* rsCpuCore.cpp: libRSCpuRef reads the CPU features once. */
bool arch_use_simd()
{
	static bool use = [] {
		bool found = false;
		FILE *cpuinfo = fopen("/proc/cpuinfo", "re");
		if (!cpuinfo)
			return false;
		char line[4096];
		while (fgets(line, sizeof(line), cpuinfo)) {
#if defined(ARCH_ARM_USE_INTRINSICS)
			found = strstr(line, " neon") || strstr(line, " asimd");
#elif defined(ARCH_X86_HAVE_SSSE3)
			found = strstr(line, " ssse3");
#endif
			if (found)
				break;
		}
		fclose(cpuinfo);
		return found;
	}();
	return use;
}

typedef float float4 __attribute__((vector_size(16)));
typedef uint8_t uchar;
struct uchar4 {
	uchar x, y, z, w;
};

struct ExpandInfo {
	struct {
		uint32_t x, y;
	} dim, current;
	uint8_t *outPtr[1];
	Blur *usr;
};

inline float4 convert_float4(uchar4 v) { return float4{(float)v.x, (float)v.y, (float)v.z, (float)v.w}; }
inline uchar4 convert_uchar4(float4 v) { return uchar4{(uchar)v[0], (uchar)v[1], (uchar)v[2], (uchar)v[3]}; }
inline int rsMin(int a, int b) { return a < b ? a : b; }
inline int rsMax(int a, int b) { return a > b ? a : b; }

void OneVU4(const ExpandInfo *info, float4 *out, int32_t x, int32_t y, const uchar *ptrIn, int iStride, const float *gPtr, int iradius)
{
	const uchar *pi = ptrIn + x * 4;
	float4 blurredPixel = {0, 0, 0, 0};
	for (int r = -iradius; r <= iradius; r++) {
		int validY = rsMax((y + r), 0);
		validY = rsMin(validY, (int)(info->dim.y - 1));
		const uchar4 *pvy = (const uchar4 *)&pi[validY * iStride];
		float4 pf = convert_float4(pvy[0]);
		blurredPixel += pf * gPtr[0];
		gPtr++;
	}
	out[0] = blurredPixel;
}

void OneVU1(const ExpandInfo *info, float *out, int32_t x, int32_t y, const uchar *ptrIn, int iStride, const float *gPtr, int iradius)
{
	const uchar *pi = ptrIn + x;
	float blurredPixel = 0;
	for (int r = -iradius; r <= iradius; r++) {
		int validY = rsMax((y + r), 0);
		validY = rsMin(validY, (int)(info->dim.y - 1));
		float pf = (float)pi[validY * iStride];
		blurredPixel += pf * gPtr[0];
		gPtr++;
	}
	out[0] = blurredPixel;
}

}

#if defined(ARCH_ARM_USE_INTRINSICS)
extern "C" void rsdIntrinsicBlurU1_K(uchar *out, uchar const *in, size_t w, size_t h, size_t p, size_t x, size_t y, size_t count, size_t r, uint16_t const *tab);
extern "C" void rsdIntrinsicBlurU4_K(uchar4 *out, uchar4 const *in, size_t w, size_t h, size_t p, size_t x, size_t y, size_t count, size_t r, uint16_t const *tab);
#endif

#if defined(ARCH_X86_HAVE_SSSE3)
/* rsCpuIntrinsics_x86.cpp. */
__attribute__((target("ssse3"))) static inline __m128i cvtepu8_epi32(__m128i x)
{
	const __m128i M8to32 = _mm_set_epi32(0xffffff03, 0xffffff02, 0xffffff01, 0xffffff00);
	return _mm_shuffle_epi8(x, M8to32);
}

__attribute__((target("ssse3"))) static void rsdIntrinsicBlurVFU4_K(void *dst, const void *pin, int stride, const void *gptr, int rct, int x1, int x2)
{
	const char *pi;
	__m128i pi0, pi1;
	__m128 pf0, pf1;
	__m128 bp0, bp1;
	__m128 x;
	int r;

	for (; x1 < x2; x1 += 2) {
		pi = (const char *)pin + (x1 << 2);
		bp0 = _mm_setzero_ps();
		bp1 = _mm_setzero_ps();

		for (r = 0; r < rct; ++r) {
			x = _mm_load_ss((const float *)gptr + r);
			x = _mm_shuffle_ps(x, x, _MM_SHUFFLE(0, 0, 0, 0));

			pi0 = _mm_cvtsi32_si128(*(const int *)pi);
			pi1 = _mm_cvtsi32_si128(*((const int *)pi + 1));

			pf0 = _mm_cvtepi32_ps(cvtepu8_epi32(pi0));
			pf1 = _mm_cvtepi32_ps(cvtepu8_epi32(pi1));

			bp0 = _mm_add_ps(bp0, _mm_mul_ps(pf0, x));
			bp1 = _mm_add_ps(bp1, _mm_mul_ps(pf1, x));

			pi += stride;
		}

		_mm_storeu_ps((float *)dst, bp0);
		_mm_storeu_ps((float *)dst + 4, bp1);
		dst = (char *)dst + 32;
	}
}

__attribute__((target("ssse3"))) static void rsdIntrinsicBlurHFU4_K(void *dst, const void *pin, const void *gptr, int rct, int x1, int x2)
{
	const __m128i Mu8 = _mm_set_epi32(0xffffffff, 0xffffffff, 0xffffffff, 0x0c080400);
	const float *pi;
	__m128 pf, x, y;
	__m128i o;
	int r;

	for (; x1 < x2; ++x1) {
		x = _mm_load_ss((const float *)gptr);
		x = _mm_shuffle_ps(x, x, _MM_SHUFFLE(0, 0, 0, 0));

		pi = (const float *)pin + (x1 << 2);
		pf = _mm_mul_ps(x, _mm_load_ps(pi));

		for (r = 1; r < rct; r += 2) {
			x = _mm_load_ss((const float *)gptr + r);
			y = _mm_load_ss((const float *)gptr + r + 1);
			x = _mm_shuffle_ps(x, x, _MM_SHUFFLE(0, 0, 0, 0));
			y = _mm_shuffle_ps(y, y, _MM_SHUFFLE(0, 0, 0, 0));

			pf = _mm_add_ps(pf, _mm_mul_ps(x, _mm_load_ps(pi + (r << 2))));
			pf = _mm_add_ps(pf, _mm_mul_ps(y, _mm_load_ps(pi + (r << 2) + 4)));
		}

		o = _mm_cvtps_epi32(pf);
		*(int *)dst = _mm_cvtsi128_si32(_mm_shuffle_epi8(o, Mu8));
		dst = (char *)dst + 4;
	}
}

__attribute__((target("ssse3"))) static void rsdIntrinsicBlurHFU1_K(void *dst, const void *pin, const void *gptr, int rct, int x1, int x2)
{
	const __m128i Mu8 = _mm_set_epi32(0xffffffff, 0xffffffff, 0xffffffff, 0x0c080400);
	const float *pi;
	__m128 pf, g0, g1, g2, g3, gx, p0, p1;
	__m128i o;
	int r;

	for (; x1 < x2; x1 += 4) {
		g0 = _mm_load_ss((const float *)gptr);
		g0 = _mm_shuffle_ps(g0, g0, _MM_SHUFFLE(0, 0, 0, 0));

		pi = (const float *)pin + x1;
		pf = _mm_mul_ps(g0, _mm_loadu_ps(pi));

		for (r = 1; r < rct; r += 4) {
			gx = _mm_loadu_ps((const float *)gptr + r);
			p0 = _mm_loadu_ps(pi + r);
			p1 = _mm_loadu_ps(pi + r + 4);

			g0 = _mm_shuffle_ps(gx, gx, _MM_SHUFFLE(0, 0, 0, 0));
			pf = _mm_add_ps(pf, _mm_mul_ps(g0, p0));
			g1 = _mm_shuffle_ps(gx, gx, _MM_SHUFFLE(1, 1, 1, 1));
			pf = _mm_add_ps(pf, _mm_mul_ps(g1, (__m128)_mm_alignr_epi8((__m128i)p1, (__m128i)p0, 4)));
			g2 = _mm_shuffle_ps(gx, gx, _MM_SHUFFLE(2, 2, 2, 2));
			pf = _mm_add_ps(pf, _mm_mul_ps(g2, (__m128)_mm_alignr_epi8((__m128i)p1, (__m128i)p0, 8)));
			g3 = _mm_shuffle_ps(gx, gx, _MM_SHUFFLE(3, 3, 3, 3));
			pf = _mm_add_ps(pf, _mm_mul_ps(g3, (__m128)_mm_alignr_epi8((__m128i)p1, (__m128i)p0, 12)));
		}

		o = _mm_cvtps_epi32(pf);
		*(int *)dst = _mm_cvtsi128_si32(_mm_shuffle_epi8(o, Mu8));
		dst = (char *)dst + 4;
	}
}
#endif

namespace {

void OneVFU4(float4 *out, const uchar *ptrIn, int iStride, const float *gPtr, int ct, int x1, int x2)
{
	out += x1;
#if defined(ARCH_X86_HAVE_SSSE3)
	if (arch_use_simd()) {
		int t = (x2 - x1);
		t &= ~1;
		if (t) {
			rsdIntrinsicBlurVFU4_K(out, ptrIn, iStride, gPtr, ct, x1, x1 + t);
		}
		x1 += t;
		out += t;
		ptrIn += t << 2;
	}
#endif
	while (x2 > x1) {
		const uchar *pi = ptrIn;
		float4 blurredPixel = {0, 0, 0, 0};
		const float *gp = gPtr;
		for (int r = 0; r < ct; r++) {
			float4 pf = convert_float4(((const uchar4 *)pi)[0]);
			blurredPixel += pf * gp[0];
			pi += iStride;
			gp++;
		}
		*out = blurredPixel;
		x1++;
		out++;
		ptrIn += 4;
	}
}

void OneVFU1(float *out, const uchar *ptrIn, int iStride, const float *gPtr, int ct, int x1, int x2)
{
	int len = x2 - x1;
	out += x1;
	while ((x2 > x1) && (((uintptr_t)ptrIn) & 0x3)) {
		const uchar *pi = ptrIn;
		float blurredPixel = 0;
		const float *gp = gPtr;
		for (int r = 0; r < ct; r++) {
			float pf = (float)pi[0];
			blurredPixel += pf * gp[0];
			pi += iStride;
			gp++;
		}
		out[0] = blurredPixel;
		x1++;
		out++;
		ptrIn++;
		len--;
	}
#if defined(ARCH_X86_HAVE_SSSE3)
	if (arch_use_simd() && (x2 > x1)) {
		int t = (x2 - x1) >> 2;
		t &= ~1;
		if (t) {
			rsdIntrinsicBlurVFU4_K(out, ptrIn, iStride, gPtr, ct, 0, t);
			len -= t << 2;
			ptrIn += t << 2;
			out += t << 2;
		}
	}
#endif
	while (len > 0) {
		const uchar *pi = ptrIn;
		float blurredPixel = 0;
		const float *gp = gPtr;
		for (int r = 0; r < ct; r++) {
			float pf = (float)pi[0];
			blurredPixel += pf * gp[0];
			pi += iStride;
			gp++;
		}
		out[0] = blurredPixel;
		len--;
		out++;
		ptrIn++;
	}
}

void OneHU4(const ExpandInfo *info, uchar4 *out, int32_t x, const float4 *ptrIn, const float *gPtr, int iradius)
{
	float4 blurredPixel = {0, 0, 0, 0};
	for (int r = -iradius; r <= iradius; r++) {
		int validX = rsMax((x + r), 0);
		validX = rsMin(validX, (int)(info->dim.x - 1));
		float4 pf = ptrIn[validX];
		blurredPixel += pf * gPtr[0];
		gPtr++;
	}
	*out = convert_uchar4(blurredPixel);
}

void OneHU1(const ExpandInfo *info, uchar *out, int32_t x, const float *ptrIn, const float *gPtr, int iradius)
{
	float blurredPixel = 0;
	for (int r = -iradius; r <= iradius; r++) {
		int validX = rsMax((x + r), 0);
		validX = rsMin(validX, (int)(info->dim.x - 1));
		float pf = ptrIn[validX];
		blurredPixel += pf * gPtr[0];
		gPtr++;
	}
	out[0] = (uchar)blurredPixel;
}

void kernelU4(const ExpandInfo *info, uint32_t xstart, uint32_t xend, uint32_t outstep)
{
	alignas(16) float4 stackbuf[2048];
	float4 *buf = &stackbuf[0];
	Blur *cp = info->usr;
	if (!cp->mAlloc) {
		LOG("RenderScript: Blur executed without input, skipping");
		return;
	}
	const uchar *pin = (const uchar *)cp->mAlloc->memory;
	const size_t stride = cp->mAlloc->lods[0].stride;

	uchar4 *out = (uchar4 *)info->outPtr[0];
	uint32_t x1 = xstart;
	uint32_t x2 = xend;

#if defined(ARCH_ARM_USE_INTRINSICS)
	if (arch_use_simd() && info->dim.x >= 4) {
		rsdIntrinsicBlurU4_K(out, (uchar4 const *)(pin + stride * info->current.y), info->dim.x, info->dim.y, stride, x1, info->current.y, x2 - x1, cp->mIradius, cp->mIp + cp->mIradius);
		return;
	}
#endif

	if (info->dim.x > 2048) {
		if ((info->dim.x > cp->mScratchSize) || !cp->mScratch) {
			cp->mScratch = realloc(cp->mScratch, (info->dim.x + 1) * 16);
			cp->mScratchSize = info->dim.x;
		}
		buf = (float4 *)((((intptr_t)cp->mScratch) + 15) & ~0xf);
	}
	float4 *fout = (float4 *)buf;
	int y = info->current.y;
	if ((y > cp->mIradius) && (y < ((int)info->dim.y - cp->mIradius))) {
		const uchar *pi = pin + (y - cp->mIradius) * stride;
		OneVFU4(fout, pi, stride, cp->mFp, cp->mIradius * 2 + 1, 0, info->dim.x);
	} else {
		x1 = 0;
		while (info->dim.x > x1) {
			OneVU4(info, fout, x1, y, pin, stride, cp->mFp, cp->mIradius);
			fout++;
			x1++;
		}
	}

	x1 = xstart;
	while ((x1 < (uint32_t)cp->mIradius) && (x1 < x2)) {
		OneHU4(info, out, x1, buf, cp->mFp, cp->mIradius);
		out++;
		x1++;
	}
#if defined(ARCH_X86_HAVE_SSSE3)
	if (arch_use_simd()) {
		if ((x1 + cp->mIradius) < x2) {
			rsdIntrinsicBlurHFU4_K(out, buf - cp->mIradius, cp->mFp, cp->mIradius * 2 + 1, x1, x2 - cp->mIradius);
			out += (x2 - cp->mIradius) - x1;
			x1 = x2 - cp->mIradius;
		}
	}
#endif
	while (x2 > x1) {
		OneHU4(info, out, x1, buf, cp->mFp, cp->mIradius);
		out++;
		x1++;
	}
}

void kernelU1(const ExpandInfo *info, uint32_t xstart, uint32_t xend, uint32_t outstep)
{
	alignas(16) float buf[4 * 2048];
	Blur *cp = info->usr;
	if (!cp->mAlloc) {
		LOG("RenderScript: Blur executed without input, skipping");
		return;
	}
	const uchar *pin = (const uchar *)cp->mAlloc->memory;
	const size_t stride = cp->mAlloc->lods[0].stride;

	uchar *out = (uchar *)info->outPtr[0];
	uint32_t x1 = xstart;
	uint32_t x2 = xend;

#if defined(ARCH_ARM_USE_INTRINSICS)
	if (arch_use_simd() && info->dim.x >= 16) {
		if (cp->mIradius > 8 || (info->dim.x - rsMax(0, (int32_t)x1 - 8)) >= 16) {
			rsdIntrinsicBlurU1_K(out, pin + stride * info->current.y, info->dim.x, info->dim.y, stride, x1, info->current.y, x2 - x1, cp->mIradius, cp->mIp + cp->mIradius);
			return;
		}
	}
#endif

	float *fout = (float *)buf;
	int y = info->current.y;
	if ((y > cp->mIradius) && (y < ((int)info->dim.y - cp->mIradius - 1))) {
		const uchar *pi = pin + (y - cp->mIradius) * stride;
		OneVFU1(fout, pi, stride, cp->mFp, cp->mIradius * 2 + 1, 0, info->dim.x);
	} else {
		x1 = 0;
		while (info->dim.x > x1) {
			OneVU1(info, fout, x1, y, pin, stride, cp->mFp, cp->mIradius);
			fout++;
			x1++;
		}
	}

	x1 = xstart;
	while ((x1 < x2) && ((x1 < (uint32_t)cp->mIradius) || (((uintptr_t)out) & 0x3))) {
		OneHU1(info, out, x1, buf, cp->mFp, cp->mIradius);
		out++;
		x1++;
	}
#if defined(ARCH_X86_HAVE_SSSE3)
	if (arch_use_simd()) {
		if ((x1 + cp->mIradius) < x2) {
			uint32_t len = x2 - (x1 + cp->mIradius);
			len &= ~3;
			if (len > 4) {
				len -= 4;
				rsdIntrinsicBlurHFU1_K(out, ((float *)buf) - cp->mIradius, cp->mFp, cp->mIradius * 2 + 1, x1, x1 + len);
				out += len;
				x1 += len;
			}
		}
	}
#endif
	while (x2 > x1) {
		OneHU1(info, out, x1, buf, cp->mFp, cp->mIradius);
		out++;
		x1++;
	}
}

struct BitmapInfo {
	int width, height;
	size_t row_bytes;
	size_t byte_count;
};

SkBitmap pixels_of(JNIEnv *env, jobject bitmap)
{
	SkBitmap pixels;
	GraphicsJNI::getNativeBitmap(env, bitmap)->getSkBitmap(&pixels);
	return pixels;
}

void bitmap_read(JNIEnv *env, jobject bitmap, uint8_t *dst)
{
	SkBitmap pixels = pixels_of(env, bitmap);
	memcpy(dst, pixels.getPixels(), pixels.computeByteSize());
}

void bitmap_write(JNIEnv *env, jobject bitmap, const uint8_t *src, size_t size)
{
	SkBitmap pixels = pixels_of(env, bitmap);
	memcpy(pixels.getPixels(), src, std::min(size, pixels.computeByteSize()));
	pixels.notifyPixelsChanged();
}

BitmapInfo bitmap_info(JNIEnv *env, jobject bitmap)
{
	SkBitmap pixels = pixels_of(env, bitmap);
	return {pixels.width(), pixels.height(), pixels.rowBytes(), pixels.computeByteSize()};
}

/* rsdAllocationData2D and rsdAllocationRead2D for lod 0 of a 2D allocation. */
void data_2d(Allocation *a, uint32_t xoff, uint32_t yoff, uint32_t lod, uint32_t face, uint32_t w, uint32_t h, const uint8_t *src, size_t stride)
{
	size_t line = a->esize() * w;
	if (!stride)
		stride = line;
	uint8_t *dst = a->ptr(xoff, yoff, 0, lod, face);
	for (uint32_t y = yoff; y < yoff + h; y++) {
		memcpy(dst, src, line);
		src += stride;
		dst += a->lods[lod].stride;
	}
}

void read_2d(Allocation *a, uint32_t xoff, uint32_t yoff, uint32_t lod, uint32_t face, uint32_t w, uint32_t h, uint8_t *dst, size_t stride)
{
	size_t line = a->esize() * w;
	if (!stride)
		stride = line;
	const uint8_t *src = a->ptr(xoff, yoff, 0, lod, face);
	for (uint32_t y = yoff; y < yoff + h; y++) {
		memcpy(dst, src, line);
		dst += stride;
		src += a->lods[lod].stride;
	}
}

void pull_bitmap(JNIEnv *env, Allocation *a)
{
	if (!a || !a->bitmap)
		return;
	jobject bitmap = env->NewLocalRef(a->bitmap);
	if (!bitmap)
		return;
	bitmap_read(env, bitmap, a->memory);
	env->DeleteLocalRef(bitmap);
}

void push_bitmap(JNIEnv *env, Allocation *a)
{
	if (!a || !a->bitmap)
		return;
	jobject bitmap = env->NewLocalRef(a->bitmap);
	if (!bitmap)
		return;
	bitmap_write(env, bitmap, a->memory, a->lods[0].stride * a->type->dim_y);
	env->DeleteLocalRef(bitmap);
}

void copy_with_padding(void *ptr, const void *src, int mSize, int count)
{
	int sizeBytesPad = mSize * 4;
	int sizeBytes = mSize * 3;
	uint8_t *dst = static_cast<uint8_t *>(ptr);
	for (int i = 0; i < count; i++) {
		memcpy(dst, src, sizeBytes);
		dst += sizeBytesPad;
		src = (const uint8_t *)src + sizeBytes;
	}
}

void copy_with_unpadding(void *ptr, const void *srcPtr, int mSize, int count)
{
	int sizeBytesPad = mSize * 4;
	int sizeBytes = mSize * 3;
	const uint8_t *src = static_cast<const uint8_t *>(srcPtr);
	uint8_t *dst = static_cast<uint8_t *>(ptr);
	for (int i = 0; i < count; i++) {
		memcpy(dst, src, sizeBytes);
		src += sizeBytesPad;
		dst += sizeBytes;
	}
}

/* PER_ARRAY_TYPE of android_renderscript_RenderScript.cpp: the elements of the Java array, padded for vec3. */
template <typename F> void with_array(JNIEnv *env, jobject data, int dataType, int mSize, bool usePadding, bool readonly, int count, F fnc)
{
	jsize len = env->GetArrayLength((jarray)data);
	size_t typeBytes;
	switch (dataType) {
	case RS_TYPE_FLOAT_32: typeBytes = 4; break;
	case RS_TYPE_FLOAT_64: typeBytes = 8; break;
	case RS_TYPE_SIGNED_8:
	case RS_TYPE_UNSIGNED_8: typeBytes = 1; break;
	case RS_TYPE_SIGNED_16:
	case RS_TYPE_UNSIGNED_16: typeBytes = 2; break;
	case RS_TYPE_SIGNED_32:
	case RS_TYPE_UNSIGNED_32: typeBytes = 4; break;
	case RS_TYPE_SIGNED_64:
	case RS_TYPE_UNSIGNED_64: typeBytes = 8; break;
	default: return;
	}
	void *ptr = env->GetPrimitiveArrayCritical((jarray)data, nullptr);
	if (!ptr)
		return;
	if (usePadding) {
		size_t arrayBytes = (size_t)len * typeBytes;
		if (count == 0)
			count = arrayBytes / (mSize * 3);
		size_t paddedBytes = (size_t)count * mSize * 4;
		void *padded = count > 0 && (size_t)count * mSize * 3 <= arrayBytes ? calloc(1, paddedBytes) : nullptr;
		if (padded && readonly) {
			copy_with_padding(padded, ptr, mSize, count);
			fnc(padded, paddedBytes, count);
		} else if (padded) {
			fnc(padded, paddedBytes, count);
			copy_with_unpadding(ptr, padded, mSize, count);
		}
		free(padded);
	} else {
		fnc(ptr, len * typeBytes, count);
	}
	env->ReleasePrimitiveArrayCritical((jarray)data, ptr, readonly ? JNI_ABORT : 0);
}

}

/* The natives run on the threads of the app, and the finalizers destroy objects on their own thread. libRS
   runs all calls on the one thread of its context. */
static std::recursive_mutex &api_lock()
{
	static auto *lock = new std::recursive_mutex;
	return *lock;
}

#define RS(ret, name) EXPORT ret Java_android_renderscript_RenderScript_##name

RS(void, _1nInit)(JNIEnv *, jclass) {}

RS(jint, rsnSystemGetPointerSize)(JNIEnv *, jclass) { return (jint)sizeof(void *); }

RS(jlong, nDeviceCreate)(JNIEnv *, jobject) { return 1; }

RS(void, nDeviceDestroy)(JNIEnv *, jobject, jlong) {}

RS(void, nDeviceSetConfig)(JNIEnv *, jobject, jlong, jint, jint) {}

RS(jlong, rsnContextCreate)(JNIEnv *, jobject, jlong, jint, jint sdk, jint)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *rsc = new Context();
	rsc->sdk = sdk;
	return handle(rsc);
}

RS(void, rsnContextDestroy)(JNIEnv *, jobject, jlong con)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *rsc = ptr<Context>(con);
	std::lock_guard<std::mutex> guard(rsc->lock);
	rsc->client_shutdown = true;
	rsc->wake.notify_all();
}

RS(void, rsnContextSetPriority)(JNIEnv *, jobject, jlong, jint) {}

RS(void, rsnContextSetCacheDir)(JNIEnv *, jobject, jlong, jstring) {}

RS(void, rsnContextDump)(JNIEnv *, jobject, jlong, jint) {}

RS(void, rsnContextFinish)(JNIEnv *, jobject, jlong) {}

RS(void, nContextInitToClient)(JNIEnv *, jobject, jlong con)
{
	auto *rsc = ptr<Context>(con);
	std::lock_guard<std::mutex> guard(rsc->lock);
	rsc->client_shutdown = false;
}

RS(void, nContextDeinitToClient)(JNIEnv *, jobject, jlong con)
{
	auto *rsc = ptr<Context>(con);
	std::lock_guard<std::mutex> guard(rsc->lock);
	rsc->client_shutdown = true;
	rsc->wake.notify_all();
}

/* ThreadIO::getClientHeader: waits for a message, or returns NONE after the client shutdown. */
RS(jint, nContextPeekMessage)(JNIEnv *env, jobject, jlong con, jintArray aux)
{
	auto *rsc = ptr<Context>(con);
	std::unique_lock<std::mutex> guard(rsc->lock);
	rsc->wake.wait(guard, [rsc] { return !rsc->to_client.empty() || rsc->client_shutdown; });
	jint data[2] = {0, 0};
	int type = RS_MESSAGE_TO_CLIENT_NONE;
	if (!rsc->to_client.empty()) {
		const Message &m = rsc->to_client.front();
		type = m.type;
		data[0] = (jint)m.sub_id;
		data[1] = (jint)m.data.size();
	}
	guard.unlock();
	env->SetIntArrayRegion(aux, 0, 2, data);
	return type;
}

RS(jint, nContextGetUserMessage)(JNIEnv *env, jobject, jlong con, jintArray data)
{
	auto *rsc = ptr<Context>(con);
	std::unique_lock<std::mutex> guard(rsc->lock);
	if (rsc->to_client.empty())
		return RS_MESSAGE_TO_CLIENT_NONE;
	Message m = std::move(rsc->to_client.front());
	jsize len = env->GetArrayLength(data);
	if (m.data.size() > (size_t)len * 4)
		return 0;
	rsc->to_client.pop_front();
	guard.unlock();
	std::vector<jint> words((m.data.size() + 3) / 4);
	memcpy(words.data(), m.data.data(), m.data.size());
	env->SetIntArrayRegion(data, 0, words.size(), words.data());
	return m.type;
}

RS(jstring, nContextGetErrorMessage)(JNIEnv *env, jobject, jlong con)
{
	auto *rsc = ptr<Context>(con);
	std::unique_lock<std::mutex> guard(rsc->lock);
	if (rsc->to_client.empty())
		return env->NewStringUTF("");
	Message m = std::move(rsc->to_client.front());
	rsc->to_client.pop_front();
	guard.unlock();
	m.data.push_back(0);
	return env->NewStringUTF((const char *)m.data.data());
}

RS(void, rsnContextSendMessage)(JNIEnv *env, jobject, jlong con, jint id, jintArray data)
{
	std::vector<jint> words;
	if (data) {
		words.resize(env->GetArrayLength(data));
		env->GetIntArrayRegion(data, 0, words.size(), words.data());
	}
	ptr<Context>(con)->send(RS_MESSAGE_TO_CLIENT_USER, id, words.data(), words.size() * 4);
}

RS(void, rsnObjDestroy)(JNIEnv *, jobject, jlong, jlong id)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	if (id)
		ptr<Obj>(id)->dec_user();
}

/* Element::createRef: an Element of the same component is shared. */
RS(jlong, rsnElementCreate)(JNIEnv *, jobject, jlong con, jlong type, jint kind, jboolean norm, jint vec)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *rsc = ptr<Context>(con);
	for (Element *e : rsc->elements) {
		if (e->fields.empty() && e->type == (int)type && e->kind == kind && e->normalized == (bool)norm && e->vector_size == vec) {
			e->user++;
			return handle(e);
		}
	}
	auto *e = new Element(rsc);
	e->set((int)type, kind, norm, vec);
	rsc->elements.push_back(e);
	return handle(e);
}

RS(jlong, rsnElementCreate2)(JNIEnv *env, jobject, jlong con, jlongArray ids, jobjectArray names, jintArray sizes)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *rsc = ptr<Context>(con);
	jsize count = env->GetArrayLength(ids);
	std::vector<jlong> id(count);
	std::vector<jint> size(count);
	env->GetLongArrayRegion(ids, 0, count, id.data());
	env->GetIntArrayRegion(sizes, 0, count, size.data());
	std::vector<Element::Field> fields;
	for (jsize i = 0; i < count; i++) {
		auto name = static_cast<jstring>(env->GetObjectArrayElement(names, i));
		const char *chars = env->GetStringUTFChars(name, nullptr);
		fields.push_back({ptr<Element>(id[i]), chars, (uint32_t)size[i]});
		env->ReleaseStringUTFChars(name, chars);
		env->DeleteLocalRef(name);
	}
	for (Element *e : rsc->elements) {
		if (e->fields.size() != fields.size() || fields.empty())
			continue;
		bool match = true;
		for (size_t i = 0; i < fields.size() && match; i++)
			match = e->fields[i].e == fields[i].e && e->fields[i].name == fields[i].name && e->fields[i].array_size == fields[i].array_size;
		if (match) {
			e->user++;
			return handle(e);
		}
	}
	auto *e = new Element(rsc);
	e->fields = fields;
	for (auto &f : e->fields)
		f.e->inc_sys();
	e->compute_fields();
	rsc->elements.push_back(e);
	return handle(e);
}

RS(void, rsnElementGetNativeData)(JNIEnv *env, jobject, jlong, jlong id, jintArray out)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *e = ptr<Element>(id);
	jint data[5] = {e->type, e->kind, e->normalized ? 1 : 0, e->vector_size, (jint)e->fields.size()};
	env->SetIntArrayRegion(out, 0, 5, data);
}

RS(void, rsnElementGetSubElements)(JNIEnv *env, jobject, jlong, jlong id, jlongArray ids, jobjectArray names, jintArray sizes)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *e = ptr<Element>(id);
	jsize count = env->GetArrayLength(ids);
	for (jsize i = 0; i < count && i < (jsize)e->fields.size(); i++) {
		e->fields[i].e->user++;
		jlong sub = handle(e->fields[i].e);
		jint size = e->fields[i].array_size;
		jstring name = env->NewStringUTF(e->fields[i].name.c_str());
		env->SetObjectArrayElement(names, i, name);
		env->DeleteLocalRef(name);
		env->SetLongArrayRegion(ids, i, 1, &sub);
		env->SetIntArrayRegion(sizes, i, 1, &size);
	}
}

/* Type::getTypeRef: a Type of the same shape is shared. */
RS(jlong, rsnTypeCreate)(JNIEnv *, jobject, jlong con, jlong eid, jint x, jint y, jint z, jboolean mips, jboolean faces, jint yuv)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *rsc = ptr<Context>(con);
	auto *e = ptr<Element>(eid);
	for (Type *t : rsc->types) {
		if (t->element == e && t->dim_x == (uint32_t)x && t->dim_y == (uint32_t)y && t->dim_z == (uint32_t)z && t->lod == (bool)mips && t->faces == (bool)faces && t->yuv == (uint32_t)yuv) {
			t->user++;
			return handle(t);
		}
	}
	auto *t = new Type(rsc, e, x, y, z, mips, faces, yuv);
	rsc->types.push_back(t);
	return handle(t);
}

RS(void, rsnTypeGetNativeData)(JNIEnv *env, jobject, jlong, jlong id, jlongArray out)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *t = ptr<Type>(id);
	t->element->user++;
	jlong data[6] = {t->dim_x, t->dim_y, t->dim_z, t->lod ? 1 : 0, t->faces ? 1 : 0, handle(t->element)};
	env->SetLongArrayRegion(out, 0, 6, data);
}

RS(jlong, rsnAllocationCreateTyped)(JNIEnv *, jobject, jlong con, jlong type, jint mip, jint usage, jlong pointer)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = new Allocation(ptr<Context>(con), ptr<Type>(type), usage, 0);
	if (!a->memory) {
		delete a;
		return 0;
	}
	return handle(a);
}

/* rsi_AllocationCreateFromBitmap. A full mipmap chain is not generated. */
RS(jlong, rsnAllocationCreateFromBitmap)(JNIEnv *env, jobject, jlong con, jlong type, jint mip, jobject bitmap, jint usage)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *t = ptr<Type>(type);
	auto *a = new Allocation(ptr<Context>(con), t, usage, 0);
	BitmapInfo info = bitmap_info(env, bitmap);
	std::vector<uint8_t> pixels(info.byte_count);
	if (!a->memory) {
		delete a;
		return 0;
	}
	bitmap_read(env, bitmap, pixels.data());
	data_2d(a, 0, 0, 0, 0, t->dim_x, t->dim_y, pixels.data(), 0);
	if (mip == RS_ALLOCATION_MIPMAP_FULL)
		LOG("RenderScript: no mipmaps for createFromBitmap with MIPMAP_FULL");
	return handle(a);
}

/* rsi_AllocationCreateTyped with the bitmap pixels as the memory, and so the row bytes of the bitmap. */
RS(jlong, rsnAllocationCreateBitmapBackedAllocation)(JNIEnv *env, jobject, jlong con, jlong type, jint mip, jobject bitmap, jint usage)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	BitmapInfo info = bitmap_info(env, bitmap);
	auto *a = new Allocation(ptr<Context>(con), ptr<Type>(type), usage, info.row_bytes);
	if (!a->memory) {
		delete a;
		return 0;
	}
	bitmap_read(env, bitmap, a->memory);
	a->bitmap = env->NewWeakGlobalRef(bitmap);
	return handle(a);
}

RS(void, rsnAllocationCopyToBitmap)(JNIEnv *env, jobject, jlong, jlong alloc, jobject bitmap)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	pull_bitmap(env, a);
	BitmapInfo info = bitmap_info(env, bitmap);
	std::vector<uint8_t> pixels(info.byte_count);
	read_2d(a, 0, 0, 0, 0, a->type->dim_x, a->type->dim_y, pixels.data(), 0);
	bitmap_write(env, bitmap, pixels.data(), pixels.size());
}

RS(void, rsnAllocationCopyFromBitmap)(JNIEnv *env, jobject, jlong, jlong alloc, jobject bitmap)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	BitmapInfo info = bitmap_info(env, bitmap);
	std::vector<uint8_t> pixels(info.byte_count);
	bitmap_read(env, bitmap, pixels.data());
	data_2d(a, 0, 0, 0, 0, info.width, info.height, pixels.data(), 0);
	push_bitmap(env, a);
}

/* USAGE_SHARED with a bitmap: the allocation takes the bitmap pixels. */
RS(void, rsnAllocationSyncAll)(JNIEnv *env, jobject, jlong, jlong alloc, jint src)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	if (src & 0x80)
		pull_bitmap(env, a);
}

RS(jlong, rsnAllocationGetType)(JNIEnv *, jobject, jlong, jlong alloc)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	Type *t = ptr<Allocation>(alloc)->type;
	t->user++;
	return handle(t);
}

RS(void, rsnAllocationData1D)(JNIEnv *env, jobject, jlong con, jlong alloc, jint off, jint mip, jint count, jobject data, jint sizeBytes, jint dt, jint mSize, jboolean usePadding)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	with_array(env, data, dt, mSize, usePadding, true, count, [&](void *p, size_t size, int n) {
		size_t esize = a->esize();
		if ((size_t)n * esize != (size_t)sizeBytes) {
			char buf[256];
			snprintf(buf, sizeof(buf), "Allocation::subData called with mismatched size expected %zu, got %zu", (size_t)n * esize, (size_t)sizeBytes);
			a->rsc->set_error(RS_ERROR_BAD_VALUE, buf);
			return;
		}
		if (size >= (size_t)n * esize)
			memcpy(a->ptr(off, 0, 0, 0, 0), p, (size_t)n * esize);
	});
	push_bitmap(env, a);
}

RS(void, rsnAllocationData2D__JJIIIIIILjava_lang_Object_2IIIZ)(JNIEnv *env, jobject, jlong con, jlong alloc, jint xoff, jint yoff, jint lod, jint face, jint w, jint h, jobject data, jint sizeBytes, jint dt, jint mSize, jboolean usePadding)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	with_array(env, data, dt, mSize, usePadding, true, w * h, [&](void *p, size_t size, int) {
		if (size >= (size_t)w * h * a->esize())
			data_2d(a, xoff, yoff, lod, face, w, h, (const uint8_t *)p, 0);
	});
	push_bitmap(env, a);
}

RS(void, rsnAllocationData2D__JJIIIILandroid_graphics_Bitmap_2)(JNIEnv *env, jobject, jlong con, jlong alloc, jint xoff, jint yoff, jint lod, jint face, jobject bitmap)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	BitmapInfo info = bitmap_info(env, bitmap);
	std::vector<uint8_t> pixels(info.byte_count);
	bitmap_read(env, bitmap, pixels.data());
	data_2d(a, xoff, yoff, lod, face, info.width, info.height, pixels.data(), 0);
	push_bitmap(env, a);
}

RS(void, rsnAllocationRead)(JNIEnv *env, jobject, jlong con, jlong alloc, jobject data, jint dt, jint mSize, jboolean usePadding)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	pull_bitmap(env, a);
	with_array(env, data, dt, mSize, usePadding, false, 0, [&](void *p, size_t size, int) {
		Type *t = a->type;
		if (t->dim_y && size >= (size_t)t->dim_x * t->dim_y * a->esize())
			read_2d(a, 0, 0, 0, 0, t->dim_x, t->dim_y, (uint8_t *)p, 0);
		else if (t->dim_y)
			return;
		else
			memcpy(p, a->ptr(0, 0, 0, 0, 0), std::min(size, (size_t)t->dim_x * a->esize()));
	});
}

RS(void, rsnAllocationRead1D)(JNIEnv *env, jobject, jlong con, jlong alloc, jint off, jint mip, jint count, jobject data, jint sizeBytes, jint dt, jint mSize, jboolean usePadding)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	pull_bitmap(env, a);
	with_array(env, data, dt, mSize, usePadding, false, count, [&](void *p, size_t size, int n) {
		size_t esize = a->esize();
		if ((size_t)n * esize != (size_t)sizeBytes) {
			char buf[256];
			snprintf(buf, sizeof(buf), "Allocation::read called with mismatched size expected %zu, got %zu", (size_t)n * esize, (size_t)sizeBytes);
			a->rsc->set_error(RS_ERROR_BAD_VALUE, buf);
			return;
		}
		if (size >= (size_t)n * esize)
			memcpy(p, a->ptr(off, 0, 0, 0, 0), (size_t)n * esize);
	});
}

RS(void, rsnAllocationRead2D)(JNIEnv *env, jobject, jlong con, jlong alloc, jint xoff, jint yoff, jint lod, jint face, jint w, jint h, jobject data, jint sizeBytes, jint dt, jint mSize, jboolean usePadding)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *a = ptr<Allocation>(alloc);
	pull_bitmap(env, a);
	with_array(env, data, dt, mSize, usePadding, false, w * h, [&](void *p, size_t size, int) {
		if (size >= (size_t)w * h * a->esize())
			read_2d(a, xoff, yoff, lod, face, w, h, (uint8_t *)p, 0);
	});
}

RS(jlong, rsnScriptIntrinsicCreate)(JNIEnv *, jobject, jlong con, jint id, jlong eid)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *e = ptr<Element>(eid);
	if (id != RS_SCRIPT_INTRINSIC_ID_BLUR || e->type != RS_TYPE_UNSIGNED_8 || (e->vector_size != 1 && e->vector_size != 4))
		return 0;
	return handle(new Blur(ptr<Context>(con), e));
}

RS(void, rsnScriptSetVarF)(JNIEnv *, jobject, jlong, jlong id, jint slot, jfloat val)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *s = ptr<Blur>(id);
	if (slot != 0)
		return;
	s->mRadius = val;
	s->ComputeGaussianWeights();
}

RS(void, rsnScriptSetVarObj)(JNIEnv *, jobject, jlong, jlong id, jint slot, jlong val)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *s = ptr<Blur>(id);
	if (slot != 1)
		return;
	auto *a = ptr<Allocation>(val);
	if (a)
		a->inc_sys();
	if (s->mAlloc)
		s->mAlloc->dec_sys();
	s->mAlloc = a;
}

/* RsdCpuScriptImpl::forEachMtlsSetup and walk_2d_foreach, on the calling thread. */
RS(void, rsnScriptForEach)(JNIEnv *env, jobject, jlong con, jlong id, jint slot, jlongArray ains, jlong aout, jbyteArray params, jintArray limits)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	auto *rsc = ptr<Context>(con);
	auto *s = ptr<Blur>(id);
	auto *out = ptr<Allocation>(aout);
	if (ains && env->GetArrayLength(ains) > 0) {
		rsc->set_error(RS_ERROR_BAD_SCRIPT, "Invalid kernel signature with missing input or output");
		return;
	}
	if (!out) {
		rsc->set_error(RS_ERROR_BAD_SCRIPT, "ScriptC::ForEach called with null allocations");
		return;
	}
	uint32_t dim[3] = {out->type->dim_x, out->type->dim_y, out->type->dim_z};
	uint32_t start[3] = {0, 0, 0}, end[3] = {dim[0], dim[1], dim[2]};
	if (limits) {
		jint l[6];
		env->GetIntArrayRegion(limits, 0, 6, l);
		static const char *names[3] = {"x", "y", "z"};
		for (int i = 0; i < 3; i++) {
			if (l[i * 2 + 1] == 0)
				continue;
			start[i] = std::min(dim[i], (uint32_t)l[i * 2]);
			end[i] = std::min(dim[i], (uint32_t)l[i * 2 + 1]);
			if (start[i] >= end[i]) {
				std::string msg = std::string("Failed to launch kernel; Invalid ") + names[i] + "Start or " + names[i] + "End.";
				rsc->set_error(RS_ERROR_BAD_SCRIPT, msg.c_str());
				return;
			}
		}
	}
	end[0] = std::max(1u, end[0]);
	end[1] = std::max(1u, end[1]);
	pull_bitmap(env, s->mAlloc);
	if (out != s->mAlloc)
		pull_bitmap(env, out);
	ExpandInfo info{};
	info.dim.x = dim[0];
	info.dim.y = dim[1];
	info.usr = s;
	bool u4 = s->element->vector_size == 4;
	for (uint32_t y = start[1]; y < end[1]; y++) {
		info.current.y = y;
		info.outPtr[0] = out->ptr(start[0], y, 0, 0, 0);
		if (u4)
			kernelU4(&info, start[0], end[0], out->esize());
		else
			kernelU1(&info, start[0], end[0], out->esize());
	}
	push_bitmap(env, out);
}

RS(jlong, rsnScriptKernelIDCreate)(JNIEnv *, jobject, jlong con, jlong sid, jint slot, jint sig)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	return handle(new Obj(ptr<Context>(con)));
}

RS(jlong, rsnScriptFieldIDCreate)(JNIEnv *, jobject, jlong con, jlong sid, jint slot)
{
	std::lock_guard<std::recursive_mutex> serial(api_lock());
	return handle(new Obj(ptr<Context>(con)));
}
