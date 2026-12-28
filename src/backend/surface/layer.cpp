#include <mutex>
#include <algorithm>

#include "backend.h"
#include "compat/parcel.h"
#include "surface/surface.h"
#include "hwui/host.h"

using namespace surface;

namespace surface {

sk_sp<Layer> display_root;

Layer::~Layer()
{
	std::lock_guard guard(lock);
	set_relative(nullptr);
	for (Layer *layer : std::vector<Layer *>(relatives))
		layer->set_relative(nullptr);
	for (const sk_sp<Layer> &child : children)
		child->parent = nullptr;
	if (queue)
		queue->layer = nullptr;
}

void Layer::set_parent(Layer *value)
{
	for (Layer *layer = value; layer; layer = layer->parent)
		if (layer == this)
			return;
	sk_sp<Layer> self = sk_ref_sp(this);
	if (parent)
		parent->children.erase(std::remove(parent->children.begin(), parent->children.end(), self), parent->children.end());
	parent = value;
	if (parent)
		parent->children.push_back(std::move(self));
}

void Layer::set_relative(Layer *value)
{
	if (relative)
		relative->relatives.erase(std::remove(relative->relatives.begin(), relative->relatives.end(), this), relative->relatives.end());
	relative = value;
	if (relative)
		relative->relatives.push_back(this);
}

BufferQueue *Layer::buffers()
{
	if (!queue) {
		queue = sk_make_sp<BufferQueue>();
		queue->layer = this;
	}
	return queue.get();
}

bool Layer::on_display() const
{
	for (const Layer *layer = this; layer; layer = layer->parent)
		if (layer == display_root.get())
			return true;
	return false;
}

void Transaction::apply()
{
	{
		std::lock_guard guard(lock);
		auto pending = std::move(operations);
		operations.clear();
		for (const Operation &operation : pending)
			operation();
	}
	atl::request_composite();
}

}

namespace {

// The bits of SurfaceControl.java.
enum { create_hidden = 0x4, create_opaque = 0x400, kind_mask = 0xf0000, kind_color = 0x20000, kind_container = 0x80000, flag_hidden = 1, flag_opaque = 2 };

Transaction &transaction(jlong value) { return *ptr<Transaction>(value); }

template <typename F> void add(jlong tx, jlong layer, F change)
{
	if (!layer)
		return;
	transaction(tx).operations.push_back([layer = sk_ref_sp(ptr<Layer>(layer)), change = std::move(change)] { change(*layer); });
}

}

#define CONTROL(ret, name) EXPORT ret Java_android_view_SurfaceControl_##name

CONTROL(jlong, nativeCreate)(JNIEnv *env, jclass, jobject, jstring name, jint width, jint height, jint format, jint flags, jlong parent, jobject)
{
	auto layer = sk_make_sp<Layer>(utf8_of(env, name));
	std::lock_guard guard(surface::lock);
	layer->kind = (flags & kind_mask) == kind_color ? LayerKind::color : (flags & kind_mask) == kind_container ? LayerKind::container : LayerKind::buffer;
	layer->hidden = flags & create_hidden;
	layer->opaque = flags & create_opaque;
	if (layer->kind == LayerKind::buffer && width > 0 && height > 0) {
		BufferQueue *queue = layer->buffers();
		queue->width = width;
		queue->height = height;
		if (bytes_per_pixel(format))
			queue->format = format;
	}
	if (parent)
		layer->set_parent(ptr<Layer>(parent));
	return handle(layer.release());
}

CONTROL(jlong, nativeCopyFromSurfaceControl)(JNIEnv *, jclass, jlong layer)
{
	ptr<Layer>(layer)->ref();
	return layer;
}

CONTROL(void, nativeRelease)(JNIEnv *, jclass, jlong layer)
{
	std::lock_guard guard(surface::lock);
	ptr<Layer>(layer)->unref();
}

CONTROL(void, nativeDisconnect)(JNIEnv *, jclass, jlong layer)
{
	std::lock_guard guard(surface::lock);
	if (BufferQueue *queue = ptr<Layer>(layer)->queue.get())
		queue->abandon();
}

CONTROL(void, nativeWriteToParcel)(JNIEnv *env, jclass, jlong layer, jobject parcel) { parcel_write_ref(env, parcel, sk_ref_sp(ptr<Layer>(layer))); }

CONTROL(jlong, nativeReadFromParcel)(JNIEnv *env, jclass, jobject parcel) { return handle(static_cast<Layer *>(parcel_read_ref(env, parcel).release())); }

CONTROL(void, nativeUpdateDefaultBufferSize)(JNIEnv *, jclass, jlong layer, jint width, jint height)
{
	std::lock_guard guard(surface::lock);
	BufferQueue *queue = ptr<Layer>(layer)->buffers();
	queue->width = width;
	queue->height = height;
}

CONTROL(jlong, nativeGetHandle)(JNIEnv *, jclass, jlong layer) { return layer; }

static void free_transaction(Transaction *value)
{
	std::lock_guard guard(surface::lock);
	delete value;
}

CONTROL(jlong, nativeCreateTransaction)(JNIEnv *, jclass) { return handle(new Transaction); }
CONTROL(jlong, nativeGetNativeTransactionFinalizer)(JNIEnv *, jclass) { return handle(reinterpret_cast<void *>(free_transaction)); }
CONTROL(void, nativeApplyTransaction)(JNIEnv *, jclass, jlong tx, jboolean) { transaction(tx).apply(); }

CONTROL(void, nativeMergeTransaction)(JNIEnv *, jclass, jlong tx, jlong other)
{
	std::lock_guard guard(surface::lock);
	auto &from = transaction(other).operations, &to = transaction(tx).operations;
	std::move(from.begin(), from.end(), std::back_inserter(to));
	from.clear();
}

CONTROL(void, nativeClearTransaction)(JNIEnv *, jclass, jlong tx)
{
	std::lock_guard guard(surface::lock);
	transaction(tx).operations.clear();
}

struct TransactionCopy : SkRefCnt, Transaction {};

CONTROL(void, nativeWriteTransactionToParcel)(JNIEnv *env, jclass, jlong tx, jobject parcel)
{
	auto copy = sk_make_sp<TransactionCopy>();
	copy->operations = transaction(tx).operations;
	parcel_write_ref(env, parcel, std::move(copy));
}

CONTROL(jlong, nativeReadTransactionFromParcel)(JNIEnv *env, jclass, jobject parcel)
{
	sk_sp<SkRefCnt> copy = parcel_read_ref(env, parcel);
	auto *result = new Transaction;
	if (copy)
		result->operations = static_cast<TransactionCopy *>(copy.get())->operations;
	return handle(result);
}

CONTROL(void, nativeSetLayer)(JNIEnv *, jclass, jlong tx, jlong layer, jint z)
{
	add(tx, layer, [z](Layer &l) {
		l.set_relative(nullptr);
		l.z = z;
	});
}

CONTROL(void, nativeSetRelativeLayer)(JNIEnv *, jclass, jlong tx, jlong layer, jlong relative, jint z)
{
	add(tx, layer, [z, relative = sk_ref_sp(ptr<Layer>(relative))](Layer &l) {
		l.set_relative(relative.get());
		l.z = z;
	});
}

CONTROL(void, nativeSetPosition)(JNIEnv *, jclass, jlong tx, jlong layer, jfloat x, jfloat y)
{
	add(tx, layer, [x, y](Layer &l) {
		l.x = x;
		l.y = y;
	});
}

CONTROL(void, nativeSetSize)(JNIEnv *, jclass, jlong tx, jlong layer, jint width, jint height)
{
	add(tx, layer, [width, height](Layer &l) {
		if (l.kind != LayerKind::buffer)
			return;
		l.buffers()->width = width;
		l.buffers()->height = height;
	});
}

CONTROL(void, nativeSetAlpha)(JNIEnv *, jclass, jlong tx, jlong layer, jfloat alpha)
{
	add(tx, layer, [alpha](Layer &l) { l.alpha = std::clamp(alpha, 0.f, 1.f); });
}

CONTROL(void, nativeSetMatrix)(JNIEnv *, jclass, jlong tx, jlong layer, jfloat dsdx, jfloat dtdx, jfloat dtdy, jfloat dsdy)
{
	add(tx, layer, [=](Layer &l) {
		float values[4] = {dsdx, dtdx, dtdy, dsdy};
		std::copy(values, values + 4, l.matrix);
	});
}

CONTROL(void, nativeSetGeometry)(JNIEnv *env, jclass, jlong tx, jlong layer, jobject source, jobject destination, jlong)
{
	auto rect = [env](jobject value) {
		return value ? SkIRect::MakeLTRB(int_field(env, value, "left"), int_field(env, value, "top"), int_field(env, value, "right"), int_field(env, value, "bottom")) : SkIRect::MakeEmpty();
	};
	add(tx, layer, [from = rect(source), to = rect(destination)](Layer &l) {
		SkIRect crop = from.isEmpty() && l.queue ? SkIRect::MakeWH(l.queue->width, l.queue->height) : from;
		float sx = to.isEmpty() || crop.isEmpty() ? 1 : float(to.width()) / crop.width();
		float sy = to.isEmpty() || crop.isEmpty() ? 1 : float(to.height()) / crop.height();
		l.matrix[0] = sx;
		l.matrix[1] = l.matrix[2] = 0;
		l.matrix[3] = sy;
		l.x = to.fLeft - crop.fLeft * sx;
		l.y = to.fTop - crop.fTop * sy;
		l.crop = from;
	});
}

CONTROL(void, nativeSetColor)(JNIEnv *env, jclass, jlong tx, jlong layer, jfloatArray color)
{
	float rgb[3] = {};
	env->GetFloatArrayRegion(color, 0, 3, rgb);
	add(tx, layer, [c = SkColor4f{rgb[0], rgb[1], rgb[2], 1}](Layer &l) { l.color = c; });
}

CONTROL(void, nativeSetFlags)(JNIEnv *, jclass, jlong tx, jlong layer, jint flags, jint mask)
{
	if (mask & flag_hidden)
		add(tx, layer, [hidden = bool(flags & flag_hidden)](Layer &l) { l.hidden = hidden; });
	if (mask & flag_opaque)
		add(tx, layer, [opaque = bool(flags & flag_opaque)](Layer &l) { l.opaque = opaque; });
}

CONTROL(void, nativeSetWindowCrop)(JNIEnv *, jclass, jlong tx, jlong layer, jint left, jint top, jint right, jint bottom)
{
	add(tx, layer, [crop = SkIRect::MakeLTRB(left, top, right, bottom)](Layer &l) { l.crop = crop; });
}

CONTROL(void, nativeSetCornerRadius)(JNIEnv *, jclass, jlong tx, jlong layer, jfloat radius)
{
	add(tx, layer, [radius](Layer &l) { l.corner_radius = radius; });
}

CONTROL(void, nativeReparent)(JNIEnv *, jclass, jlong tx, jlong layer, jlong parent)
{
	add(tx, layer, [parent = sk_ref_sp(ptr<Layer>(parent))](Layer &l) { l.set_parent(parent.get()); });
}

EXPORT jlong Java_android_view_SurfaceSession_nativeCreate(JNIEnv *, jclass) { return 1; }
EXPORT void Java_android_view_SurfaceSession_nativeDestroy(JNIEnv *, jclass, jlong) {}

EXPORT void Java_com_android_server_wm_AtlWindowManagerService_nativeSetDisplayRoot(JNIEnv *env, jclass, jobject control)
{
	std::lock_guard guard(surface::lock);
	display_root = sk_ref_sp(ptr<Layer>(long_field(env, control, "mNativeObject")));
}

namespace {
std::atomic<void (*)(int)> keep_screen_on;
// A window with FLAG_KEEP_SCREEN_ON and a screen wake lock of PowerManager each keep the screen on.
std::mutex screen_on_lock;
bool window_screen_on;
bool wake_lock_screen_on;

void update_screen_on(bool *source, bool on)
{
	std::lock_guard guard(screen_on_lock);
	bool before = window_screen_on || wake_lock_screen_on;
	*source = on;
	bool after = window_screen_on || wake_lock_screen_on;
	LOG("keep screen on: window %d, wake lock %d", window_screen_on, wake_lock_screen_on);
	if (after != before)
		if (auto host = keep_screen_on.load())
			host(after);
}
}

extern "C" void atltv_set_keep_screen_on(void (*value)(int)) { keep_screen_on = value; }

EXPORT void Java_com_android_server_wm_AtlWindowManagerService_nativeKeepScreenOn(JNIEnv *, jclass, jboolean on)
{
	update_screen_on(&window_screen_on, on);
}

EXPORT void Java_com_android_server_power_AtlPowerManagerService_nativeScreenWakeLock(JNIEnv *, jclass, jboolean on)
{
	update_screen_on(&wake_lock_screen_on, on);
}

/* BLASTBufferQueue: the queue of a layer. A frame goes to the layer at once, so only the transactions that wait for a frame stay here. */

namespace {

struct Blast {
	sk_sp<BufferQueue> queue = sk_make_sp<BufferQueue>();
	sk_sp<Layer> layer;
	std::vector<std::pair<uint64_t, std::vector<Operation>>> waiting;
};


int buffer_format(int format)
{
	switch (format) {
	case -3:
	case -2:
		return WINDOW_FORMAT_RGBA_8888;
	case -1:
		return WINDOW_FORMAT_RGBX_8888;
	default:
		return format;
	}
}

void update(Blast &blast, jlong layer, jlong width, jlong height, jint format)
{
	std::lock_guard guard(surface::lock);
	auto *target = ptr<Layer>(layer);
	if (target && target != blast.layer.get()) {
		if (blast.layer && blast.layer->queue == blast.queue) {
			blast.layer->queue = nullptr;
			blast.queue->layer = nullptr;
		}
		blast.layer = sk_ref_sp(target);
		if (target->queue)
			target->queue->layer = nullptr;
		target->queue = blast.queue;
		target->kind = LayerKind::buffer;
		blast.queue->layer = target;
	}
	blast.queue->width = int(width);
	blast.queue->height = int(height);
	blast.queue->format = buffer_format(format);
}

}

#define BLAST(ret, name) EXPORT ret Java_android_graphics_BLASTBufferQueue_##name

BLAST(jlong, nativeCreate)(JNIEnv *, jclass, jstring, jlong layer, jlong width, jlong height, jint format)
{
	auto *blast = new Blast;
	blast->queue->on_frame_locked = [blast](uint64_t frame) {
		for (auto it = blast->waiting.begin(); it != blast->waiting.end();) {
			if (it->first > frame) {
				++it;
				continue;
			}
			for (const Operation &operation : it->second)
				operation();
			it = blast->waiting.erase(it);
		}
	};
	update(*blast, layer, width, height, format);
	return handle(blast);
}

BLAST(void, nativeDestroy)(JNIEnv *, jclass, jlong value)
{
	std::lock_guard guard(surface::lock);
	auto *blast = ptr<Blast>(value);
	blast->queue->abandon();
	for (auto &[frame, operations] : blast->waiting)
		for (const Operation &operation : operations)
			operation();
	delete blast;
}

BLAST(jobject, nativeGetSurface)(JNIEnv *env, jclass, jlong blast, jboolean) { return new_java_surface(env, new_window(ptr<Blast>(blast)->queue)); }

BLAST(void, nativeUpdate)(JNIEnv *, jclass, jlong blast, jlong layer, jlong width, jlong height, jint format, jlong) { update(*ptr<Blast>(blast), layer, width, height, format); }

BLAST(void, nativeMergeWithNextTransaction)(JNIEnv *, jclass, jlong value, jlong tx, jlong frame)
{
	{
		std::lock_guard guard(surface::lock);
		auto *blast = ptr<Blast>(value);
		if (blast->queue->frame < uint64_t(frame)) {
			blast->waiting.emplace_back(frame, std::move(transaction(tx).operations));
			transaction(tx).operations.clear();
			return;
		}
	}
	transaction(tx).apply();
}

BLAST(void, nativeSetTransactionCompleteCallback)(JNIEnv *env, jclass, jlong value, jlong frame, jobject callback)
{
	if (!callback)
		return;
	jobject global = env->NewGlobalRef(callback);
	std::lock_guard guard(surface::lock);
	auto *blast = ptr<Blast>(value);
	auto complete = [global, frame] {
		atl::after_composite([global, frame] {
			JNIEnv *env = jni();
			static jmethodID method = env->GetMethodID(find_class(env, "android/graphics/BLASTBufferQueue$TransactionCompleteCallback"), "onTransactionComplete", "(J)V");
			env->CallVoidMethod(global, method, frame);
			check_uncaught(env, "onTransactionComplete");
			env->DeleteGlobalRef(global);
		});
	};
	if (blast->queue->frame >= uint64_t(frame))
		complete();
	else
		blast->waiting.push_back({uint64_t(frame), {complete}});
}

EXPORT jlong Java_android_view_Surface_nativeGetFromBlastBufferQueue(JNIEnv *, jclass, jlong window, jlong blast)
{
	if (queue_of(ptr<ANativeWindow>(window)) == ptr<Blast>(blast)->queue)
		return window;
	return handle(new_window(ptr<Blast>(blast)->queue));
}
